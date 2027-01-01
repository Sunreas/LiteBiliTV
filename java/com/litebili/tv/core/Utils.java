package com.litebili.tv.core;

import java.security.MessageDigest;
import java.util.Locale;

/** 通用小工具：格式化、MD5、文本清洗。 */
public class Utils {

    public static String fmtCount(long n) {
        if (n < 0) return "0";
        if (n < 10000) return String.valueOf(n);
        if (n < 100000000L) {
            double v = n / 10000.0;
            return trim(v) + "万";
        }
        double v = n / 100000000.0;
        return trim(v) + "亿";
    }

    private static String trim(double v) {
        if (v >= 100) return String.valueOf(Math.round(v));
        String s = String.format(Locale.US, "%.1f", v);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s;
    }

    /** 秒 -> mm:ss 或 h:mm:ss */
    public static String dur(long sec) {
        if (sec < 0) sec = 0;
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    /** 解析 "mm:ss" / "h:mm:ss" */
    public static long parseDur(String s) {
        if (s == null) return 0;
        String[] p = s.trim().split(":");
        long r = 0;
        try {
            for (String x : p) r = r * 60 + Long.parseLong(x.trim());
        } catch (Exception e) {
            return 0;
        }
        return r;
    }

    public static String fmtTime(long ms) {
        return dur(ms / 1000);
    }

    /** Unix 秒 -> "刚刚 / x分钟前 / x小时前 / x天前" */
    public static String relTime(long sec) {
        if (sec <= 0) return "";
        long diff = System.currentTimeMillis() / 1000 - sec;
        if (diff < 60) return "刚刚";
        if (diff < 3600) return (diff / 60) + "分钟前";
        if (diff < 86400) return (diff / 3600) + "小时前";
        if (diff < 86400 * 30) return (diff / 86400) + "天前";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd", Locale.CHINA);
        return f.format(new java.util.Date(sec * 1000));
    }

    public static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] b = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** 去掉搜索结果里的 <em> 高亮标签，并反转义常见实体。 */
    public static String stripHtml(String s) {
        if (s == null) return "";
        String r = s.replaceAll("<[^>]+>", "");
        r = r.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
             .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
             .replace("&nbsp;", " ");
        return r;
    }

    /** 封面地址标准化：补 https、去掉原有 @ 参数后缀、去掉 // 前缀。 */
    public static String normalizePic(String p) {
        if (p == null) return "";
        String s = p.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("//")) s = "https:" + s;
        else if (s.startsWith("http://")) s = "https://" + s.substring(7);
        int at = s.indexOf('@');
        if (at > 0) s = s.substring(0, at);
        return s;
    }

    public static String ellipsis(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
