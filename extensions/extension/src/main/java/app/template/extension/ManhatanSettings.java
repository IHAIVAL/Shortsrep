package app.template.extension;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.util.Log;

/**
 * Settings of this patch bundle.
 * <p>
 * The preferences are declared in morphe_addon_prefs.xml and shown at the bottom of the Morphe
 * settings. Morphe stores them in its own shared preferences, which are read here with reflection,
 * since this bundle cannot compile against the Morphe extension.
 */
@SuppressWarnings("unused")
public final class ManhatanSettings {
    private static final String TAG = "ManhatanSettings";

    public static final String SHORTS_SIDE_PANEL = "manhatan_shorts_side_panel";
    public static final String SHORTS_SIDE_PANEL_LEFT = "manhatan_shorts_side_panel_left";
    /** Experimental: tap and swipe the Shorts video beside the open side panel. Off by default. */
    public static final String SHORTS_SIDE_PANEL_VIDEO_SWIPE = "manhatan_shorts_side_panel_video_swipe";
    public static final String SCREENSHOT_VIDEO = "manhatan_screenshot_video";
    public static final String SCREENSHOT_SHORTS = "manhatan_screenshot_shorts";
    public static final String SCREENSHOT_JPEG = "manhatan_screenshot_jpeg";
    public static final String SCREENSHOT_FOLDER = "manhatan_screenshot_folder";
    public static final String DEBUG_DUMP = "manhatan_debug_dump";

    // Call counters of the injection points, for the debug dump.
    static final java.util.concurrent.atomic.AtomicInteger sidePanelLandscapeCalls = new java.util.concurrent.atomic.AtomicInteger();
    static final java.util.concurrent.atomic.AtomicInteger panelOrientationCalls = new java.util.concurrent.atomic.AtomicInteger();
    static final java.util.concurrent.atomic.AtomicInteger shortsLandscapeCalls = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String lastSidePanelLandscape = "-";
    static volatile String lastPanelOrientation = "-";
    static volatile String lastShortsLandscape = "-";
    static final java.util.concurrent.atomic.AtomicInteger shortsSideFlagCalls = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String lastShortsSideFlag = "-";
    static volatile String shortsSideStreamState = "not wrapped";

    private static final int LARGE_SCREEN_DP = 600;

    private static SharedPreferences preferences;

    private ManhatanSettings() {
    }

    private static synchronized SharedPreferences getPreferences() {
        if (preferences == null) {
            try {
                Class<?> settingClass = Class.forName("app.morphe.extension.shared.settings.Setting");
                Object category = settingClass.getField("preferences").get(null);
                preferences = (SharedPreferences) category.getClass().getField("preferences").get(category);
            } catch (Throwable ex) {
                Log.e(TAG, "Could not load Morphe preferences", ex);
            }
        }
        return preferences;
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        SharedPreferences prefs = getPreferences();
        return prefs == null ? defaultValue : prefs.getBoolean(key, defaultValue);
    }

    public static String getString(String key, String defaultValue) {
        SharedPreferences prefs = getPreferences();
        String value = prefs == null ? null : prefs.getString(key, defaultValue);
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    private static boolean sidePanelEnabled() {
        return getBoolean(SHORTS_SIDE_PANEL, true);
    }

    //
    // Injection points of the "Shorts side panel in portrait" patch.
    //

    /**
     * Injection point. Result of the landscape check of the Shorts side panel eligibility.
     */
    public static boolean overrideSidePanelLandscape(boolean isLandscape) {
        boolean result = isLandscape || sidePanelEnabled();
        sidePanelLandscapeCalls.incrementAndGet();
        lastSidePanelLandscape = isLandscape + " -> " + result;
        return result;
    }

    /**
     * Injection point. Orientation passed to the engagement panel style check.
     */
    public static int overridePanelOrientation(int orientation) {
        int result = orientation != Configuration.ORIENTATION_LANDSCAPE && shortsSidePanelApplies()
                ? Configuration.ORIENTATION_LANDSCAPE : orientation;
        panelOrientationCalls.incrementAndGet();
        lastPanelOrientation = orientation + " -> " + result;
        return result;
    }

    /**
     * Injection point. Replaces the Shorts landscape layout check.
     * Large screens (unfolded foldables, tablets) use the landscape layout in portrait too.
     */
    public static boolean shortsIsLandscape(Configuration configuration) {
        boolean result = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                || (sidePanelEnabled() && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP);
        shortsLandscapeCalls.incrementAndGet();
        lastShortsLandscape = "orientation=" + configuration.orientation
                + " sw=" + configuration.smallestScreenWidthDp + " -> " + result;
        return result;
    }

    /**
     * Name of the map operator of the obfuscated stream class. Patched to return the name the app
     * version uses ("T" up to 21.35.448, "V" on 21.40.166).
     */
    public static String streamMapName() {
        return "T";
    }

    /** The map operator of the obfuscated stream class: it takes a single function. */
    private static java.lang.reflect.Method streamMapMethod(Object stream) throws NoSuchMethodException {
        for (java.lang.reflect.Method method : stream.getClass().getMethods()) {
            if (method.getName().equals(streamMapName()) && method.getParameterTypes().length == 1
                    && method.getParameterTypes()[0].isInterface()
                    && method.getReturnType().isAssignableFrom(stream.getClass())) {
                return method;
            }
        }
        throw new NoSuchMethodException("stream map operator of " + stream.getClass().getName());
    }

    /**
     * The function interface an obfuscated function instance implements: the interface with a
     * single method of [parameterCount] parameters (1 for a function, 2 for a combiner).
     */
    private static Class<?> functionInterfaceOf(Object function, int parameterCount) throws ClassNotFoundException {
        for (Class<?> type = function.getClass(); type != null; type = type.getSuperclass()) {
            for (Class<?> candidate : type.getInterfaces()) {
                java.lang.reflect.Method[] methods = candidate.getDeclaredMethods();
                if (methods.length == 1 && methods[0].getParameterTypes().length == parameterCount) {
                    return candidate;
                }
            }
        }
        throw new ClassNotFoundException("function interface of " + function.getClass().getName());
    }

    /**
     * Injection point. Wraps the stream that tells the Shorts player whether engagement panels
     * open beside the player (true) or below it (false). The player shrinks its width by the
     * panel width when true. Large screens report true in portrait too.
     * <p>
     * The stream classes are obfuscated, so the map operator and its function interface are
     * looked up by name and implemented with a proxy.
     */
    public static Object wrapShortsSidePanelStream(Object stream) {
        if (stream == null) return null;
        try {
            java.lang.reflect.Method map = streamMapMethod(stream);
            Class<?> functionInterface = map.getParameterTypes()[0];
            Object function = java.lang.reflect.Proxy.newProxyInstance(
                    functionInterface.getClassLoader(),
                    new Class<?>[]{functionInterface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            switch (method.getName()) {
                                case "equals": return proxy == args[0];
                                case "hashCode": return System.identityHashCode(proxy);
                                default: return "ManhatanShortsSidePanel";
                            }
                        }
                        return overrideShortsSideFlag(args[0]);
                    });
            Object wrapped = map.invoke(stream, function);
            shortsSideStreamState = "wrapped";
            return wrapped;
        } catch (Throwable ex) {
            shortsSideStreamState = "wrap failed: " + ex;
            android.util.Log.e(TAG, "Could not wrap the Shorts side panel stream", ex);
            return stream;
        }
    }

    static volatile String animationConfigState = "not wrapped";
    static final java.util.concurrent.atomic.AtomicInteger animationConfigCalls = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Injection point. Wraps the configuration stream that decides whether the engagement panel
     * slides in and out. The app only animates the side panel in landscape; on large screens in
     * portrait the configuration is reported as landscape to it, so the side panel slides too.
     */
    public static Object wrapPanelAnimationConfigStream(Object stream) {
        if (stream == null) return null;
        try {
            java.lang.reflect.Method map = streamMapMethod(stream);
            Class<?> functionInterface = map.getParameterTypes()[0];
            Object function = java.lang.reflect.Proxy.newProxyInstance(
                    functionInterface.getClassLoader(),
                    new Class<?>[]{functionInterface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            switch (method.getName()) {
                                case "equals": return proxy == args[0];
                                case "hashCode": return System.identityHashCode(proxy);
                                default: return "ManhatanPanelAnimationConfig";
                            }
                        }
                        Object value = args[0];
                        if (value instanceof Configuration && sidePanelEnabled()) {
                            Configuration configuration = (Configuration) value;
                            if (configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                                    && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP) {
                                Configuration landscape = new Configuration(configuration);
                                landscape.orientation = Configuration.ORIENTATION_LANDSCAPE;
                                animationConfigCalls.incrementAndGet();
                                return landscape;
                            }
                        }
                        return value;
                    });
            Object wrapped = map.invoke(stream, function);
            animationConfigState = "wrapped";
            return wrapped;
        } catch (Throwable ex) {
            animationConfigState = "wrap failed: " + ex;
            android.util.Log.e(TAG, "Could not wrap the panel animation configuration stream", ex);
            return stream;
        }
    }

    /**
     * Injection point. Replaces the function that maps the configuration to "landscape" for the
     * engagement panel container. The container places the panel beside the content when it is
     * true, and at the bottom otherwise. Large screens map to true in portrait too.
     */
    public static Object replacePanelLandscapeMapper(Object original) {
        return replaceLandscapeMapper(original, CONTAINER_MAPPER);
    }

    /**
     * Injection point. Replaces the function that maps the configuration to "landscape" for the
     * engagement panel size. When it is true the panel gets the side size (width, 0), otherwise
     * the bottom size (0, height).
     */
    public static Object replacePanelSizeLandscapeMapper(Object original) {
        return replaceLandscapeMapper(original, SIZE_MAPPER);
    }

    static final class MapperState {
        final String name;
        volatile String state = "not replaced";
        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        volatile String last = "-";

        MapperState(String name) {
            this.name = name;
        }

        String report() {
            return name + ": " + state + " calls=" + calls.get() + " last=" + last + "\n";
        }
    }

    static final MapperState CONTAINER_MAPPER = new MapperState("panel landscape function");
    static final MapperState SIZE_MAPPER = new MapperState("panel size landscape function");

    private static Object replaceLandscapeMapper(Object original, MapperState mapperState) {
        try {
            Class<?> functionInterface = functionInterfaceOf(original, 1);
            Object replacement = java.lang.reflect.Proxy.newProxyInstance(
                    functionInterface.getClassLoader(),
                    new Class<?>[]{functionInterface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            switch (method.getName()) {
                                case "equals": return proxy == args[0];
                                case "hashCode": return System.identityHashCode(proxy);
                                default: return "Manhatan " + mapperState.name;
                            }
                        }
                        Object value = args[0];
                        if (!(value instanceof Configuration)) {
                            // Unexpected input: keep the original behavior.
                            return method.invoke(original, args);
                        }
                        Configuration configuration = (Configuration) value;
                        boolean landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
                        boolean result = landscape || (sidePanelEnabled()
                                && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP);
                        mapperState.calls.incrementAndGet();
                        mapperState.last = landscape + " -> " + result;
                        return result;
                    });
            mapperState.state = "replaced";
            return replacement;
        } catch (Throwable ex) {
            mapperState.state = "replace failed: " + ex;
            android.util.Log.e(TAG, "Could not replace " + mapperState.name, ex);
            return original;
        }
    }

    private static Object overrideShortsSideFlag(Object value) {
        boolean original = value instanceof Boolean && (Boolean) value;
        boolean result = original || (sidePanelEnabled() && isLargeScreen());
        shortsSideFlagCalls.incrementAndGet();
        lastShortsSideFlag = value + " -> " + result;
        return value instanceof Boolean || value == null ? Boolean.valueOf(result) : value;
    }

    /**
     * Resources of the Shorts player's window: their configuration follows the screen (unfolded
     * or cover screen). The application resources can keep the previous screen's configuration.
     */
    private static android.content.res.Resources currentResources() {
        android.view.View player = shortsPlayer.get();
        if (player != null && player.isAttachedToWindow()) return player.getResources();
        return appResources();
    }

    private static android.content.res.Resources appResources() {
        try {
            Object context = Class.forName("app.morphe.extension.shared.Utils")
                    .getMethod("getContext").invoke(null);
            if (context instanceof android.content.Context) {
                return ((android.content.Context) context).getResources();
            }
        } catch (Throwable ignored) {
        }
        return android.content.res.Resources.getSystem();
    }

    static final java.util.concurrent.atomic.AtomicInteger sideWidthCalls = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String sideWidthState = "not replaced";
    static volatile String lastSideWidth = "-";

    /** Smallest width of the side panel in portrait, so comments stay readable. */
    private static final int MIN_PORTRAIT_PANEL_DP = 240;

    /**
     * Injection point. Replaces the function that turns the side panel offset into the panel size.
     * The offset is the panel translation (its width when closed, 0 when open), and the player
     * is narrowed by the panel width minus it. In portrait the panel starts as wide as the screen,
     * so the offset is limited to the panel width beside the 9:16 video.
     */
    public static Object replaceSideSizeMapper(Object original) {
        try {
            Class<?> functionInterface = functionInterfaceOf(original, 1);
            Object replacement = java.lang.reflect.Proxy.newProxyInstance(
                    functionInterface.getClassLoader(),
                    new Class<?>[]{functionInterface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            switch (method.getName()) {
                                case "equals": return proxy == args[0];
                                case "hashCode": return System.identityHashCode(proxy);
                                default: return "ManhatanSideSize";
                            }
                        }
                        Object value = args[0];
                        recordSideOffset(value);
                        if (value instanceof Integer && sidePanelEnabled() && isShortsActive()) {
                            android.content.res.Resources resources = currentResources();
                            Configuration configuration = resources.getConfiguration();
                            if (configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                                    && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP) {
                                android.util.DisplayMetrics metrics = resources.getDisplayMetrics();
                                // The value is the panel offset from its open position: the
                                // panel width when closed, animated to 0 when it opens. Before
                                // the panel is narrowed it is the full screen width.
                                int offset = (Integer) value;
                                int screenWidth = metrics.widthPixels;
                                int panelWidth = screenWidth - portraitContentWidth(metrics, screenWidth);
                                // In portrait the app slides between the screen size and
                                // about the panel width, then jumps to 0 (open) or ends at the
                                // screen size (closed). Map each slide onto 0 .. panel width.
                                // The slide ends at the panel height, which stops above the
                                // gesture bar.
                                int slideEnd = panelHeightPx > 0 ? panelHeightPx
                                        : Math.max(metrics.widthPixels, metrics.heightPixels);
                                int mapped = mapPortraitSlide(offset, panelWidth, slideEnd);
                                if (mapped != offset) {
                                    sideWidthCalls.incrementAndGet();
                                    lastSideWidth = offset + " -> " + mapped;
                                    args = new Object[]{mapped};
                                }
                            }
                        }
                        return method.invoke(original, args);
                    });
            sideWidthState = "replaced";
            return replacement;
        } catch (Throwable ex) {
            sideWidthState = "replace failed: " + ex;
            android.util.Log.e(TAG, "Could not replace the side size function", ex);
            return original;
        }
    }

    private static final StringBuilder sideOffsets = new StringBuilder();

    private static synchronized void recordSideOffset(Object value) {
        if (sideOffsets.length() > 300) sideOffsets.delete(0, sideOffsets.length() - 200);
        sideOffsets.append(value).append(' ');
    }

    static final java.util.concurrent.atomic.AtomicInteger floatingCalls = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String lastFloating = "-";

    /**
     * Injection point. Whether the engagement panel is drawn as a floating side panel, with all
     * its corners rounded, as in landscape. In portrait the app only does that in landscape.
     */
    public static boolean overrideFloatingPanel(boolean original, int panelStyle) {
        boolean result = original;
        if (!original && panelStyle == 3 && sidePanelEnabled() && isShortsActive()) {
            Configuration configuration = currentResources().getConfiguration();
            if (configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                    && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP) {
                result = true;
            }
        }
        floatingCalls.incrementAndGet();
        lastFloating = original + " (style " + panelStyle + ") -> " + result;
        return result;
    }

    private static boolean slideClosing;
    private static int slideStart = -1;
    private static int lastMappedSlide = -1;

    /** Last offset of an opening slide before it jumps to 0: where the app's slide ends. */
    private static int slideNear = 648;
    private static int previousOffset = -1;
    /** The panel is dragged sideways from the open position (offsets from 0 up to its width). */
    private static boolean slideDragging;

    /**
     * Maps one panel offset of a portrait slide onto 0 (open) .. panel width (hidden). In portrait
     * the app slides between the screen size (hidden) and a fixed offset near the panel width,
     * then jumps to 0 (open); closing runs back up to the screen size. The panel width itself
     * marks the hidden panel.
     */
    private static synchronized int mapPortraitSlide(int offset, int panelWidth, int slideEnd) {
        int mapped;
        if (offset <= 0) {
            if (!slideDragging && previousOffset > 0 && previousOffset < slideEnd && previousOffset != panelWidth) {
                slideNear = previousOffset;
            }
            slideDragging = false;
            mapped = 0;
        } else if (slideDragging || (previousOffset == 0 && offset < panelWidth && offset != slideNear)) {
            // Dragging the open panel to close it: the offset is already the sideways distance
            // (0 to the panel width), not a step of the vertical open and close animation, which
            // goes from the open position straight to slideNear.
            slideDragging = offset < panelWidth && offset < slideEnd;
            mapped = Math.min(offset, panelWidth);
        } else if (offset == panelWidth || offset >= slideEnd || slideEnd <= slideNear) {
            mapped = panelWidth;
        } else {
            float progress = (offset - slideNear) / (float) (slideEnd - slideNear);
            progress = Math.max(0f, Math.min(1f, progress));
            mapped = Math.round(panelWidth * progress);
        }
        previousOffset = offset;
        return mapped;
    }

    private static java.lang.ref.WeakReference<android.view.View> shortsPlayer =
            new java.lang.ref.WeakReference<>(null);

    private static java.lang.ref.WeakReference<Object> shortsPlayerLayout =
            new java.lang.ref.WeakReference<>(null);

    /**
     * Injection point. The Shorts player view and its layout controller, set up when the Shorts
     * player is laid out. The player is then moved below the status bar (see
     * {@link #adjustPlayerTopMargin}) by asking the controller to apply its top margin.
     */
    public static void setShortsPlayer(Object layout, android.view.View player) {
        if (player == null) return;
        shortsPlayer = new java.lang.ref.WeakReference<>(player);
        shortsPlayerLayout = new java.lang.ref.WeakReference<>(layout);
        player.post(ManhatanSettings::applyPlayerTopMargin);
        if (topMarginWatched.add(player)) {
            // The app resets the top margin when no panel is open; keep the video below the
            // status bar whenever the player is laid out.
            player.addOnLayoutChangeListener((view, left, top, right, bottom,
                                              oldLeft, oldTop, oldRight, oldBottom) ->
                    view.post(() -> keepPlayerBelowStatusBar(view)));
        }
    }

    private static final java.util.Set<android.view.View> topMarginWatched =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private static void keepPlayerBelowStatusBar(android.view.View player) {
        try {
            if (!keepShortsBelowStatusBar() || !player.isShown()) return;
            if (!(player.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)) return;
            android.view.ViewGroup.MarginLayoutParams params =
                    (android.view.ViewGroup.MarginLayoutParams) player.getLayoutParams();
            int top = statusBarHeight();
            if (top <= 0 || params.topMargin >= top) return;
            params.topMargin = top;
            player.setLayoutParams(params);
            lastTopMargin = "layout -> " + top;
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "keepPlayerBelowStatusBar failure", ex);
        }
    }

    private static void applyPlayerTopMargin() {
        try {
            Object layout = shortsPlayerLayout.get();
            if (layout == null || !keepShortsBelowStatusBar()) return;
            java.lang.reflect.Method topMargin = layout.getClass().getDeclaredMethod("e", int.class);
            topMargin.setAccessible(true);
            topMargin.invoke(layout, 0);
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "applyPlayerTopMargin failure", ex);
        }
    }

    /** Status bar height, from the window insets of the Shorts player when it is attached. */
    private static int statusBarHeight() {
        android.view.View player = shortsPlayer.get();
        if (player != null) {
            android.view.WindowInsets insets = player.getRootWindowInsets();
            if (insets != null && insets.getSystemWindowInsetTop() > 0) {
                return insets.getSystemWindowInsetTop();
            }
        }
        android.content.res.Resources resources = currentResources();
        int id = resources.getIdentifier("status_bar_height", "dimen", "android");
        return id != 0 ? resources.getDimensionPixelSize(id) : 0;
    }

    /**
     * Whether the Shorts video is kept below the status bar in large portrait. Turned off: the app
     * places the video itself again.
     */
    static boolean keepShortsBelowStatusBar() {
        return false;
    }

    /** Large portrait with the side panel enabled, where the panel width is worked out. */
    static boolean largePortraitSidePanel() {
        if (!sidePanelEnabled()) return false;
        Configuration configuration = currentResources().getConfiguration();
        return configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP;
    }

    static volatile String lastTopMargin = "-";

    /**
     * Injection point. Top margin of the Shorts player. The app moves the video below the status
     * bar only while a side panel is open, so the video shrinks when the panel opens. On large
     * screens in portrait the video always stays below the status bar instead.
     */
    public static int adjustPlayerTopMargin(int margin) {
        try {
            if (keepShortsBelowStatusBar()) {
                int result = Math.max(margin, statusBarHeight());
                lastTopMargin = margin + " -> " + result;
                return result;
            }
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "adjustPlayerTopMargin failure", ex);
        }
        return margin;
    }

    /** Whether the Shorts player is on screen, so a panel opening now belongs to Shorts. */
    private static boolean isShortsActive() {
        android.view.View player = shortsPlayer.get();
        if (player == null || !player.isAttachedToWindow()) return false;
        // isShown() is false while the app is in the background, because the window's root view
        // is hidden then. When returning from another app the panel is laid out before the root
        // view is shown again, so the root view's own visibility is ignored here.
        android.view.View view = player;
        while (true) {
            android.view.ViewParent parent = view.getParent();
            if (!(parent instanceof android.view.View)) return true;
            if (view.getVisibility() != android.view.View.VISIBLE) return false;
            view = (android.view.View) parent;
        }
    }

    /** Whether the Shorts side panel applies now: enabled, Shorts on screen, large portrait. */
    private static boolean shortsSidePanelApplies() {
        if (!sidePanelEnabled() || !isShortsActive()) return false;
        Configuration configuration = currentResources().getConfiguration();
        return configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                && configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP;
    }

    static final MapperState CONTAINER_COMBINER = new MapperState("panel container combiner");
    static final MapperState SIZE_COMBINER = new MapperState("panel size combiner");

    /**
     * Injection point. Wraps a combiner of ("landscape", panel) used to lay out each panel. While
     * the Shorts player is on screen in portrait on a large screen, "landscape" is reported as
     * true, so the panel is laid out beside the video. Other panels keep the original value.
     */
    public static Object wrapPanelContainerCombiner(Object original) {
        return wrapLandscapeCombiner(original, CONTAINER_COMBINER);
    }

    /** Injection point. Same as {@link #wrapPanelContainerCombiner}, for the panel size. */
    public static Object wrapPanelSizeCombiner(Object original) {
        return wrapLandscapeCombiner(original, SIZE_COMBINER);
    }

    private static Object wrapLandscapeCombiner(Object original, MapperState combinerState) {
        try {
            Class<?> combinerInterface = functionInterfaceOf(original, 2);
            Object replacement = java.lang.reflect.Proxy.newProxyInstance(
                    combinerInterface.getClassLoader(),
                    new Class<?>[]{combinerInterface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            switch (method.getName()) {
                                case "equals": return proxy == args[0];
                                case "hashCode": return System.identityHashCode(proxy);
                                default: return "Manhatan " + combinerState.name;
                            }
                        }
                        if (args != null && args.length == 2 && args[0] instanceof Boolean) {
                            // The "landscape" input reports large screens as landscape (so it
                            // changes when the device is folded or unfolded); here it is set
                            // to the real orientation, or true for the Shorts side panel.
                            boolean landscape = currentResources().getConfiguration().orientation
                                    == Configuration.ORIENTATION_LANDSCAPE;
                            boolean value = landscape || shortsSidePanelApplies();
                            if (value != (Boolean) args[0]) combinerState.calls.incrementAndGet();
                            combinerState.last = args[0] + " -> " + value;
                            args = new Object[]{value, args[1]};
                        }
                        Object result = method.invoke(original, args);
                        combinerState.last += " => " + result;
                        return result;
                    });
            combinerState.state = "wrapped";
            return replacement;
        } catch (Throwable ex) {
            combinerState.state = "wrap failed: " + ex;
            android.util.Log.e(TAG, "Could not wrap " + combinerState.name, ex);
            return original;
        }
    }

    /**
     * Whether the Shorts panel opens at a side now: Shorts on screen, in landscape, or in
     * portrait on a large screen with the side panel setting on.
     */
    private static boolean shortsSidePanelSideApplies(android.content.res.Resources resources) {
        if (!sidePanelEnabled() || !isShortsActive()) return false;
        Configuration configuration = resources.getConfiguration();
        return configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                || configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP;
    }

    /** Whether the Shorts side panel is placed on the left of the video (portrait or landscape). */
    private static boolean portraitPanelOnLeft(android.content.res.Resources resources) {
        if (!getBoolean(SHORTS_SIDE_PANEL_LEFT, true)) return false;
        return shortsSidePanelSideApplies(resources);
    }

    private static int engagementPanelId;

    private static boolean isEngagementPanel(android.view.View view) {
        if (engagementPanelId == 0) {
            engagementPanelId = view.getResources().getIdentifier(
                    "app_engagement_panel", "id", view.getContext().getPackageName());
        }
        return engagementPanelId != 0 && view.getId() == engagementPanelId;
    }

    static final java.util.concurrent.atomic.AtomicInteger leftPanelCalls = new java.util.concurrent.atomic.AtomicInteger();
    static final java.util.concurrent.atomic.AtomicInteger leftPlayerCalls = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Injection point. Replaces the panel slide translation. The app slides the side panel in from
     * the right edge; when the panel is on the left it slides in from the left edge instead.
     */
    public static void setPanelTranslationX(android.view.View view, float translation) {
        try {
            if (translation == 0f && isEngagementPanel(view)) updateSideToggle(view);
            if (translation != 0f && isEngagementPanel(view) && portraitPanelOnLeft(view.getResources())) {
                leftPanelCalls.incrementAndGet();
                view.setTranslationX(-translation);
                return;
            }
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "setPanelTranslationX failure", ex);
        }
        view.setTranslationX(translation);
    }

    /** Views whose start margin was set for the left panel, cleared again on the cover screen. */
    static final java.util.Set<android.view.View> mirroredViews =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /**
     * Injection point. Called after the app narrows the Shorts player for a side panel with an end
     * margin. When the panel is on the left the margin moves to the start of the player.
     */
    public static void mirrorPlayerMargin(android.view.View player, int margin) {
        try {
            if (player == null) return;
            if (!shortsSidePanelSideApplies(player.getResources())) {
                // Cover screen or no side panel: the seek bar spans the screen again.
                if (!"0/0".equals(lastTimeBarMargin) && !"-".equals(lastTimeBarMargin)) {
                    applyTimeBarMargin(player, 0, 0);
                }
                // A start margin this hook set for the left panel stays on the view after folding,
                // because the app only sets the end margin. Clear it so the video fills the cover
                // screen again.
                if (mirroredViews.remove(player)
                        && player.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                    android.view.ViewGroup.MarginLayoutParams params =
                            (android.view.ViewGroup.MarginLayoutParams) player.getLayoutParams();
                    if (params.getMarginStart() != 0) {
                        params.setMarginStart(0);
                        player.setLayoutParams(params);
                    }
                }
                return;
            }
            if (!(player.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)) return;
            boolean left = portraitPanelOnLeft(player.getResources());
            int start = left ? margin : 0;
            int end = left ? 0 : margin;
            android.view.ViewGroup.MarginLayoutParams params =
                    (android.view.ViewGroup.MarginLayoutParams) player.getLayoutParams();
            applyTimeBarMargin(player, start, end);
            if (start != 0) mirroredViews.add(player);
            if (params.getMarginStart() == start && params.getMarginEnd() == end) return;
            leftPlayerCalls.incrementAndGet();
            params.setMarginStart(start);
            params.setMarginEnd(end);
            player.setLayoutParams(params);
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "mirrorPlayerMargin failure", ex);
        }
    }

    /**
     * The Shorts seek bar overlay spans the whole screen, so the side panel covers part of it.
     * It gets the same side margins as the video.
     */
    private static void applyTimeBarMargin(android.view.View anyView, int start, int end) {
        int id = anyView.getResources().getIdentifier(
                "reel_time_bar", "id", anyView.getContext().getPackageName());
        android.view.View timeBar = id == 0 ? null : anyView.getRootView().findViewById(id);
        if (timeBar == null || !(timeBar.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)) return;
        android.view.ViewGroup.MarginLayoutParams params =
                (android.view.ViewGroup.MarginLayoutParams) timeBar.getLayoutParams();
        if (params.getMarginStart() == start && params.getMarginEnd() == end) return;
        params.setMarginStart(start);
        params.setMarginEnd(end);
        timeBar.setLayoutParams(params);
        lastTimeBarMargin = start + "/" + end;
    }

    static volatile String lastTimeBarMargin = "-";
    static volatile String toggleState = "-";

    static final java.util.concurrent.atomic.AtomicInteger cornerCalls = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Injection point. Corner style flags of a panel: side panel and floating (all corners
     * rounded). The Shorts side panel uses the floating style, so its inner corners are rounded
     * on either side.
     */
    public static boolean overridePanelCornerFlag(boolean original) {
        try {
            if (!original && shortsSidePanelSideApplies(currentResources())) {
                cornerCalls.incrementAndGet();
                return true;
            }
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "overridePanelCornerFlag failure", ex);
        }
        return original;
    }

    /** Asks the Shorts player layout to apply its side panel margin again (player and page). */
    private static void reapplyPlayerMargins() {
        try {
            Object layout = shortsPlayerLayout.get();
            if (layout == null) return;
            // The player margin is the only int field of the layout.
            java.lang.reflect.Field marginField = null;
            for (java.lang.reflect.Field field : layout.getClass().getDeclaredFields()) {
                if (field.getType() == int.class && !java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    marginField = field;
                    break;
                }
            }
            if (marginField == null) return;
            marginField.setAccessible(true);
            java.lang.reflect.Method apply = layout.getClass().getDeclaredMethod("d", int.class);
            apply.setAccessible(true);
            apply.invoke(layout, marginField.getInt(layout));
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "reapplyPlayerMargins failure", ex);
        }
    }

    private static final int PANEL_GRAVITY_LEFT = android.view.Gravity.START | android.view.Gravity.TOP;
    private static final int PANEL_GRAVITY_RIGHT = android.view.Gravity.END | android.view.Gravity.TOP;

    /**
     * Puts the panel on the left or the right of its parent (CoordinatorLayout gravity field).
     * The app places it on the right; it is only changed back when it was moved to the left.
     */
    private static void applyPanelGravity(android.view.View panel, android.view.ViewGroup.LayoutParams params) {
        // Other panels and the cover screen keep the gravity the app gives them.
        if (!shortsSidePanelSideApplies(panel.getResources())) return;
        boolean left = portraitPanelOnLeft(panel.getResources());
        for (Class<?> type = params.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                java.lang.reflect.Field gravity = type.getDeclaredField("c");
                if (gravity.getType() != int.class) continue;
                gravity.setAccessible(true);
                int current = gravity.getInt(params);
                int target = left ? PANEL_GRAVITY_LEFT
                        : (current == PANEL_GRAVITY_LEFT ? PANEL_GRAVITY_RIGHT : current);
                if (current != target) {
                    gravity.setInt(params, target);
                    panel.setLayoutParams(params);
                }
                return;
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable ex) {
                android.util.Log.e(TAG, "applyPanelGravity failure", ex);
                return;
            }
        }
    }

    private static void applyPanelGravityNow(android.view.View panel) {
        android.view.ViewGroup.LayoutParams params = panel.getLayoutParams();
        if (params != null && isShortsActive()) applyPanelGravity(panel, params);
    }

    private static final String SIDE_TOGGLE_TAG = "manhatan_side_toggle";
    private static final java.util.Map<android.view.View, Integer> toggleIcons = new java.util.WeakHashMap<>();

    /**
     * Adds a button to the panel header, before the close button, that moves the Shorts side
     * panel to the other side. Shown only while the Shorts side panel applies.
     */
    private static void updateSideToggle(android.view.View panel) {
        if (!(panel instanceof android.view.ViewGroup)) return;
        android.content.res.Resources resources = panel.getResources();
        int closeId = resources.getIdentifier("close_button", "id", panel.getContext().getPackageName());
        android.view.View close = closeId == 0 ? null : findShownById(panel, closeId);
        if (close == null || !(close.getParent() instanceof android.view.ViewGroup)) {
            toggleState = "no close button (id " + closeId + ")";
            return;
        }
        android.view.ViewGroup row = (android.view.ViewGroup) close.getParent();
        android.view.View existing = row.findViewWithTag(SIDE_TOGGLE_TAG);
        boolean show = shortsSidePanelSideApplies(resources);
        toggleState = (existing != null ? "present" : "absent") + " show=" + show;
        if (!show) {
            if (existing != null && existing.getVisibility() != android.view.View.GONE) {
                existing.setVisibility(android.view.View.GONE);
            }
            return;
        }
        android.widget.ImageView toggle;
        if (existing instanceof android.widget.ImageView) {
            toggle = (android.widget.ImageView) existing;
        } else {
            toggle = new android.widget.ImageView(panel.getContext());
            toggle.setTag(SIDE_TOGGLE_TAG);
            toggle.setContentDescription("댓글 좌우 전환");
            android.view.ViewGroup.LayoutParams closeParams = close.getLayoutParams();
            toggle.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                    closeParams.width, closeParams.height));
            toggle.setPadding(close.getPaddingLeft(), close.getPaddingTop(),
                    close.getPaddingRight(), close.getPaddingBottom());
            toggle.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            if (close instanceof android.widget.ImageView) {
                toggle.setImageTintList(((android.widget.ImageView) close).getImageTintList());
                toggle.setBackground(close.getBackground() == null ? null
                        : close.getBackground().getConstantState() == null ? null
                        : close.getBackground().getConstantState().newDrawable());
            }
            toggle.setOnClickListener(view -> toggleSidePanelSide(panel));
            row.addView(toggle, row.indexOfChild(close));
        }
        boolean left = getBoolean(SHORTS_SIDE_PANEL_LEFT, true);
        // The arrow points to where the panel moves.
        String icon = left ? "yt_outline_arrow_right_black_24" : "yt_outline_arrow_left_black_24";
        int iconId = resources.getIdentifier(icon, "drawable", panel.getContext().getPackageName());
        Object current = toggleIcons.get(toggle);
        if (iconId != 0 && !Integer.valueOf(iconId).equals(current)) {
            toggle.setImageResource(iconId);
            toggleIcons.put(toggle, iconId);
            if (toggle.getImageTintList() == null && close instanceof android.widget.ImageView
                    && ((android.widget.ImageView) close).getDrawable() != null) {
                // Same color as the close icon when it is not tinted by a tint list.
                toggle.setColorFilter(resolveIconColor(panel));
            }
        }
        if (toggle.getVisibility() != android.view.View.VISIBLE) {
            toggle.setVisibility(android.view.View.VISIBLE);
        }
    }

    private static int resolveIconColor(android.view.View panel) {
        int titleId = panel.getResources().getIdentifier("modern_title", "id", panel.getContext().getPackageName());
        android.view.View title = titleId == 0 ? null : panel.findViewById(titleId);
        if (title instanceof android.widget.TextView) {
            return ((android.widget.TextView) title).getCurrentTextColor();
        }
        return 0xFF0F0F0F;
    }

    /** Moves the open Shorts side panel to the other side and saves the choice. */
    private static void toggleSidePanelSide(android.view.View panel) {
        try {
            SharedPreferences prefs = getPreferences();
            if (prefs == null) return;
            boolean left = !prefs.getBoolean(SHORTS_SIDE_PANEL_LEFT, true);
            prefs.edit().putBoolean(SHORTS_SIDE_PANEL_LEFT, left).apply();

            android.view.ViewGroup.LayoutParams params = panel.getLayoutParams();
            if (params != null) applyPanelGravity(panel, params);
            panel.setTranslationX(0f);

            reapplyPlayerMargins();
            updateSideToggle(panel);
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "toggleSidePanelSide failure", ex);
        }
    }

    /**
     * Width of the 9:16 video at the height of the Shorts player (below the status bar), leaving
     * at least the minimum panel width. The video then fills the space beside the panel without
     * black bars at its sides.
     */
    private static int portraitContentWidth(android.util.DisplayMetrics metrics, int width) {
        int height = metrics.heightPixels;
        android.view.View player = shortsPlayer.get();
        if (player != null && player.getParent() instanceof android.view.View
                && ((android.view.View) player.getParent()).getHeight() > 0) {
            height = ((android.view.View) player.getParent()).getHeight();
        }
        if (largePortraitSidePanel()) height -= statusBarHeight();
        int videoWidth = Math.round(height * 9f / 16f);
        int minimum = Math.round(MIN_PORTRAIT_PANEL_DP * metrics.density);
        return Math.min(videoWidth, width - minimum);
    }

    static final java.util.Set<android.view.View> sizedPanels =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    static final java.util.concurrent.atomic.AtomicInteger panelWidthCalls = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String lastPanelWidth = "-";
    static int skippedPanelFrames;

    /**
     * Injection point. Called after the app sets the engagement panel layout. In portrait the app
     * makes the panel as wide as the screen; on large screens it is narrowed to the space beside
     * the video, and kept that way when the app lays it out again.
     */
    public static void enforceSidePanelWidth(android.view.View panel) {
        try {
            applySidePanelWidth(panel);
            applyPanelGravityNow(panel);
            updateSideToggle(panel);
            installVideoSwipe(panel);
            if (sizedPanels.add(panel)) {
                // Right after unfolding, the first frame of the panel can still be laid out at the
                // cover screen's full width. Fix the size before that frame is drawn.
                // Each panel counts its own skipped frames. With one shared counter, the listener
                // of another panel reset it on every frame, so a panel that was corrected on
                // every frame of its slide was never drawn until the slide had ended.
                final int[] skippedFrames = {0};
                panel.getViewTreeObserver().addOnPreDrawListener(() -> {
                    try {
                        if (!panel.isShown()) return true;
                        if (applySidePanelWidth(panel) && skippedFrames[0] < 2) {
                            applyPanelGravityNow(panel);
                            skippedFrames[0]++;
                            skippedPanelFrames++;
                            return false;
                        }
                        if (pinSidePanelVertically(panel) && skippedFrames[0] < 2) {
                            skippedFrames[0]++;
                            skippedPanelFrames++;
                            return false;
                        }
                    } catch (Throwable ex) {
                        android.util.Log.e(TAG, "panel pre-draw failure", ex);
                    }
                    skippedFrames[0] = 0;
                    return true;
                });
                panel.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                 oldLeft, oldTop, oldRight, oldBottom) ->
                        view.post(() -> {
                            applySidePanelWidth(view);
                            applyPanelGravityNow(view);
                            updateSideToggle(view);
                        }));
            }
        } catch (Throwable ex) {
            android.util.Log.e(TAG, "enforceSidePanelWidth failure", ex);
        }
    }

    static final java.util.Set<android.view.View> hiddenHandles =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    static final java.util.concurrent.atomic.AtomicInteger pinnedPanels = new java.util.concurrent.atomic.AtomicInteger();
    static final java.util.concurrent.atomic.AtomicInteger verticalSlides = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String lastVerticalSlide = "-";
    private static long verticalSlideToken;

    /**
     * After returning from another app the app can restore the panel in its half-open bottom
     * sheet state, moved down by a vertical translation, even while it is shown beside the video.
     * The side panel always spans the full height, so that translation and the drag handle of
     * the bottom sheet are removed.
     */
    private static boolean pinSidePanelVertically(android.view.View panel) {
        int handleId = panel.getResources().getIdentifier(
                "arrow_drag_handle", "id", panel.getContext().getPackageName());
        android.view.View handle = handleId == 0 ? null : panel.findViewById(handleId);
        if (!shortsSidePanelApplies()) {
            // Give the bottom sheet its drag handle back on the cover screen.
            if (handle != null && hiddenHandles.remove(handle)) {
                handle.setVisibility(android.view.View.VISIBLE);
            }
            return false;
        }
        boolean changed = false;
        float vertical = panel.getTranslationY();
        if (vertical != 0f) {
            // The app sometimes slides the side panel as a bottom sheet: it moves it down by a
            // vertical translation and leaves it in place sideways. The panel then showed fully
            // open at once. The vertical slide is turned into the sideways slide instead. It is
            // done before the frame is drawn, so no frame has to be skipped for it.
            int width = panel.getWidth();
            int height = panel.getHeight();
            panel.setTranslationY(0f);
            pinnedPanels.incrementAndGet();
            if (width > 0 && height > 0) {
                float progress = Math.max(0f, Math.min(1f, vertical / height));
                float sideways = width * progress;
                panel.setTranslationX(portraitPanelOnLeft(panel.getResources()) ? -sideways : sideways);
                lastVerticalSlide = Math.round(vertical) + " -> " + Math.round(sideways);
                verticalSlides.incrementAndGet();
                final long token = ++verticalSlideToken;
                // A translation that is not followed by another one is not a slide: the panel
                // was restored half open, as after returning from another app. It is then shown
                // fully open. At the closed end the app hides the panel when the slide is over,
                // so there the panel is only brought back if it is still shown much later.
                panel.postDelayed(() -> {
                    if (token == verticalSlideToken && panel.isShown() && panel.getTranslationY() == 0f) {
                        panel.setTranslationX(0f);
                    }
                }, progress < 0.9f ? 80 : 400);
            }
        }
        if (handle != null && handle.getVisibility() != android.view.View.GONE) {
            handle.setVisibility(android.view.View.GONE);
            hiddenHandles.add(handle);
            changed = true;
        }
        return changed;
    }

    static final java.util.Set<android.view.View> swipeWrappers =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    static final java.util.concurrent.atomic.AtomicInteger forwardedGestures = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String wrapperTouch = "-";
    private static boolean forwardingTouch;
    private static java.lang.ref.WeakReference<android.view.View> touchTarget = new java.lang.ref.WeakReference<>(null);

    /**
     * The panel's full screen parent lies over the Shorts video. With the side panel open, a
     * touch on the video beside the panel is passed on to the Shorts pager, so the video can be
     * tapped and swiped to the next Short while the comments stay open.
     */
    private static void installVideoSwipe(android.view.View panel) {
        swipePanel = new java.lang.ref.WeakReference<>(panel);
        if (!(panel.getParent() instanceof android.view.ViewGroup)) return;
        android.view.View wrapper = (android.view.View) panel.getParent();
        if (!swipeWrappers.add(wrapper)) return;
        wrapper.setOnTouchListener((view, event) -> {
            try {
                return forwardVideoTouch(view, panel, event);
            } catch (Throwable ex) {
                android.util.Log.e(TAG, "forwardVideoTouch failure", ex);
                return false;
            }
        });
    }

    private static boolean forwardVideoTouch(android.view.View wrapper, android.view.View panel,
                                             android.view.MotionEvent event) {
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            forwardingTouch = false;
            wrapperDowns.incrementAndGet();
            if (!getBoolean(SHORTS_SIDE_PANEL_VIDEO_SWIPE, false)) return false;
            if (!shortsSidePanelApplies() || !panel.isShown()) return false;
            android.graphics.Rect panelRect = new android.graphics.Rect();
            panel.getGlobalVisibleRect(panelRect);
            if (panelRect.contains((int) event.getRawX(), (int) event.getRawY())) return false;
            int id = wrapper.getResources().getIdentifier(
                    "reel_recycler", "id", wrapper.getContext().getPackageName());
            android.view.View pager = id == 0 ? null : findShownById(wrapper.getRootView(), id);
            if (pager == null) return false;
            touchTarget = new java.lang.ref.WeakReference<>(pager);
            forwardingTouch = true;
            forwardedGestures.incrementAndGet();
        }
        if (!forwardingTouch) return false;
        android.view.View pager = touchTarget.get();
        if (pager == null) return false;
        int[] from = new int[2];
        int[] to = new int[2];
        wrapper.getLocationOnScreen(from);
        pager.getLocationOnScreen(to);
        android.view.MotionEvent copy = android.view.MotionEvent.obtain(event);
        copy.offsetLocation(from[0] - to[0], from[1] - to[1]);
        boolean handled = pager.dispatchTouchEvent(copy);
        copy.recycle();
        wrapperTouch = "action " + action + " handled " + handled;
        if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
            forwardingTouch = false;
        }
        return true;
    }

    private static java.lang.ref.WeakReference<android.view.View> swipePanel = new java.lang.ref.WeakReference<>(null);
    static final java.util.concurrent.atomic.AtomicInteger wrapperDowns = new java.util.concurrent.atomic.AtomicInteger();

    /** For the dump: which views lie over the video beside the panel, from the top one down. */
    private static String videoAreaReport() {
        try {
            android.view.View panel = swipePanel.get();
            if (panel == null || !panel.isShown()) return "panel not shown";
            android.view.View root = panel.getRootView();
            android.graphics.Rect panelRect = new android.graphics.Rect();
            panel.getGlobalVisibleRect(panelRect);
            int x = panelRect.left > root.getWidth() - panelRect.right
                    ? panelRect.left / 2 : (panelRect.right + root.getWidth()) / 2;
            int y = root.getHeight() / 2;
            StringBuilder builder = new StringBuilder();
            android.view.ViewParent parent = panel.getParent();
            builder.append("wrapper ").append(parent == null ? "-" : parent.getClass().getName())
                    .append(" point ").append(x).append(',').append(y);
            java.util.List<android.view.View> hits = new java.util.ArrayList<>();
            collectViewsAt(root, x, y, hits);
            for (int i = hits.size() - 1, shown = 0; i >= 0 && shown < 14; i--, shown++) {
                android.view.View view = hits.get(i);
                String id = "-";
                try {
                    if (view.getId() > 0) id = view.getResources().getResourceEntryName(view.getId());
                } catch (Throwable ignored) {
                }
                builder.append("\n    ").append(view.getClass().getName()).append(" #").append(id)
                        .append(view == parent ? " [wrapper]" : "")
                        .append(view.isClickable() ? " clickable" : "")
                        .append(view.hasOnClickListeners() ? " onClick" : "")
                        .append(view.isEnabled() ? "" : " disabled");
            }
            return builder.toString();
        } catch (Throwable ex) {
            return ex.toString();
        }
    }

    /** Adds the shown views that contain the point, in drawing order (the last one is on top). */
    private static void collectViewsAt(android.view.View view, int x, int y, java.util.List<android.view.View> hits) {
        if (view.getVisibility() != android.view.View.VISIBLE) return;
        android.graphics.Rect rect = new android.graphics.Rect();
        if (!view.getGlobalVisibleRect(rect) || !rect.contains(x, y)) return;
        hits.add(view);
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                collectViewsAt(group.getChildAt(i), x, y, hits);
            }
        }
    }

    private static String pagerReport() {
        try {
            android.view.View player = shortsPlayer.get();
            if (player == null) return "-";
            int id = player.getResources().getIdentifier("reel_recycler", "id", player.getContext().getPackageName());
            android.view.View pager = id == 0 ? null : findShownById(player.getRootView(), id);
            if (!(pager instanceof android.view.ViewGroup)) return "not found";
            return "canScrollDown=" + pager.canScrollVertically(1) + " canScrollUp=" + pager.canScrollVertically(-1)
                    + " enabled=" + pager.isEnabled();
        } catch (Throwable ex) {
            return ex.toString();
        }
    }

    private static boolean applySidePanelWidth(android.view.View panel) {
        if (!sidePanelEnabled() || !isShortsActive()) return false;
        android.content.res.Resources resources = panel.getResources();
        Configuration configuration = resources.getConfiguration();
        if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                || configuration.smallestScreenWidthDp < LARGE_SCREEN_DP) {
            return false;
        }
        android.view.ViewGroup.LayoutParams params = panel.getLayoutParams();
        if (params == null) return false;
        android.util.DisplayMetrics metrics = resources.getDisplayMetrics();
        android.view.ViewParent parent = panel.getParent();
        int width = parent instanceof android.view.View && ((android.view.View) parent).getWidth() > 0
                ? ((android.view.View) parent).getWidth()
                : metrics.widthPixels;
        int panelWidth = width - portraitContentWidth(metrics, width);
        applyPanelGravity(panel, params);
        // The panel ends where the video ends, above the navigation bar, so its rounded bottom
        // corner shows instead of running into the gesture bar.
        int panelHeight = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
        if (parent instanceof android.view.View && ((android.view.View) parent).getHeight() > 0) {
            int bottomInset = panelBottomInset(panel, (android.view.View) parent);
            if (bottomInset > 0) panelHeight = ((android.view.View) parent).getHeight() - bottomInset;
        }
        boolean changed = false;
        if (panelWidth > 0 && params.width != panelWidth) {
            panelWidthCalls.incrementAndGet();
            lastPanelWidth = params.width + " -> " + panelWidth;
            params.width = panelWidth;
            changed = true;
        }
        if (panelHeight > 0) panelHeightPx = panelHeight;
        if (params.height != panelHeight) {
            params.height = panelHeight;
            lastPanelHeight = String.valueOf(panelHeight);
            changed = true;
        }
        if (changed) panel.setLayoutParams(params);
        return changed;
    }

    static volatile String lastPanelHeight = "-";
    static volatile int panelHeightPx;

    /**
     * Space at the bottom of the panel's parent that the panel must leave free for the gesture
     * bar. The window insets can already be consumed when the panel is laid out, so the bottom of
     * the Shorts player (which stops above the gesture bar) is used as well.
     */
    private static int panelBottomInset(android.view.View panel, android.view.View parent) {
        int inset = 0;
        android.view.WindowInsets insets = panel.getRootWindowInsets();
        if (insets != null) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                inset = insets.getInsetsIgnoringVisibility(
                        android.view.WindowInsets.Type.navigationBars()).bottom;
            } else {
                inset = insets.getSystemWindowInsetBottom();
            }
        }
        android.view.View player = shortsPlayer == null ? null : shortsPlayer.get();
        if (player != null && player.isShown() && player.getHeight() > 0) {
            int[] playerPos = new int[2];
            int[] parentPos = new int[2];
            player.getLocationOnScreen(playerPos);
            parent.getLocationOnScreen(parentPos);
            int gap = parentPos[1] + parent.getHeight() - (playerPos[1] + player.getHeight());
            if (gap > inset && gap < parent.getHeight() / 4) inset = gap;
        }
        return inset;
    }

    /** The shown view with this id in the group, if any (headers can have hidden variants). */
    private static android.view.View findShownById(android.view.View view, int id) {
        if (view.getId() == id && view.isShown()) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.view.View found = findShownById(group.getChildAt(i), id);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isLargeScreen() {
        Configuration configuration = null;
        try {
            Object context = Class.forName("app.morphe.extension.shared.Utils")
                    .getMethod("getContext").invoke(null);
            if (context instanceof android.content.Context) {
                configuration = ((android.content.Context) context).getResources().getConfiguration();
            }
        } catch (Throwable ignored) {
        }
        if (configuration == null) {
            configuration = android.content.res.Resources.getSystem().getConfiguration();
        }
        return configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP;
    }

    static String hookReport() {
        return "side panel enabled setting: " + sidePanelEnabled() + "\n"
                + "overrideSidePanelLandscape: calls=" + sidePanelLandscapeCalls.get() + " last=" + lastSidePanelLandscape + "\n"
                + "overridePanelOrientation: calls=" + panelOrientationCalls.get() + " last=" + lastPanelOrientation + "\n"
                + "shortsIsLandscape: calls=" + shortsLandscapeCalls.get() + " last=" + lastShortsLandscape + "\n"
                + "shorts player on screen: " + isShortsActive() + " top margin: " + lastTopMargin + "\n"
                + CONTAINER_COMBINER.report()
                + SIZE_COMBINER.report()
                + "floating panel: calls=" + floatingCalls.get() + " last=" + lastFloating + "\n"
                + "side offsets: " + sideOffsets + "\n"
                + "panel height: " + lastPanelHeight + " pinned: " + pinnedPanels.get() + " vertical slides: " + verticalSlides.get()
                + " last=" + lastVerticalSlide + " panels: " + sizedPanels.size() + " skipped frames: " + skippedPanelFrames + " side toggle: " + toggleState + " time bar margin: " + lastTimeBarMargin
                + " corner overrides: " + cornerCalls.get() + "\n"
                + "video swipe: setting=" + getBoolean(SHORTS_SIDE_PANEL_VIDEO_SWIPE, false)
                + " wrappers=" + swipeWrappers.size() + " downs=" + wrapperDowns.get()
                + " gestures=" + forwardedGestures.get() + " last=" + wrapperTouch
                + " pager " + pagerReport() + "\n"
                + "video area: " + videoAreaReport() + "\n"
                + "left panel: setting=" + getBoolean(SHORTS_SIDE_PANEL_LEFT, true)
                + " translations=" + leftPanelCalls.get() + " player margins=" + leftPlayerCalls.get() + "\n"
                + "panel animation config: " + animationConfigState + " calls=" + animationConfigCalls.get() + "\n"
                + "panel layout width: calls=" + panelWidthCalls.get() + " last=" + lastPanelWidth + "\n"
                + "side panel width function: " + sideWidthState + " calls=" + sideWidthCalls.get()
                + " last=" + lastSideWidth + "\n"
                + "shorts side panel stream: " + shortsSideStreamState
                + " flag calls=" + shortsSideFlagCalls.get() + " last=" + lastShortsSideFlag + "\n";
    }
}
