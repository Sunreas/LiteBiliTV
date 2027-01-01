package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Video;

import java.util.List;

/** 首页推荐（B 站首页推荐流，免登录）。 */
public class RecommendScreen extends GridScreen {
    public RecommendScreen(MainActivity a) { super(a); }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        Core.async(() -> {
            List<Video> l = Api.recommend(page);
            return new P(l, l.size() >= 6);
        }, done, fail);
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 退出";
    }
}
