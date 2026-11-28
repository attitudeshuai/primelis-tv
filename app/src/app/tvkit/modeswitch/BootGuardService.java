package app.tvkit.modeswitch;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

public class BootGuardService extends AccessibilityService {

    private static final long POLL_MS = 250L;
    static final String STOCK_LAUNCHER = "com.tcl.cyberui";
    static BootGuardService connected;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long nextLaunchAt;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            handler.postDelayed(this, POLL_MS);
            if (!GuardForegroundService.canTakeOver(BootGuardService.this)) return;
            long now = SystemClock.uptimeMillis();
            if (now < nextLaunchAt || !STOCK_LAUNCHER.equals(frontPackage())) return;
            nextLaunchAt = now + 2000L;
            BootReceiver.openHome(BootGuardService.this, "accessibility saw TCL Home");
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = this;
        Log.i("PrimelisGuard", "accessibility connected; window monitoring only");
        GuardForegroundService.start(this);
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    @Override
    public void onDestroy() {
        if (connected == this) connected = null;
        handler.removeCallbacks(poll);
        super.onDestroy();
    }

    private String frontPackage() {
        // Some TCL launches don't send a window-state event to the guard.
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            for (AccessibilityWindowInfo window : windows) {
                if (!window.isFocused() && !window.isActive()) continue;
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null) continue;
                CharSequence pkg = root.getPackageName();
                root.recycle();
                if (pkg != null) return pkg.toString();
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }
}
