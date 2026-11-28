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

/** Primelis：用户自己挑的应用，焦点样式与首页卡片一致。菜单键可排序 / 移除 / 卸载。 */
public class XiaoYangActivity extends Activity {

    private static final int PER_ROW = 5;
    private static final int CARD = 0xFF141B24;
    private static final int CARD_FOCUS = 0xFF1E2A38;

    private FrameLayout root;
    private View firstFocus;
    private AppStore.App focusedApp;
    private View menuOverlay;
    private String movingPkg;   // 移动模式下的应用
    private boolean moveMode;
    private long lastKeyAt;
    private int lastKeyCode = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    @Override
    public void onBackPressed() {
        if (menuOverlay != null) { closeMenu(); return; }
        backToChooser();
    }

    /** 遥控器一次按压可能送来多条事件（重复计数 / 连发），300ms 内同一个键只算一次。 */
    private boolean repeated(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() > 0) return true;
        long now = System.currentTimeMillis();
        if (keyCode == lastKeyCode && now - lastKeyAt < 300) {
            lastKeyAt = now;
            return true;
        }
        lastKeyAt = now;
        lastKeyCode = keyCode;
        return false;
    }

    private boolean isMoveKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_BACK;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // 移动模式下只“吃掉”按键，真正的动作放到 onKeyUp：一次按压只执行一次
        if (moveMode && isMoveKey(keyCode)) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (moveMode && isMoveKey(keyCode)) {
            if (repeated(keyCode, event)) return true;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP: nudge(-PER_ROW); break;
                case KeyEvent.KEYCODE_DPAD_DOWN: nudge(PER_ROW); break;
                case KeyEvent.KEYCODE_DPAD_LEFT: nudge(-1); break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: nudge(1); break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER: endMove(true); break;
                case KeyEvent.KEYCODE_BACK: endMove(false); break;
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (repeated(keyCode, event)) return true;
            if (menuOverlay != null) closeMenu();
            else if (focusedApp != null) showMenu(focusedApp);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private void backToChooser() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    private void build() {
        firstFocus = null;
        focusedApp = null;
        menuOverlay = null;

        root = new FrameLayout(this);
        root.setBackgroundColor(0xF20B0F14);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(84), dp(56), dp(84), dp(30));

        col.addView(text("Primelis - TV", 40, 0xFFF6F8FB, true));
        col.addView(text(moveMode ? "移动中 · 方向键挪位置 · OK 确认 · 返回取消" : "YOUR APPS · YOUR ORDER · 菜单键管理",
                moveMode ? 16 : 13, moveMode ? 0xFFFFB26B : 0x8CF6F8FB, moveMode),
                margin(0, dp(8), 0, 0));

        List<String> pkgs = AppStore.added(this);
        List<AppStore.App> apps = new ArrayList<>();
        for (String p : pkgs) {
            AppStore.App a = AppStore.info(this, p);
            if (a != null) apps.add(a);
        }

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);

        LinearLayout row = null;
        int total = apps.size() + 1;
        for (int i = 0; i < total; i++) {
            if (i % PER_ROW == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(10);
                grid.addView(row, rlp);
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(216), 1f);
            row.addView(i < apps.size() ? tile(apps.get(i), apps.get(i).pkg.equals(movingPkg)) : plusTile(), tlp);
        }
        if (row != null && total % PER_ROW != 0) {
            int missing = PER_ROW - (total % PER_ROW);
            for (int i = 0; i < missing; i++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }

        ScrollView sc = new ScrollView(this);
        sc.setClipChildren(false);
        sc.addView(grid);
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(chip("返回", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                backToChooser();
            }
        }));

        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(-2, -2);
        tLp.gravity = Gravity.BOTTOM | Gravity.END;
        tLp.setMargins(0, 0, dp(84), dp(44));
        root.addView(tools, tLp);

        setContentView(root);
        if (firstFocus != null) firstFocus.requestFocus();
    }

    private View tile(final AppStore.App app, final boolean moving) {
        RingSlot slot = new RingSlot(this, dp(22), dp(2), 1.04f, dp(5));
        slot.setPadding(dp(12), dp(12), dp(12), dp(12));

        final FrameLayout box = new FrameLayout(this);
        final int movingColor = 0xFF3A2A18;
        box.setBackground(roundRect(moving ? movingColor : CARD, dp(22)));
        box.setPadding(dp(10), dp(16), dp(10), dp(12));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView icon = new ImageView(this);
        if (app.icon != null) icon.setImageDrawable(app.icon);
        inner.addView(icon, new LinearLayout.LayoutParams(dp(68), dp(68)));

        TextView name = text(app.label, 15, 0xFFF6F8FB, false);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = dp(12);
        inner.addView(name, nlp);

        box.addView(inner, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        slot.addView(box, new FrameLayout.LayoutParams(-1, -1));

        if (moving || (firstFocus == null && !moveMode)) firstFocus = slot;
        slot.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                ((RingSlot) v).setRingFocused(hasFocus);
                box.setBackground(roundRect(hasFocus ? CARD_FOCUS : (moving ? movingColor : CARD), dp(22)));
                box.animate().scaleX(hasFocus ? 1.04f : 1f).scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(180).start();
                if (hasFocus) focusedApp = app;
            }
        });
        slot.setClickable(!moveMode);
        if (!moveMode) slot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = AppStore.launchIntent(XiaoYangActivity.this, app.pkg);
                if (i == null) { toast("打不开 " + app.label); return; }
                try {
                    startActivity(i);
                } catch (Exception e) {
                    toast("打不开 " + app.label);
                }
            }
        });
        return slot;
    }

    /** 网格末尾的“+”磁贴：进管理页添加应用。 */
    private View plusTile() {
        RingSlot slot = new RingSlot(this, dp(22), dp(2), 1.04f, dp(5));
        slot.setPadding(dp(12), dp(12), dp(12), dp(12));

        final FrameLayout box = new FrameLayout(this);
        GradientDrawable dashed = roundRect(0x1FFFFFFF, dp(22));
        dashed.setStroke(dp(2), 0x4DFFFFFF, dp(8), dp(8));
        box.setBackground(dashed);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);

        TextView plus = text("+", 54, 0xB3F6F8FB, false);
        plus.setGravity(Gravity.CENTER);
        inner.addView(plus, new LinearLayout.LayoutParams(-1, -2));

        TextView hint = text("添加应用", 14, 0x99F6F8FB, false);
        hint.setGravity(Gravity.CENTER);
        inner.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        box.addView(inner, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        slot.addView(box, new FrameLayout.LayoutParams(-1, -1));

        if (firstFocus == null) firstFocus = slot;
        slot.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                ((RingSlot) v).setRingFocused(hasFocus);
                GradientDrawable g = roundRect(hasFocus ? 0x33FFFFFF : 0x1FFFFFFF, dp(22));
                g.setStroke(dp(2), hasFocus ? 0x8CFFFFFF : 0x4DFFFFFF, dp(8), dp(8));
                box.setBackground(g);
                box.animate().scaleX(hasFocus ? 1.04f : 1f).scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(180).start();
                if (hasFocus) focusedApp = null;
            }
        });
        slot.setClickable(!moveMode);
        if (!moveMode) slot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(XiaoYangActivity.this, ManageAppsActivity.class));
            }
        });
        return slot;
    }

    // ---------- 磁贴菜单 ----------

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

        View firstItem = addMenuItem(panel, "移动", new Runnable() {
            public void run() { startMove(app); }
        });
        addMenuItem(panel, "移除", new Runnable() {
            public void run() { remove(app); }
        });
        addMenuItem(panel, "卸载", new Runnable() {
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
        if (firstItem != null) firstItem.requestFocus();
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

    private void startMove(AppStore.App app) {
        movingPkg = app.pkg;
        moveMode = true;
        build();
        toast("方向键挪位置 · OK 确认");
    }

    private void endMove(boolean save) {
        moveMode = false;
        movingPkg = null;
        build();
        toast(save ? "顺序已保存" : "已取消");
    }

    private void nudge(int delta) {
        List<String> added = AppStore.added(this);
        int i = added.indexOf(movingPkg);
        if (i < 0) { endMove(false); return; }
        int j = i + delta;
        if (j < 0 || j >= added.size()) return;
        java.util.Collections.swap(added, i, j);
        AppStore.save(this, added);
        build();
    }

    private void closeMenu() {
        if (menuOverlay != null) {
            root.removeView(menuOverlay);
            menuOverlay = null;
        }
    }

    private void move(AppStore.App app, int delta) {
        List<String> added = AppStore.added(this);
        int i = added.indexOf(app.pkg);
        if (i < 0) { toast("它已经不在列表里了"); return; }
        int j = i + delta;
        if (j < 0 || j >= added.size()) return;
        java.util.Collections.swap(added, i, j);
        AppStore.save(this, added);
        build();
        toast(delta < 0 ? "已上移" : "已下移");
    }

    private void remove(AppStore.App app) {
        List<String> added = AppStore.added(this);
        added.remove(app.pkg);
        AppStore.save(this, added);
        build();
        toast("已移除 " + app.label);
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
        t.setShadowLayer(dp(8), 0, dp(1.5f), 0xB3000000);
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
