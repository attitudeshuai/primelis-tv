package app.tvkit.modeswitch;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;

import java.lang.ref.WeakReference;

/** Keeps the last Primelis home frame visible while this TCL firmware resumes its own Home. */
final class StandbyCover {
    private static final String TAG = "PrimelisGuard";
    private static WeakReference<View> home = new WeakReference<>(null);
    private static boolean homeWasVisible;
    private static WindowManager windows;
    private static ImageView cover;

    private StandbyCover() { }

    static void rememberHome(View view) {
        home = new WeakReference<>(view);
    }

    static void onHomeResumed() {
        homeWasVisible = true;
    }

    static void onHomePaused(boolean interactive) {
        // The display can turn off before the screen-off broadcast is dispatched.
        if (interactive) homeWasVisible = false;
    }

    private static boolean isSupported(Context context) {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.R || !"tcl_mt5879_cn".equals(Build.DEVICE)
                || !Settings.canDrawOverlays(context)) return false;
        String target = Settings.System.getString(context.getContentResolver(),
                "boot_app_componentname");
        return target != null && new ComponentName(context, MainActivity.class)
                .equals(ComponentName.unflattenFromString(target));
    }

    static void onScreenOff(Context context) {
        if (!homeWasVisible || !isSupported(context)) {
            hide();
            return;
        }
        if (cover != null) return;
        View source = home.get();
        if (source == null || source.getWidth() < 2 || source.getHeight() < 2) return;
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (manager == null) return;
        try {
            Bitmap frame = Bitmap.createBitmap(source.getWidth() / 2, source.getHeight() / 2,
                    Bitmap.Config.RGB_565);
            Canvas canvas = new Canvas(frame);
            canvas.scale((float) frame.getWidth() / source.getWidth(),
                    (float) frame.getHeight() / source.getHeight());
            source.draw(canvas);

            ImageView view = new ImageView(context);
            view.setImageBitmap(frame);
            view.setScaleType(ImageView.ScaleType.FIT_XY);
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.OPAQUE);
            params.setTitle("Primelis standby frame");
            manager.addView(view, params);
            windows = manager;
            cover = view;
            Log.i(TAG, "standby cover attached");
        } catch (RuntimeException e) {
            Log.w(TAG, "could not attach standby cover", e);
        }
    }

    static void releaseWhenHomeDraws() {
        ImageView currentCover = cover;
        View view = home.get();
        if (currentCover == null || view == null || !view.hasWindowFocus()) return;
        // Leave the cover over the transition while the focused Activity gets a frame to draw.
        view.postOnAnimation(() -> view.postOnAnimation(() -> {
            if (cover == currentCover && view.hasWindowFocus()) hide();
        }));
    }

    static void hide() {
        ImageView view = cover;
        if (view == null) return;
        cover = null;
        try {
            windows.removeViewImmediate(view);
            Log.i(TAG, "standby cover removed");
        } catch (IllegalArgumentException ignored) {
            // The display may have detached it already.
        } finally {
            windows = null;
        }
    }
}
