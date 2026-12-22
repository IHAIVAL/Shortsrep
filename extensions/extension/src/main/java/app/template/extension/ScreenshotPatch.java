package app.template.extension;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Saves the current video frame, without any UI, to Pictures/&lt;folder&gt;.
 * <p>
 * Regular videos: a button in the Morphe player overlay button row, added with the Morphe add-on API.
 * Shorts: a button at the top of the right action column.
 */
@SuppressWarnings("unused")
public final class ScreenshotPatch {
    private static final String TAG = "ManhatanScreenshot";

    private static final String REGULAR_PLAYER =
            "com.google.android.apps.youtube.app.common.player.overlay.YouTubePlayerOverlaysLayout";
    private static final String SHORTS_PLAYER =
            "com.google.android.libraries.youtube.reel.internal.player.ReelPlayerView";

    private static final String ADD_ON_API = "app.morphe.extension.youtube.addon.AddOnApi";
    private static final String OVERLAY_BUTTON = "app.morphe.extension.youtube.videoplayer.PlayerOverlayButton";
    private static final String PLAYER_BUTTON = "app.morphe.extension.youtube.videoplayer.PlayerButton";
    /** Icon and label of the Shorts action button, in the style of the other Morphe Shorts buttons. */
    private static final String SHORTS_ACTION_ICON = "yt_outline_experimental_camera_vd_theme_24";
    /** Key of the label of the Shorts screenshot button, registered by registerShortsActionLabel. */
    private static final String SHORTS_ACTION_LABEL = "manhatan_shorts_screenshot_label";
    /** Morphe's "Save" ("저장"), used when the own label cannot be registered. */
    private static final String SHORTS_ACTION_FALLBACK_LABEL = "morphe_settings_save";
    /** Morphe's label of its Shorts download button ("오프라인 저장"), too wide for the button column. */
    private static final String DOWNLOAD_LABEL = "morphe_download";
    /** Morphe's "Downloads" ("다운로드"), used instead. */
    private static final String DOWNLOAD_SHORT_LABEL = "morphe_navigation_downloads";
    /** Icon of the app, tinted white for the overlay button row. */
    private static final String OVERLAY_ICON = "yt_outline_camera_black_24";
    /**
     * Icon for the regular player button row: the Material outlined camera, with the same stroke
     * weight as the other buttons in that row (copy, captions). Falls back to {@link #OVERLAY_ICON}.
     */
    private static final String SHORTS_ICON = "reel_camera_bold_24dp";
    private static final String PLAYER_ROW_ICON = "quantum_gm_ic_photo_camera_vd_theme_24";

    /**
     * Container of the Shorts footer: title, channel and the right action column.
     * The action column itself is a Litho view without an id, so it is found by its shape.
     */
    private static final String SHORTS_FOOTER_ID = "reel_player_footer_container";
    private static final String YOUTUBE_PACKAGE = "com.google.android.youtube";

    private static final int BUTTON_SIZE_DP = 48;
    private static final int BUTTON_MARGIN_DP = 12;
    private static final int SHORTS_BUTTON_GAP_DP = 12;
    private static final int MIN_PLAYER_WIDTH_DP = 240;
    private static final long SCAN_INTERVAL_MS = 300;

    private static Handler captureHandler;

    private static WeakReference<Activity> lastActivity = new WeakReference<>(null);

    /** If the overlay button row of Morphe is used for regular videos. */
    private static boolean overlayApiRegistered;

    /**
     * Injection point. Called at the start of MainActivity.onCreate.
     */
    public static void onActivityCreated(Activity activity) {
        try {
            lastActivity = new WeakReference<>(activity);
            registerOverlayButton();
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    new Overlay(activity).install();
                } catch (Exception ex) {
                    Log.e(TAG, "install failed", ex);
                }
            });
        } catch (Exception ex) {
            Log.e(TAG, "onActivityCreated failed", ex);
        }
    }

    /**
     * Subscribes to the creation of the Morphe player overlay buttons. The listener list is static,
     * so this is done once per process.
     */
    private static synchronized void registerOverlayButton() {
        if (overlayApiRegistered) return;
        if (isOverlayButtonHooked()) {
            // Morphe patches 2.7.0+: the patch calls addOverlayButton when the player buttons
            // are created.
            overlayApiRegistered = true;
            return;
        }
        try {
            Method addListener = Class.forName(ADD_ON_API)
                    .getMethod("addPlayerOverlayButtonsListener", Consumer.class);
            Consumer<View> listener = ScreenshotPatch::addOverlayButton;
            addListener.invoke(null, listener);
            overlayApiRegistered = true;
        } catch (Throwable ex) {
            // Older Morphe patches without the add-on API. The floating button is used instead.
            Log.w(TAG, "Morphe add-on API not available", ex);
        }
    }

    /**
     * Patched to return true when the Morphe player overlay buttons call
     * {@link #addOverlayButton} themselves.
     */
    public static boolean isOverlayButtonHooked() {
        return false;
    }

    /** Injection point (Morphe patches 2.7.0+): the player overlay buttons are created. */
    public static void addOverlayButton(View sourceButton) {
        try {
            if (!ManhatanSettings.getBoolean(ManhatanSettings.SCREENSHOT_VIDEO, true)) return;

            View.OnClickListener onClick = ScreenshotPatch::captureFromView;
            String icon = sourceButton.getResources().getIdentifier(PLAYER_ROW_ICON, "drawable",
                    sourceButton.getContext().getPackageName()) != 0 ? PLAYER_ROW_ICON : OVERLAY_ICON;
            Class<?> overlayButton = Class.forName(OVERLAY_BUTTON);
            ImageView button;
            try {
                // Morphe patches 2.7.0+: the button id is the place among the Morphe buttons;
                // null adds it to the left of the other bottom buttons, as an add-on button.
                Class<?> buttonId = Class.forName(PLAYER_BUTTON);
                Method addButton = overlayButton.getMethod("addButton", View.class, buttonId,
                        String.class, View.OnClickListener.class, View.OnLongClickListener.class);
                button = (ImageView) addButton.invoke(null, sourceButton, null, icon, onClick, null);
            } catch (ClassNotFoundException | NoSuchMethodException ex) {
                Method addButton = overlayButton.getMethod("addButton",
                        View.class, String.class, View.OnClickListener.class, View.OnLongClickListener.class);
                button = (ImageView) addButton.invoke(null, sourceButton, icon, onClick, null);
            }
            if (button != null) {
                button.setColorFilter(Color.WHITE);
                button.setContentDescription("Save video frame");
            }
        } catch (Throwable ex) {
            Log.e(TAG, "addOverlayButton failed", ex);
        }
    }

    /**
     * Patched to return true when the screenshot button is one of the Morphe Shorts action
     * buttons (Morphe patches 2.7.0+). The floating Shorts button is not used then.
     */
    public static boolean isShortsActionButtonHooked() {
        return false;
    }

    /**
     * Injection point (Morphe patches 2.7.0+). Adds the screenshot button to the buttons the
     * Morphe "Shorts action buttons" patch places above the Shorts action buttons, as the lowest
     * one, right above the like button. The button type is private to Morphe, so it is made with
     * reflection from the type of the existing buttons.
     */
    public static List<?> addShortsActionButton(List<?> buttons) {
        try {
            if (buttons == null || buttons.isEmpty()) return buttons;
            Class<?> type = buttons.get(0).getClass();
            java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor(
                    String.class, String.class, java.util.function.BooleanSupplier.class, Runnable.class);
            constructor.setAccessible(true);
            Object button = constructor.newInstance(
                    SHORTS_ACTION_ICON,
                    registerShortsActionLabel() ? SHORTS_ACTION_LABEL : SHORTS_ACTION_FALLBACK_LABEL,
                    (java.util.function.BooleanSupplier) () ->
                            ManhatanSettings.getBoolean(ManhatanSettings.SCREENSHOT_SHORTS, true),
                    (Runnable) ScreenshotPatch::captureShorts);
            List<Object> result = new java.util.ArrayList<>(buttons.size() + 1);
            for (Object existing : buttons) result.add(shortenDownloadLabel(existing, constructor));
            result.add(button);
            return result;
        } catch (Throwable ex) {
            Log.e(TAG, "addShortsActionButton failed", ex);
            return buttons;
        }
    }

    /**
     * Morphe reads labels by resource key and this bundle adds no string resources, so the label
     * is put in Morphe's cache of resolved strings under a key of its own.
     */
    @SuppressWarnings("unchecked")
    private static boolean registerShortsActionLabel() {
        try {
            Class<?> stringRef = Class.forName("app.morphe.extension.shared.StringRef");
            String label = "ko".equals(java.util.Locale.getDefault().getLanguage()) ? "캡처" : "Capture";
            Object constant = stringRef.getMethod("constant", String.class).invoke(null, label);
            java.lang.reflect.Field strings = stringRef.getDeclaredField("strings");
            strings.setAccessible(true);
            java.util.Map<String, Object> cache = (java.util.Map<String, Object>) strings.get(null);
            synchronized (cache) {
                cache.put(SHORTS_ACTION_LABEL, constant);
            }
            return true;
        } catch (Throwable ex) {
            Log.e(TAG, "registerShortsActionLabel failed", ex);
            return false;
        }
    }

    /** Returns a copy of Morphe's download button with the shorter label, or the button itself. */
    private static Object shortenDownloadLabel(Object button, java.lang.reflect.Constructor<?> constructor) {
        try {
            String icon = null;
            boolean isDownload = false;
            java.util.function.BooleanSupplier isShown = null;
            Runnable onClick = null;
            for (java.lang.reflect.Field field : button.getClass().getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                Object value = field.get(button);
                if (DOWNLOAD_LABEL.equals(value)) isDownload = true;
                else if (value instanceof String) icon = (String) value;
                else if (value instanceof java.util.function.BooleanSupplier) isShown = (java.util.function.BooleanSupplier) value;
                else if (value instanceof Runnable) onClick = (Runnable) value;
            }
            if (!isDownload || icon == null || isShown == null || onClick == null) return button;
            return constructor.newInstance(icon, DOWNLOAD_SHORT_LABEL, isShown, onClick);
        } catch (Throwable ex) {
            Log.e(TAG, "shortenDownloadLabel failed", ex);
            return button;
        }
    }

    /** Click of the Shorts action button: captures the largest Shorts player on screen. */
    private static void captureShorts() {
        Activity activity = lastActivity.get();
        if (activity == null) return;
        View decor = activity.getWindow().getDecorView();
        View player = findLargestShorts(decor, null);
        Rect playerRect = new Rect();
        if (player == null || !player.getGlobalVisibleRect(playerRect)) {
            decor.getGlobalVisibleRect(playerRect);
        }
        capture(activity, decor, playerRect);
    }

    private static View findLargestShorts(View view, View best) {
        if (SHORTS_PLAYER.equals(view.getClass().getName()) && view.isShown()) {
            Rect rect = new Rect();
            if (view.getGlobalVisibleRect(rect)) {
                Rect bestRect = new Rect();
                if (best == null || !best.getGlobalVisibleRect(bestRect)
                        || rect.width() * rect.height() > bestRect.width() * bestRect.height()) {
                    best = view;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                best = findLargestShorts(group.getChildAt(i), best);
            }
        }
        return best;
    }

    /** Click of the overlay button: captures the player that contains the button. */
    private static void captureFromView(View clicked) {
        Activity activity = findActivity(clicked);
        if (activity == null) return;
        View player = clicked;
        while (player != null && !REGULAR_PLAYER.equals(player.getClass().getName())) {
            player = player.getParent() instanceof View ? (View) player.getParent() : null;
        }
        Rect playerRect = new Rect();
        if (player == null || !player.getGlobalVisibleRect(playerRect)) {
            activity.getWindow().getDecorView().getGlobalVisibleRect(playerRect);
        }
        capture(activity, activity.getWindow().getDecorView(), playerRect);
    }

    private static Activity findActivity(View view) {
        android.content.Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private static int resolveId(View view, String name) {
        android.content.res.Resources res = view.getResources();
        int id = res.getIdentifier(name, "id", view.getContext().getPackageName());
        if (id == 0) id = res.getIdentifier(name, "id", YOUTUBE_PACKAGE);
        return id;
    }

    private static int dp(View view, int dp) {
        return Math.round(dp * view.getResources().getDisplayMetrics().density);
    }

    /**
     * Floating button for Shorts, kept at the top of the right action column.
     * Also used for regular videos if the Morphe add-on API is not available.
     */
    private static final class Overlay {
        private final WeakReference<Activity> activityRef;
        private final List<WeakReference<View>> players = new ArrayList<>();
        private final List<WeakReference<View>> actionColumns = new ArrayList<>();
        private ViewGroup decor;
        private android.widget.LinearLayout button;
        private int buttonWidth;
        private View currentPlayer;
        private int actionColumnId;
        private boolean scanScheduled;

        Overlay(Activity activity) {
            activityRef = new WeakReference<>(activity);
        }

        void install() {
            Activity activity = activityRef.get();
            if (activity == null) return;
            decor = (ViewGroup) activity.getWindow().getDecorView();
            actionColumnId = resolveId(decor, SHORTS_FOOTER_ID);

            button = createShortsStyleButton(activity);
            button.setVisibility(View.GONE);
            button.setContentDescription("Save video frame");
            button.setOnClickListener(v -> {
                Activity a = activityRef.get();
                View player = currentPlayer;
                if (a == null || player == null) return;
                Rect rect = new Rect();
                player.getGlobalVisibleRect(rect);
                capture(a, decor, rect);
            });
            int size = dp(decor, BUTTON_SIZE_DP);
            decor.addView(button, new FrameLayout.LayoutParams(
                    size, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));

            if (ManhatanSettings.getBoolean(ManhatanSettings.DEBUG_DUMP, false)) {
                TextView dump = new TextView(activity);
                dump.setText("DUMP");
                dump.setTextColor(Color.WHITE);
                dump.setBackgroundColor(0xCCD32F2F);
                int pad = dp(decor, 8);
                dump.setPadding(pad, pad / 2, pad, pad / 2);
                dump.setOnClickListener(v -> DebugDump.dump(activity, decor, actionColumnId));
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                params.topMargin = dp(decor, 40);
                decor.addView(dump, params);
            }

            ViewTreeObserver observer = decor.getViewTreeObserver();
            observer.addOnGlobalLayoutListener(this::scheduleScan);
            observer.addOnPreDrawListener(() -> {
                updateButton();
                return true;
            });
            scheduleScan();
        }

        private void scheduleScan() {
            if (scanScheduled || decor == null) return;
            scanScheduled = true;
            decor.postDelayed(() -> {
                scanScheduled = false;
                players.clear();
                actionColumns.clear();
                findViews(decor);
                updateButton();
            }, SCAN_INTERVAL_MS);
        }

        private void findViews(View view) {
            if (view == button) return;
            String name = view.getClass().getName();
            if ((SHORTS_PLAYER.equals(name) && !isShortsActionButtonHooked())
                    || (!overlayApiRegistered && REGULAR_PLAYER.equals(name))) {
                players.add(new WeakReference<>(view));
            }
            if (actionColumnId != 0 && view.getId() == actionColumnId) {
                actionColumns.add(new WeakReference<>(view));
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0, count = group.getChildCount(); i < count; i++) {
                    findViews(group.getChildAt(i));
                }
            }
        }

        /**
         * The right action column of the Shorts footer: a shown view group at the right edge of
         * the footer, narrow and about as tall as the footer, with several buttons.
         */
        private boolean findActionColumn(View footer, Rect outRect) {
            Rect footerRect = new Rect();
            if (!footer.getGlobalVisibleRect(footerRect)) return false;
            return findActionColumn(footer, footerRect, outRect);
        }

        private boolean findActionColumn(View view, Rect footerRect, Rect outRect) {
            if (!(view instanceof ViewGroup) || !view.isShown()) return false;
            ViewGroup group = (ViewGroup) view;
            Rect rect = new Rect();
            if (view.getGlobalVisibleRect(rect)
                    && Math.abs(rect.right - footerRect.right) <= 2
                    && rect.width() <= footerRect.width() / 5
                    && rect.height() >= footerRect.height() * 6 / 10
                    && group.getChildCount() >= 3) {
                outRect.set(rect);
                return true;
            }
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                if (findActionColumn(group.getChildAt(i), footerRect, outRect)) return true;
            }
            return false;
        }

        /** The shown view with the largest on-screen area, or null. */
        private View largestShown(List<WeakReference<View>> views, int minWidth, Rect outRect) {
            View best = null;
            long bestArea = 0;
            Rect rect = new Rect();
            for (WeakReference<View> ref : views) {
                View view = ref.get();
                if (view == null || !view.isShown() || !view.getGlobalVisibleRect(rect)) continue;
                if (rect.width() < minWidth) continue;
                long area = (long) rect.width() * rect.height();
                if (area > bestArea) {
                    bestArea = area;
                    best = view;
                    outRect.set(rect);
                }
            }
            return best;
        }

        private void hideButton() {
            currentPlayer = null;
            if (button.getVisibility() != View.GONE) button.setVisibility(View.GONE);
        }

        private void updateButton() {
            if (button == null) return;
            Rect playerRect = new Rect();
            View player = largestShown(players, dp(decor, MIN_PLAYER_WIDTH_DP), playerRect);
            if (player == null) {
                hideButton();
                return;
            }
            boolean isShorts = SHORTS_PLAYER.equals(player.getClass().getName());
            if (!ManhatanSettings.getBoolean(isShorts
                    ? ManhatanSettings.SCREENSHOT_SHORTS
                    : ManhatanSettings.SCREENSHOT_VIDEO, true)) {
                hideButton();
                return;
            }

            int size = dp(decor, BUTTON_SIZE_DP);
            int margin = dp(decor, BUTTON_MARGIN_DP);
            float x;
            float y;
            Rect columnRect = new Rect();
            View footer = isShorts ? largestShown(actionColumns, 1, new Rect()) : null;
            if (footer != null && findActionColumn(footer, columnRect)) {
                // One more cell on top of the right action column, as wide as the column, so the
                // button lines up with the like, comment and share buttons.
                if (buttonWidth != columnRect.width()) {
                    buttonWidth = columnRect.width();
                    ViewGroup.LayoutParams params = button.getLayoutParams();
                    params.width = buttonWidth;
                    button.setLayoutParams(params);
                }
                int height = button.getHeight() > 0 ? button.getHeight() : size;
                x = columnRect.left;
                // Raised a little, since this cell has no label under its icon.
                y = columnRect.top - height - dp(decor, SHORTS_BUTTON_GAP_DP);
            } else if (isShorts) {
                // Column not found or hidden, such as with the comments open.
                hideButton();
                return;
            } else {
                // Fallback for regular videos: left edge, vertically centered.
                x = playerRect.left + margin;
                y = playerRect.centerY() - size / 2f;
            }

            currentPlayer = player;
            if (button.getTranslationX() != x) button.setTranslationX(x);
            if (button.getTranslationY() != y) button.setTranslationY(y);
            if (button.getVisibility() != View.VISIBLE) {
                button.setVisibility(View.VISIBLE);
                button.bringToFront();
            }
        }
    }

    private static void capture(Activity activity, View root, Rect playerRect) {
        View video = findVideoView(root, playerRect);
        if (video == null) {
            toast(activity, "영상 화면을 찾지 못했습니다");
            return;
        }

        if (video instanceof TextureView) {
            Bitmap bitmap = ((TextureView) video).getBitmap();
            if (bitmap == null) {
                toast(activity, "캡처 실패");
                return;
            }
            save(activity, bitmap);
            return;
        }

        SurfaceView surfaceView = (SurfaceView) video;
        Rect frame = surfaceView.getHolder().getSurfaceFrame();
        int width = frame.width() > 0 ? frame.width() : surfaceView.getWidth();
        int height = frame.height() > 0 ? frame.height() : surfaceView.getHeight();
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        PixelCopy.request(surfaceView, bitmap, result -> {
            if (result == PixelCopy.SUCCESS) {
                save(activity, bitmap);
            } else {
                bitmap.recycle();
                toast(activity, "캡처 실패 (" + result + ")");
            }
        }, getCaptureHandler());
    }

    /** The visible video surface that overlaps the player the most. */
    private static View findVideoView(View root, Rect playerRect) {
        List<View> surfaces = new ArrayList<>();
        collectSurfaces(root, surfaces);
        View best = null;
        long bestArea = 0;
        Rect rect = new Rect();
        for (View view : surfaces) {
            if (!view.isShown() || !view.getGlobalVisibleRect(rect)) continue;
            if (!rect.intersect(playerRect)) continue;
            long area = (long) rect.width() * rect.height();
            if (area > bestArea) {
                bestArea = area;
                best = view;
            }
        }
        return best;
    }

    private static void collectSurfaces(View view, List<View> out) {
        if (view instanceof SurfaceView || view instanceof TextureView) {
            out.add(view);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                collectSurfaces(group.getChildAt(i), out);
            }
        }
    }

    private static synchronized Handler getCaptureHandler() {
        if (captureHandler == null) {
            HandlerThread thread = new HandlerThread("ManhatanScreenshot");
            thread.start();
            captureHandler = new Handler(thread.getLooper());
        }
        return captureHandler;
    }

    private static void save(Activity activity, Bitmap bitmap) {
        getCaptureHandler().post(() -> {
            try {
                boolean jpeg = ManhatanSettings.getBoolean(ManhatanSettings.SCREENSHOT_JPEG, false);
                String folder = ManhatanSettings.getString(ManhatanSettings.SCREENSHOT_FOLDER, "YouTube")
                        .replaceAll("[\\\\:*?\"<>|]", "_");
                String name = "YT_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date())
                        + (jpeg ? ".jpg" : ".png");
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Images.Media.MIME_TYPE, jpeg ? "image/jpeg" : "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folder);
                values.put(MediaStore.Images.Media.IS_PENDING, 1);

                ContentResolver resolver = activity.getContentResolver();
                Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new IllegalStateException("insert returned null");
                try (OutputStream out = resolver.openOutputStream(uri)) {
                    if (out == null || !bitmap.compress(jpeg ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG, 95, out)) {
                        throw new IllegalStateException("compress failed");
                    }
                }
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                resolver.update(uri, values, null, null);
                toast(activity, "스크린샷 저장됨 (Pictures/" + folder + ")");
            } catch (Exception ex) {
                Log.e(TAG, "save failed", ex);
                toast(activity, "저장 실패");
            } finally {
                bitmap.recycle();
            }
        });
    }

    private static void toast(Activity activity, String text) {
        activity.runOnUiThread(() -> Toast.makeText(activity, text, Toast.LENGTH_SHORT).show());
    }

    /**
     * A button drawn like the Shorts action buttons: the app's bold camera icon in white, without a
     * label or background.
     */
    private static android.widget.LinearLayout createShortsStyleButton(Activity activity) {
        android.widget.LinearLayout layout = new android.widget.LinearLayout(activity);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        View root = activity.getWindow().getDecorView();
        int pad = dp(root, 8);
        layout.setPadding(0, pad, 0, pad);

        ImageView icon = new ImageView(activity);
        // The bold camera of the Shorts camera, matching the stroke of the like and comment icons.
        int iconId = 0;
        for (String name : new String[]{SHORTS_ICON, PLAYER_ROW_ICON, OVERLAY_ICON}) {
            iconId = activity.getResources().getIdentifier(name, "drawable", activity.getPackageName());
            if (iconId != 0) break;
        }
        Drawable drawable = null;
        if (iconId != 0) {
            try {
                drawable = activity.getDrawable(iconId);
            } catch (Exception ignored) {
            }
        }
        if (drawable != null) {
            icon.setImageDrawable(drawable.mutate());
            icon.setColorFilter(Color.WHITE);
        } else {
            icon.setImageDrawable(new CameraIcon(false));
        }
        icon.setElevation(dp(root, 2));
        int iconSize = dp(root, 24);
        layout.addView(icon, new android.widget.LinearLayout.LayoutParams(iconSize, iconSize));

        return layout;
    }

    /** Small camera icon drawn in code, so the extension needs no resources. */
    private static final class CameraIcon extends Drawable {
        private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lens = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final boolean withBackground;

        CameraIcon() {
            this(true);
        }

        CameraIcon(boolean withBackground) {
            this.withBackground = withBackground;
            background.setColor(0x80000000);
            fill.setColor(0xFFFFFFFF);
            lens.setColor(0xFF000000);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height());
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            if (withBackground) canvas.drawCircle(cx, cy, s / 2f, background);
            else lens.setColor(0x00000000);

            float w = s * 0.50f;
            float h = s * 0.36f;
            RectF body = new RectF(cx - w / 2, cy - h / 2 + s * 0.03f, cx + w / 2, cy + h / 2 + s * 0.03f);
            canvas.drawRoundRect(body, s * 0.06f, s * 0.06f, fill);
            RectF top = new RectF(cx - w * 0.18f, body.top - s * 0.07f, cx + w * 0.18f, body.top + s * 0.02f);
            canvas.drawRoundRect(top, s * 0.03f, s * 0.03f, fill);
            canvas.drawCircle(cx, body.centerY(), h * 0.32f, lens);
            canvas.drawCircle(cx, body.centerY(), h * 0.20f, fill);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter colorFilter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
