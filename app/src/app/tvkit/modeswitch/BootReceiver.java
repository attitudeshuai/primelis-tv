package app.tvkit.modeswitch;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "PrimelisBoot";
    private static final String ACTION_RETRY = "app.tvkit.modeswitch.BOOT_RETRY";
    private static final String LAST_SHOWN_BOOT = "last_shown_boot";
    private static boolean shownInProcess;

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        boolean boot = Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action);
        if (!boot && !ACTION_RETRY.equals(action)) return;
        if (boot) GuardForegroundService.start(context);

        int currentBoot = bootCount(context);
        if (shownInProcess || (currentBoot >= 0 && currentBoot ==
                Store.guard(context).getInt(LAST_SHOWN_BOOT, -1))) {
            if (boot) Log.i(TAG, action + ": home already resumed this boot");
            return;
        }
        if (!GuardForegroundService.canTakeOver(context)) return;
        openHome(context, action);
        if (boot) scheduleRetry(context);
    }

    static void noteHomeResumed(Context context) {
        if (shownInProcess) return;
        shownInProcess = true;
        int currentBoot = bootCount(context);
        if (currentBoot >= 0) {
            Store.guard(context).edit().putInt(LAST_SHOWN_BOOT, currentBoot).apply();
        }
        Log.i(TAG, "home resumed; userUnlocked=" + Store.isUserUnlocked(context));
    }

    static void openHome(Context context, String reason) {
        Intent home = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            Log.i(TAG, "requesting home: " + reason);
            context.startActivity(home);
        } catch (RuntimeException e) {
            Log.w(TAG, "home request failed: " + reason, e);
        }
    }

    private static int bootCount(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return -1;
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    private void scheduleRetry(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        Intent retry = new Intent(context, BootReceiver.class).setAction(ACTION_RETRY);
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, retry, flags);
        alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 1500L, pending);
    }
}
