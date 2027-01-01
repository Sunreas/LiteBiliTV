package com.litebili.tv.core;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 轻量机内诊断日志：写入应用外部文件目录，供"播放诊断"屏展示/截图回传。 */
public final class Dbg {
    private static File file;
    private static final long MAX = 48 * 1024;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    public static void init(Context c) {
        try {
            File d = c.getExternalFilesDir(null);
            if (d == null) d = c.getCacheDir();
            file = new File(d, "litebili_debug.log");
        } catch (Throwable t) {
            file = null;
        }
        log("==== boot sdk=" + Build.VERSION.SDK_INT + " model=" + Build.MODEL + " ====");
    }

    public static synchronized void log(String msg) {
        if (file == null) return;
        try {
            String line = FMT.format(new Date()) + " " + msg + "\n";
            byte[] b = line.getBytes("UTF-8");
            if (file.length() + b.length > MAX) {
                // 保留后半段，避免无限增长
                RandomAccessFile raf = new RandomAccessFile(file, "rw");
                long len = raf.length();
                long keep = Math.max(0, len - MAX / 2);
                byte[] tail = new byte[(int) (len - keep)];
                raf.seek(keep);
                raf.readFully(tail);
                raf.setLength(0);
                raf.seek(0);
                raf.write(tail);
                raf.close();
            }
            FileOutputStream fos = new FileOutputStream(file, true);
            fos.write(b);
            fos.close();
        } catch (Throwable ignored) {
        }
    }

    public static synchronized String read() {
        if (file == null || !file.exists()) return "(无日志)";
        try {
            RandomAccessFile raf = new RandomAccessFile(file, "r");
            byte[] b = new byte[(int) raf.length()];
            raf.readFully(b);
            raf.close();
            return new String(b, "UTF-8");
        } catch (Throwable t) {
            return "(读取失败)";
        }
    }

    /**  dump 本机 H.264/HEVC 解码器真实能力，用于判断 1080P 是否被硬解支持 */
    public static String codecCaps() {
        StringBuilder sb = new StringBuilder();
        sb.append("== 解码器能力 ==\n");
        if (Build.VERSION.SDK_INT < 21) {
            sb.append("API<21 无法查询\n");
            return sb.toString();
        }
        try {
            android.media.MediaCodecList list =
                    new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
            for (android.media.MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!type.equalsIgnoreCase("video/avc") && !type.equalsIgnoreCase("video/hevc")) continue;
                    android.media.MediaCodecInfo.CodecCapabilities cc = info.getCapabilitiesForType(type);
                    android.media.MediaCodecInfo.VideoCapabilities vc = cc.getVideoCapabilities();
                    sb.append(info.getName()).append('\n');
                    sb.append("  type=").append(type);
                    if (Build.VERSION.SDK_INT >= 29) sb.append(" hw=").append(info.isHardwareAccelerated());
                    if (vc != null) {
                        sb.append(" max=").append(vc.getSupportedWidths().getUpper())
                                .append('x').append(vc.getSupportedHeights().getUpper())
                                .append(" fps<=").append((int) vc.getSupportedFrameRates().getUpper());
                    }
                    sb.append('\n');
                    android.media.MediaCodecInfo.CodecProfileLevel[] pl = cc.profileLevels;
                    StringBuilder lv = new StringBuilder();
                    for (int i = 0; i < pl.length && i < 12; i++) {
                        lv.append("p").append(pl[i].profile).append("/L").append(pl[i].level).append(' ');
                    }
                    sb.append("  levels: ").append(lv).append('\n');
                }
            }
        } catch (Throwable t) {
            sb.append("查询失败: ").append(t).append('\n');
        }
        return sb.toString();
    }
}
