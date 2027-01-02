package com.litebili.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Video;
import com.litebili.tv.screen.BaseScreen;
import com.litebili.tv.screen.DynamicScreen;
import com.litebili.tv.screen.MineScreen;
import com.litebili.tv.screen.PopularScreen;
import com.litebili.tv.screen.RankScreen;
import com.litebili.tv.screen.RecommendScreen;
import com.litebili.tv.screen.SearchScreen;

import java.util.ArrayList;

/** 主界面：左侧竖列 8 个一级频道 + 子页面返回栈，单 Activity 架构，页面切换不额外占内存。 */
public class MainActivity extends Activity {
    private static final String[] TAB_NAMES = {"WAP推荐", "APP推荐", "热门", "排行", "分区", "搜索", "动态", "我的"};

    private FrameLayout content;
    private LinearLayout header;
    private TextView headerTitle, hintBar;
    private final BaseScreen[] roots = new BaseScreen[TAB_NAMES.length];
    private final TextView[] tabViews = new TextView[TAB_NAMES.length];
    private final ArrayList<BaseScreen> subs = new ArrayList<BaseScreen>();
    private final ArrayList<String> subTitles = new ArrayList<String>();
    private final ArrayList<View> focusStack = new ArrayList<View>();
    private final View[] lastRootFocus = new View[TAB_NAMES.length];
    private int curTab = 0;
    private long lastBack = 0;
    private boolean tabsReady = false;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Ui.BG);

        // 左侧竖列频道栏：宽度固定，右侧占满剩余空间
        int sideW = Ui.u(176);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setBackgroundColor(0xFF12141A);
        side.setPadding(Ui.u(16), Ui.u(24), Ui.u(16), Ui.u(16));
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, TAB_NAMES[i], TAB_NAMES[i].length() > 3 ? 26 : 31, Ui.SUB);
            t.setGravity(Gravity.CENTER);
            t.setBackground(tabBg());
            t.setPadding(Ui.u(16), 0, Ui.u(16), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.u(72));
            lp.bottomMargin = Ui.u(10);
            t.setLayoutParams(lp);
            Ui.focusable(t);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { switchTabFromSidebar(idx); }
            });
            t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean hasFocus) { updateTabColors(); }
            });
            tabViews[i] = t;
            side.addView(t);
        }
        root.addView(side, new LinearLayout.LayoutParams(sideW, LinearLayout.LayoutParams.MATCH_PARENT));

        // 右侧：子页面标题栏 + 内容 + 按键提示
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);

        header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(0xFF14161C);
        header.setPadding(Ui.u(40), 0, Ui.u(40), 0);
        header.setVisibility(View.GONE);
        TextView back = Ui.text(this, "← 返回", 24, Ui.PINK);
        header.addView(back);
        headerTitle = Ui.text(this, "", 26, Ui.TEXT, true);
        LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        htlp.leftMargin = Ui.u(22);
        header.addView(headerTitle, htlp);
        right.addView(header, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.u(64)));

        content = new FrameLayout(this);
        right.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        hintBar = Ui.text(this, "", 17, Ui.DIM);
        hintBar.setGravity(Gravity.CENTER_VERTICAL);
        hintBar.setSingleLine(true);
        hintBar.setPadding(Ui.u(40), 0, Ui.u(40), 0);
        right.addView(hintBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.u(34)));

        root.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        setContentView(root);
        tabsReady = true;
        switchTab(0);
    }

    private StateListDrawable tabBg() {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused},
                Ui.roundStroke(0x55FB7299, 14, 2, Ui.PINK));
        sd.addState(new int[]{android.R.attr.state_selected}, Ui.roundStroke(0x33FB7299, 14, 2, Ui.PINK));
        sd.addState(new int[]{android.R.attr.state_focused}, Ui.roundStroke(Ui.FOCUS_BG, 14, 2.5f, Ui.PINK));
        sd.addState(new int[]{}, Ui.round(0x00000000, 14));
        return sd;
    }

    private void updateTabColors() {
        for (int i = 0; i < tabViews.length; i++) {
            TextView t = tabViews[i];
            t.setSelected(i == curTab);
            if (t.isSelected() && t.isFocused()) t.setTextColor(Ui.WHITE);
            else if (t.isFocused()) t.setTextColor(Ui.WHITE);
            else if (i == curTab) t.setTextColor(Ui.PINK);
            else t.setTextColor(Ui.SUB);
        }
    }

    private BaseScreen createRoot(int idx) {
        switch (idx) {
            case 0: return new RecommendScreen(this, 0);
            case 1: return new RecommendScreen(this, 1);
            case 2: return new PopularScreen(this);
            case 3: return new RankScreen(this, false);
            case 4: return new RankScreen(this, true);
            case 5: return new SearchScreen(this);
            case 6: return new DynamicScreen(this);
            default: return new MineScreen(this);
        }
    }

    public void switchTab(int idx) { switchTabInternal(idx, true); }

    /** 用户按 OK 选择左侧频道：只切换右侧内容，选择框稳稳留在当前频道标签上，不跳到相邻标签 */
    private void switchTabFromSidebar(final int idx) {
        if (!tabsReady || idx < 0 || idx >= TAB_NAMES.length) return;
        switchTabInternal(idx, false);
        if (tabViews[idx] != null) {
            tabViews[idx].requestFocus();
            final int fidx = idx;
            tabViews[idx].post(new Runnable() {
                @Override public void run() {
                    if (!isFinishing() && curTab == fidx && tabViews[fidx] != null) tabViews[fidx].requestFocus();
                }
            });
        }
    }

    /** 当前焦点是否停留在左侧频道栏（供网格页面判断不要自动抢走焦点） */
    public boolean isLeftTabFocused() {
        View f = getCurrentFocus();
        if (f == null) return false;
        for (int i = 0; i < tabViews.length; i++) if (tabViews[i] == f) return true;
        return false;
    }

    private void switchTabInternal(int idx, boolean moveFocusToContent) {
        if (!tabsReady || idx < 0 || idx >= TAB_NAMES.length) return;
        if (idx == curTab && subs.isEmpty() && roots[idx] != null && roots[idx].getView().getParent() == content) {
            if (!moveFocusToContent && tabViews[idx] != null) tabViews[idx].requestFocus();
            return;
        }
        View f = getCurrentFocus();
        if (subs.isEmpty() && roots[curTab] != null && roots[curTab].getView().getParent() == content) {
            lastRootFocus[curTab] = f;
            roots[curTab].onHide();
        }
        while (!subs.isEmpty()) {
            BaseScreen s = subs.remove(subs.size() - 1);
            subTitles.remove(subTitles.size() - 1);
            s.onDestroy();
        }
        focusStack.clear();
        content.removeAllViews();
        curTab = idx;
        header.setVisibility(View.GONE);
        if (roots[idx] == null) roots[idx] = createRoot(idx);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        content.addView(roots[idx].getView(), lp);
        roots[idx].onShow();
        updateTabColors();
        hintBar.setText(roots[idx].hint());
        if (moveFocusToContent) {
            View want = lastRootFocus[idx];
            if (want != null && want.getParent() != null) {
                want.requestFocus();
            } else {
                View df = roots[idx].defaultFocus();
                if (df != null) df.requestFocus();
            }
        } else if (tabViews[idx] != null) {
            tabViews[idx].requestFocus();
        }
    }

    public void push(BaseScreen s, String title) {
        if (s == null) return;
        focusStack.add(getCurrentFocus());
        BaseScreen top = currentTop();
        if (top != null) top.onHide();
        subs.add(s);
        subTitles.add(title == null ? "" : title);
        content.removeAllViews();
        content.addView(s.getView(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        header.setVisibility(View.VISIBLE);
        headerTitle.setText(title == null ? "" : title);
        s.onShow();
        hintBar.setText(s.hint());
        View df = s.defaultFocus();
        if (df != null && df.getParent() != null) {
            df.requestFocus();
        } else {
            View v = s.getView();
            v.setFocusable(true);
            v.setFocusableInTouchMode(true);
            v.requestFocus();
        }
    }

    public boolean pop() {
        if (subs.isEmpty()) return false;
        BaseScreen s = subs.remove(subs.size() - 1);
        subTitles.remove(subTitles.size() - 1);
        s.onDestroy();
        content.removeAllViews();
        if (!subs.isEmpty()) {
            BaseScreen t = subs.get(subs.size() - 1);
            content.addView(t.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            t.onShow();
            header.setVisibility(View.VISIBLE);
            headerTitle.setText(subTitles.get(subTitles.size() - 1));
            hintBar.setText(t.hint());
        } else {
            BaseScreen r = roots[curTab];
            content.addView(r.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            r.onShow();
            header.setVisibility(View.GONE);
            hintBar.setText(r.hint());
        }
        View f = focusStack.isEmpty() ? null : focusStack.remove(focusStack.size() - 1);
        if (f != null && f.getParent() != null) {
            f.requestFocus();
        } else {
            BaseScreen t = currentTop();
            View df = t == null ? null : t.defaultFocus();
            if (df != null && df.getParent() != null) df.requestFocus();
        }
        return true;
    }

    public BaseScreen currentTop() {
        if (!subs.isEmpty()) return subs.get(subs.size() - 1);
        return roots[curTab];
    }

    public boolean isTop(BaseScreen s) {
        return s != null && currentTop() == s;
    }

    public void openPlayer(Video v, long progressSec) {
        if (v == null || v.bvid == null || v.bvid.isEmpty()) return;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("bvid", v.bvid);
        i.putExtra("title", v.title == null ? "" : v.title);
        i.putExtra("cover", v.cover == null ? "" : v.cover);
        i.putExtra("author", v.author == null ? "" : v.author);
        i.putExtra("duration", v.durationSec);
        i.putExtra("progress", progressSec);
        i.putExtra("aid", v.aid);
        startActivity(i);
    }

    public void openLogin() {
        startActivity(new Intent(this, LoginActivity.class));
    }

    @Override protected void onResume() {
        super.onResume();
        BaseScreen t = currentTop();
        if (t != null) t.onResume();
    }

    @Override public void onBackPressed() {
        if (pop()) return;
        if (curTab != 0) {
            switchTab(0);
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastBack < 2000) {
            super.onBackPressed();
        } else {
            lastBack = now;
            Ui.toast(this, "再按一次返回键退出");
        }
    }
}
