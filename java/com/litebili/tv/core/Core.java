package com.litebili.tv.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** 线程调度：固定 3 个网络/IO 线程 + 主线程 Handler，避免线程爆炸和省内存。 */
public class Core {
    public interface Task<T> { T run() throws Exception; }
    public interface Done<T> { void ok(T t); }
    public interface Fail { void fail(String msg); }
    public interface Fn { void run(); }

    private static final ExecutorService IO;
    /** 独立的长耗时任务线程：1080P DASH 合流可能持续数十秒，避免占满 3 个 API 线程 */
    private static final ExecutorService LONG_IO;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static {
        IO = Executors.newFixedThreadPool(3, new ThreadFactory() {
            private final AtomicInteger n = new AtomicInteger(1);
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "lite-io-" + n.getAndIncrement());
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            }
        });
        LONG_IO = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "lite-mux");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            }
        });
    }

    public static void io(Runnable r) { IO.execute(r); }

    public static void ui(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else MAIN.post(r);
    }

    public static void uiDelayed(Runnable r, long ms) { MAIN.postDelayed(r, ms); }
    public static void remove(Runnable r) { MAIN.removeCallbacks(r); }

    /** 后台执行 task，结果/异常回主线程；异常自动转成可读中文提示。 */
    public static <T> void async(final Task<T> task, final Done<T> done, final Fail fail) {
        IO.execute(new Runnable() {
            @Override public void run() {
                try {
                    final T t = task.run();
                    MAIN.post(new Runnable() {
                        @Override public void run() { if (done != null) done.ok(t); }
                    });
                } catch (final Throwable e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() { if (fail != null) fail.fail(errMsg(e)); }
                    });
                }
            }
        });
    }

    /** 长耗时任务（视频合流）专用：单线程串行，不占用常规 API 线程池 */
    public static <T> void asyncLong(final Task<T> task, final Done<T> done, final Fail fail) {
        LONG_IO.execute(new Runnable() {
            @Override public void run() {
                try {
                    final T t = task.run();
                    MAIN.post(new Runnable() {
                        @Override public void run() { if (done != null) done.ok(t); }
                    });
                } catch (final Throwable e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() { if (fail != null) fail.fail(errMsg(e)); }
                    });
                }
            }
        });
    }

    public static String errMsg(Throwable e) {
        if (e == null) return "未知错误";
        if (e instanceof ApiError) return e.getMessage();
        String m = e.getMessage();
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException)
            return "网络连接失败，请检查网络";
        if (e instanceof java.net.SocketTimeoutException) return "网络超时，请重试";
        return m == null ? "加载失败" : m;
    }

    public static class ApiError extends java.io.IOException {
        public final int code;
        public ApiError(int code, String msg) { super(msg); this.code = code; }
    }
}
