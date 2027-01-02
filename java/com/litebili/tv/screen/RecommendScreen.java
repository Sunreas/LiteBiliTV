package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Video;

import java.util.List;

/**
 * 推荐一级频道（作为左侧一级标题独立存在）：
 * source = 0：WAP 端推荐（移动端网页推荐流 wx/hot）；
 * source = 1：APP 端推荐（手机 App 推荐流 feed/index）。
 * 两个来源各自拥有独立实例、独立分页与焦点记忆，体验与左侧其他一级标题一致。
 */
public class RecommendScreen extends GridScreen {
    private final int source;

    public RecommendScreen(MainActivity a, int source) {
        super(a);
        this.source = source;
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        final int curSource = source;
        Core.async(() -> {
            List<Video> l = (curSource == 1) ? Api.recommendApp(page) : Api.recommendWap(page);
            return new P(l, !l.isEmpty());
        }, done, fail);
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 退出";
    }
}
