package app.template.extension;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

/**
 * Ambient glow for Shorts: fills the empty space around the video (status bar area and the
 * letterbox at the sides) with a blurred, dimmed copy of the current frame. A tiny copy of the
 * video frame is taken a few times a second and drawn, scaled up and blurred, as the background
 * of the view behind the Shorts player.
 */
public final class AmbientMode {
    private static final String TAG = "ManhatanAmbient";
    public static final String SETTING = "manhatan_shorts_ambient";

    private static final long INTERVAL_MS = 400;
    private static final int SAMPLE_WIDTH = 18;
    private static final int SAMPLE_HEIGHT = 32;
    private static final int FADE_MS = 350;
    private static final float BLUR_RADIUS = 60f;
    /** Multiplies the frame colors, so the glow stays darker than the video. */
    private static final int DIM_COLOR = Color.rgb(150, 150, 150);

    private static WeakReference<View> playerRef = new WeakReference<>(null);
    private static Handler copyHandler;
    private static boolean running;
    private static boolean pending;
    private static Drawable lastDrawable;

    static volatile int captures;
    static volatile String state = "not started";

    private AmbientMode() {
    }

    /** Starts the ambient glow for this Shorts player. */
    public static void attach(View player) {
        if (player == null) return;
        playerRef = new WeakReference<>(player);
        if (running) return;
        running = true;
        state = "started";
        player.postDelayed(AmbientMode::tick, INTERVAL_MS);
    }

    private static boolean enabled() {
        return ManhatanSettings.getBoolean(SETTING, true);
    }

    private static void tick() {
        View player = playerRef.get();
        if (player == null) {
            running = false;
            state = "player gone";
            return;
        }
        try {
            View underlay = findUnderlay(player);
            if (!enabled()) {
                if (underlay != null && lastDrawable != null) clear(underlay, player);
            } else if (underlay != null && player.isShown() && !pending) {
                capture(player, underlay);
            }
        } catch (Throwable ex) {
            state = "tick failed: " + ex;
            Log.e(TAG, "tick failure", ex);
        }
        player.postDelayed(AmbientMode::tick, INTERVAL_MS);
    }

    /** The full-size view behind the Shorts player. */
    private static View findUnderlay(View player) {
        View root = player.getRootView();
        int id = player.getResources().getIdentifier(
                "reel_player_underlay", "id", player.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }

    private static View findVideoView(View view) {
        if (view instanceof SurfaceView || view instanceof TextureView) {
            return view.isShown() && view.getWidth() > 0 ? view : null;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            View best = null;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findVideoView(group.getChildAt(i));
                if (found != null && (best == null
                        || found.getWidth() * found.getHeight() > best.getWidth() * best.getHeight())) {
                    best = found;
                }
            }
            return best;
        }
        return null;
    }

    private static void capture(View player, View underlay) {
        View video = findVideoView(player);
        if (video == null) {
            state = "no video view";
            return;
        }
        if (video instanceof TextureView) {
            Bitmap frame = ((TextureView) video).getBitmap(SAMPLE_WIDTH, SAMPLE_HEIGHT);
            if (frame != null) show(underlay, player, frame);
            return;
        }
        if (copyHandler == null) {
            HandlerThread thread = new HandlerThread("ManhatanAmbientCopy");
            thread.start();
            copyHandler = new Handler(thread.getLooper());
        }
        Bitmap frame = Bitmap.createBitmap(SAMPLE_WIDTH, SAMPLE_HEIGHT, Bitmap.Config.ARGB_8888);
        pending = true;
        PixelCopy.request((SurfaceView) video, frame, result -> {
            new Handler(Looper.getMainLooper()).post(() -> {
                pending = false;
                if (result == PixelCopy.SUCCESS) {
                    show(underlay, player, frame);
                } else {
                    state = "copy failed: " + result;
                }
            });
        }, copyHandler);
    }

    private static void show(View underlay, View player, Bitmap frame) {
        BitmapDrawable next = new BitmapDrawable(underlay.getResources(), frame);
        next.setFilterBitmap(true);
        next.setColorFilter(DIM_COLOR, PorterDuff.Mode.MULTIPLY);

        Drawable previous = lastDrawable != null ? lastDrawable : new ColorDrawable(Color.BLACK);
        TransitionDrawable transition = new TransitionDrawable(new Drawable[]{previous, next});
        transition.setCrossFadeEnabled(true);
        underlay.setBackground(transition);
        transition.startTransition(FADE_MS);
        lastDrawable = next;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurredView.get() != underlay) {
            underlay.setRenderEffect(RenderEffect.createBlurEffect(
                    BLUR_RADIUS, BLUR_RADIUS, Shader.TileMode.CLAMP));
            blurredView = new WeakReference<>(underlay);
        }
        // The player draws black behind the video; let the glow show through it.
        if (player.getBackground() != null) {
            playerBackground = player.getBackground();
            player.setBackground(null);
        }
        captures++;
        state = "showing";
    }

    private static void clear(View underlay, View player) {
        underlay.setBackground(null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) underlay.setRenderEffect(null);
        blurredView = new WeakReference<>(null);
        if (playerBackground != null && player.getBackground() == null) {
            player.setBackground(playerBackground);
        }
        lastDrawable = null;
        state = "off";
    }

    private static WeakReference<View> blurredView = new WeakReference<>(null);
    private static Drawable playerBackground;

    static String report() {
        View player = playerRef.get();
        String background = player == null ? "-" : String.valueOf(player.getBackground());
        return "ambient: setting=" + enabled() + " state=" + state + " captures=" + captures
                + " player background=" + background + "\n";
    }
}
