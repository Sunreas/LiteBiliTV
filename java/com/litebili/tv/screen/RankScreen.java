package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Video;
import android.view.View;

import com.litebili.tv.ui.ChipBar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 排行榜 / 分区（同一份榜单接口按 rid 过滤，取前 100 条分页展示）。 */
public class RankScreen extends GridScreen {
    private static final String[] NAMES = {
            "全部", "动画", "音乐", "舞蹈", "游戏", "知识", "科技", "运动", "汽车", "生活",
            "美食", "动物圈", "鬼畜", "时尚", "娱乐", "影视", "纪录片", "电影", "电视剧", "原创"
    };
    private static final int[] RIDS = {
            0, 1, 3, 129, 4, 36, 188, 234, 223, 160,
            211, 217, 119, 155, 5, 181, 177, 23, 11, 168
    };

    private final boolean withChips;
    private ChipBar bar;
    private int rid = 0;
    private volatile List<Video> cache;
    private volatile int cacheRid = -1;

    public RankScreen(MainActivity a, boolean chipsMode) {
        super(a);
        withChips = chipsMode;
        if (withChips) {
            bar = new ChipBar(a);
            bar.setItems(Arrays.asList(NAMES), 0);
            bar.setOnSelect((idx, text) -> {
                rid = RIDS[idx];
                cache = null;
                cacheRid = -1;
                reload();
            });
            setTop(bar, Ui.u(68));
        }
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        final int curRid = rid;
        Core.async(() -> {
            List<Video> all = cache;
            if (all == null || cacheRid != curRid) {
                all = Api.ranking(curRid);
                cache = all;
                cacheRid = curRid;
            }
            int per = 15;
            int from = (page - 1) * per;
            List<Video> slice = new ArrayList<Video>();
            if (from < all.size()) slice.addAll(all.subList(from, Math.min(all.size(), from + per)));
            return new P(slice, from + per < all.size());
        }, done, fail);
    }

    @Override protected boolean canAutoFocus() {
        // 分区模式：切换分区后焦点留在分区条上，按“下”再进入视频列表
        return !withChips;
    }

    @Override public View defaultFocus() {
        if (withChips && bar != null) {
            int i = Math.max(0, bar.selectedIndex());
            if (bar.chipAt(i) != null) return bar.chipAt(i);
            if (bar.chipAt(0) != null) return bar.chipAt(0);
        }
        return super.defaultFocus();
    }

    @Override public String hint() {
        return withChips ? "方向键 选择分区   OK 切换   ↓ 进入视频列表" : "方向键 选择   OK 播放   返回 退出";
    }
}
