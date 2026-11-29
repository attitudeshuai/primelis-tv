package app.tvkit.modeswitch;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

public class GuardForegroundService extends Service {

    private static final String TAG = "PrimelisGuard";
    private static final String CHANNEL = "primelis_guard";
    private static final String RESTORE_AFTER_STANDBY = "restore_after_standby";
    private static final long WAKE_DELAY_MS = 8000L;
    private static final long WAKE_COVER_TIMEOUT_MS = 2500L;
    private static final long POLL_MS = 500L;
    private static long resumeTakeoverAt;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastQueryAt;
    private long nextLaunchAt;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                suspendGuard();
                if (StandbyCover.isSupported(context) && homeWasVisibleAtSleep()) {
                    StandbyCover.show(GuardForegroundService.this);
                } else {
                    StandbyCover.hide();
                }
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                scheduleResume();
            }
        }
    };

    static void start(Context context) {
        Intent intent = new Intent(context, GuardForegroundService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException e) {
            Log.w(TAG, "foreground guard start failed", e);
        }
    }

    static boolean canTakeOver(Context context) {
        return SystemClock.uptimeMillis() >= resumeTakeoverAt && Store.isInteractive(context)
                && !Store.allowsStockHome(context);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Primelis",
                    NotificationManager.IMPORTANCE_MIN);
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        Notification.Builder notification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        startForeground(1, notification.setContentTitle("Primelis")
                .setContentText("首页守护运行中")
                .setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true).build());

        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, filter);
        lastQueryAt = System.currentTimeMillis();
        if (Store.isInteractive(this)) {
            if (Store.guard(this).getBoolean(RESTORE_AFTER_STANDBY, false)) scheduleResume();
            else handler.post(poll);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Store.isInteractive(this)) suspendGuard();
        return START_STICKY;
    }

    private void suspendGuard() {
        handler.removeCallbacks(resumeGuard);
        handler.removeCallbacks(poll);
        handler.removeCallbacks(releaseCover);
        resumeTakeoverAt = Long.MAX_VALUE;
        lastQueryAt = System.currentTimeMillis();
        Log.i(TAG, "screen off; takeover paused");
        // The guard must be able to restore itself after wake before it leaves the list.
        if (checkCallingOrSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                != PackageManager.PERMISSION_GRANTED) return;
        try {
            ComponentName self = new ComponentName(this, BootGuardService.class);
            List<String> enabled = enabledServices();
            if (!removeSelf(enabled, self)) return;
            if (!Store.guard(this).edit().putBoolean(RESTORE_AFTER_STANDBY, true).commit()) return;
            BootGuardService guard = BootGuardService.connected;
            if (guard != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                guard.disableSelf();
                Log.i(TAG, "standby: requested accessibility disableSelf");
            } else if (writeServices(enabled)) {
                Log.i(TAG, "standby: removed Primelis from enabled services");
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "could not suspend accessibility", e);
        }
    }

    private void scheduleResume() {
        resumeTakeoverAt = SystemClock.uptimeMillis() + WAKE_DELAY_MS;
        nextLaunchAt = 0;
        handler.removeCallbacks(poll);
        handler.removeCallbacks(resumeGuard);
        handler.post(poll);
        handler.postDelayed(resumeGuard, WAKE_DELAY_MS);
        handler.removeCallbacks(releaseCover);
        handler.postDelayed(releaseCover, WAKE_COVER_TIMEOUT_MS);
        StandbyCover.releaseWhenHomeDraws();
        Log.i(TAG, "screen on; checking foreground now, accessibility resumes in 8 seconds");
    }

    private final Runnable releaseCover = StandbyCover::hide;

    private final Runnable resumeGuard = new Runnable() {
        @Override
        public void run() {
            if (!Store.isInteractive(GuardForegroundService.this)) return;
            resumeTakeoverAt = 0L;
            restoreAccessibility();
        }
    };

    private void restoreAccessibility() {
        SharedPreferences state = Store.guard(this);
        if (!state.getBoolean(RESTORE_AFTER_STANDBY, false)) return;
        try {
            ComponentName self = new ComponentName(this, BootGuardService.class);
            List<String> enabled = enabledServices();
            if (!removeSelf(enabled, self)) {
                enabled.add(self.flattenToString());
                if (!writeServices(enabled)) return;
                Log.i(TAG, "wake: restored Primelis to enabled services");
            }
            state.edit().remove(RESTORE_AFTER_STANDBY).apply();
        } catch (RuntimeException e) {
            Log.w(TAG, "could not restore accessibility", e);
        }
    }

    private List<String> enabledServices() {
        String value = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        List<String> services = new ArrayList<>();
        if (value != null) {
            for (String entry : value.split(":")) {
                if (!entry.isEmpty()) services.add(entry);
            }
        }
        return services;
    }

    private static boolean removeSelf(List<String> enabled, ComponentName self) {
        boolean found = false;
        for (int index = enabled.size() - 1; index >= 0; index--) {
            if (self.equals(ComponentName.unflattenFromString(enabled.get(index)))) {
                enabled.remove(index);
                found = true;
            }
        }
        return found;
    }

    private boolean writeServices(List<String> enabled) {
        return Settings.Secure.putString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, android.text.TextUtils.join(":", enabled));
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            handler.postDelayed(this, POLL_MS);
            GuardForegroundService context = GuardForegroundService.this;
            if (!Store.isUserUnlocked(context)) return;
            if (BootGuardService.connected != null || !Store.isInteractive(context)
                    || Store.allowsStockHome(context)) {
                lastQueryAt = System.currentTimeMillis();
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (now >= nextLaunchAt && BootGuardService.STOCK_LAUNCHER.equals(recentForeground())) {
                nextLaunchAt = now + 2000L;
                String reason = now < resumeTakeoverAt
                        ? "wake: usage stats saw TCL Home" : "usage stats saw TCL Home";
                BootReceiver.openHome(context, reason);
            }
        }
    };

    private String recentForeground() {
        long now = System.currentTimeMillis();
        long from = Math.max(0, Math.max(now - 4000L, Math.min(lastQueryAt, now) - 1500L));
        lastQueryAt = now;
        try {
            UsageEvents events = queryUsageEvents(from, now);
            if (events == null) return null;
            String front = null;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) front = event.getPackageName();
                else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND
                        && event.getPackageName().equals(front)) front = null;
            }
            return front;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean homeWasVisibleAtSleep() {
        long now = System.currentTimeMillis();
        try {
            UsageEvents events = queryUsageEvents(now - 4000L, now);
            if (events == null) return false;
            UsageEvents.Event event = new UsageEvents.Event();
            boolean homeWasLast = false;
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == UsageEvents.Event.MOVE_TO_FOREGROUND
                        || type == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                    homeWasLast = getPackageName().equals(event.getPackageName())
                            && MainActivity.class.getName().equals(event.getClassName());
                }
            }
            return homeWasLast;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private UsageEvents queryUsageEvents(long from, long to) {
        UsageStatsManager stats = getSystemService(UsageStatsManager.class);
        return stats == null ? null : stats.queryEvents(from, to);
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(screenReceiver);
        handler.removeCallbacksAndMessages(null);
        StandbyCover.hide();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
