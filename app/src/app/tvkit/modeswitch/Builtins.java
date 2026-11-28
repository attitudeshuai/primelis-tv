package app.tvkit.modeswitch;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 内置主题：打包在 APK 里的视频和图片，首次选择时解到应用私有目录再按普通文件使用。
 * 这样别人装完就有几套默认可选，不依赖电视上有没有素材。
 */
public final class Builtins {

    /** 资源 + 显示名（用中文名当文件名，图库直接显示）。 */
    private static final int[] VIDEO_RES = {
            R.raw.builtin_sunset, R.raw.builtin_cloud, R.raw.builtin_bird
    };
    private static final String[] VIDEO_NAMES = {
            "内置 · 滩涂落日.mp4", "内置 · 云海雪山.mp4", "内置 · 翠影小鸟.mp4"
    };
    private static final int[] IMAGE_RES = {
            R.raw.builtin_orange_1, R.raw.builtin_orange_2, R.raw.builtin_orange_3,
            R.raw.builtin_orange_4, R.raw.builtin_orange_5, R.raw.builtin_orange_6
    };
    private static final String[] IMAGE_NAMES = {
            "内置 · 橙光 1.jpg", "内置 · 橙光 2.jpg", "内置 · 橙光 3.jpg",
            "内置 · 橙光 4.jpg", "内置 · 橙光 5.jpg", "内置 · 橙光 6.jpg"
    };

    private Builtins() { }

    /** 应用启动时在后台把这些素材解到私有目录（11MB，放主线程会 ANR）。 */
    public static void warmUp(final Context c) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                extract(c, VIDEO_RES, VIDEO_NAMES);
                extract(c, IMAGE_RES, IMAGE_NAMES);
            }
        }).start();
    }

    /** 只返回已经解好的文件（不在这里解压，避免阻塞界面）。 */
    public static List<File> videos(Context c) {
        return existing(c, VIDEO_NAMES);
    }

    public static List<File> images(Context c) {
        return existing(c, IMAGE_NAMES);
    }

    private static List<File> existing(Context c, String[] names) {
        List<File> out = new ArrayList<>();
        File dir = new File(c.getFilesDir(), "builtin");
        if (!dir.exists()) return out;
        for (String n : names) {
            File f = new File(dir, n);
            if (f.exists() && f.length() > 0) out.add(f);
        }
        return out;
    }

    private static List<File> extract(Context c, int[] res, String[] names) {
        List<File> out = new ArrayList<>();
        File dir = new File(c.getFilesDir(), "builtin");
        if (!dir.exists() && !dir.mkdirs()) return out;
        for (int i = 0; i < res.length && i < names.length; i++) {
            File f = new File(dir, names[i]);
            if (!f.exists() || f.length() == 0) {
                try {
                    InputStream in = c.getResources().openRawResource(res[i]);
                    FileOutputStream os = new FileOutputStream(f);
                    byte[] buf = new byte[256 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    in.close();
                    os.close();
                } catch (Exception e) {
                    f.delete();
                    continue;
                }
            }
            out.add(f);
        }
        return out;
    }
}
