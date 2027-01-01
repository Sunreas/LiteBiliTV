package com.litebili.tv.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 单条弹幕。字段保持最小化，1000 条弹幕约占用几十 KB。 */
public class DanmakuItem {
    public float time;   // 出现时间（秒）
    public int mode;     // 1-3 滚动, 4 底部, 5 顶部, 6 逆向滚动
    public int color;    // RGB
    public String text = "";

    private static final Pattern P = Pattern.compile("<d p=\"([^\"]+)\">([^<]*)</d>");

    /** 解析弹幕 XML，返回按时间排序的列表。 */
    public static List<DanmakuItem> parseXml(String xml) {
        ArrayList<DanmakuItem> list = new ArrayList<DanmakuItem>();
        if (xml == null) return list;
        Matcher m = P.matcher(xml);
        while (m.find()) {
            try {
                String p = m.group(1);
                String[] a = p.split(",");
                if (a.length < 4) continue;
                DanmakuItem d = new DanmakuItem();
                d.time = Float.parseFloat(a[0]);
                d.mode = (int) Float.parseFloat(a[1]);
                d.color = (int) Float.parseFloat(a[3]) & 0xFFFFFF;
                d.text = unescape(m.group(2));
                if (d.text == null || d.text.trim().isEmpty()) continue;
                if (d.text.length() > 60) d.text = d.text.substring(0, 60);
                if (d.mode < 1 || d.mode > 6) continue;
                list.add(d);
            } catch (Exception ignored) { }
        }
        Collections.sort(list, new Comparator<DanmakuItem>() {
            @Override public int compare(DanmakuItem x, DanmakuItem y) {
                return Float.compare(x.time, y.time);
            }
        });
        return list;
    }

    private static String unescape(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'");
    }
}
