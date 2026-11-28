package app.tvkit.modeswitch;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理应用：只负责「加入 / 移除 / 卸载」，排序在 Primelis 网格里用「移动模式」做。
 * OK：加入或移除；菜单键：卸载 / 应用信息。
 */
public class ManageAppsActivity extends Activity {

    private static final int CARD_FOCUS = 0xFF1E2A38;
    private static final int CARD_ADDED = 0xFF16202B;

    private LinearLayout list;
    private FrameLayout root;
    private AppStore.App focusedApp;
    private View menuOverlay;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (list != null) fill();
    }

    @Override
    public void onBackPressed() {
        if (menuOverlay != null) { closeMenu(); return; }
        super.onBackPressed();
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (menuOverlay != null) closeMenu();
            else if (focusedApp != null) showMenu(focusedApp);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xF20B0F14);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(84), dp(52), dp(84), dp(26));

        col.addView(text("管理应用", 38, 0xFFF6F8FB, true));
        col.addView(text("OK 加入 / 移除 · 顺序在 Primelis 里按菜单键「移动」", 15, 0x8CF6F8FB, false),
                margin(0, dp(10), 0, dp(14)));

        ScrollView sc = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sc.addView(list);
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(chip("返回", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(-2, -2);
        tLp.gravity = Gravity.BOTTOM | Gravity.END;
        tLp.setMargins(0, 0, dp(84), dp(38));
        root.addView(tools, tLp);

        setContentView(root);
        fill();
    }

    private void fill() {
        list.removeAllViews();
        List<String> added = AppStore.added(this);
        List<AppStore.App> all = AppStore.launchable(this);

        List<AppStore.App> ordered = new ArrayList<>();
        for (String p : added) {
            AppStore.App a = AppStore.info(this, p);
            if (a != null) ordered.add(a);
        }
        for (AppStore.App a : all) if (!added.contains(a.pkg)) ordered.add(a);

        if (ordered.isEmpty()) {
            list.addView(text("没有可添加的应用", 18, 0x66F6F8FB, false));
            return;
        }
        for (AppStore.App a : ordered) list.addView(row(a, added.contains(a.pkg)));
        if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
    }

    private View row(final AppStore.App app, final boolean isAdded) {
        RingSlot slot = new RingSlot(this, dp(16), dp(2), 1.02f, dp(4));
        slot.setPadding(dp(8), dp(8), dp(8), dp(8));

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(20), dp(12), dp(22), dp(12));
        box.setBackground(roundRect(isAdded ? CARD_ADDED : 0x00000000, dp(16)));

        ImageView icon = new ImageView(this);
        if (app.icon != null) icon.setImageDrawable(app.icon);
        box.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));

        TextView name = text(app.label, 18, 0xFFF6F8FB, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        nlp.leftMargin = dp(18);
        box.addView(name, nlp);

        TextView state = text(isAdded ? "已加入" : "按 OK 加入", 15, isAdded ? 0xFF3DDC97 : 0x66F6F8FB, false);
        box.addView(state);

        slot.addView(box, new FrameLayout.LayoutParams(-1, -1));

        slot.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                focusedApp = app;
                ((RingSlot) v).setRingFocused(hasFocus);
                boolean addedNow = AppStore.isAdded(ManageAppsActivity.this, app.pkg);
                box.setBackground(roundRect(hasFocus ? CARD_FOCUS : (addedNow ? CARD_ADDED : 0x00000000), dp(16)));
                box.animate().scaleX(hasFocus ? 1.02f : 1f).scaleY(hasFocus ? 1.02f : 1f)
                        .setDuration(180).start();
            }
        });
        slot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> added = AppStore.added(ManageAppsActivity.this);
                if (added.contains(app.pkg)) {
                    added.remove(app.pkg);
                    toast("已移除 " + app.label);
                } else {
                    added.add(app.pkg);
                    toast("已加入 " + app.label);
                }
                AppStore.save(ManageAppsActivity.this, added);
                fill();
            }
        });
        return slot;
    }

    private void showMenu(final AppStore.App app) {
        closeMenu();
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xB3000000);
        overlay.setClickable(true);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(18), dp(14), dp(14));
        GradientDrawable bg = roundRect(0xFF1B2430, dp(24));
        bg.setStroke(dp(1), 0x26FFFFFF);
        panel.setBackground(bg);

        TextView title = text(app.label, 19, 0xFFF6F8FB, true);
        title.setPadding(dp(14), dp(6), dp(14), dp(10));
        panel.addView(title);

        View first = addMenuItem(panel, "卸载", new Runnable() {
            public void run() { uninstall(app); }
        });
        addMenuItem(panel, "应用信息", new Runnable() {
            public void run() { details(app); }
        });
        addMenuItem(panel, "取消", new Runnable() {
            public void run() { closeMenu(); }
        });

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(360), -2);
        plp.gravity = Gravity.CENTER;
        overlay.addView(panel, plp);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        menuOverlay = overlay;
        if (first != null) first.requestFocus();
    }

    private View addMenuItem(LinearLayout panel, String label, final Runnable action) {
        TextView item = text(label, 17, 0xFFF6F8FB, false);
        item.setPadding(dp(18), dp(13), dp(18), dp(13));
        item.setBackground(roundRect(0x00000000, dp(14)));
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackground(roundRect(hasFocus ? 0xFFF6F8FB : 0x00000000, dp(14)));
                ((TextView) v).setTextColor(hasFocus ? 0xFF0B0F14 : 0xFFF6F8FB);
            }
        });
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                action.run();
            }
        });
        panel.addView(item, new LinearLayout.LayoutParams(-1, -2));
        return item;
    }

    private void closeMenu() {
        if (menuOverlay != null) {
            root.removeView(menuOverlay);
            menuOverlay = null;
        }
    }

    private void uninstall(AppStore.App app) {
        try {
            Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("这台电视不支持从这里卸载");
        }
    }

    private void details(AppStore.App app) {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + app.pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("打不开应用信息");
        }
    }

    private TextView chip(String label, View.OnClickListener click) {
        final TextView v = text(label, 15, 0xFFF6F8FB, false);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(22), dp(12), dp(22), dp(12));
        v.setBackground(roundRect(0x3DFFFFFF, dp(26)));
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean hasFocus) {
                v.setBackground(roundRect(hasFocus ? 0x66FFFFFF : 0x3DFFFFFF, dp(26)));
                v.animate().scaleX(hasFocus ? 1.06f : 1f).scaleY(hasFocus ? 1.06f : 1f)
                        .setDuration(160).start();
            }
        });
        v.setOnClickListener(click);
        return v;
    }

    private GradientDrawable roundRect(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(radius);
        g.setColor(color);
        return g;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private LinearLayout.LayoutParams margin(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
    }
}
