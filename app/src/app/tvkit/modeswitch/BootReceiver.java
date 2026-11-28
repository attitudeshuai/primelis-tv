package app.tvkit.modeswitch;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

/**
 * 开机广播：延后 12 秒把「模式切换」拉到前台。
 *
 * 为什么延后：TCL 开机时 Aerial 的无障碍守护会抢一次前台（它负责"开机进 Aerial"）。
 * 实测守护只在开机瞬间动作一次，之后手动启动选择页可稳定停留。
 * 所以这里先挂一个 12 秒后的定时广播，等守护做完再拉起来，避免被它顶掉。
 *
 * 为什么需要悬浮窗权限：Android 11 起后台启动 Activity 受限，
 * 拥有 SYSTEM_ALERT_WINDOW 的应用是例外：
 *   adb shell appops set app.tvkit.modeswitch SYSTEM_ALERT_WINDOW allow
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String ACTION_LAUNCH = "app.tvkit.modeswitch.LAUNCH";
    private static final long DELAY_MS = 1_500L;

    /** 广播一到就拉起来：TCL 的桌面在 BOOT_COMPLETED 之后就出现，晚一步就多闪一秒。 */
    private void launchNow(Context context) {
        try {
            Intent i = new Intent(context, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(i);
        } catch (Exception ignored) { }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : intent.getAction();

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.LOCKED_BOOT_COMPLETED".equals(action)) {
            GuardForegroundService.start(context);
            launchNow(context);
        try {
                Intent next = new Intent(context, BootReceiver.class).setAction(ACTION_LAUNCH);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
                PendingIntent pi = PendingIntent.getBroadcast(context, 0, next, flags);
                AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
                if (am != null) {
                    am.set(AlarmManager.ELAPSED_REALTIME,
                            SystemClock.elapsedRealtime() + DELAY_MS, pi);
                }
            } catch (Exception ignored) { }
            return;
        }

        if (!ACTION_LAUNCH.equals(action)) return;
        GuardForegroundService.start(context);
        try {
            Intent i = new Intent(context, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(i);
        } catch (Exception ignored) { }
    }
}
