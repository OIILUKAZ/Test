package app.k00byme.chessassistant.extension;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/** Clears FLAG_SECURE only for explicitly hooked game and analysis activities. */
public final class ScreenCaptureExtension {
    private static final int FLAG_SECURE = 0x00002000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private ScreenCaptureExtension() {}

    public static void install(Activity activity) {
        if (activity == null) return;
        WeakReference<Activity> activityRef = new WeakReference<>(activity);
        Runnable clearTask = new Runnable() {
            private int attempts = 0;

            @Override public void run() {
                Activity current = activityRef.get();
                if (current == null || current.isFinishing() || current.isDestroyed()) return;
                clearSecureFlag(current.getWindow());
                if (++attempts < 28) MAIN.postDelayed(this, 350L);
            }
        };
        clearSecureFlag(activity.getWindow());
        MAIN.postDelayed(clearTask, 180L);
    }

    private static void clearSecureFlag(Window window) {
        if (window == null) return;
        try {
            window.clearFlags(FLAG_SECURE);
            WindowManager.LayoutParams attributes = window.getAttributes();
            if (attributes != null && (attributes.flags & FLAG_SECURE) != 0) {
                attributes.flags &= ~FLAG_SECURE;
                window.setAttributes(attributes);
            }
        } catch (Throwable ignored) {}
    }
}
