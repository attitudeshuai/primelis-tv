package app.tvkit.modeswitch;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import android.os.UserManager;

final class Store {

    private Store() { }

    static SharedPreferences guard(Context context) {
        Context storage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                ? context.createDeviceProtectedStorageContext() : context;
        return storage.getSharedPreferences("guard", Context.MODE_PRIVATE);
    }

    static boolean isUserUnlocked(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return true;
        UserManager users = context.getSystemService(UserManager.class);
        return users != null && users.isUserUnlocked();
    }

    static boolean isInteractive(Context context) {
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return power != null && power.isInteractive();
    }

    static boolean allowsStockHome(Context context) {
        SharedPreferences prefs = guard(context);
        long until = prefs.getLong("allow_until", 0L);
        // Older versions wrote this timestamp to credential-protected storage.
        if (!prefs.contains("allow_until") && isUserUnlocked(context)) {
            until = context.getSharedPreferences("guard", Context.MODE_PRIVATE)
                    .getLong("allow_until", 0L);
        }
        return System.currentTimeMillis() < until;
    }
}
