package com.litebili.tv.screen;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;

/** 某个收藏夹里的视频列表。 */
public class FavVideoScreen extends GridScreen {
    private final long mediaId;

    public FavVideoScreen(MainActivity a, long mediaId, String title) {
        super(a);
        this.mediaId = mediaId;
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        Core.async(() -> {
            Api.FavPage fp = Api.favVideos(mediaId, page);
            return new P(fp.list, fp.hasMore && !fp.list.isEmpty());
        }, done, fail);
    }

    @Override protected String emptyText() {
        return "这个收藏夹里还没有视频";
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 上级";
    }
}
