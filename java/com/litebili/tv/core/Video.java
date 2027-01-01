package com.litebili.tv.core;

import org.json.JSONObject;

/** 视频简要信息（列表卡片 / 历史记录通用）。 */
public class Video {
    public String bvid = "";
    public String title = "";
    public String cover = "";
    public String author = "";
    public String durationText = "";
    public long aid;
    public long cid;
    public long mid;
    public long play;
    public long danmaku;
    public long durationSec;
    public long pubdate;
    /** 动态发布时间文案（如“29分钟前”），仅动态页使用 */
    public String pubTimeText = "";
    /** 观看进度（秒），-1 表示无进度 */
    public long progressSec = -1;
    /** 历史记录时间戳（秒） */
    public long ts;

    public Video() { }

    public Video(String bvid, String title, String cover, String author) {
        this.bvid = bvid;
        this.title = title;
        this.cover = cover;
        this.author = author;
    }

    public String durStr() {
        if (durationSec > 0) return Utils.dur(durationSec);
        if (durationText != null && !durationText.isEmpty()) return durationText;
        return "";
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("bvid", bvid);
            o.put("title", title);
            o.put("cover", cover);
            o.put("author", author);
            o.put("aid", aid);
            o.put("cid", cid);
            o.put("mid", mid);
            o.put("play", play);
            o.put("danmaku", danmaku);
            o.put("durationSec", durationSec);
            o.put("pubdate", pubdate);
            o.put("pubTimeText", pubTimeText);
            o.put("progressSec", progressSec);
            o.put("ts", ts);
        } catch (Exception ignored) { }
        return o;
    }

    public static Video fromJson(JSONObject o) {
        Video v = new Video();
        v.bvid = o.optString("bvid", "");
        v.title = o.optString("title", "");
        v.cover = o.optString("cover", "");
        v.author = o.optString("author", "");
        v.aid = o.optLong("aid", 0);
        v.cid = o.optLong("cid", 0);
        v.mid = o.optLong("mid", 0);
        v.play = o.optLong("play", 0);
        v.danmaku = o.optLong("danmaku", 0);
        v.durationSec = o.optLong("durationSec", 0);
        v.pubdate = o.optLong("pubdate", 0);
        v.pubTimeText = o.optString("pubTimeText", "");
        v.progressSec = o.optLong("progressSec", -1);
        v.ts = o.optLong("ts", 0);
        return v;
    }
}
