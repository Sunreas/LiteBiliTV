package com.litebili.tv.core;

import android.content.Context;
import android.content.SharedPreferences;

/** 轻量偏好存储：设置 + 本地观看历史 + 搜索历史。 */
public class Prefs {
    private static SharedPreferences sp;

    public static void init(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("litebili", Context.MODE_PRIVATE);
    }

    public static String getString(String k, String d) {
        return sp.getString(k, d);
    }

    public static void putString(String k, String v) {
        sp.edit().putString(k, v).apply();
    }

    public static int getInt(String k, int d) {
        return sp.getInt(k, d);
    }

    public static void putInt(String k, int v) {
        sp.edit().putInt(k, v).apply();
    }

    public static boolean getBool(String k, boolean d) {
        return sp.getBoolean(k, d);
    }

    public static void putBool(String k, boolean v) {
        sp.edit().putBoolean(k, v).apply();
    }

    // ---------- 播放设置 ----------
    /** 默认清晰度：0=自动(1080P 优先，不可用时自动降级)，其它为 qn 值 80/64/32/16 */
    public static int quality() { return getInt("quality", 0); }
    public static void setQuality(int q) { putInt("quality", q); }

    public static float speed() {
        try { return Float.parseFloat(getString("speed", "1.0")); } catch (Exception e) { return 1f; }
    }
    public static void setSpeed(float s) { putString("speed", String.valueOf(s)); }

    public static boolean dmOn() { return getBool("dm_on", true); }
    public static void setDmOn(boolean b) { putBool("dm_on", b); }

    /** 弹幕不透明度 1.0 / 0.6 / 0.3 */
    public static float dmAlpha() {
        try { return Float.parseFloat(getString("dm_alpha", "1.0")); } catch (Exception e) { return 1f; }
    }
    public static void setDmAlpha(float a) { putString("dm_alpha", String.valueOf(a)); }

    /** 弹幕显示区域占屏幕比例：0.25 / 0.5 / 1.0 */
    public static float dmArea() {
        try { return Float.parseFloat(getString("dm_area", "0.5")); } catch (Exception e) { return 0.5f; }
    }
    public static void setDmArea(float a) { putString("dm_area", String.valueOf(a)); }

    /** 弹幕字号倍数：0.8 / 1.0 / 1.25 */
    public static float dmSize() {
        try { return Float.parseFloat(getString("dm_size", "1.0")); } catch (Exception e) { return 1f; }
    }
    public static void setDmSize(float s) { putString("dm_size", String.valueOf(s)); }

    public static int dmColor() { return getInt("dm_color", 0xFFFFFF); }
    public static void setDmColor(int c) { putInt("dm_color", c); }

    // ---------- 本地观看历史 ----------
    /** 视频条目 JSON 数组，最近观看在前，最多保留 60 条 */
    public static String historyJson() { return getString("history", "[]"); }
    public static void saveHistoryJson(String json) { putString("history", json); }

    public static void addSearchHistory(String kw) {
        if (kw == null) return;
        kw = kw.trim();
        if (kw.isEmpty()) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(getString("search_history", "[]"));
            java.util.ArrayList<String> list = new java.util.ArrayList<String>();
            list.add(kw);
            for (int i = 0; i < arr.length() && list.size() < 12; i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty() && !s.equals(kw)) list.add(s);
            }
            org.json.JSONArray out = new org.json.JSONArray();
            for (String s : list) out.put(s);
            putString("search_history", out.toString());
        } catch (Exception ignored) { }
    }

    public static java.util.List<String> searchHistory() {
        java.util.ArrayList<String> list = new java.util.ArrayList<String>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(getString("search_history", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) list.add(s);
            }
        } catch (Exception ignored) { }
        return list;
    }

    public static void clearSearchHistory() { putString("search_history", "[]"); }

    public static String cookieStore() { return getString("cookies", ""); }
    public static void saveCookieStore(String v) { putString("cookies", v); }
}
