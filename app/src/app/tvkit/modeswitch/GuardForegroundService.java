package app.tvkit.modeswitch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * 常驻前台服务：
 * 1) 让进程活着（TCL 的 FreezeManager 会冻结后台进程）
 * 2) **待机时摘掉无障碍守护、亮屏时放回** —— 这是 Aerial 在 TCL MT5879 固件上的结论：
 *    守护启用状态下电视无法从待机唤醒（Aerial issue #371），熄屏摘掉就能正常唤醒。
 * 3) 用 UsageStats 兜底盯前台（无障碍被系统标 crashed 时的备用通道）。
 *
 * 需要一次授权：adb shell pm grant app.tvkit.modeswitch android.permission.WRITE_SECURE_SETTINGS
 */
public class GuardForegroundService extends Service {

    private static final String CHANNEL = "primelis_guard";
    private static final String STOCK_LAUNCHER = "com.tcl.cyberui";
    private static final long POLL_MS = 500L;
    private static final long COOLDOWN_MS = 2000L;

    private Handler handler;
    private long lastQueryAt;
    private long lastLaunchAt;
    private boolean receiverRegistered;

    /** 熄屏摘守护、亮屏放回（TCL 待机唤不醒的规避）。 */
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i == null ? "" : i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                setSelfInAccessibilityList(false);
            } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                setSelfInAccessibilityList(true);
            }
        }
    };

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, GuardForegroundService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.startForegroundService(i);
            } else {
                c.startService(i);
            }
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Primelis",
                        NotificationManager.IMPORTANCE_MIN);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, CHANNEL)
                    : new Notification.Builder(this);
            b.setContentTitle("Primelis")
                    .setContentText("首页守护运行中")
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .setOngoing(true);
            startForeground(1, b.build());
        } catch (Exception ignored) { }

        if (!receiverRegistered) {
            try {
                IntentFilter f = new IntentFilter();
                f.addAction(Intent.ACTION_SCREEN_OFF);
                f.addAction(Intent.ACTION_SCREEN_ON);
                registerReceiver(screenReceiver, f);
                receiverRegistered = true;
            } catch (Throwable ignored) { }
        }

        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            lastQueryAt = System.currentTimeMillis();
            handler.post(poll);
        }
        return START_STICKY;
    }

    /** 把本应用的「开机守护」加进 / 摘出 enabled_accessibility_services。 */
    private void setSelfInAccessibilityList(boolean add) {
        setSelfInList(this, add);
    }

    /** 静态版：守护服务收到电源键时也要能调（在睡下去之前就摘掉）。 */
    static void setSelfInList(android.content.Context ctx, boolean add) {

        try {
            String self = ctx.getPackageName() + "/" + ctx.getPackageName() + ".BootGuardService";
            String cur = android.provider.Settings.Secure.getString(
                    ctx.getContentResolver(), "enabled_accessibility_services");
            if (cur == null) cur = "";

            StringBuilder keep = new StringBuilder();
            for (String s : cur.split(":")) {
                if (s.isEmpty() || s.equals(self)) continue;
                if (keep.length() > 0) keep.append(":");
                keep.append(s);
            }
            String next = add ? (keep.length() == 0 ? self : keep + ":" + self) : keep.toString();
            if (next.equals(cur)) return;

            android.provider.Settings.Secure.putString(ctx.getContentResolver(),
                    "enabled_accessibility_services", next);
            if (add) {
                android.provider.Settings.Secure.putInt(ctx.getContentResolver(), "accessibility_enabled", 0);
                android.provider.Settings.Secure.putInt(ctx.getContentResolver(), "accessibility_enabled", 1);
            }
            android.util.Log.e("PrimelisGuard", "standby guard " + (add ? "on" : "off"));
        } catch (Throwable t) {
            android.util.Log.e("PrimelisGuard", "standby guard failed: " + t);
        }
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            handler.postDelayed(this, POLL_MS);
            try {
                if (!interactive()) return;   // 待机时不拉起任何界面
                long allowUntil = getSharedPreferences("guard", MODE_PRIVATE).getLong("allow_until", 0L);
                if (System.currentTimeMillis() < allowUntil) {
                    lastQueryAt = System.currentTimeMillis();
                    return;
                }
                String front = frontPackage();
                if (front == null) return;
                long now = android.os.SystemClock.elapsedRealtime();
                if (STOCK_LAUNCHER.equals(front) && now - lastLaunchAt > COOLDOWN_MS) {
                    lastLaunchAt = now;
                    Intent i = new Intent(GuardForegroundService.this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    startActivity(i);
                }
            } catch (Throwable t) {
                android.util.Log.e("PrimelisGuard", "poll error: " + t);
            }
        }
    };

    private boolean interactive() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 用 UsageStats 找最近进入前台的应用。 */
    private String frontPackage() {
        android.app.usage.UsageStatsManager usm =
                (android.app.usage.UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        if (usm == null) return null;
        long now = System.currentTimeMillis();
        android.app.usage.UsageEvents events;
        try {
            events = usm.queryEvents(Math.max(0, lastQueryAt - 1500), now);
        } catch (Throwable t) {
            lastQueryAt = now;
            return null;
        }
        lastQueryAt = now;
        if (events == null) return null;
        String last = null;
        android.app.usage.UsageEvents.Event e = new android.app.usage.UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            int type = e.getEventType();
            if (type == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND
                    || (Build.VERSION.SDK_INT >= 29
                        && type == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED)) {
                last = e.getPackageName();
            }
        }
        return last;
    }

    @Override
    public void onDestroy() {
        try { if (receiverRegistered) unregisterReceiver(screenReceiver); } catch (Throwable ignored) { }
        if (handler != null) handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
