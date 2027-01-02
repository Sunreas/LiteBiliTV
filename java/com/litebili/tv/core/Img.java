package com.litebili.tv.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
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
    /** 同一张图并发请求只下载/解码一次，所有等待的 ImageView 完成后统一回填（避免首图滑出屏幕后其他卡片空白的 bug） */
    private static final java.util.HashMap<String, java.util.ArrayList<ImageView>> WAITERS =
            new java.util.HashMap<String, java.util.ArrayList<ImageView>>();

    public static void init(Context c) {
        // 1GB 投影仪堆内存有限：内存缓存上限控制在 4~8MB（约 25~30 张小封面），其余走磁盘缓存
        int maxKb = (int) Math.min(8 * 1024, Math.max(4 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 16));
        mem = new LruCache<String, Bitmap>(maxKb) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        dir = new File(c.getCacheDir(), "img");
        if (!dir.exists()) dir.mkdirs();
        // 2 个图片线程 + 焦点行最高优先级插队：减少与解码器/主线程争抢 CPU，快速滑动时不堆积网络请求
        pool = new ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS, new PriorityBlockingQueue<Runnable>(), new ThreadFactory() {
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
            // 内存命中：立即同步贴出，同一批命中图在同一帧全部显示
            iv.setImageBitmap(b);
            return;
        }
        iv.setImageDrawable(null);
        boolean first = false;
        synchronized (WAITERS) {
            ArrayList<ImageView> list = WAITERS.get(key);
            if (list == null) {
                list = new ArrayList<ImageView>();
                WAITERS.put(key, list);
                first = true;
            }
            if (!list.contains(iv)) list.add(iv);
        }
        if (!first) return;
        synchronized (BATCH_LOCK) {
            if (inflightTasks == 0) batchStartAt = SystemClock.uptimeMillis();
            inflightTasks++;
        }
        try {
            pool.execute(new Task(priority, new Runnable() {
                @Override public void run() {
                    Bitmap bm = null;
                    try {
                        bm = loadBitmap(url, wPx, hPx, key);
                        if (bm != null) mem.put(key, bm);
                    } catch (Throwable ignored) {
                    } finally {
                        ArrayList<ImageView> targets;
                        synchronized (WAITERS) { targets = WAITERS.remove(key); }
                        onTaskFinished(key, bm, targets);
                    }
                }
            }));
        } catch (Throwable t) {
            synchronized (WAITERS) { WAITERS.remove(key); }
            onTaskFinished(key, null, null);
        }
    }

    // ---------------- 统一批量整帧揭示：同一批异步图片合并到一次主线程循环贴出 ----------------
    private static final Object BATCH_LOCK = new Object();
    private static final ArrayList<ReadyItem> READY_LIST = new ArrayList<ReadyItem>();
    private static int inflightTasks = 0;
    private static long batchStartAt = 0;
    private static boolean flushPosted = false;
    private static final long MAX_BATCH_WAIT_MS = 520;

    private static final class ReadyItem {
        final String key;
        final Bitmap bm;
        final ArrayList<ImageView> targets;
        ReadyItem(String k, Bitmap b, ArrayList<ImageView> t) { key = k; bm = b; targets = t; }
    }

    private static void onTaskFinished(String key, Bitmap bm, ArrayList<ImageView> targets) {
        synchronized (BATCH_LOCK) {
            if (bm != null && targets != null && !targets.isEmpty()) {
                READY_LIST.add(new ReadyItem(key, bm, targets));
            }
            inflightTasks = Math.max(0, inflightTasks - 1);
            postFlushLocked();
        }
    }

    private static void postFlushLocked() {
        if (!flushPosted) {
            flushPosted = true;
            MAIN.postDelayed(FLUSH_TASK, 40);
        }
    }

    private static final Runnable FLUSH_TASK = new Runnable() {
        @Override public void run() {
            ArrayList<ReadyItem> batch;
            synchronized (BATCH_LOCK) {
                flushPosted = false;
                long now = SystemClock.uptimeMillis();
                boolean allDone = (inflightTasks == 0);
                boolean timeout = (!READY_LIST.isEmpty() && now - batchStartAt >= MAX_BATCH_WAIT_MS);
                if (allDone || timeout) {
                    batch = new ArrayList<ReadyItem>(READY_LIST);
                    READY_LIST.clear();
                    if (inflightTasks > 0) batchStartAt = now;
                } else {
                    batch = null;
                }
                if (inflightTasks > 0 || !READY_LIST.isEmpty()) postFlushLocked();
            }
            if (batch == null) return;
            // 同一主线程循环内集中设置：Android 将多次 invalidate 合并为同一帧一次绘制
            for (int i = 0; i < batch.size(); i++) {
                ReadyItem rb = batch.get(i);
                for (int j = 0; j < rb.targets.size(); j++) {
                    ImageView v = rb.targets.get(j);
                    if (v != null && rb.key.equals(v.getTag()) && v.getParent() != null) {
                        v.setImageBitmap(rb.bm);
                    }
                }
            }
        }
    };

    private static Bitmap loadBitmap(String url, int wPx, int hPx, String key) {
        trimDiskOnce();
        File f = new File(dir, Utils.md5(key));
        try {
            if (f.exists() && f.length() > 0) {
                // 直接从文件流解码，省去每张缓存图先分配一整段 byte[] 再解码造成的 GC 压力
                Bitmap b = decodeFileScaled(f, wPx, hPx);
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

    private static int sampleFor(int w, int h, int wPx, int hPx) {
        int sample = 1;
        int tw = Math.max(wPx, 1), th = Math.max(hPx, 1);
        while (w / (sample * 2) >= tw && h / (sample * 2) >= th) sample *= 2;
        return sample;
    }

    private static Bitmap decodeFileScaled(java.io.File f, int wPx, int hPx) {
        java.io.FileInputStream in = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            in = new java.io.FileInputStream(f);
            BitmapFactory.decodeStream(in, null, o);
            in.close(); in = null;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sampleFor(o.outWidth, o.outHeight, wPx, hPx);
            o2.inPreferredConfig = Bitmap.Config.RGB_565;
            o2.inDither = false;
            in = new java.io.FileInputStream(f);
            return BitmapFactory.decodeStream(in, null, o2);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
    }

    private static Bitmap decodeScaled(byte[] data, int wPx, int hPx) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sampleFor(o.outWidth, o.outHeight, wPx, hPx);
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
