package app.template.extension;

import android.app.Activity;
import android.content.ContentValues;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Writes the view hierarchy and the state of the injection points to Download/, for debugging.
 */
final class DebugDump {
    private static final String TAG = "ManhatanDump";
    private static final int MAX_DEPTH = 80;

    private DebugDump() {
    }

    static void dump(Activity activity, ViewGroup decor, int actionColumnId) {
        try {
            StringBuilder out = new StringBuilder();
            Configuration config = activity.getResources().getConfiguration();
            out.append("time: ").append(new Date()).append('\n');
            out.append("package: ").append(activity.getPackageName()).append('\n');
            out.append("orientation: ").append(config.orientation)
                    .append(" screenWidthDp: ").append(config.screenWidthDp)
                    .append(" screenHeightDp: ").append(config.screenHeightDp)
                    .append(" smallestScreenWidthDp: ").append(config.smallestScreenWidthDp).append('\n');
            out.append("reel_player_footer_container id: 0x").append(Integer.toHexString(actionColumnId)).append('\n');
            out.append(ManhatanSettings.hookReport()).append('\n');
            appendView(out, decor, 0);

            String name = "ManhatanDump_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".txt";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = activity.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("insert returned null");
            try (OutputStream stream = activity.getContentResolver().openOutputStream(uri)) {
                if (stream == null) throw new IllegalStateException("no stream");
                stream.write(out.toString().getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(activity, "덤프 저장됨: Download/" + name, Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            Log.e(TAG, "dump failed", ex);
            Toast.makeText(activity, "덤프 실패: " + ex, Toast.LENGTH_LONG).show();
        }
    }

    private static void appendView(StringBuilder out, View view, int depth) {
        if (depth > MAX_DEPTH) return;
        for (int i = 0; i < depth; i++) out.append(' ');
        out.append(view.getClass().getName());

        int id = view.getId();
        if (id != View.NO_ID) {
            out.append(" #");
            try {
                out.append(view.getResources().getResourceEntryName(id));
            } catch (Exception ex) {
                out.append("0x").append(Integer.toHexString(id));
            }
        }
        int visibility = view.getVisibility();
        out.append(visibility == View.VISIBLE ? " V" : visibility == View.INVISIBLE ? " I" : " G");
        if (view.isShown()) out.append(" shown");
        Rect rect = new Rect();
        if (view.getGlobalVisibleRect(rect)) {
            out.append(" [").append(rect.left).append(',').append(rect.top).append(' ')
                    .append(rect.width()).append('x').append(rect.height()).append(']');
        } else {
            out.append(" [offscreen ").append(view.getWidth()).append('x').append(view.getHeight()).append(']');
        }
        if (view.getTranslationX() != 0f || view.getTranslationY() != 0f) {
            out.append(" t=").append((int) view.getTranslationX()).append(',').append((int) view.getTranslationY());
        }
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null && (params.width >= 0 && params.width != view.getWidth())) {
            out.append(" lpw=").append(params.width);
        }
        CharSequence description = view.getContentDescription();
        if (description != null && description.length() > 0) {
            out.append(" desc=\"").append(trim(description)).append('"');
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null && text.length() > 0) out.append(" text=\"").append(trim(text)).append('"');
        }
        out.append('\n');

        // Children of hidden views are left out to keep the file small.
        if (view instanceof ViewGroup && visibility != View.GONE) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                appendView(out, group.getChildAt(i), depth + 1);
            }
        }
    }

    private static String trim(CharSequence text) {
        String s = text.toString().replace('\n', ' ');
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }
}
