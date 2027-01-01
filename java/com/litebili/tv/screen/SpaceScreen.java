package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Video;

import java.util.ArrayList;
import java.util.List;

/** 某个 UP 主最近的视频：优先取空间动态，失败则退回按 UP 名搜索并筛选作者。 */
public class SpaceScreen extends GridScreen {
    private final long mid;
    private final String uname;

    public SpaceScreen(MainActivity a, long mid, String name) {
        super(a);
        this.mid = mid;
        this.uname = name == null ? "" : name;
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        Core.async(() -> {
            if (page > 1) return new P(new ArrayList<Video>(), false);
            try {
                Api.DynamicPage dp = Api.spaceDynamic(mid);
                if (dp.list != null && !dp.list.isEmpty()) return new P(dp.list, false);
            } catch (Exception ignored) { }
            // 备用方案：按名字搜索并只保留该作者的视频
            Api.SearchResult sr = Api.search(uname, 1);
            List<Video> out = new ArrayList<Video>();
            for (Video v : sr.list) {
                if (uname.equals(v.author)) out.add(v);
            }
            return new P(out, false);
        }, done, fail);
    }

    @Override protected String emptyText() {
        return "TA 最近没有可显示的视频";
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 上级";
    }
}
