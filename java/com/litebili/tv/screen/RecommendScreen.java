package com.litebili.tv.screen;

import android.view.View;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Video;
import com.litebili.tv.ui.ChipBar;

import java.util.Arrays;
import java.util.List;

/**
 * 首页推荐（细分为两种不同推荐池）：
 * 0 = WAP 端推荐（官方移动端网页 m.bilibili.com 首页流接口 wx/hot）；
 * 1 = APP 端推荐（官方手机 App 首页流接口 /x/v2/feed/index）。
 * 顶部标签切换并记忆上次选择；切换后选择框留在标签上，按 ↓ 进入视频列表。
 */
public class RecommendScreen extends GridScreen {
    private static final String[] SOURCES = {"WAP 端推荐", "APP 端推荐"};
    private ChipBar bar;
    private int source;

    public RecommendScreen(MainActivity a) {
        super(a);
        source = Prefs.getInt("rcmd_source", 0);
        if (source < 0 || source >= SOURCES.length) source = 0;
        bar = new ChipBar(a);
        bar.setItems(Arrays.asList(SOURCES), source);
        setTop(bar, Ui.u(68));
        bar.setOnSelect((idx, text) -> {
            if (idx < 0 || idx >= SOURCES.length || idx == source) return;
            source = idx;
            Prefs.putInt("rcmd_source", source);
            reload();
        });
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        final int curSource = source;
        Core.async(() -> {
            List<Video> l = (curSource == 1) ? Api.recommendApp(page) : Api.recommendWap(page);
            return new P(l, !l.isEmpty());
        }, done, fail);
    }

    @Override protected boolean canAutoFocus() {
        // 切换推荐来源后选择框留在来源标签上，方便继续左右切换或按 ↓ 进入列表
        return false;
    }

    @Override public View defaultFocus() {
        return defaultBarFocus();
    }

    private View defaultBarFocus() {
        if (bar != null) {
            int i = Math.max(0, bar.selectedIndex());
            if (bar.chipAt(i) != null) return bar.chipAt(i);
            if (bar.chipAt(0) != null) return bar.chipAt(0);
        }
        return super.defaultFocus();
    }

    @Override public String hint() {
        return "上方 ←/→ 选择 WAP 或 APP 推荐   OK 切换   ↓ 进入视频   视频上 OK 播放";
    }
}
