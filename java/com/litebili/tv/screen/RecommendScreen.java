package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Video;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * 推荐一级频道（作为左侧一级标题独立存在）：
 * source = 0：WAP 端推荐（移动端网页推荐流 wx/hot）；
 * source = 1：APP 端推荐（手机 App 推荐流 feed/index）。
 * 两种来源统一每次 fetch 返回一整批约 20 条数据再整批上屏（APP 端单页约 10 条，后台先合并去重凑足一批），
 * 卡片与封面节奏同热门、WAP 推荐完全一致。两个入口各自拥有独立实例、分页与焦点记忆。
 */
public class RecommendScreen extends GridScreen {
    private final int source;
    private int appCursor = 0;
    private final HashSet<String> seenApp = new HashSet<String>();

    public RecommendScreen(MainActivity a, int source) {
        super(a);
        this.source = source;
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        final int curSource = source;
        Core.async(() -> {
            if (curSource == 0) {
                List<Video> l = Api.recommendWap(page);
                return new P(l, !l.isEmpty());
            }
            // APP 端：后台合并多个 idx 游标批次凑足约 20 条再一次性返回，避免前端分批冒出
            if (page == 1) {
                appCursor = 0;
                seenApp.clear();
            }
            ArrayList<Video> merged = new ArrayList<Video>();
            for (int round = 0; round < 3 && merged.size() < 20; round++) {
                try {
                    List<Video> part = Api.recommendApp(appCursor + 1);
                    appCursor++;
                    for (Video v : part) {
                        if (v == null || v.bvid == null || v.bvid.isEmpty()) continue;
                        if (seenApp.contains(v.bvid)) continue;
                        seenApp.add(v.bvid);
                        merged.add(v);
                    }
                } catch (Exception e) {
                    appCursor++; // 跳过出错游标，避免死磕同一个游标
                    if (merged.isEmpty()) {
                        if (round == 2) throw new java.io.IOException(e.getMessage() != null ? e.getMessage() : "APP 推荐加载失败");
                        continue;
                    }
                    break;
                }
            }
            if (seenApp.size() > 800) seenApp.clear();
            return new P(merged, !merged.isEmpty());
        }, done, fail);
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 退出";
    }
}
