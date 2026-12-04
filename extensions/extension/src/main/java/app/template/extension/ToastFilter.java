package app.template.extension;

import android.content.Context;
import android.widget.Toast;

/**
 * Replaces the toast calls of the Morphe extension, to leave out the error toasts of its
 * JavaScript player code.
 */
@SuppressWarnings("unused")
public final class ToastFilter {
    private ToastFilter() {
    }

    public static Toast makeText(Context context, CharSequence text, int duration) {
        if (text != null) {
            String message = text.toString();
            if (message.contains("JavaScriptManager") || message.contains("playerJs")
                    || message.contains("n transform")) {
                return new SilentToast(context);
            }
        }
        return Toast.makeText(context, text, duration);
    }

    /** A toast that does nothing when shown. */
    private static final class SilentToast extends Toast {
        SilentToast(Context context) {
            super(context);
        }

        @Override
        public void show() {
        }
    }
}
