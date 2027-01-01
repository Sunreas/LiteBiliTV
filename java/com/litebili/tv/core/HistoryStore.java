package com.litebili.tv.core;

import org.json.JSONArray;
import org.json.JSONObject;

/** 本地观看历史（SharedPreferences 里的 JSON 数组，最多 60 条，含续播进度）。 */
public class HistoryStore {
    public static synchronized void record(String bvid, String title, String cover, String author,
                                           long aid, long cid, long durationSec, long positionSec, boolean finished) {
        if (bvid == null || bvid.isEmpty()) return;
        try {
            JSONArray old = new JSONArray(Prefs.historyJson());
            JSONArray out = new JSONArray();
            JSONObject cur = new JSONObject();
            cur.put("bvid", bvid);
            cur.put("title", title == null ? "" : title);
            cur.put("cover", cover == null ? "" : cover);
            cur.put("author", author == null ? "" : author);
            cur.put("aid", aid);
            cur.put("cid", cid);
            cur.put("durationSec", durationSec);
            cur.put("progressSec", finished ? 0 : Math.max(0, positionSec));
            cur.put("ts", System.currentTimeMillis() / 1000);
            out.put(cur);
            for (int i = 0; i < old.length() && out.length() < 60; i++) {
                JSONObject o = old.optJSONObject(i);
                if (o == null) continue;
                if (bvid.equals(o.optString("bvid", ""))) continue;
                out.put(o);
            }
            Prefs.saveHistoryJson(out.toString());
        } catch (Exception ignored) { }
    }

    /** 返回上次看到的位置（毫秒），不足 4 秒或已看完返回 0 */
    public static synchronized long resumeMs(String bvid) {
        if (bvid == null) return 0;
        try {
            JSONArray arr = new JSONArray(Prefs.historyJson());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (bvid.equals(o.optString("bvid", ""))) {
                    long p = o.optLong("progressSec", 0);
                    long d = o.optLong("durationSec", 0);
                    if (p < 4) return 0;
                    if (d > 0 && p > d - 4) return 0;
                    return p * 1000;
                }
            }
        } catch (Exception ignored) { }
        return 0;
    }
}
