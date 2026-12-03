package app.template.extension;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import java.lang.ref.WeakReference;

/**
 * Shorts status bar background: while the Shorts video is kept below the status bar, the status
 * bar area above it gets a translucent gray: light gray in the light theme (with dark status bar
 * icons), dark gray in the dark theme. Drawn as the background of the view behind the player.
 */
public final class ShortsStatusBar {
    private static final String TAG = "ManhatanStatusBar";
    public static final String SETTING = "manhatan_shorts_status_bar_tint";

    private static final long INTERVAL_MS = 500;
    private static final int LIGHT_COLOR = 0xB3E6E6E6;
    private static final int DARK_COLOR = 0xB3303030;

    private static WeakReference<View> playerRef = new WeakReference<>(null);
    private static boolean running;
    static volatile String state = "not started";

    private ShortsStatusBar() {
    }

    /** Starts keeping the status bar background for this Shorts player. */
    public static void attach(View player) {
        if (player == null) return;
        playerRef = new WeakReference<>(player);
        if (running) return;
        running = true;
        state = "started";
        player.post(ShortsStatusBar::tick);
    }

    private static boolean enabled() {
        return ManhatanSettings.getBoolean(SETTING, true);
    }

    private static boolean isDarkTheme(View view) {
        return (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static void tick() {
        View player = playerRef.get();
        if (player == null) {
            running = false;
            state = "player gone";
            return;
        }
        try {
            update(player);
        } catch (Throwable ex) {
            state = "failed: " + ex;
            Log.e(TAG, "update failure", ex);
        }
        player.postDelayed(ShortsStatusBar::tick, INTERVAL_MS);
    }

    private static void update(View player) {
        int id = player.getResources().getIdentifier(
                "reel_player_underlay", "id", player.getContext().getPackageName());
        View underlay = id == 0 ? null : player.getRootView().findViewById(id);
        if (underlay == null) {
            state = "no underlay";
            return;
        }
        boolean show = enabled() && player.isShown() && ManhatanSettings.keepShortsBelowStatusBar();
        Drawable background = underlay.getBackground();
        if (!show) {
            if (background instanceof StripDrawable) {
                underlay.setBackground(((StripDrawable) background).original);
            }
            state = "off";
            return;
        }

        boolean dark = isDarkTheme(player);
        int height = ManhatanSettings.statusBarHeightForShorts();
        int color = dark ? DARK_COLOR : LIGHT_COLOR;
        if (background instanceof StripDrawable) {
            ((StripDrawable) background).set(color, height);
        } else {
            underlay.setBackground(new StripDrawable(background, color, height));
        }

        // Status bar icons readable on the strip: dark icons on the light gray.
        WindowInsetsController controller = player.getWindowInsetsController();
        if (controller != null) {
            int appearance = dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            if ((controller.getSystemBarsAppearance()
                    & WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) != appearance) {
                controller.setSystemBarsAppearance(appearance,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        }
        state = (dark ? "dark" : "light") + " height=" + height;
    }

    /** Draws the original background, then a colored strip at the top. */
    private static final class StripDrawable extends Drawable {
        final Drawable original;
        private final Paint paint = new Paint();
        private int height;

        StripDrawable(Drawable original, int color, int height) {
            this.original = original;
            paint.setColor(color);
            this.height = height;
        }

        void set(int color, int height) {
            if (paint.getColor() != color || this.height != height) {
                paint.setColor(color);
                this.height = height;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            if (original != null) {
                original.setBounds(getBounds());
                original.draw(canvas);
            }
            canvas.drawRect(getBounds().left, getBounds().top,
                    getBounds().right, getBounds().top + height, paint);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    static String report() {
        return "status bar tint: setting=" + enabled() + " state=" + state + "\n";
    }
}
