package app.tvkit.modeswitch;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * 主页守护：只要 TCL 桌面到前台，就把 Primelis 拉回来（全天候，不再限于开机窗口）。
 *
 * 为什么用轮询而不是事件：TCL 把 com.tcl.cyberui 推到前台时不一定发
 * TYPE_WINDOW_STATE_CHANGED（实机验证：整段开机只来过一次事件），
 * 每秒看一眼 getWindows() 才躲不过。Aerial 的守护在旧电视上也是这么做的。
 *
 * 退路：选择页的「系统桌面」按钮会写一个 allow_until 时间戳，在这段时间内不接管。
 */
public class BootGuardService extends AccessibilityService {

    private static final long POLL_MS = 250L;
    private static final String STOCK_LAUNCHER = "com.tcl.cyberui";

    /** 服务是否真的在运行：进程被杀后这个标记会随进程一起消失（静态字段重置）。 */
    static volatile boolean alive = false;

    private Handler handler;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            handler.postDelayed(this, POLL_MS);
            if (!isInteractive()) return;   // 待机时不要动，避免和关屏/唤醒流程抢状态
            long allowUntil = getSharedPreferences("guard", MODE_PRIVATE).getLong("allow_until", 0L);
            if (System.currentTimeMillis() < allowUntil) return;
            if (STOCK_LAUNCHER.equals(frontPackage())) takeOver();
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        alive = true;
        handler = new Handler(Looper.getMainLooper());
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                    | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            setServiceInfo(info);
        }
        handler.post(poll);
    }

    @Override
    public void onDestroy() {
        alive = false;
        if (handler != null) handler.removeCallbacks(poll);
        super.onDestroy();
    }

    private boolean isInteractive() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    private String frontPackage() {
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows == null) return null;
            for (AccessibilityWindowInfo w : windows) {
                if (!w.isFocused() && !w.isActive()) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                CharSequence pkg = root.getPackageName();
                root.recycle();
                if (pkg != null) return pkg.toString();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void takeOver() {
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
        } catch (Exception ignored) { }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }


    /**
     * 守护被系统标记 crashed 后 AMS 不会自动重绑。实测有效的办法：
     * 摘掉 -> 组件停用再启用 -> 写回列表 -> 开关 accessibility_enabled。
     */
    static void repair(android.content.Context c) {
        try {
            String self = c.getPackageName() + "/" + c.getPackageName() + ".BootGuardService";
            android.content.ComponentName cn = new android.content.ComponentName(c, BootGuardService.class);
            android.content.pm.PackageManager pm = c.getPackageManager();
            String cur = android.provider.Settings.Secure.getString(
                    c.getContentResolver(), "enabled_accessibility_services");
            if (cur == null) cur = "";

            StringBuilder keep = new StringBuilder();
            for (String s : cur.split(":")) {
                if (s.isEmpty() || s.equals(self)) continue;
                if (keep.length() > 0) keep.append(':');
                keep.append(s);
            }

            android.provider.Settings.Secure.putString(c.getContentResolver(),
                    "enabled_accessibility_services", keep.toString());
            Thread.sleep(150);
            android.provider.Settings.Secure.putString(c.getContentResolver(),
                    "enabled_accessibility_services",
                    keep.length() == 0 ? self : keep + ":" + self);
            android.provider.Settings.Secure.putInt(c.getContentResolver(), "accessibility_enabled", 0);
            Thread.sleep(150);
            android.provider.Settings.Secure.putInt(c.getContentResolver(), "accessibility_enabled", 1);
        } catch (Exception ignored) { }
    }
    @Override
    public boolean onKeyEvent(android.view.KeyEvent event) {
        // 用户按电源/睡眠键时，趁还没睡下去就先把守护摘掉：TCL 固件在守护启用时唤不醒。
        try {
            if (event != null && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                int code = event.getKeyCode();
                if (code == android.view.KeyEvent.KEYCODE_POWER
                        || code == android.view.KeyEvent.KEYCODE_SLEEP) {
                    android.os.PowerManager pm =
                            (android.os.PowerManager) getSystemService(POWER_SERVICE);
                    if (pm != null && pm.isInteractive()) {
                        GuardForegroundService.setSelfInList(this, false);
                    }
                }
            }
        } catch (Throwable ignored) { }
        return false;   // 不吞键，系统该睡还得睡
    }

    @Override
    public void onInterrupt() { }
}
