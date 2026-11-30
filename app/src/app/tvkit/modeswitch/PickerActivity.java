package app.tvkit.modeswitch;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 内置"主题库"：上面一排动态主题（视频），下面静态背景（图片）。
 *
 * 画法说明：圆角一律用 drawRoundRect + BitmapShader，不用 clipPath / clipToOutline。
 * （clipPath 在硬件加速下不保证生效；clipToOutline 会把子层的焦点环裁掉半边。）
 */
public class PickerActivity extends Activity {

    /** 动态主题优先从这里找，用户把视频丢进电视的「电影」目录即可。 */
    private static final String[] VIDEO_DIRS = {
            "/sdcard/Movies", "/sdcard/Movies/Aerial", "/sdcard/Pictures", "/sdcard/DCIM",
            "/sdcard/DCIM/Camera", "/sdcard/Download"
    };

    private static final String[] IMAGE_DIRS = {
            "/sdcard/Pictures", "/sdcard/Pictures/Screenshots", "/sdcard/DCIM/Camera",
            "/sdcard/DCIM", "/sdcard/Download", "/sdcard/Movies"
    };

    private static final int VIDEO_COLUMNS = 4;
    private static final int IMAGE_COLUMNS = 3;
    private static final int MAX_VIDEOS = 24;
    private static final int MAX_IMAGES = 40;

    private static final String PREF = "modeswitch";
    private static final String KEY_SOURCE = "bg_source";
    private static final String KEY_THEME_FOLDER = "theme_folder";
    private static final int REQUEST_MEDIA = 1;

    private View firstCell;
    private View folderButton;

    /** 一条可选主题：文件 + 是否视频 + 时长（视频才有）。 */
    private static class Item {
        final File file;
        final boolean video;
        final long durationMs;

        Item(File file, boolean video, long durationMs) {
            this.file = file;
            this.video = video;
            this.durationMs = durationMs;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(build());
    }

    private View build() {
        firstCell = null;
        String selectedPath = prefs().getString(KEY_THEME_FOLDER, "");
        File selectedFolder = selectedPath.isEmpty() ? null : new File(selectedPath);
        File[] customFiles = selectedFolder == null ? null : selectedFolder.listFiles();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B0F14);
        root.setPadding(dp(72), dp(40), dp(72), dp(30));
        root.setClipChildren(false);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label("选择主题", 34, 0xFFF6F8FB, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        Button chooseFolder = new Button(this);
        chooseFolder.setText("选择文件夹");
        chooseFolder.setFocusableInTouchMode(true);
        chooseFolder.setOnClickListener(view -> chooseFolder());
        folderButton = chooseFolder;
        header.addView(chooseFolder);
        root.addView(header);

        String description = selectedFolder == null
                ? "自动扫描 · 电影 / 图片 / 相机 / 下载"
                : "主题文件夹 · " + selectedPath;
        if (selectedFolder != null) {
            if (customFiles == null) description += " · 当前无法读取";
            else if (!hasMedia(customFiles)) {
                description += " · 没有可用的图片或视频";
            }
        }
        TextView source = label(description, 14, 0x99F6F8FB, false);
        source.setMaxLines(2);
        source.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(source, margin(0, dp(6), 0, dp(20)));

        List<Item> videos = scanVideos(selectedFolder, customFiles);
        List<Item> images = scanImages(selectedFolder, customFiles);
        if (videos.isEmpty() && images.isEmpty()) {
            root.addView(label("还没有主题素材", 18, 0x99F6F8FB, false));
            return root;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);

        if (!videos.isEmpty()) {
            body.addView(section("动态主题", videos.size(), "视频循环播放，静音"));
            body.addView(grid(videos, VIDEO_COLUMNS, 156));
        }
        if (!images.isEmpty()) {
            body.addView(section("静态背景", images.size(), "一张图固定不动"),
                    videos.isEmpty() ? null : margin(0, dp(18), 0, 0));
            body.addView(grid(images, IMAGE_COLUMNS, 232));
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        root.addView(label("OK 应用 · 返回键取消", 13, 0x40F6F8FB, false), margin(0, dp(12), 0, 0));
        return root;
    }

    private void chooseFolder() {
        String[] permissions = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        if (Build.VERSION.SDK_INT >= 23 && !hasMediaPermission(permissions)
                && prefs().getString(KEY_THEME_FOLDER, "").isEmpty()) {
            requestPermissions(permissions, REQUEST_MEDIA);
            return;
        }
        showStorageLocations();
    }

    private boolean hasMediaPermission(String[] permissions) {
        for (String permission : permissions) {
            if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return true;
        }
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_MEDIA) return;
        for (int result : results) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                showStorageLocations();
                return;
            }
        }
        Toast.makeText(this, "允许访问照片和视频后，就可以选择主题文件夹", Toast.LENGTH_SHORT).show();
    }

    @SuppressWarnings("deprecation")
    private void showStorageLocations() {
        File internal = Environment.getExternalStorageDirectory();
        ArrayList<File> locations = new ArrayList<>();
        locations.add(internal);
        if (Build.VERSION.SDK_INT >= 30) {
            StorageManager storage = getSystemService(StorageManager.class);
            if (storage != null) {
                for (StorageVolume volume : storage.getStorageVolumes()) {
                    File directory = volume.getDirectory();
                    if (!volume.isPrimary() && directory != null) locations.add(directory);
                }
            }
        }
        if (locations.size() == 1) {
            showFolder(internal, internal);
            return;
        }
        String[] names = new String[locations.size()];
        names[0] = "电视内置存储";
        for (int i = 1; i < names.length; i++) names[i] = locations.get(i).getAbsolutePath();
        folderDialog("选择存储位置")
                .setItems(names, (dialog, which) -> showFolder(locations.get(which), locations.get(which)))
                .show();
    }

    private void showFolder(File root, File folder) {
        File[] children = folder.listFiles(f -> f.isDirectory() && !f.isHidden());
        if (children == null) {
            Toast.makeText(this, "无法读取这个文件夹", Toast.LENGTH_SHORT).show();
            return;
        }
        Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        String[] names = new String[children.length + 1];
        names[0] = folder.equals(root) ? "返回主题列表" : "上一级";
        for (int i = 0; i < children.length; i++) names[i + 1] = children[i].getName();
        folderDialog(folder.getAbsolutePath())
                .setItems(names, (dialog, which) -> {
                    if (which > 0) showFolder(root, children[which - 1]);
                    else if (!folder.equals(root)) showFolder(root, folder.getParentFile());
                })
                .setPositiveButton("使用此文件夹", (dialog, which) -> {
                    if (folder.listFiles() == null) {
                        Toast.makeText(this, "无法读取这个文件夹", Toast.LENGTH_SHORT).show();
                    } else {
                        setThemeFolder(folder.getAbsolutePath());
                    }
                })
                .show();
    }

    private AlertDialog.Builder folderDialog(String title) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title);
        if (!prefs().getString(KEY_THEME_FOLDER, "").isEmpty()) {
            builder.setNeutralButton("恢复自动扫描", (dialog, which) -> setThemeFolder(""));
        }
        return builder;
    }

    private void setThemeFolder(String path) {
        prefs().edit().putString(KEY_THEME_FOLDER, path).apply();
        setContentView(build());
        focusFirstTheme();
    }

    private View section(String title, int count, String hint) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        TextView t = label(title, 21, 0xFFF6F8FB, true);
        t.setShadowLayer(dpf(6), 0, dpf(1.5f), 0xCC000000);
        row.addView(t);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.leftMargin = dp(10);
        row.addView(label(String.valueOf(count), 15, 0x59F6F8FB, false), cp);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
        hp.leftMargin = dp(14);
        row.addView(label(hint, 14, 0x40F6F8FB, false), hp);
        return row;
    }

    private View grid(List<Item> items, int columns, int tileHeight) {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);

        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.bottomMargin = dp(16);
                grid.addView(row, rp);
            }
            View cell = cell(items.get(i));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(tileHeight), 1f);
            if (i % columns != columns - 1) cp.rightMargin = dp(16);
            row.addView(cell, cp);
            if (firstCell == null) firstCell = cell;
        }
        int rest = items.size() % columns;
        if (rest != 0 && row != null) {
            for (int k = rest; k < columns; k++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }
        return grid;
    }

    private View cell(final Item item) {
        final boolean video = item.video;
        // 两层：外层 slot 画焦点框（固定不动），内层 cardBox 才放大
        final RingSlot slot = new RingSlot(this, dp(video ? 20 : 24), dp(2), 1.05f, dp(5));
        slot.setFocusable(true);
        slot.setFocusableInTouchMode(true);
        slot.setClipChildren(false);
        slot.setPadding(dp(14), dp(14), dp(14), dp(14));

        final FrameLayout cardBox = new FrameLayout(this);
        cardBox.setClipChildren(false);

        // 缩略图异步生成：15 个 1440p 视频同步取帧会把主线程卡到 ANR
        Bitmap bmp = video ? null : decode(item.file, 720);
        String active = prefs().getString(KEY_SOURCE, "");
        final Tile tile = new Tile(this, bmp, dp(video ? 20 : 24),
                video ? duration(item.durationMs) : null,
                active.equals(item.file.getName()) || active.equals(sourcePath(item.file)));
        cardBox.addView(tile, new FrameLayout.LayoutParams(-1, -1));
        if (video) {
            final Tile t2 = tile;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final Bitmap b = videoThumb(item.file);
                    if (b == null) return;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() { t2.setBitmap(b); }
                    });
                }
            }).start();
        }

        TextView name = label(displayName(item.file), video ? 14 : 15, 0xFFF6F8FB, false);
        name.setShadowLayer(dpf(6), 0, dpf(1.5f), 0xCC000000);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-1, -2);
        np.gravity = Gravity.BOTTOM;
        np.setMargins(dp(14), 0, dp(14), dp(12));
        cardBox.addView(name, np);

        slot.addView(cardBox, new FrameLayout.LayoutParams(-1, -1));

        slot.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                slot.setRingFocused(hasFocus);
                tile.setFocused(hasFocus);
                cardBox.animate().scaleX(hasFocus ? 1.05f : 1f).scaleY(hasFocus ? 1.05f : 1f)
                        .setDuration(160).start();
            }
        });
        slot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                apply(item);
            }
        });
        return slot;
    }

    /** 外层框：与放大后的卡片同心，四边缝宽一致（X/Y 分别计算）。 */
    private static class RingSlot extends FrameLayout {
        private final float cardRadius;
        private final float width;
        private final float scale;
        private final float gap;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private float insetX;
        private float insetY;
        private float radius;
        private float focus;
        private android.animation.ValueAnimator animator;

        RingSlot(android.content.Context c, float cardRadius, float width, float scale, float gap) {
            super(c);
            this.cardRadius = cardRadius;
            this.width = width;
            this.scale = scale;
            this.gap = gap;
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            float cardW = getWidth() - getPaddingLeft() - getPaddingRight();
            float cardH = getHeight() - getPaddingTop() - getPaddingBottom();
            float gx = cardW * (scale - 1f) / 2f;
            float gy = cardH * (scale - 1f) / 2f;
            float min = width / 2f;
            insetX = Math.max(min, getPaddingLeft() - gx - gap);
            insetY = Math.max(min, getPaddingTop() - gy - gap);
            radius = cardRadius * scale + gap;
        }

        void setRingFocused(boolean focused) {
            if (animator != null) animator.cancel();
            animator = android.animation.ValueAnimator.ofFloat(focus, focused ? 1f : 0f);
            animator.setDuration(160);
            animator.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    focus = (float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (focus <= 0f) return;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width);
            paint.setColor((0xFFFFFF) | ((int) (0x33 * focus) << 24));
            box.set(insetX, insetY, getWidth() - insetX, getHeight() - insetY);
            canvas.drawRoundRect(box, radius, radius, paint);
        }
    }

    /** 圆角缩略图 + 底部渐暗 + 角标（时长 / 使用中）。本身不画焦点框。 */
    private static class Tile extends View {
        private Bitmap bmp;
        private final float radius;
        private final String duration;
        private final boolean active;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private boolean focused;

        Tile(android.content.Context c, Bitmap bmp, float radius, String duration, boolean active) {
            super(c);
            this.bmp = bmp;
            this.radius = radius;
            this.duration = duration;
            this.active = active;
        }

        void setBitmap(Bitmap b) {
            bmp = b;
            invalidate();
        }

        void setFocused(boolean f) {
            focused = f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            box.set(0, 0, getWidth(), getHeight());
            float r = radius;

            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(0xFF171E26);
            canvas.drawRoundRect(box, r, r, paint);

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
            }

            paint.setShader(new LinearGradient(0, box.height() * 0.62f, 0, box.height(),
                    0x00000000, 0xB8000000, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(box, r, r, paint);
            paint.setShader(null);

            if (focused) {
                paint.setColor(0x1FFFFFFF);
                canvas.drawRoundRect(box, r, r, paint);
            }

            float ts = getResources().getDisplayMetrics().density * 12;
            if (duration != null) {
                String d = "▶ " + duration;
                badge(canvas, d, box.right - dp(8) - measure(d, ts) - dp(14), box.bottom - dp(8) - ts - dp(12),
                        ts, false);
            }
            if (active) {
                badge(canvas, "使用中", box.left + dp(8), box.top + dp(8), ts, true);
            }
        }

        private float measure(String text, float textSize) {
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            paint.setTextSize(textSize);
            float w = paint.measureText(text);
            paint.setTypeface(null);
            return w;
        }

        /** 在 (left, top) 处画一个胶囊标签。 */
        private void badge(Canvas canvas, String text, float left, float top, float textSize, boolean accent) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            paint.setTextSize(textSize);
            float tw = paint.measureText(text);
            float padH = dp(7);
            float h = textSize + dp(12);
            RectF r = new RectF(left, top, left + tw + padH * 2, top + h);
            paint.setColor(accent ? 0xF23DDC97 : 0x8C000000);
            canvas.drawRoundRect(r, h / 2f, h / 2f, paint);
            paint.setColor(accent ? 0xFF08120D : 0xFFF6F8FB);
            Paint.FontMetrics fm = paint.getFontMetrics();
            float baseline = top + (h - (fm.descent - fm.ascent)) / 2f - fm.ascent;
            canvas.drawText(text, left + padH, baseline, paint);
            paint.setTypeface(null);
        }

        private float dp(float v) {
            return v * getResources().getDisplayMetrics().density;
        }
    }

    // ---------- 扫描 ----------

    private static boolean isVideo(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".webm") || n.endsWith(".mkv") || n.endsWith(".mov");
    }

    private static boolean isImage(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp");
    }

    private static boolean hasMedia(File[] files) {
        for (File file : files) {
            if (file.isFile() && (isVideo(file) || isImage(file))) return true;
        }
        return false;
    }

    private List<Item> scanVideos(File selectedFolder, File[] customFiles) {
        List<Item> out = new ArrayList<>();
        for (File f : Builtins.videos(this)) {
            out.add(new Item(f, true, durationOf(f)));
        }
        if (selectedFolder != null) {
            addMedia(out, customFiles, true);
            return out;
        }
        for (String d : VIDEO_DIRS) {
            addMedia(out, new File(d).listFiles(), true);
            if (out.size() >= MAX_VIDEOS) break;
        }
        return out;
    }

    private List<Item> scanImages(File selectedFolder, File[] customFiles) {
        List<Item> out = new ArrayList<>();
        for (File f : Builtins.images(this)) {
            out.add(new Item(f, false, 0));
        }
        if (selectedFolder != null) {
            addMedia(out, customFiles, false);
            return out;
        }
        for (String d : IMAGE_DIRS) {
            addMedia(out, new File(d).listFiles(), false);
            if (out.size() >= MAX_IMAGES) break;
        }
        return out;
    }

    private void addMedia(List<Item> out, File[] files, boolean video) {
        if (files == null) return;
        Comparator<File> order = video ? (a, b) -> a.getName().compareToIgnoreCase(b.getName())
                : (a, b) -> Long.compare(b.lastModified(), a.lastModified());
        Arrays.sort(files, order);
        int limit = video ? MAX_VIDEOS : MAX_IMAGES;
        for (File file : files) {
            if (out.size() >= limit) break;
            if (!file.isFile() || !(video ? isVideo(file) : isImage(file)) || contains(out, file)) continue;
            out.add(new Item(file, video, video ? durationOf(file) : 0));
        }
    }

    /** 界面上去掉扩展名，"01 云海日出.mp4" 显示成 "01 云海日出"。 */
    private static String displayName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    private static boolean contains(List<Item> list, File f) {
        for (Item i : list) if (i.file.getAbsolutePath().equals(f.getAbsolutePath())) return true;
        return false;
    }

    private static String sourcePath(File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException e) {
            return file.getAbsolutePath();
        }
    }

    private static long durationOf(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d);
        } catch (Exception e) {
            return 0;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    private static String duration(long ms) {
        if (ms <= 0) return null;
        long s = Math.round(ms / 1000.0);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private Bitmap videoThumb(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            long ms = 1200;
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) {
                try { ms = Math.min(1200, Math.max(0, Long.parseLong(d) / 3)); } catch (Exception ignored) { }
            }
            Bitmap b = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) return null;
            int w = 640;
            if (b.getWidth() <= w) return b;
            Bitmap s = Bitmap.createScaledBitmap(b, w, Math.max(1, Math.round(b.getHeight() * (w / (float) b.getWidth()))), true);
            if (s != b) b.recycle();
            return s;
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    private Bitmap decode(File f, int target) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= target) sample *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), d);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- 应用 ----------

    private void apply(final Item item) {
        final File dst = new File(getFilesDir(), item.video ? "wallpaper.mp4" : "wallpaper.jpg");
        final File other = new File(getFilesDir(), item.video ? "wallpaper.jpg" : "wallpaper.mp4");
        if (item.video) Toast.makeText(this, "正在应用动态主题…", Toast.LENGTH_SHORT).show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                try {
                    if (item.video) {
                        FileInputStream in = new FileInputStream(item.file);
                        FileOutputStream out = new FileOutputStream(dst);
                        byte[] buf = new byte[256 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        out.close();
                        VideoWallpaper.savePoster(dst);
                    } else {
                        Bitmap bmp = BitmapFactory.decodeFile(item.file.getAbsolutePath());
                        if (bmp == null) throw new Exception("decode");
                        FileOutputStream out = new FileOutputStream(dst);
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
                        out.close();
                        bmp.recycle();
                    }
                    other.delete();
                    prefs().edit()
                            .putString("bg_type", item.video ? "video" : "image")
                            .putString(KEY_SOURCE, sourcePath(item.file))
                            .apply();
                } catch (Exception e) {
                    error = e.getClass().getSimpleName();
                }
                final String err = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (err != null) {
                            Toast.makeText(PickerActivity.this, "没应用成功：" + err, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Toast.makeText(PickerActivity.this,
                                item.video ? "动态主题已更新" : "背景已更新", Toast.LENGTH_SHORT).show();
                        setResult(RESULT_OK, new Intent());
                        finish();
                    }
                });
            }
        }).start();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREF, MODE_PRIVATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        focusFirstTheme();
    }

    private void focusFirstTheme() {
        View first = firstCell == null ? folderButton : firstCell;
        if (first != null) {
            first.post(first::requestFocus);
        }
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return v;
    }

    private LinearLayout.LayoutParams margin(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private int dpf(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
