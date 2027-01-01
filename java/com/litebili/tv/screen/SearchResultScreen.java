package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;

/** 搜索结果列表（分页）。 */
public class SearchResultScreen extends GridScreen {
    private final String keyword;

    public SearchResultScreen(MainActivity a, String kw) {
        super(a);
        keyword = kw;
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        Core.async(() -> {
            Api.SearchResult r = Api.search(keyword, page);
            return new P(r.list, page < r.numPages && !r.list.isEmpty());
        }, done, fail);
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 重新搜索";
    }
}
