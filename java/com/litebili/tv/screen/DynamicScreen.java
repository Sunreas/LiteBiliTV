package com.litebili.tv.screen;

import android.content.Context;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Img;
import com.litebili.tv.core.Ui;
import com.litebili.tv.ui.FocusCard;
import com.litebili.tv.ui.GridView;

import java.util.ArrayList;
import java.util.List;

/**
 * 关注动态：左列 UP 主筛选（「所有」+ 关注列表），右侧 3 列动态卡片网格。
 * 卡片样式：封面（左下播放/弹幕数、右下时长）+ 两行标题 + 底部「UP 名称 / 发布时间」。
 * 复用 GridView 的焦点行居中、预取与自动翻页，保持与全局一致。
 */
public class DynamicScreen extends GridScreen {
    private static final float THUMB_H = 192;
    private static final float CARD_W = 340;
    private static final int UP_COL_W = 240;

    private ScrollView upScroll;
    private LinearLayout upList;
    private final ArrayList<View> upViews = new ArrayList<View>();
    private final ArrayList<Long> upMids = new ArrayList<Long>();
    private int selectedUpIdx = 0;
    private boolean upsLoaded = false;
    private boolean loadingUps = false;

    private boolean loginView = false;
    private boolean inited = false;
    private String offset = "";
    private View prompt;
    private TextView promptBtn;

    public DynamicScreen(MainActivity a) {
        super(a);
        // GridScreen 已把 grid/status 加进 root，这里重新排成「UP 列 + 动态网格」横向布局
        root.removeView(grid);
        root.removeView(status);

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setBackgroundColor(Ui.BG);

        upScroll = new ScrollView(act);
        upScroll.setVerticalScrollBarEnabled(false);
        upScroll.setHorizontalScrollBarEnabled(false);
        upScroll.setBackgroundColor(0xFF14161C);
        upList = new LinearLayout(act);
        upList.setOrientation(LinearLayout.VERTICAL);
        upList.setPadding(Ui.u(12), Ui.u(16), Ui.u(12), Ui.u(20));
        upScroll.addView(upList, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        body.addView(upScroll, new LinearLayout.LayoutParams(Ui.u(UP_COL_W), LinearLayout.LayoutParams.MATCH_PARENT));

        FrameLayout right = new FrameLayout(act);
        right.addView(grid, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        right.addView(status, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        body.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        root.addView(body, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        addUpItem(-1, "☰  所有", "");
        upViews.get(0).setSelected(true);

        prompt = buildPrompt();
        prompt.setVisibility(View.GONE);
        root.addView(prompt, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override protected GridView createGrid() {
        return new GridView(act, CARD_W, THUMB_H, 18, 18, 28) {
            @Override protected FocusCard makeCard(Context c, com.litebili.tv.core.Video v) {
                return new FocusCard(c, v, getCardWidth(), Ui.u(THUMB_H), true);
            }
        };
    }

    private StateListDrawable upBg() {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused},
                Ui.roundStroke(0x55FB7299, 12, 2, Ui.PINK));
        sd.addState(new int[]{android.R.attr.state_selected}, Ui.roundStroke(0x33FB7299, 12, 2, Ui.PINK));
        sd.addState(new int[]{android.R.attr.state_focused}, Ui.roundStroke(Ui.FOCUS_BG, 12, 2.5f, Ui.PINK));
        sd.addState(new int[]{}, Ui.round(0x00000000, 12));
        return sd;
    }

    private View addUpItem(final long mid, String name, String face) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(upBg());
        row.setPadding(Ui.u(10), Ui.u(6), Ui.u(10), Ui.u(6));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.u(mid < 0 ? 58 : 62));
        rlp.bottomMargin = Ui.u(6);
        row.setLayoutParams(rlp);
        Ui.focusable(row);

        TextView label = Ui.text(act, name, mid < 0 ? 22 : 19, Ui.SUB);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (face != null && !face.isEmpty()) {
            int av = Ui.u(44);
            ImageView avatar = new ImageView(act);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setBackground(Ui.round(Ui.CARD, 22));
            row.addView(avatar, new LinearLayout.LayoutParams(av, av));
            Img.load(avatar, face, av, av, 60);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Ui.u(10);
            label.setLayoutParams(tlp);
        } else {
            label.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        row.addView(label);
        row.setTag(label);

        final int idx = upViews.size();
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                cancelPendingUpSwitch();
                selectUp(idx);
            }
        });
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                updateUpColors();
                // 焦点移到某个 UP 主上即自动切换右侧视频（200ms 防抖，快速上下连滑不会连发请求）；
                // 焦点离开 UP 列（如移到右侧卡片或左侧频道）时取消未触发的切换。
                if (has) scheduleUpFocusSwitch(idx);
                else cancelPendingUpSwitch();
            }
        });
        upViews.add(row);
        upMids.add(mid);
        upList.addView(row);
        updateUpColors();
        return row;
    }

    private void updateUpColors() {
        for (int i = 0; i < upViews.size(); i++) {
            TextView t = (TextView) upViews.get(i).getTag();
            if (t == null) continue;
            boolean focused = upViews.get(i).isFocused();
            boolean sel = i == selectedUpIdx;
            t.setTextColor(focused ? Ui.WHITE : (sel ? Ui.PINK : Ui.SUB));
        }
    }

    private final android.os.Handler upHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingUpSwitch = null;

    private void cancelPendingUpSwitch() {
        if (pendingUpSwitch != null) {
            upHandler.removeCallbacks(pendingUpSwitch);
            pendingUpSwitch = null;
        }
    }

    private void scheduleUpFocusSwitch(final int idx) {
        cancelPendingUpSwitch();
        if (idx == selectedUpIdx) return;
        final View row = upViews.get(idx);
        pendingUpSwitch = new Runnable() {
            @Override public void run() {
                pendingUpSwitch = null;
                if (idx != selectedUpIdx && row.isFocused() && prompt.getVisibility() != View.VISIBLE) {
                    selectUp(idx);
                }
            }
        };
        upHandler.postDelayed(pendingUpSwitch, 200);
    }

    @Override public void onHide() {
        super.onHide();
        cancelPendingUpSwitch();
    }

    @Override public void onDestroy() {
        super.onDestroy();
        cancelPendingUpSwitch();
    }

    private void selectUp(int idx) {
        cancelPendingUpSwitch();
        if (idx < 0 || idx >= upViews.size() || idx == selectedUpIdx) return;
        selectedUpIdx = idx;
        for (int i = 0; i < upViews.size(); i++) upViews.get(i).setSelected(i == selectedUpIdx);
        updateUpColors();
        offset = "";
        reload();
    }

    private void loadUps() {
        if (upsLoaded || loadingUps) return;
        loadingUps = true;
        final long mid = Api.myMid();
        Core.async(() -> Api.followings(mid, 1, 30), new Core.Done<List<Api.User>>() {
            @Override public void ok(List<Api.User> list) {
                loadingUps = false;
                upsLoaded = true;
                if (list == null || list.isEmpty()) return;
                for (Api.User u : list) {
                    if (u.mid <= 0) continue;
                    addUpItem(u.mid, u.name, u.face);
                }
            }
        }, e -> loadingUps = false);
    }

    private View buildPrompt() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Ui.BG);
        TextView tip = Ui.text(act, "登录后查看关注 UP 主的视频动态", 28, Ui.SUB);
        box.addView(tip);
        TextView tip2 = Ui.text(act, "手机打开哔哩哔哩 App 扫一扫即可登录", 21, Ui.DIM);
        LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        t2lp.topMargin = Ui.u(14);
        box.addView(tip2, t2lp);
        promptBtn = Ui.text(act, "扫码登录", 26, Ui.WHITE, true);
        promptBtn.setGravity(Gravity.CENTER);
        promptBtn.setBackground(Ui.btnBg());
        promptBtn.setPadding(Ui.u(40), 0, Ui.u(40), 0);
        Ui.focusable(promptBtn);
        promptBtn.setOnClickListener(v -> act.openLogin());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.u(60));
        blp.topMargin = Ui.u(34);
        box.addView(promptBtn, blp);
        return box;
    }

    private void showPrompt() {
        prompt.setVisibility(View.VISIBLE);
        grid.setVisibility(View.GONE);
        upScroll.setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        grid.releaseAll();
        promptBtn.requestFocus();
    }

    private void hidePrompt() {
        prompt.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
        upScroll.setVisibility(View.VISIBLE);
    }

    @Override protected void reload() {
        offset = "";
        super.reload();
    }

    @Override protected void fetch(int page, final Core.Done<P> done, final Core.Fail fail) {
        final String off = offset;
        final long up = selectedUpIdx > 0 && selectedUpIdx < upMids.size() ? upMids.get(selectedUpIdx) : -1;
        Core.async(() -> up < 0 ? Api.dynamic(off) : Api.spaceDynamic(up, off),
                new Core.Done<Api.DynamicPage>() {
                    @Override public void ok(Api.DynamicPage dp) {
                        long curUp = selectedUpIdx > 0 && selectedUpIdx < upMids.size()
                                ? upMids.get(selectedUpIdx) : -1;
                        // 游标只在仍是同一 UP 同一分页链时推进；快速连切 UP 时旧响应不会污染新 UP 的 offset
                        if (up == curUp && off.equals(offset)) offset = dp.offset;
                        boolean more = dp.hasMore && dp.offset != null && !dp.offset.isEmpty() && !dp.list.isEmpty();
                        done.ok(new P(dp.list, more));
                    }
                }, fail);
    }

    @Override public void onShow() {
        boolean lg = Api.isLogin();
        if (!inited || lg != loginView) {
            inited = true;
            loginView = lg;
            started = false;
            upsLoaded = false;
            if (lg) {
                hidePrompt();
                loadUps();
                super.onShow();
            } else {
                gen++;
                loading = false;
                grid.clearAll();
                showPrompt();
            }
        } else if (lg) {
            loadUps();
            super.onShow();
        } else {
            showPrompt();
        }
    }

    @Override public void onResume() {
        super.onResume();
        if (Api.isLogin() != loginView) onShow();
    }

    @Override public View defaultFocus() {
        if (prompt.getVisibility() == View.VISIBLE) return promptBtn;
        if (!grid.cards.isEmpty()) return grid.cards.get(0);
        return upViews.isEmpty() ? null : upViews.get(0);
    }

    @Override protected void onFailed(int g, int p, String msg) {
        if ("账号未登录".equals(msg)) {
            Api.logout();
            loginView = false;
            upsLoaded = false;
            loading = false;
            grid.clearAll();
            showPrompt();
            Ui.toast(act, "登录已失效，请重新扫码登录");
            return;
        }
        super.onFailed(g, p, msg);
    }

    /** 动态页禁止网格自动抢焦点：UP 自动切换加载完视频后焦点仍留在 UP 列，方便连续上下挑选 */
    @Override protected boolean canAutoFocus() {
        return false;
    }

    @Override public String hint() {
        return "↑↓ 移到 UP 自动换右侧（焦点留在 UP）   ←/→ 切到视频列表   OK 播放   返回 退出";
    }
}
