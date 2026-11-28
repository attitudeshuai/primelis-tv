package app.tvkit.modeswitch;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 「小羊桌面」保存的应用清单，以及读取已安装应用的工具。 */
public final class AppStore {

    private static final String PREFS = "xiaoyang";
    private static final String KEY_APPS = "apps";

    public static final class App {
        public final String pkg;
        public final String label;
        public final Drawable icon;

        App(String pkg, String label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    private AppStore() { }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<String> added(Context c) {
        List<String> out = new ArrayList<>();
        String raw = prefs(c).getString(KEY_APPS, "[]");
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    public static void save(Context c, List<String> pkgs) {
        JSONArray a = new JSONArray();
        for (String p : pkgs) a.put(p);
        prefs(c).edit().putString(KEY_APPS, a.toString()).apply();
    }

    public static boolean isAdded(Context c, String pkg) {
        return added(c).contains(pkg);
    }

    /** 所有可以启动的应用（不含自己）。按名字排序。 */
    public static List<App> launchable(Context c) {
        PackageManager pm = c.getPackageManager();
        List<ResolveInfo> list = new ArrayList<>();
        // 电视应用常只声明 LEANBACK_LAUNCHER（云视听极光、哔哩哔哩等），两个都要查
        for (String cat : new String[]{Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(cat);
            List<ResolveInfo> part = pm.queryIntentActivities(i, 0);
            if (part != null) list.addAll(part);
        }
        // 还有的应用两边都没声明，但有可启动入口（个别定制固件），补一遍
        for (android.content.pm.ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai.packageName.equals(c.getPackageName())) continue;
            boolean found = false;
            for (ResolveInfo ri2 : list) {
                if (ri2.activityInfo != null && ai.packageName.equals(ri2.activityInfo.packageName)) { found = true; break; }
            }
            if (found) continue;
            Intent li = pm.getLaunchIntentForPackage(ai.packageName);
            if (li == null) continue;
            ResolveInfo fake = new ResolveInfo();
            fake.activityInfo = new android.content.pm.ActivityInfo();
            fake.activityInfo.packageName = ai.packageName;
            fake.activityInfo.applicationInfo = ai;
            list.add(fake);
        }

        List<App> out = new ArrayList<>();
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(c.getPackageName())) continue;
            boolean dup = false;
            for (App a : out) if (a.pkg.equals(pkg)) { dup = true; break; }
            if (dup) continue;
            CharSequence label = ri.loadLabel(pm);
            Drawable icon = ri.loadIcon(pm);
            out.add(new App(pkg, label == null ? pkg : label.toString(), icon));
        }
        Collections.sort(out, new Comparator<App>() {
            @Override
            public int compare(App a, App b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return out;
    }

    public static App info(Context c, String pkg) {
        for (App a : launchable(c)) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    public static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static Intent launchIntent(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            i.setPackage(pkg);
        }
        if (i != null) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }
}
