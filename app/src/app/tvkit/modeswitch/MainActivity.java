package app.tvkit.modeswitch;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.TextureView;
import android.view.Surface;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * 开机入口 / 模式选择器 —— Apple TV 风格，支持自定义背景图。
 *
 * TCL 固件的 boot_app_componentname 属于私有系统设置，只有系统 UID 能写；所以本应用
 * 自己当开机目标：开机先问「看什么」，记住上次选择，下次开机倒计时自动进入。
 * 开机目标：run-boot.cmd -TvIp <电视IP> -Target modeswitch
 */
public class MainActivity extends Activity {

    private static final String PREF = "modeswitch";
    private static final String KEY_DEFAULT = "default_mode";

    private static final String MODE_ASK = "ask";
    private static final String MODE_AERIAL = "aerial";
    private static final String MODE_SWIFTTV = "swifttv";

    private static final String AERIAL = "app.orchard.tv/.MainActivity";
    private static final String SWIFTTV = "app.swifttv.player/.MainActivity";
    private static final String TCL = "com.tcl.cyberui/.MainActivity";

    private static final int INK = 0xFFF6F8FB;
    private static final int INK_DIM = 0x99F6F8FB;
    private static final int INK_FAINT = 0x66F6F8FB;

    private static final int REQ_PICK = 1001;
    private static final int REQ_PERM = 1002;
    private static final int COUNTDOWN_SECONDS = 5;

    private final Handler handler = new Handler();
    private TextView status;
    private TextView clock;
    private int remain;
    private String autoMode;
    private boolean autoFired;
    private boolean guardDeadHinted;
    private boolean launchingOther;
    private boolean retryingReturn;
    private boolean screenOff;
    private final android.content.BroadcastReceiver screenReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent i) {
            String a = i == null ? "" : i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                screenOff = true;
                retryingReturn = false;
                if (handler != null) handler.removeCallbacks(returnStep);
            } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                screenOff = false;
            }
        }
    };
    private int returnTries;
    private long lastSelfReturnAt;
    private boolean focusInitialized;
    private TextureView videoSurface;
    private MediaPlayer videoPlayer;
    private View firstCard;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            if (clock != null) {
                clock.setText(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date()));
            }
            handler.postDelayed(this, 20000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            android.content.IntentFilter sf = new android.content.IntentFilter();
            sf.addAction(Intent.ACTION_SCREEN_OFF);
            sf.addAction(Intent.ACTION_SCREEN_ON);
            registerReceiver(screenReceiver, sf);
        } catch (Exception ignored) { }
        askStoragePermission();
        Builtins.warmUp(this);
        ensureGuardEnabled();
        GuardForegroundService.start(this);
        buildUi();
        applyBackgroundFromIntent(getIntent());
        applyDefaultModeFromIntent(getIntent());
    }

    private void buildUi() {
        boolean videoMode = "video".equals(prefs().getString(KEY_BG_TYPE, "image")) && videoFile().exists();
        Bitmap wall = videoMode ? null : loadWallpaper();

        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        if (!startVideoBackground(root)) {
            root.addView(new PhotoBackground(this, wall), new FrameLayout.LayoutParams(-1, -1));
        }

        LinearLayout col = new LinearLayout(this);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(96), 0, dp(96), 0);

        clock = text(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date()), 52, INK, false);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setLetterSpacing(0.01f);
        col.addView(clock);

        col.addView(text(new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(new Date()),
                15, INK_FAINT, false), margin(0, dp(2), 0, 0));

        TextView title = text("看什么？", 44, INK, true);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        col.addView(title, margin(0, dp(36), 0, 0));

        status = text("", 17, INK_DIM, false);
        col.addView(status, margin(0, dp(8), 0, dp(28)));

        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setClipChildren(false);
        firstCard = card(wall, 0xFF3DDC97, iconPlay(), "直播 · 央视 / 卫视",
                "SwiftTV · 遥控器上下换台", MODE_SWIFTTV);
        View desk = card(wall, 0xFF4C7DFF, iconGrid(), "Primelis - TV",
                "你的应用 · 自己排序", MODE_AERIAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(282), 1f);
        lp.rightMargin = dp(24);
        cards.addView(firstCard, lp);
        cards.addView(desk, new LinearLayout.LayoutParams(0, dp(282), 1f));
        col.addView(cards);

        LinearLayout segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        segRow.setGravity(Gravity.CENTER_VERTICAL);
        segRow.setClipChildren(false);
        segRow.setClipToPadding(false);
        segRow.addView(text("开机默认", 15, 0x66F6F8FB, false), margin(0, 0, dp(20), 0));
        segRow.addView(segmented());
        col.addView(segRow, margin(0, dp(34), 0, 0));

        col.addView(text("按任意键停留 · 设了默认则倒计时结束自动进入", 13, 0x40F6F8FB, false),
                margin(0, dp(24), 0, 0));

        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(-1, -2);
        colLp.gravity = Gravity.CENTER_VERTICAL;
        root.addView(col, colLp);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(ghost("更换背景", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickWallpaper();
            }
        }));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.leftMargin = dp(10);
        tools.addView(ghost("默认背景", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetWallpaper();
            }
        }), gap);
        tools.addView(ghost("系统桌面", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openStockLauncher();
            }
        }), gap);
        tools.addView(ghost("守护状态", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showGuardStatus();
            }
        }), gap);
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(-2, -2);
        tLp.gravity = Gravity.BOTTOM | Gravity.END;
        tLp.setMargins(0, 0, dp(84), dp(52));
        root.addView(tools, tLp);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        launchingOther = false;
        retryingReturn = false;
        handler.removeCallbacks(returnStep);
        resumeVideo();
        handler.post(clockTick);
        scheduleAuto();
        if (!focusInitialized && firstCard != null) {
            focusInitialized = true;
            firstCard.post(new Runnable() {
                @Override
                public void run() {
                    firstCard.requestFocus();
                }
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        pauseVideo();
        handler.removeCallbacksAndMessages(null);
        startReturnRetry();
    }
    /** 被压到后台时（多半是按了主页键）：连续几次把自己拉回前台，回到前台就停。 */
    private void startReturnRetry() {
        if (launchingOther) return;
        if (System.currentTimeMillis() < prefs().getLong("allow_until", 0L)) return;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return;
        } catch (Exception ignored) { }
        retryingReturn = true;
        returnTries = 0;
        handler.post(returnStep);
    }

    private final Runnable returnStep = new Runnable() {
        @Override
        public void run() {
            if (!retryingReturn) return;
            if (returnTries++ >= 20) { retryingReturn = false; return; }
            try {
                // 先把任务挪到最前（比 startActivity 更直接），再补一个 startActivity
                android.app.ActivityManager am =
                        (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
                if (am != null) am.moveTaskToFront(getTaskId(), 0);
            } catch (Exception ignored) { }
            try {
                Intent self = new Intent(MainActivity.this, MainActivity.class);
                self.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(self);
            } catch (Exception ignored) { }
            handler.postDelayed(this, 350);
        }
    };
    @Override
    protected void onUserLeaveHint() {
        // 按主页键会先走这里（比 onStop 早），尽快把自己拉回来
        super.onUserLeaveHint();
        if (launchingOther) return;
        if (System.currentTimeMillis() < prefs().getLong("allow_until", 0L)) return;
        final Intent self = new Intent(this, MainActivity.class);
        self.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try { startActivity(self); } catch (Exception ignored) { }
            }
        }, 120);
    }
    @Override
    protected void onStop() {
        super.onStop();
        boolean allowStock = System.currentTimeMillis() < prefs().getLong("allow_until", 0L);
        if (launchingOther || allowStock || isFinishing()) return;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return;
        } catch (Exception ignored) { }
        long now = SystemClock.elapsedRealtime();
        if (now - lastSelfReturnAt < 400) return;
        lastSelfReturnAt = now;
        final Intent self = new Intent(this, MainActivity.class);
        self.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try { startActivity(self); } catch (Exception ignored) { }
            }
        }, 250);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // 选择页按菜单键 = 更换背景（遥控器上比挪到右下角按钮快）
        if (event.getAction() == KeyEvent.ACTION_UP && event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
            pickWallpaper();
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && autoMode != null && !autoFired) {
            autoMode = null;
            handler.removeCallbacksAndMessages(null);
            if (status != null) status.setText("已暂停自动进入 · 请选择");
        }
        return super.dispatchKeyEvent(event);
    }

    // ---------- 背景图 ----------

    private static final String KEY_BG_TYPE = "bg_type";

    /**
     * 支持从 ADB 直接设置背景，不用遥控器：
     *   adb shell am start -n app.tvkit.modeswitch/.MainActivity --es bg_video /sdcard/Pictures/x.mp4
     *   adb shell am start -n app.tvkit.modeswitch/.MainActivity --es bg_image /sdcard/Pictures/x.jpg
     */
    /**
     * 支持从 ADB 设置开机默认：
     *   adb shell am start -n app.tvkit.modeswitch/.MainActivity --es default_mode ask|aerial|swifttv
     */
    private void applyDefaultModeFromIntent(Intent intent) {
        if (intent == null) return;
        String mode = intent.getStringExtra("default_mode");
        if (mode == null) return;
        if (!MODE_ASK.equals(mode) && !MODE_AERIAL.equals(mode) && !MODE_SWIFTTV.equals(mode)) return;
        prefs().edit().putString(KEY_DEFAULT, mode).apply();
        intent.removeExtra("default_mode");
        setIntent(intent);
        toast("开机默认：" + name(mode));
        buildUi();
    }

    /** 抽首帧存成海报，开机先显示它，避免黑屏等解码。 */
    private void savePoster(File video) {
        try {
            android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
            r.setDataSource(video.getAbsolutePath());
            Bitmap b = r.getFrameAtTime(500000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            r.release();
            if (b == null) return;
            int w = 1280;
            int h = Math.max(1, Math.round(b.getHeight() * (w / (float) b.getWidth())));
            Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
            FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "wallpaper_poster.jpg"));
            s.compress(Bitmap.CompressFormat.JPEG, 88, out);
            out.close();
            if (s != b) s.recycle();
            b.recycle();
        } catch (Exception ignored) { }
    }

    private void applyBackgroundFromIntent(Intent intent) {
        if (intent == null) return;
        boolean video = intent.hasExtra("bg_video");
        String path = video ? intent.getStringExtra("bg_video") : intent.getStringExtra("bg_image");
        if (path == null || path.isEmpty()) return;
        File src = new File(path);
        if (!src.exists()) {
            toast("找不到文件：" + path);
            return;
        }
        try {
            File dst = new File(getFilesDir(), video ? "wallpaper.mp4" : "wallpaper.jpg");
            java.io.FileInputStream in = new java.io.FileInputStream(src);
            java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            out.close();
            // 另一种类型清掉，避免两套背景打架
            new File(getFilesDir(), video ? "wallpaper.jpg" : "wallpaper.mp4").delete();
            if (video) savePoster(dst);
            prefs().edit().putString(KEY_BG_TYPE, video ? "video" : "image").apply();
            toast(video ? "动态背景已设置" : "背景已设置");
            // 必须把 intent 里的参数清掉，否则 recreate() 会重新触发本方法 → 无限重建（黑屏）
            intent.removeExtra("bg_video");
            intent.removeExtra("bg_image");
            setIntent(intent);
            buildUi();
        } catch (Exception e) {
            toast("设置失败：" + e.getClass().getSimpleName());
        }
    }


    private File videoFile() {
        return new File(getFilesDir(), "wallpaper.mp4");
    }

    /** 有视频就用 TextureView 铺满（等比裁切）+ 蒙版层；返回是否启用。 */
    private boolean startVideoBackground(FrameLayout root) {
        if (!"video".equals(prefs().getString(KEY_BG_TYPE, "image"))) return false;
        File f = videoFile();
        if (!f.exists()) return false;
        try {
            File poster = new File(getFilesDir(), "wallpaper_poster.jpg");
            if (poster.exists()) {
                ImageView pv = new ImageView(this);
                pv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pv.setImageBitmap(BitmapFactory.decodeFile(poster.getAbsolutePath()));
                root.addView(pv, new FrameLayout.LayoutParams(-1, -1));
            }
            videoSurface = new TextureView(this);
            root.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1));
            root.addView(new ScrimOverlay(this), new FrameLayout.LayoutParams(-1, -1));
            videoSurface.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) {
                    // 界面先出来，再启动解码器（开机时能明显快一截）
                    videoSurface.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            playVideo();
                        }
                    }, 600);
                }

                @Override
                public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) { }

                @Override
                public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) {
                    releaseVideo();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) { }
            });
            return true;
        } catch (Exception e) {
            videoSurface = null;
            return false;
        }
    }

    private void playVideo() {
        File f = videoFile();
        if (f == null || !f.exists() || videoSurface == null) return;
        try {
            releaseVideo();
            videoPlayer = new MediaPlayer();
            videoPlayer.setDataSource(f.getAbsolutePath());
            videoPlayer.setSurface(new Surface(videoSurface.getSurfaceTexture()));
            videoPlayer.setLooping(true);
            videoPlayer.setVolume(0f, 0f);
            videoPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    fitVideo(videoSurface, mp.getVideoWidth(), mp.getVideoHeight());
                    mp.start();
                }
            });
            videoPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    releaseVideo();
                    return true;
                }
            });
            videoPlayer.prepareAsync();
        } catch (Exception e) {
            releaseVideo();
        }
    }

    private void pauseVideo() {
        try {
            if (videoPlayer != null && videoPlayer.isPlaying()) videoPlayer.pause();
        } catch (Exception ignored) { }
    }

    private void resumeVideo() {
        try {
            if (videoPlayer != null) videoPlayer.start();
        } catch (Exception ignored) { }
    }

    private void releaseVideo() {
        try {
            if (videoPlayer != null) {
                videoPlayer.stop();
                videoPlayer.release();
            }
        } catch (Exception ignored) {
        } finally {
            videoPlayer = null;
        }
    }

    /** 等比放大到铺满屏幕（居中裁切）。 */
    private void fitVideo(View vv, int vw, int vh) {
        if (vw <= 0 || vh <= 0) return;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float scale = Math.max((float) dm.widthPixels / vw, (float) dm.heightPixels / vh);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.round(vw * scale), Math.round(vh * scale));
        lp.gravity = Gravity.CENTER;
        vv.setLayoutParams(lp);
    }
    private File wallpaperFile() {
        return new File(getFilesDir(), "wallpaper.jpg");
    }

    private Bitmap loadWallpaper() {
        File f = wallpaperFile();
        if (!f.exists()) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 1600) sample *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), d);
        } catch (Exception e) {
            return null;
        }
    }

    /** 去 TCL 桌面，并让守护在 10 分钟内不要把我们拉回来。 */
    /**
     * 每次装新版本，系统会把无障碍服务从 enabled_accessibility_services 里删掉。
     * 有 WRITE_SECURE_SETTINGS（用 adb 授过一次）时自己加回去；没有就安静跳过。
     */
    /**
     * 每次装新版本，系统会把无障碍服务从启用列表里删掉、并标记成 crashed；
     * crashed 状态下 AMS 不会自动重绑，只有重启能清。
     * 这里做三件事：① 组件停用再启用（尝试清掉 crashed）② 把服务写回启用列表
     * ③ accessibility_enabled 关一下再开，逼系统重新扫描。
     */
    /** 守护死了（装新版/被系统杀）就做一次修复；活着什么都不动，避免把好状态弄坏。 */
    /** 守护死了（装新版/被系统杀）就后台修一次；活着什么都不动，避免把好状态弄坏。 */
    /** 重装后系统会收回存储权限，图库就只剩内置主题；没有就主动要一次。 */
    private void askStoragePermission() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) return;   // 13+ 用媒体权限，暂不处理
            if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1002);
            }
        } catch (Throwable ignored) { }
    }
    private void ensureGuardEnabled() {
        try {
            if (BootGuardService.alive) return;
            if (!guardDeadHinted) {
                guardDeadHinted = true;
                toast("守护未运行：重启电视即可恢复（约 10 秒）");
            }
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        BootGuardService.repair(MainActivity.this);
                        android.util.Log.e("PrimelisRepair", "repair done, alive=" + BootGuardService.alive);
                    } catch (Throwable t) {
                        android.util.Log.e("PrimelisRepair", "repair failed: " + t);
                    }
                }
            }).start();
        } catch (Throwable ignored) { }
    }
    private void openStockLauncher() {
        getSharedPreferences("guard", MODE_PRIVATE).edit()
                .putLong("allow_until", System.currentTimeMillis() + 10 * 60 * 1000L).apply();
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("没有可用的系统桌面");
        }
    }
    /** 显示守护是否在跑。这台 TCL 没有无障碍设置页，失效时只能重启电视恢复。 */
    private void showGuardStatus() {
        if (BootGuardService.alive) {
            toast("守护运行中：开机/主页键都会回到这里");
        } else {
            toast("守护已停止：重启电视即可恢复（约 10 秒）");
        }
    }
    private void pickWallpaper() {
        // 电视固件基本没有系统文档选择器，直接用内置图库（PickerActivity）
        launchingOther = true;   // 自己开的子页面，别当成"被切走"
        try {
            startActivityForResult(new Intent(this, PickerActivity.class), REQ_PICK);
        } catch (Exception e) {
            if (!useNewestLocalImage()) {
                toast("没有可用图片：用电脑 adb push 图片到 /sdcard/Pictures/");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) recreate();
    }

    private void saveWallpaper(Bitmap bmp) {
        if (bmp == null) {
            toast("这张图读不出来");
            return;
        }
        try (FileOutputStream out = new FileOutputStream(wallpaperFile())) {
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
        } catch (Exception e) {
            toast("保存失败");
            return;
        }
        bmp.recycle();
        toast("背景已更新");
        recreate();
    }

    private void resetWallpaper() {
        File vid = videoFile();
        if (vid.exists()) vid.delete();
        prefs().edit().remove(KEY_BG_TYPE).apply();
        File f = wallpaperFile();
        if (f.exists() && f.delete()) {
            toast("已恢复默认背景");
            recreate();
        } else {
            toast("当前就是默认背景");
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERM) useNewestLocalImage();
    }

    /** 电视上通常没有文档选择器：退化到「最近一张本地图片」。 */
    private boolean useNewestLocalImage() {
        if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
            return true;
        }
        String[] dirs = {"/sdcard/Pictures", "/sdcard/DCIM/Camera", "/sdcard/Download", "/sdcard/Movies"};
        File newest = null;
        for (String d : dirs) {
            File[] files = new File(d).listFiles();
            if (files == null) continue;
            Arrays.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (File f : files) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (!n.endsWith(".jpg") && !n.endsWith(".jpeg") && !n.endsWith(".png")) continue;
                if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
                break;
            }
        }
        if (newest == null) return false;
        Bitmap bmp = BitmapFactory.decodeFile(newest.getAbsolutePath());
        if (bmp == null) return false;
        saveWallpaper(bmp);
        return true;
    }

    // ---------- 倒计时 ----------

    private void scheduleAuto() {
        String def = prefs().getString(KEY_DEFAULT, MODE_ASK);
        autoFired = false;
        handler.removeCallbacks(autoTick);
        if (MODE_ASK.equals(def)) {
            autoMode = null;
            if (status != null) status.setText("没有设置默认 · 请选择");
            return;
        }
        autoMode = def;
        remain = COUNTDOWN_SECONDS;
        handler.post(autoTick);
    }

    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            if (autoMode == null) return;
            if (remain <= 0) {
                autoFired = true;
                launch(autoMode);
                return;
            }
            if (status != null) status.setText(remain + " 秒后进入「" + name(autoMode) + "」");
            remain--;
            handler.postDelayed(this, 1000);
        }
    };

    // ---------- 组件 ----------

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        // 蒙版变薄后靠投影保可读性
        v.setShadowLayer(dpf(8), 0, dpf(1.5f), 0xB3000000);
        return v;
    }

    private LinearLayout.LayoutParams margin(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private View card(Bitmap wall, int accent, View icon, String title, String subtitle, final String mode) {
        // 两层：外层 slot 只负责画焦点框（不随卡片缩放），内层 cardBox 才是会放大的卡片
        final RingSlot slot = new RingSlot(this, dp(30), dp(2), 1.03f, dp(6));
        slot.setFocusable(true);
        slot.setFocusableInTouchMode(true);
        slot.setClipChildren(false);
        slot.setPadding(dp(18), dp(18), dp(18), dp(18));


        final FrameLayout cardBox = new FrameLayout(this);
        cardBox.setClipChildren(false);
        final CardSurface surface = new CardSurface(this, null, accent, dp(30));
        cardBox.addView(surface, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(34), dp(28), dp(34), dp(28));
        content.addView(icon, new LinearLayout.LayoutParams(dp(50), dp(50)));
        content.addView(text(title, 25, INK, true), margin(0, dp(20), 0, 0));
        content.addView(text(subtitle, 15, 0x8CF6F8FB, false), margin(0, dp(7), 0, 0));
        cardBox.addView(content, new FrameLayout.LayoutParams(-1, -1));

        slot.addView(cardBox, new FrameLayout.LayoutParams(-1, -1));

        slot.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                slot.setRingFocused(hasFocus);
                surface.setFocused(hasFocus);
                // 只放大内层：它始终在框里面，所以圆角永远不会被框切到
                cardBox.animate().scaleX(hasFocus ? 1.03f : 1f).scaleY(hasFocus ? 1.03f : 1f)
                        .setDuration(180).start();
            }
        });
        slot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launch(mode);
            }
        });
        return slot;
    }
    private TextView ghost(String label, View.OnClickListener click) {
        TextView v = text(label, 14, INK_DIM, false);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(18), dp(10), dp(18), dp(10));
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        v.setBackground(ghostBackground(false));
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean hasFocus) {
                view.setBackground(ghostBackground(hasFocus));
                view.animate().scaleX(hasFocus ? 1.06f : 1f).scaleY(hasFocus ? 1.06f : 1f)
                        .setDuration(140).start();
            }
        });
        v.setOnClickListener(click);
        return v;
    }

    private Drawable ghostBackground(boolean focused) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(dp(20));
        d.setColor(focused ? 0x66FFFFFF : 0x3DFFFFFF);
        return d;
    }

    private LinearLayout segmented() {
        final LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        int p = dp(7);
        bar.setPadding(p, p, p, p);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(23));
        bg.setColor(0x33FFFFFF);
        bar.setBackground(bg);

        String[] labels = {"每次询问", "长辈", "年轻人"};
        String[] modes = {MODE_ASK, MODE_SWIFTTV, MODE_AERIAL};
        String current = prefs().getString(KEY_DEFAULT, MODE_ASK);
        for (int i = 0; i < labels.length; i++) {
            final String mode = modes[i];
            final boolean selected = current.equals(mode);
            final TextView item = text(labels[i], 16, selected ? 0xFF0B0F14 : INK_DIM, false);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(32), dp(14), dp(32), dp(14));
            item.setFocusable(true);
            item.setFocusableInTouchMode(true);
            item.setBackground(segmentBackground(selected, false));
            item.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    boolean sel = prefs().getString(KEY_DEFAULT, MODE_ASK).equals(mode);
                    v.setBackground(segmentBackground(sel, hasFocus));
                    v.animate().scaleX(hasFocus ? 1.075f : 1f).scaleY(hasFocus ? 1.075f : 1f)
                            .setDuration(130).start();
                }
            });
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs().edit().putString(KEY_DEFAULT, mode).apply();
                    rebuildSegments(bar);
                    scheduleAuto();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) lp.leftMargin = dp(4);
            bar.addView(item, lp);
        }
        return bar;
    }

    private Drawable segmentBackground(boolean selected, boolean focused) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(dp(18));
        if (selected) d.setColor(0xFFF6F8FB);
        else if (focused) d.setColor(0x33FFFFFF);
        else d.setColor(Color.TRANSPARENT);
        return d;
    }

    private void rebuildSegments(LinearLayout bar) {
        String current = prefs().getString(KEY_DEFAULT, MODE_ASK);
        String[] modes = {MODE_ASK, MODE_SWIFTTV, MODE_AERIAL};
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (!(child instanceof TextView)) continue;
            boolean selected = current.equals(modes[i]);
            ((TextView) child).setTextColor(selected ? 0xFF0B0F14 : INK_DIM);
            child.setBackground(segmentBackground(selected, child.hasFocus()));
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private int dpf(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    // ---------- 图标 ----------

    private View iconPlay() {
        return new IconView(this, true);
    }

    private View iconGrid() {
        return new IconView(this, false);
    }

    private static class IconView extends View {
        private final boolean play;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();

        IconView(android.content.Context c, boolean play) {
            super(c);
            this.play = play;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x26FFFFFF);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, w * 0.30f, h * 0.30f, paint);

            paint.setColor(0xFFF6F8FB);
            if (play) {
                float cx = w * 0.53f, cy = h * 0.5f, r = w * 0.18f;
                path.reset();
                path.moveTo(cx - r * 0.72f, cy - r);
                path.lineTo(cx + r, cy);
                path.lineTo(cx - r * 0.72f, cy + r);
                path.close();
                canvas.drawPath(path, paint);
            } else {
                float gap = w * 0.14f;
                float cell = (w - gap * 3) / 2f;
                for (int i = 0; i < 2; i++) {
                    for (int j = 0; j < 2; j++) {
                        rect.set(gap + i * (cell + gap), gap + j * (cell + gap),
                                gap + i * (cell + gap) + cell, gap + j * (cell + gap) + cell);
                        canvas.drawRoundRect(rect, cell * 0.3f, cell * 0.3f, paint);
                    }
                }
            }
        }
    }

    // ---------- 背景与卡片材质 ----------

    /** 轻微提饱和度，照片当背景时不容易发灰。 */
    private static ColorMatrix saturation(float s) {
        return new ColorMatrix(new float[]{
                0.213f + 0.787f * s, 0.715f - 0.715f * s, 0.072f - 0.072f * s, 0, 0,
                0.213f - 0.213f * s, 0.715f + 0.285f * s, 0.072f - 0.072f * s, 0, 0,
                0.213f - 0.213f * s, 0.715f - 0.715f * s, 0.072f + 0.928f * s, 0, 0,
                0, 0, 0, 1, 0
        });
    }

    /** 视频背景上的压暗层（与静态图那套完全一致）。 */
    private static class ScrimOverlay extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ScrimOverlay(android.content.Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            canvas.drawColor(0x3D0A0D11);
            paint.setShader(new LinearGradient(0, 0, w * 0.66f, 0, 0xA6000000, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(new LinearGradient(0, h * 0.58f, 0, h, 0x00000000, 0x800A0D11, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
    }
    /** 整屏背景：有图就画图（压暗 + 底部渐深），没图就用环境光渐变。 */
    private static class PhotoBackground extends View {
        private final Bitmap bmp;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrim = new Paint(Paint.ANTI_ALIAS_FLAG);

        PhotoBackground(android.content.Context c, Bitmap bmp) {
            super(c);
            this.bmp = bmp;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (bmp != null) {
                Matrix m = new Matrix();
                float scale = Math.max(w / bmp.getWidth(), h / bmp.getHeight());
                m.setScale(scale, scale);
                m.postTranslate((w - bmp.getWidth() * scale) / 2f, (h - bmp.getHeight() * scale) / 2f);
                BitmapShader shader = new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shader.setLocalMatrix(m);
                paint.setShader(shader);
                paint.setColorFilter(new ColorMatrixColorFilter(saturation(1.12f)));
                canvas.drawRect(0, 0, w, h, paint);
                paint.setColorFilter(null);
                paint.setShader(null);
                // 整体只压 24%，让壁纸保持通透
                canvas.drawColor(0x3D0A0D11);
                // 左侧到中间渐隐的一层，只给标题/时钟垫底
                scrim.setShader(new LinearGradient(0, 0, w * 0.66f, 0, 0xA6000000, 0x00000000, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, scrim);
                // 底部渐深，保证底栏文字可读
                scrim.setShader(new LinearGradient(0, h * 0.58f, 0, h, 0x00000000, 0x800A0D11, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, scrim);
                scrim.setShader(null);
            } else {
                paint.setShader(new LinearGradient(0, 0, 0, h, 0xFF090C10, 0xFF151D26, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, paint);
                paint.setShader(null);
                scrim.setShader(new RadialGradient(w * 0.18f, h * 0.12f, w * 0.6f,
                        new int[]{0x1C3DDC97, 0x003DDC97}, null, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, scrim);
                scrim.setShader(new RadialGradient(w * 0.95f, h * 0.95f, w * 0.65f,
                        new int[]{0x1A4C7DFF, 0x004C7DFF}, null, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, scrim);
                scrim.setShader(null);
            }
        }
    }


    /**
     * 外层"框"：与放大后的卡片同心，四边缝宽一致。
     *
     * 卡片是等比缩放的，但宽高不等，所以 X/Y 两个方向"长大"的量不一样：
     *   gx = 卡片宽 × (scale-1) / 2，gy = 卡片高 × (scale-1) / 2
     * 框必须按这两个方向分别内缩，否则上下缝会比左右宽（之前的 bug）。
     */
    /** 卡片本体：圆角照片 + 主题色薄涂 + 焦点提亮。 */
    private static class CardSurface extends View {
        private final Bitmap bmp;
        private final int accent;
        private final float radius;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private float focus;
        private ValueAnimator animator;

        CardSurface(android.content.Context c, Bitmap bmp, int accent, float radius) {
            super(c);
            this.bmp = bmp;
            this.accent = accent;
            this.radius = radius;
        }

        void setFocused(boolean focused) {
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(focus, focused ? 1f : 0f);
            animator.setDuration(180);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    focus = (float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            box.set(0, 0, getWidth(), getHeight());
            float r = radius;
            paint.setStyle(Paint.Style.FILL);

            if (bmp != null) {   // 不透明底色只在"贴图卡片"时画；纯玻璃卡片不画底
                paint.setShader(null);
                paint.setColor(0xFF11161C);
                canvas.drawRoundRect(box, r, r, paint);
            }

            if (bmp != null) {
                Matrix m = new Matrix();
                float scale = Math.max(box.width() / bmp.getWidth(), box.height() / bmp.getHeight());
                m.setScale(scale, scale);
                m.postTranslate((box.width() - bmp.getWidth() * scale) / 2f,
                        (box.height() - bmp.getHeight() * scale) / 2f);
                BitmapShader shader = new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shader.setLocalMatrix(m);
                paint.setShader(shader);
                canvas.drawRoundRect(box, r, r, paint);
                paint.setShader(null);

                paint.setColor(0x8C0B0F14);
                canvas.drawRoundRect(box, r, r, paint);

                paint.setShader(new LinearGradient(0, 0, box.width(), box.height(),
                        withAlpha(accent, 0x33), withAlpha(accent, 0x0A), Shader.TileMode.CLAMP));
                canvas.drawRoundRect(box, r, r, paint);
                paint.setShader(null);
            } else {
                // 45% 透明（=55% 不透明度）：视频透上来，但文字背景不会被画面冲淡。
                paint.setColor(0x8C0B0F14);
                canvas.drawRoundRect(box, r, r, paint);

                // 描边只在“没聚焦”时画：聚焦时外层 RingSlot 已经有环，避免出现两个框。
                if (focus < 0.5f) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.5f * getResources().getDisplayMetrics().density);
                    paint.setColor(0x2EFFFFFF);
                    canvas.drawRoundRect(box, r, r, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }

            if (focus > 0f) {
                paint.setColor(withAlpha(0xFFFFFFFF, (int) (0x1A * focus)));
                canvas.drawRoundRect(box, r, r, paint);
            }
        }

        private static int withAlpha(int color, int a) {
            return (color & 0x00FFFFFF) | (a << 24);
        }
    }
    // ---------- 逻辑 ----------

    private SharedPreferences prefs() {
        return getSharedPreferences(PREF, MODE_PRIVATE);
    }

    private String name(String mode) {
        if (MODE_AERIAL.equals(mode)) return "Primelis - TV";
        if (MODE_SWIFTTV.equals(mode)) return "直播";
        return "每次询问";
    }

    private void launch(String mode) {
        launchingOther = true;
        if (MODE_AERIAL.equals(mode)) {
            launchingOther = true;
            startActivity(new Intent(this, XiaoYangActivity.class));
            return;
        }
        String component = MODE_SWIFTTV.equals(mode) ? SWIFTTV : TCL;
        String pkg = component.substring(0, component.indexOf('/'));

        try {
            getPackageManager().getPackageInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            toast("没装 " + pkg + "，请先安装");
            return;
        }

        String cls = component.substring(component.indexOf('/') + 1);
        if (cls.startsWith(".")) cls = pkg + cls;
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(new ComponentName(pkg, cls));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            finish();
        } catch (Exception e) {
            toast("打不开：" + e.getClass().getSimpleName());
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
