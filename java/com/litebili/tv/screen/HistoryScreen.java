package com.litebili.tv.screen;

import org.json.JSONArray;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Video;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** 观看历史：本地记录（含续播进度）与云端历史合并去重。 */
public class HistoryScreen extends GridScreen {
    public HistoryScreen(MainActivity a) { super(a); }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        Core.async(() -> {
            if (page > 1) return new P(new ArrayList<Video>(), false);
            LinkedHashMap<String, Video> map = new LinkedHashMap<String, Video>();
            try {
                JSONArray arr = new JSONArray(Prefs.historyJson());
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject jo = arr.optJSONObject(i);
                    if (jo == null) continue;
                    Video v = Video.fromJson(jo);
                    if (!v.bvid.isEmpty()) map.put(v.bvid, v);
                }
            } catch (Exception ignored) { }
            if (Api.isLogin()) {
                try {
                    List<Video> online = Api.onlineHistory();
                    for (Video o : online) {
                        Video e = map.get(o.bvid);
                        if (e == null) {
                            map.put(o.bvid, o);
                        } else {
                            if (e.progressSec <= 0 && o.progressSec > 0) e.progressSec = o.progressSec;
                            if (e.author == null || e.author.isEmpty()) e.author = o.author;
                            if (e.durationSec == 0) e.durationSec = o.durationSec;
                            if (o.ts > e.ts) e.ts = o.ts;
                        }
                    }
                } catch (Exception ignored) { }
            }
            List<Video> list = new ArrayList<Video>(map.values());
            Collections.sort(list, new Comparator<Video>() {
                @Override public int compare(Video a, Video b) { return Long.compare(b.ts, a.ts); }
            });
            if (list.size() > 60) list = new ArrayList<Video>(list.subList(0, 60));
            return new P(list, false);
        }, done, fail);
    }

    @Override protected String emptyText() {
        return "还没有观看记录\n去首页挑个视频看看吧";
    }

    @Override public String hint() {
        return "方向键 选择   OK 继续播放   返回 上级";
    }
}
