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
    static final java.util.concurrent.atomic.AtomicInteger rectLandscapeCalls = new java.util.concurrent.atomic.AtomicInteger();
    static volatile String lastRectLandscape = "-";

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
        int result = sidePanelEnabled() ? Configuration.ORIENTATION_LANDSCAPE : orientation;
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
     * Injection point. The engagement panel layout decides between the portrait watch panel and
     * the side panel over the player with the shape of the layout (width >= height), not with
     * the orientation. Large screens report landscape, so the side panel is used in portrait too.
     */
    public static boolean overrideRectLandscape(boolean isLandscape) {
        boolean result = isLandscape || (sidePanelEnabled() && isLargeScreen());
        rectLandscapeCalls.incrementAndGet();
        lastRectLandscape = isLandscape + " -> " + result;
        return result;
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
                + "overrideRectLandscape: calls=" + rectLandscapeCalls.get() + " last=" + lastRectLandscape + "\n";
    }
}
