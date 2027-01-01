package com.litebili.tv.core;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 纯 Java 的 DASH fMP4 合流器：把 B 站 DASH 的 H.264 视频轨 + AAC 音频轨
 * 流式合成为单个标准渐进式 MP4，供系统 MediaPlayer 硬解播放。
 *
 * 不依赖 FFmpeg / .so / OpenGL；峰值内存约 1~2MB（只缓存采样表与 moov），
 * 文件直接落盘，适合 1GB 运存的 ARMv7 低配设备。
 */
public final class Mp4Muxer {
    private static final int IO_BUF = 65536;
    private static final long MAX_CACHE_BYTES = 320L * 1024 * 1024;

    public static final class Result {
        public final File file;
        public final boolean fromCache;
        Result(File f, boolean c) { file = f; fromCache = c; }
    }

    /** 合流取消令牌：切换视频/清晰度或退出播放器时立即中止下载与写盘 */
    public static final class Cancel {
        private volatile boolean cancelled;
        public void cancel() { cancelled = true; }
        public boolean isCancelled() { return cancelled; }
        void check() throws IOException { if (cancelled) throw new IOException("已取消"); }
    }

    /** 合流进度回调（已写入字节数），用于在缓冲提示上显示进度 */
    public interface Progress { void onBytes(long written); }

    public static Result mux(Context ctx, List<String> videoUrls, List<String> audioUrls, String key) throws IOException {
        return mux(ctx, videoUrls, audioUrls, key, null, null, 0, 0);
    }

    public static Result mux(Context ctx, List<String> videoUrls, List<String> audioUrls, String key,
                             Cancel cancel, Progress progress) throws IOException {
        return mux(ctx, videoUrls, audioUrls, key, cancel, progress, 0, 0);
    }

    public static Result mux(Context ctx, List<String> videoUrls, List<String> audioUrls, String key,
                             Cancel cancel, Progress progress, long durationMs) throws IOException {
        return mux(ctx, videoUrls, audioUrls, key, cancel, progress, durationMs, 0);
    }

    /**
     * variant：不同 MP4 布局，用于在挑剔的硬解提取器上自适配 ——
     * 0=faststart+elst  1=faststart 无 elst  2=faststart 无 elst/无 ctts  3=moov-at-end
     * 命中可用布局后由播放器记住，后续直接用同一布局。
     */
    public static Result mux(Context ctx, List<String> videoUrls, List<String> audioUrls, String key,
                             Cancel cancel, Progress progress, long durationMs, int variant) throws IOException {
        File dir = new File(ctx.getCacheDir(), "dash");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建缓存目录");
        // v3_ 前缀：v1.0.6 索引表有误、v1.0.7~1.1.0 为 moov-at-end（部分硬解拒绝），均弃用
        File out = new File(dir, "v3_" + Utils.md5(key) + ".mp4");
        if (out.exists() && out.length() > 16384) return new Result(out, true);
        trimCache(dir, out);

        long usable = dir.getUsableSpace();
        if (usable > 0 && usable < 40L * 1024 * 1024) throw new IOException("存储空间不足，请清理缓存后再试");
        // 预留 32MB 给系统与其他缓存，避免写满存储
        long maxBytes = usable > 0 ? usable - 32L * 1024 * 1024 : Long.MAX_VALUE;

        File tmp = new File(dir, "tmp_" + Utils.md5(key) + ".mp4");
        try {
            doMux(videoUrls, audioUrls, tmp, cancel, progress, maxBytes, durationMs, variant);
            if (!tmp.renameTo(out)) {
                if (out.exists()) out.delete();
                if (!tmp.renameTo(out)) throw new IOException("保存合流文件失败");
            }
        } finally {
            if (tmp.exists()) tmp.delete();
        }
        return new Result(out, false);
    }

    private static void trimCache(File dir, File keep) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        long total = 0;
        List<File> old = new ArrayList<File>();
        for (File f : fs) {
            String n = f.getName();
            // 清理旧版本（moov-at-end / 索引有误）生成的坏缓存与残留临时文件
            if (n.startsWith("v_") || n.startsWith("v2_") || n.startsWith("tmp_")) { f.delete(); continue; }
            if (!n.startsWith("v3_") || !n.endsWith(".mp4")) continue;
            if (f.equals(keep)) continue;
            total += f.length();
            old.add(f);
        }
        if (total <= MAX_CACHE_BYTES) return;
        java.util.Collections.sort(old, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
        });
        for (File f : old) {
            f.delete();
            total -= f.length();
            if (total <= MAX_CACHE_BYTES * 3 / 4) break;
        }
    }

    // ---------------- 顶层流程 ----------------

    private static void doMux(List<String> videoUrls, List<String> audioUrls, File out,
                              Cancel cancel, Progress progress, long maxBytes, long durationMs, int variant) throws IOException {
        InputStream vIn = null, aIn = null;
        StringBuilder vErr = new StringBuilder();
        for (String u : videoUrls) {
            checkCancel(cancel);
            try { vIn = openStream(u, cancel); break; }
            catch (IOException e) {
                if (cancel != null && cancel.isCancelled()) throw e;
                if (vErr.length() < 120) vErr.append(e.getMessage()).append(' ');
            }
        }
        if (vIn == null) throw new IOException("所有视频线路均不可用(" + videoUrls.size() + "条) " + vErr);
        StringBuilder aErr = new StringBuilder();
        for (String u : audioUrls) {
            checkCancel(cancel);
            try { aIn = openStream(u, cancel); break; }
            catch (IOException e) {
                if (cancel != null && cancel.isCancelled()) throw e;
                if (aErr.length() < 120) aErr.append(e.getMessage()).append(' ');
            }
        }
        if (aIn == null) { try { vIn.close(); } catch (Exception ignored) { } throw new IOException("所有音频线路均不可用 " + aErr); }
        muxStreams(vIn, aIn, out, cancel, progress, maxBytes, durationMs, variant);
    }

    private static void checkCancel(Cancel c) throws IOException {
        if (c != null) c.check();
    }

    static void muxStreams(InputStream vIn, InputStream aIn, File out) throws IOException {
        muxStreams(vIn, aIn, out, null, null, Long.MAX_VALUE, 0, 0);
    }

    /**
     * 从两个 fMP4 输入流合流为单个渐进式 MP4。variant 见 mux() 说明：
     * 默认 faststart（moov 前置，fMpy 后预留空洞收尾回填），variant=3 为 moov-at-end。
     */
    static void muxStreams(InputStream vIn, InputStream aIn, File out,
                           Cancel cancel, Progress progress, long maxBytes, long durationMs, int variant) throws IOException {
        // 预留 moov 空间：按 120 采样/秒、64 字节/采样 的上界估算，足够容纳索引表
        long sec = durationMs > 0 ? Math.max(60, durationMs / 1000) : 600;
        long gap = Math.min(64L * 1024 * 1024, sec * 120 * 64 + 65536);
        RandomAccessFile raf = new RandomAccessFile(out, "rw");
        raf.setLength(0);
        CountingOut os = new CountingOut(raf, maxBytes, progress);
        long mdatHeaderPos = -1, mdatEnd = -1, gapStart = -1;
        try {
            InitInfo vi, ai;
            SampleTable vs = new SampleTable();
            SampleTable as = new SampleTable();
            Fmp4Reader vr = new Fmp4Reader(vIn, cancel);
            vr.gapBytes = variant == 3 ? 0 : gap;
            try {
                vi = vr.readTrack(os, vs, false);
                mdatHeaderPos = vr.mdatHeaderPos;
                gapStart = vr.gapStart;
                long vChunkOff = vr.chunkOffset;
                Fmp4Reader ar = new Fmp4Reader(aIn, cancel);
                long aChunkOff;
                try {
                    ai = ar.readTrack(os, as, true);
                    aChunkOff = ar.chunkOffset;
                } finally { ar.close(); }
                mdatEnd = os.count;
                byte[] moov = buildMoov(vi, ai, vs, as, vChunkOff, aChunkOff, variant);
                long mdatSize = mdatEnd - mdatHeaderPos;
                if (mdatSize > 0xFFFFFFFFL) throw new IOException("视频文件超过 4GB，无法缓存");
                if (variant == 3) {
                    // moov-at-end（AOSP 兼容写法）
                    raf.seek(mdatEnd);
                    raf.write(moov);
                } else {
                    // faststart：moov 填入 ftyp 之后的空洞，剩余补 free
                    if (gapStart < 0 || moov.length + 8 > gap) throw new IOException("索引表超出预留空间");
                    raf.seek(gapStart);
                    raf.write(moov);
                    long rem = gap - moov.length;
                    if (rem >= 8) {
                        byte[] fh = new byte[8];
                        put32(fh, 0, rem);
                        fh[4] = 'f'; fh[5] = 'r'; fh[6] = 'e'; fh[7] = 'e';
                        raf.write(fh);
                    }
                }
                // 回填 mdat 长度
                raf.seek(mdatHeaderPos);
                raf.writeInt((int) mdatSize);
            } finally { vr.close(); }
        } finally {
            try { os.close(); } catch (Exception ignored) { }
        }
    }

    /** 基于 RandomAccessFile 的计数输出：支持预留 moov 空洞（faststart）与回填 mdat 长度。 */
    private static final class CountingOut extends OutputStream {
        final RandomAccessFile raf;
        final long maxBytes;
        final Progress progress;
        long count = 0;
        long lastReport = 0;
        CountingOut(RandomAccessFile r, long max, Progress p) { raf = r; maxBytes = max; progress = p; }
        @Override public void write(int b) throws IOException {
            if (count + 1 > maxBytes) throw new IOException("存储空间不足，无法缓存高清视频");
            raf.write(b); count++;
        }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            if (count + len > maxBytes) throw new IOException("存储空间不足，无法缓存高清视频");
            raf.write(b, off, len); count += len;
            if (progress != null && count - lastReport >= 512 * 1024) {
                lastReport = count;
                progress.onBytes(count);
            }
        }
        /** 跳过 n 字节（预留 moov 位置），逻辑计数前进但不落盘 */
        void skipGap(long n) throws IOException {
            raf.seek(raf.getFilePointer() + n);
            count += n;
        }
        @Override public void flush() throws IOException { }
        @Override public void close() throws IOException { raf.close(); }
    }

    // ---------------- 流式 fMP4 解析 ----------------

    private static InputStream openStream(String url, Cancel cancel) throws IOException {
        // CDN 防盗链是间歇性的：同一地址用多组请求头变体依次尝试，全部失败才放弃
        String host = url;
        int p = url.indexOf("//");
        if (p >= 0) {
            int e = url.indexOf('/', p + 2);
            host = url.substring(p + 2, e > 0 ? e : url.length());
        }
        IOException last = null;
        String ck = Http.cookieHeader();
        for (int attempt = 0; attempt < 4; attempt++) {
            checkCancel(cancel);
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", Http.UA);
            conn.setRequestProperty("Referer", Http.REFERER);
            conn.setRequestProperty("Accept", "*/*");
            // 与流式链路一致：高清晰度流可能需要登录态 Cookie；后两组不带 Cookie 兜底
            if (attempt < 2 && ck != null) conn.setRequestProperty("Cookie", ck);
            if (attempt != 2) conn.setRequestProperty("Origin", "https://www.bilibili.com");
            if (attempt == 0) conn.setRequestProperty("Range", "bytes=0-");
            int code;
            try {
                code = conn.getResponseCode();
            } catch (IOException e) {
                last = e;
                Dbg.log("cdn fail " + host + " variant" + attempt + ": " + e.getClass().getSimpleName());
                try { conn.disconnect(); } catch (Exception ignored) { }
                continue;
            }
            if (code == 200 || code == 206) return conn.getInputStream();
            last = new IOException("HTTP " + code);
            Dbg.log("cdn fail " + host + " variant" + attempt + ": HTTP " + code);
            try { conn.disconnect(); } catch (Exception ignored) { }
        }
        throw last != null ? last : new IOException("CDN 连接失败");
    }

    private static final class Fmp4Reader {
        final InputStream in;
        final Cancel cancel;
        long chunkOffset = -1;
        long mdatHeaderPos = -1;
        long gapBytes = 0;
        long gapStart = -1;

        Fmp4Reader(InputStream in, Cancel cancel) { this.in = in; this.cancel = cancel; }

        void close() {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }

        /** 读 8 或 16 字节的 box 头，返回 header 长度和数据长度；EOF 返回 null。 */
        private long[] readHeader() throws IOException {
            checkCancel(cancel);
            byte[] h = new byte[8];
            if (!readExact(in, h, 0, 8)) return null;
            long size = u32(h, 0);
            int hs = 8;
            if (size == 1) {
                byte[] ext = new byte[8];
                if (!readExact(in, ext, 0, 8)) throw new IOException("box 头不完整");
                size = u64(ext, 0);
                hs = 16;
            } else if (size == 0) {
                size = -1; // 直到 EOF
            }
            if (size >= 0 && size < hs) throw new IOException("非法 box 长度");
            return new long[]{hs, size, (h[4] & 0xffL) << 24 | (h[5] & 0xffL) << 16 | (h[6] & 0xffL) << 8 | (h[7] & 0xffL)};
        }

        InitInfo readTrack(CountingOut out, SampleTable table, boolean append) throws IOException {
            InitInfo init = null;
            SampleDesc[] pending = null;
            boolean headWritten = false;
            while (true) {
                long[] hd = readHeader();
                if (hd == null) break;
                int hs = (int) hd[0];
                long size = hd[1];
                String type = boxName(hd[2]);
                long dataLen = size < 0 ? -1 : size - hs;

                if (type.equals("moof") && dataLen >= 0 && dataLen <= 2 * 1024 * 1024) {
                    byte[] b = readExactBytes(dataLen);
                    pending = (init != null) ? parseMoof(b, init) : null;
                } else if (type.equals("mdat")) {
                    if (pending != null) {
                        long sampleBytes = 0;
                        for (SampleDesc s : pending) sampleBytes += s.size;
                        if (chunkOffset < 0) chunkOffset = out.count;
                        drain(out, sampleBytes);
                        for (SampleDesc s : pending) {
                            table.add(s.size, s.duration, s.cto, s.sync);
                        }
                        pending = null;
                        if (dataLen >= 0) skipExact(dataLen - sampleBytes);
                    } else if (dataLen >= 0) {
                        skipExact(dataLen);
                    }
                } else if (dataLen >= 0 && dataLen <= 512 * 1024) {
                    byte[] b = readExactBytes(dataLen);
                    if (!append && !headWritten) {
                        writeHead(out, type.equals("ftyp") ? b : null);
                        headWritten = true;
                    }
                    if (type.equals("moov")) init = parseInit(boxBytes("moov", b));
                } else if (dataLen >= 0) {
                    skipExact(dataLen);
                }
            }
            if (init == null) throw new IOException("DASH 流缺少 moov 初始化段");
            if (table.count == 0) throw new IOException("DASH 流没有采样数据");
            return init;
        }

        private void writeHead(CountingOut out, byte[] ftypPayload) throws IOException {
            // 统一写标准 isom ftyp（不沿用 DASH 的 iso5/iso6/dash 品牌），
            // 老 Android 4.4 的 Stagefright 对 isom 兼容性最好
            out.write(boxBytes("ftyp", new byte[]{
                    'i', 's', 'o', 'm', 0, 0, 2, 0,
                    'i', 's', 'o', 'm', 'i', 's', 'o', '2', 'a', 'v', 'c', '1', 'm', 'p', '4', '1'}));
            // faststart：ftyp 之后预留 moov 空洞，收尾时回填
            gapStart = out.count;
            if (gapBytes > 0) out.skipGap(gapBytes);
            // 8 字节 mdat 头（32 位长度，最后回填；>4GB 的文件在收尾时会被拒绝）
            byte[] mhead = new byte[8];
            mhead[4] = 'm'; mhead[5] = 'd'; mhead[6] = 'a'; mhead[7] = 't';
            out.write(mhead);
            mdatHeaderPos = out.count - 8;
        }

        private byte[] readExactBytes(long n) throws IOException {
            if (n < 0 || n > 2 * 1024 * 1024) throw new IOException("box 过大");
            byte[] b = new byte[(int) n];
            if (!readExact(in, b, 0, b.length)) throw new IOException("流意外结束");
            return b;
        }

        private void drain(OutputStream out, long n) throws IOException {
            byte[] buf = new byte[IO_BUF];
            long left = n;
            while (left > 0) {
                checkCancel(cancel);
                int want = (int) Math.min(left, buf.length);
                if (!readExact(in, buf, 0, want)) throw new IOException("mdat 数据不完整");
                out.write(buf, 0, want);
                left -= want;
            }
        }

        private void skipExact(long n) throws IOException {
            byte[] buf = new byte[IO_BUF];
            long left = n;
            while (left > 0) {
                checkCancel(cancel);
                int want = (int) Math.min(left, buf.length);
                if (!readExact(in, buf, 0, want)) throw new IOException("流意外结束");
                left -= want;
            }
        }
    }

    private static boolean readExact(InputStream in, byte[] b, int off, int len) throws IOException {
        int got = 0;
        while (got < len) {
            int n = in.read(b, off + got, len - got);
            if (n < 0) return false;
            got += n;
        }
        return true;
    }

    // ---------------- Box 工具 ----------------

    private static final class Box {
        final String type;
        final int start;   // box 起始（含头）
        final int payload; // 数据起始
        final int end;     // box 结束
        Box(String t, int s, int p, int e) { type = t; start = s; payload = p; end = e; }
    }

    private static List<Box> boxes(byte[] d, int start, int end) {
        ArrayList<Box> out = new ArrayList<Box>();
        int off = start;
        while (off + 8 <= end) {
            long sz = u32(d, off);
            int hs = 8;
            if (sz == 1) {
                if (off + 16 > end) break;
                sz = u64(d, off + 8);
                hs = 16;
            } else if (sz == 0) {
                sz = end - off;
            }
            if (sz < hs || off + sz > end) break;
            String t = boxName(u32(d, off + 4));
            out.add(new Box(t, off, off + hs, (int) (off + sz)));
            off += sz;
        }
        return out;
    }

    private static Box find(byte[] d, int start, int end, String type) {
        for (Box b : boxes(d, start, end)) if (b.type.equals(type)) return b;
        return null;
    }

    private static String boxName(long v) {
        char[] c = new char[4];
        for (int i = 0; i < 4; i++) c[i] = (char) ((v >> (24 - 8 * i)) & 0xff);
        return new String(c);
    }

    private static long u32(byte[] d, int o) {
        return ((d[o] & 0xffL) << 24) | ((d[o + 1] & 0xffL) << 16) | ((d[o + 2] & 0xffL) << 8) | (d[o + 3] & 0xffL);
    }

    private static long u64(byte[] d, int o) {
        return (u32(d, o) << 32) | u32(d, o + 4);
    }

    private static byte[] slice(byte[] d, int s, int e) {
        return Arrays.copyOfRange(d, s, e);
    }

    private static byte[] boxBytes(String type, byte[] payload) {
        byte[] out = new byte[payload.length + 8];
        put32(out, 0, out.length);
        for (int i = 0; i < 4; i++) out[4 + i] = (byte) type.charAt(i);
        System.arraycopy(payload, 0, out, 8, payload.length);
        return out;
    }

    private static byte[] fullBox(String type, int ver, int flags, byte[] payload) {
        byte[] p = new byte[payload.length + 4];
        p[0] = (byte) ver;
        p[1] = (byte) ((flags >> 16) & 0xff);
        p[2] = (byte) ((flags >> 8) & 0xff);
        p[3] = (byte) (flags & 0xff);
        System.arraycopy(payload, 0, p, 4, payload.length);
        return boxBytes(type, p);
    }

    private static void put32(byte[] d, int o, long v) {
        d[o] = (byte) (v >> 24); d[o + 1] = (byte) (v >> 16); d[o + 2] = (byte) (v >> 8); d[o + 3] = (byte) v;
    }

    private static void put16(byte[] d, int o, int v) {
        d[o] = (byte) (v >> 8); d[o + 1] = (byte) v;
    }

    private static byte[] concat(List<byte[]> parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, out, o, p.length); o += p.length; }
        return out;
    }

    // ---------------- 采样表与 moov 构建 ----------------

    private static final class SampleDesc {
        int size, duration, cto;
        boolean sync;
    }

    private static final class SampleTable {
        int[] size = new int[1024];
        int[] dur = new int[1024];
        int[] cto = new int[1024];
        boolean[] sync = new boolean[1024];
        int count = 0;
        void add(int s, int d, int c, boolean k) {
            if (count == size.length) {
                int n = size.length * 2;
                size = Arrays.copyOf(size, n);
                dur = Arrays.copyOf(dur, n);
                cto = Arrays.copyOf(cto, n);
                sync = Arrays.copyOf(sync, n);
            }
            size[count] = s; dur[count] = d; cto[count] = c; sync[count] = k;
            count++;
        }
        long totalTicks() {
            long t = 0;
            for (int i = 0; i < count; i++) t += dur[i] & 0xffffffffL;
            return t;
        }
    }

    private static final class InitInfo {
        byte[] tkhd, mdhd, hdlr, stsd;
        List<byte[]> minfParts = new ArrayList<byte[]>();
        long timescale = 1000;
        long trexDur = 0, trexFlags = 0;
    }

    private static InitInfo parseInit(byte[] d) {
        Box moov = find(d, 0, d.length, "moov");
        if (moov == null) throw new IllegalArgumentException("缺少 moov");
        Box trak = find(d, moov.payload, moov.end, "trak");
        if (trak == null) throw new IllegalArgumentException("缺少 trak");
        InitInfo info = new InitInfo();
        Box tk = find(d, trak.payload, trak.end, "tkhd");
        info.tkhd = slice(d, tk.start, tk.end);
        Box mdia = find(d, trak.payload, trak.end, "mdia");
        Box mdhd = find(d, mdia.payload, mdia.end, "mdhd");
        info.mdhd = slice(d, mdhd.start, mdhd.end);
        int ver = d[mdhd.payload];
        info.timescale = ver == 0 ? u32(d, mdhd.payload + 12) : u32(d, mdhd.payload + 20);
        if (info.timescale <= 0) info.timescale = 1000;
        Box hdlr = find(d, mdia.payload, mdia.end, "hdlr");
        info.hdlr = slice(d, hdlr.start, hdlr.end);
        Box minf = find(d, mdia.payload, mdia.end, "minf");
        for (Box b : boxes(d, minf.payload, minf.end)) {
            if (b.type.equals("stbl")) {
                Box stsd = find(d, b.payload, b.end, "stsd");
                info.stsd = slice(d, stsd.start, stsd.end);
            } else {
                info.minfParts.add(slice(d, b.start, b.end));
            }
        }
        Box mvex = find(d, moov.payload, moov.end, "mvex");
        if (mvex != null) {
            Box trex = find(d, mvex.payload, mvex.end, "trex");
            if (trex != null) {
                info.trexDur = u32(d, trex.payload + 12);
                info.trexFlags = u32(d, trex.payload + 16);
            }
        }
        return info;
    }

    private static SampleDesc[] parseMoof(byte[] d, InitInfo init) throws IOException {
        ArrayList<SampleDesc> list = new ArrayList<SampleDesc>();
        for (Box traf : boxes(d, 0, d.length)) {
            if (!traf.type.equals("traf")) continue;
            Box tfhd = find(d, traf.payload, traf.end, "tfhd");
            if (tfhd == null) continue;
            int tf = (int) (u32(d, tfhd.payload) & 0xffffff);
            int p = tfhd.payload + 4;
            p += 4; // track_id
            long defDur = -1, defSize = -1, defFlags = init.trexFlags;
            if ((tf & 0x1) != 0) p += 8; // base_data_offset
            if ((tf & 0x2) != 0) p += 4; // sample_description_index
            if ((tf & 0x8) != 0) { defDur = u32(d, p); p += 4; }
            if ((tf & 0x10) != 0) { defSize = u32(d, p); p += 4; }
            if ((tf & 0x20) != 0) { defFlags = u32(d, p); p += 4; }
            if (defDur < 0) defDur = init.trexDur;

            for (Box trun : boxes(d, traf.payload, traf.end)) {
                if (!trun.type.equals("trun")) continue;
                int tr = (int) (u32(d, trun.payload) & 0xffffff);
                int cnt = (int) u32(d, trun.payload + 4);
                if (cnt < 0 || cnt > 200000) throw new IOException("非法 trun 采样数");
                int q = trun.payload + 8;
                if ((tr & 0x1) != 0) q += 4; // data_offset
                long firstFlags = -1;
                if ((tr & 0x4) != 0) { firstFlags = u32(d, q); q += 4; }
                int stride = 0;
                if ((tr & 0x100) != 0) stride += 4;
                if ((tr & 0x200) != 0) stride += 4;
                if ((tr & 0x400) != 0) stride += 4;
                if ((tr & 0x800) != 0) stride += 4;
                if (q + cnt * stride > trun.end) throw new IOException("trun 数据截断");

                for (int i = 0; i < cnt; i++) {
                    SampleDesc s = new SampleDesc();
                    s.duration = (int) defDur;
                    s.size = (int) (defSize >= 0 ? defSize : 0);
                    long flags = (i == 0 && firstFlags >= 0) ? firstFlags : defFlags;
                    s.cto = 0;
                    if ((tr & 0x100) != 0) { s.duration = (int) u32(d, q); q += 4; }
                    if ((tr & 0x200) != 0) { s.size = (int) u32(d, q); q += 4; }
                    if ((tr & 0x400) != 0) { flags = u32(d, q); q += 4; }
                    if ((tr & 0x800) != 0) { s.cto = (int) u32(d, q); q += 4; }
                    s.sync = (((flags >> 24) & 3) == 2) || (i == 0);
                    list.add(s);
                }
            }
        }
        return list.toArray(new SampleDesc[list.size()]);
    }

    private static byte[] buildMoov(InitInfo v, InitInfo a, SampleTable vs, SampleTable as,
                                    long vOff, long aOff, int variant) throws IOException {
        long vTicks = vs.totalTicks();
        long aTicks = as.totalTicks();
        long vMs = vTicks * 1000L / v.timescale;
        long aMs = aTicks * 1000L / a.timescale;
        int totalMs = (int) Math.max(1, Math.max(vMs, aMs));
        if (vOff > 0xffffffffL || aOff > 0xffffffffL) throw new IOException("视频文件过大");

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        // mvhd v0（payload 含 4 字节 fullbox 头共 100 字节）
        byte[] mvhd = new byte[96];
        put32(mvhd, 0, 0); put32(mvhd, 4, 0); put32(mvhd, 8, 1000); put32(mvhd, 12, totalMs);
        put32(mvhd, 16, 0x00010000); put16(mvhd, 20, 0x0100);
        put32(mvhd, 32, 0x00010000); put32(mvhd, 36, 0); put32(mvhd, 40, 0);
        put32(mvhd, 44, 0); put32(mvhd, 48, 0x00010000); put32(mvhd, 52, 0);
        put32(mvhd, 56, 0); put32(mvhd, 60, 0); put32(mvhd, 64, 0x40000000);
        put32(mvhd, 92, 3);
        bos.write(fullBox("mvhd", 0, 0, mvhd));
        bos.write(buildTrak(v, vs, 1, vOff, totalMs, vTicks, variant));
        bos.write(buildTrak(a, as, 2, aOff, totalMs, aTicks, variant));
        return boxBytes("moov", bos.toByteArray());
    }

    private static byte[] buildTrak(InitInfo info, SampleTable t, int trackId,
                                    long chunkOff, int movieMs, long ticks, int variant) throws IOException {
        byte[] tk = info.tkhd.clone();
        boolean v1 = tk[8] == 1;
        int tidOff = (v1 ? 8 + 20 : 8 + 12);
        int durOff = (v1 ? 8 + 24 : 8 + 16);
        put32(tk, tidOff, trackId);
        if (v1) {
            tk[durOff] = (byte) (movieMs >> 56); tk[durOff + 1] = (byte) (movieMs >> 48);
            tk[durOff + 2] = (byte) (movieMs >> 40); tk[durOff + 3] = (byte) (movieMs >> 32);
            tk[durOff + 4] = (byte) (movieMs >> 24); tk[durOff + 5] = (byte) (movieMs >> 16);
            tk[durOff + 6] = (byte) (movieMs >> 8); tk[durOff + 7] = (byte) movieMs;
        } else {
            put32(tk, durOff, movieMs);
        }
        byte[] md = info.mdhd.clone();
        boolean mv1 = md[8] == 1;
        int mdurOff = mv1 ? 8 + 24 : 8 + 16;
        if (mv1) {
            md[mdurOff] = (byte) (ticks >> 56); md[mdurOff + 1] = (byte) (ticks >> 48);
            md[mdurOff + 2] = (byte) (ticks >> 40); md[mdurOff + 3] = (byte) (ticks >> 32);
            md[mdurOff + 4] = (byte) (ticks >> 24); md[mdurOff + 5] = (byte) (ticks >> 16);
            md[mdurOff + 6] = (byte) (ticks >> 8); md[mdurOff + 7] = (byte) ticks;
        } else {
            put32(md, mdurOff, ticks);
        }

        ByteArrayOutputStream stbl = new ByteArrayOutputStream();
        byte[] stsd = info.stsd;
        if (trackId == 1) {
            // 从 tkhd 读宽高，按实际分辨率/帧率把 H.264 信令等级降到内容真正需要的等级，
            // 避免 B 站把 1080P30 标成 Level 5.0 导致低配硬解拒绝
            int w = 0, h = 0;
            boolean tv1 = tk[8] == 1;
            int wOff = tv1 ? 8 + 84 : 8 + 76;
            int hOff = tv1 ? 8 + 88 : 8 + 80;
            if (wOff + 4 <= tk.length && hOff + 4 <= tk.length) {
                w = (int) (u32(tk, wOff) >> 16);
                h = (int) (u32(tk, hOff) >> 16);
            }
            double fps = movieMs > 0 ? t.count * 1000.0 / movieMs : 30;
            stsd = relaxAvcLevel(stsd, w, h, fps);
        }
        stbl.write(stsd);
        stbl.write(stts(t));
        if (variant < 2) {
            byte[] ctt = ctts(t);
            if (ctt != null) stbl.write(ctt);
        }
        // stsc：1 个条目（first_chunk=1, samples_per_chunk=全部采样, sample_desc_index=1）
        byte[] stsc = new byte[16];
        put32(stsc, 0, 1);            // entry_count
        put32(stsc, 4, 1);            // first_chunk
        put32(stsc, 8, t.count);      // samples_per_chunk
        put32(stsc, 12, 1);           // sample_description_index
        stbl.write(fullBox("stsc", 0, 0, stsc));
        stbl.write(stsz(t));
        byte[] stco = new byte[8];
        put32(stco, 0, 1);
        put32(stco, 4, chunkOff);
        stbl.write(fullBox("stco", 0, 0, stco));
        byte[] stss = stss(t);
        if (stss != null) stbl.write(stss);

        ByteArrayOutputStream minf = new ByteArrayOutputStream();
        for (byte[] p : info.minfParts) minf.write(p);
        minf.write(boxBytes("stbl", stbl.toByteArray()));
        ByteArrayOutputStream mdia = new ByteArrayOutputStream();
        mdia.write(md);
        mdia.write(info.hdlr);
        mdia.write(boxBytes("minf", minf.toByteArray()));

        // 视频首帧有 B 帧延迟（首个 ctts 偏移 > 0）时加 edit list 把起始 PTS 对齐到 0，
        // 否则音画会差约 0.1~0.2 秒；variant>=1 不写 elst（部分 MTK 提取器对 elst 敏感）
        byte[] edts = null;
        if (variant == 0 && trackId == 1 && t.count > 0 && t.cto[0] > 0) {
            byte[] elst = new byte[16];
            put32(elst, 0, 1);              // entry_count
            put32(elst, 4, movieMs);        // segment_duration（mvhd 时间刻度）
            put32(elst, 8, t.cto[0]);       // media_time（mdhd 时间刻度）
            put16(elst, 12, 1);             // media_rate_integer
            put16(elst, 14, 0);             // media_rate_fraction
            edts = boxBytes("edts", fullBox("elst", 0, 0, elst));
        }
        ArrayList<byte[]> parts = new ArrayList<byte[]>();
        parts.add(tk);
        if (edts != null) parts.add(edts);
        parts.add(boxBytes("mdia", mdia.toByteArray()));
        return boxBytes("trak", concat(parts));
    }

    private static int indexOf(byte[] d, String tag) {
        byte[] t = new byte[4];
        for (int i = 0; i < 4; i++) t[i] = (byte) tag.charAt(i);
        outer:
        for (int i = 0; i + 4 <= d.length; i++) {
            for (int j = 0; j < 4; j++) if (d[i + j] != t[j]) continue outer;
            return i;
        }
        return -1;
    }

    /** 按分辨率/帧率查 H.264 等级表，返回内容真正需要的最小 level_idc */
    private static int requiredLevel(int w, int h, double fps) {
        if (w <= 0 || h <= 0) return 51;
        int fs = ((w + 15) / 16) * ((h + 15) / 16);
        double mbps = fs * fps;
        int[][] tab = {
                {31, 3600, 108000}, {40, 8192, 245760}, {42, 8704, 522240},
                {50, 22080, 589824}, {51, 36864, 983040}, {52, 36864, 2073600}};
        for (int[] r : tab) if (fs <= r[1] && mbps <= r[2]) return r[0];
        return 52;
    }

    /** 把 avcC 与其中 SPS 的 level 信令下调到内容所需等级（只降不升），提升低配硬解兼容性 */
    private static byte[] relaxAvcLevel(byte[] stsd, int w, int h, double fps) {
        int idx = indexOf(stsd, "avcC");
        if (idx < 0 || idx + 8 >= stsd.length) return stsd;
        int p = idx + 4;
        int cur = stsd[p + 3] & 0xff;
        int need = requiredLevel(w, h, fps);
        if (need >= cur) return stsd;
        byte[] out = stsd.clone();
        out[p + 3] = (byte) need;
        int q = p + 4;      // lengthSizeMinusOne
        q += 1;
        if (q >= out.length) return out;
        int numSps = out[q] & 0x1f;
        q += 1;
        for (int i = 0; i < numSps && q + 2 <= out.length; i++) {
            int len = ((out[q] & 0xff) << 8) | (out[q + 1] & 0xff);
            q += 2;
            if (len >= 4 && q + len <= out.length && (out[q] & 0x1f) == 7) out[q + 3] = (byte) need;
            q += len;
        }
        return out;
    }

    private static byte[] runLength(int[] values, int count, int ver) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(body);
        int runs = 0;
        int run = 0;
        int prev = 0;
        for (int i = 0; i < count; i++) {
            int v = values[i];
            if (i > 0 && v == prev) run++;
            else {
                if (i > 0) { writePair(dos, run, prev, ver); runs++; }
                run = 1;
                prev = v;
            }
        }
        if (count > 0) { writePair(dos, run, prev, ver); runs++; }
        try {
            dos.flush();
            byte[] pairs = body.toByteArray();
            ByteArrayOutputStream out = new ByteArrayOutputStream(pairs.length + 4);
            DataOutputStream d2 = new DataOutputStream(out);
            d2.writeInt(runs);
            d2.write(pairs);
            d2.flush();
            return out.toByteArray();
        } catch (IOException ignored) { }
        return new byte[4];
    }

    private static void writePair(DataOutputStream dos, int count, int value, int ver) {
        try {
            dos.writeInt(count);
            dos.writeInt(ver == 1 ? value : (value & 0x7fffffff));
        } catch (IOException ignored) { }
    }

    private static byte[] stts(SampleTable t) {
        return fullBox("stts", 0, 0, runLength(t.dur, t.count, 0));
    }

    private static byte[] ctts(SampleTable t) {
        boolean any = false;
        boolean neg = false;
        for (int i = 0; i < t.count; i++) {
            if (t.cto[i] != 0) any = true;
            if (t.cto[i] < 0) neg = true;
        }
        if (!any) return null;
        return fullBox("ctts", neg ? 1 : 0, 0, runLength(t.cto, t.count, neg ? 1 : 0));
    }

    private static byte[] stsz(SampleTable t) {
        boolean uniform = true;
        int first = t.count > 0 ? t.size[0] : 0;
        for (int i = 1; i < t.count; i++) if (t.size[i] != first) { uniform = false; break; }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(body);
        try {
            if (uniform) {
                dos.writeInt(first);
                dos.writeInt(t.count);
            } else {
                dos.writeInt(0);
                dos.writeInt(t.count);
                for (int i = 0; i < t.count; i++) dos.writeInt(t.size[i]);
            }
            dos.flush();
        } catch (IOException ignored) { }
        return fullBox("stsz", 0, 0, body.toByteArray());
    }

    private static byte[] stss(SampleTable t) {
        int keys = 0;
        for (int i = 0; i < t.count; i++) if (t.sync[i]) keys++;
        if (keys == 0 || keys == t.count) return null;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(body);
        try {
            dos.writeInt(keys);
            for (int i = 0; i < t.count; i++) if (t.sync[i]) dos.writeInt(i + 1);
            dos.flush();
        } catch (IOException ignored) { }
        return fullBox("stss", 0, 0, body.toByteArray());
    }
}
