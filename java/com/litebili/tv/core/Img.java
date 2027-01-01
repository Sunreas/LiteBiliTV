package com.litebili.tv.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 极简异步图片加载器：
 * - 3 个网络线程，正常优先级，固定内存 LruCache（约 10MB，RGB_565 半内存解码）
 * - 图片请求不带登录 Cookie、复用 keep-alive 连接，成倍降低弱 CPU 上的握手耗时
 * - 磁盘缓存到 cacheDir/img，自动清理旧文件；同一封面去重，避免重复排队
 * - 通过 CDN 参数直接请求小尺寸封面（如 @284w_160h_1c.jpg），从源头省流量、省内存
 * - 列表页隐藏时 release() 释放 ImageView 引用，显示时 restore() 从内存/磁盘缓存瞬时恢复
 */
public class Img {
    private static LruCache<String, Bitmap> mem;
    private static ThreadPoolExecutor pool;
    private static File dir;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean trimmedOnce = false;
    private static final Set<String> IN_FLIGHT =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    public static void init(Context c) {
        int maxKb = (int) Math.min(10 * 1024, Math.max(4 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 12));
        mem = new LruCache<String, Bitmap>(maxKb) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        dir = new File(c.getCacheDir(), "img");
        if (!dir.exists()) dir.mkdirs();
        // 优先级队列：焦点所在行的封面永远插队到最前，快速滚动时不排旧任务的队
        pool = new ThreadPoolExecutor(3, 3, 15, TimeUnit.SECONDS, new PriorityBlockingQueue<Runnable>(), new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "img");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            }
        });
        pool.allowCoreThreadTimeOut(true);
    }

    private static class Task implements Runnable, Comparable<Task> {
        final int priority;
        final Runnable body;
        Task(int p, Runnable b) { priority = p; body = b; }
        @Override public void run() { body.run(); }
        @Override public int compareTo(Task o) { return priority - o.priority; }
    }

    public static void load(ImageView iv, String url, int wPx, int hPx) {
        load(iv, url, wPx, hPx, 100);
    }

    public static void load(final ImageView iv, final String url, final int wPx, final int hPx, final int priority) {
        if (iv == null) return;
        if (url == null || url.isEmpty()) {
            iv.setTag("");
            iv.setImageDrawable(null);
            return;
        }
        final String key = url + "|" + wPx + "x" + hPx;
        iv.setTag(key);
        Bitmap b = mem.get(key);
        if (b != null && !b.isRecycled()) {
            iv.setImageBitmap(b);
            return;
        }
        iv.setImageDrawable(null);
        if (!IN_FLIGHT.add(key)) return;
        try {
            pool.execute(new Task(priority, new Runnable() {
                @Override public void run() {
                    try {
                        if (!key.equals(iv.getTag())) return;
                        final Bitmap bm = loadBitmap(url, wPx, hPx, key);
                        if (bm == null) return;
                        mem.put(key, bm);
                        MAIN.post(new Runnable() {
                            @Override public void run() {
                                if (key.equals(iv.getTag())) iv.setImageBitmap(bm);
                            }
                        });
                    } finally {
                        IN_FLIGHT.remove(key);
                    }
                }
            }));
        } catch (Throwable t) {
            IN_FLIGHT.remove(key);
        }
    }

    private static Bitmap loadBitmap(String url, int wPx, int hPx, String key) {
        trimDiskOnce();
        File f = new File(dir, Utils.md5(key));
        try {
            if (f.exists() && f.length() > 0) {
                byte[] data = Http.readAll(new java.io.FileInputStream(f));
                Bitmap b = decodeScaled(data, wPx, hPx);
                if (b != null) return b;
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Exception ignored) { }
        byte[] data = null;
        Bitmap b = null;
        // 优先向 CDN 请求缩放后的封面；失败（含 404 / 无法解码）时退回原图
        if (url.contains("hdslb.com")) {
            try {
                data = Http.getImageBytes(url + "@" + wPx + "w_" + hPx + "h_1c.jpg");
                if (data != null && data.length > 0) b = decodeScaled(data, wPx, hPx);
            } catch (Exception ignored) { }
        }
        if (b == null) {
            data = null;
            try { data = Http.getImageBytes(url); } catch (Exception ignored) { }
            if (data == null || data.length == 0) return null;
            b = decodeScaled(data, wPx, hPx);
            if (b == null) return null;
        }
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(data);
            fos.close();
        } catch (Exception ignored) { }
        return b;
    }

    private static Bitmap decodeScaled(byte[] data, int wPx, int hPx) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            int mw = Math.max(o.outWidth, o.outHeight);
            int target = Math.max(wPx, 1) * 2;
            while (mw / (sample * 2) >= target) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = Bitmap.Config.RGB_565;
            o2.inDither = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 首次加载时后台清理磁盘缓存，保留最多 320 张 */
    private static void trimDiskOnce() {
        if (trimmedOnce) return;
        trimmedOnce = true;
        try {
            File[] fs = dir.listFiles();
            if (fs == null || fs.length <= 320) return;
            Arrays.sort(fs, new Comparator<File>() {
                @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
            });
            int remove = fs.length - 320;
            for (int i = 0; i < remove; i++) {
                //noinspection ResultOfMethodCallIgnored
                fs[i].delete();
            }
        } catch (Exception ignored) { }
    }

    /** 内存紧张时调用 */
    public static void trim() {
        try { if (mem != null) mem.evictAll(); } catch (Exception ignored) { }
    }

    public static void clearAll() {
        try { if (mem != null) mem.evictAll(); } catch (Exception ignored) { }
        try {
            File[] fs = dir == null ? null : dir.listFiles();
            if (fs != null) for (File f : fs) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Exception ignored) { }
    }

    public static long cacheSizeKb() {
        try {
            File[] fs = dir == null ? null : dir.listFiles();
            if (fs == null) return 0;
            long s = 0;
            for (File f : fs) s += f.length();
            return s / 1024;
        } catch (Exception e) {
            return 0;
        }
    }
}
