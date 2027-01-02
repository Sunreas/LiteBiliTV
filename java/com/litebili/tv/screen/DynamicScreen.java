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
import com.litebili.tv.core.Prefs;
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
    private final ArrayList<Long> upLatestTs = new ArrayList<Long>();
    private final ArrayList<View> upDots = new ArrayList<View>();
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

        addUpItem(-1, "☰  所有", "", 0);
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
            @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
                if (e.getAction() == android.view.KeyEvent.ACTION_DOWN
                        && e.getKeyCode() == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                    View f = findFocus();
                    int idx = f instanceof FocusCard ? cards.indexOf(f) : -1;
                    // 在右侧网格第 1 列按左返回 UP 列时，优先落回当前选中的 UP 标签，而非几何位置最近的第一个 UP
                    if (idx >= 0 && getColumns() > 0 && idx % getColumns() == 0) {
                        DynamicScreen.this.focusSelectedUpTag();
                        return true;
                    }
                }
                return super.dispatchKeyEvent(e);
            }
        };
    }

    private void focusSelectedUpTag() {
        if (upViews.isEmpty()) return;
        int target = (selectedUpIdx >= 0 && selectedUpIdx < upViews.size()) ? selectedUpIdx : 0;
        upViews.get(target).requestFocus();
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

    private View addUpItem(final long mid, String name, String face, long latestTs) {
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
            label.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        row.addView(label);

        // 右侧未读小绿点
        View dot = new View(act);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(0xFF22C55E);
        dot.setBackground(g);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.u(14), Ui.u(14));
        dlp.leftMargin = Ui.u(6);
        dlp.rightMargin = Ui.u(4);
        row.addView(dot, dlp);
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
                if (has) scheduleUpFocusSwitch(idx);
                else cancelPendingUpSwitch();
            }
        });
        row.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, android.view.KeyEvent event) {
                if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                    // 从 UP 列按右键：固定跳到第一行第 1 个视频卡片，不按 UP 行的纵向位置乱跑
                    if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) focusFirstVideo();
                    return true; // 吞掉 DOWN/UP，屏蔽系统默认几何焦点跳转
                }
                return false;
            }
        });
        upViews.add(row);
        upMids.add(mid);
        upLatestTs.add(latestTs);
        upDots.add(dot);
        upList.addView(row);
        refreshDot(idx);
        updateUpColors();
        return row;
    }

    /** 从 UP 列按右键固定跳到第 1 行第 1 个视频卡片 */
    private void focusFirstVideo() {
        if (grid == null || grid.cards == null || grid.cards.isEmpty()) {
            Ui.toast(act, "视频加载中，请稍候");
            return;
        }
        grid.focusCard(0);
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

    // ---------------- 小绿点已读持久化 ----------------

    private long savedReadTs(long mid) {
        try { return Long.parseLong(Prefs.getString("up_read_" + mid, "0")); }
        catch (Throwable t) { return 0; }
    }

    private void markUpRead(long mid, long latestTs) {
        if (mid <= 0) return;
        long ts = latestTs > 0 ? latestTs : (System.currentTimeMillis() / 1000);
        Prefs.putString("up_read_" + mid, String.valueOf(ts));
    }

    private void refreshDot(int i) {
        if (i < 0 || i >= upDots.size()) return;
        long mid = upMids.get(i);
        long latestTs = upLatestTs.get(i);
        View dot = upDots.get(i);
        if (mid <= 0) { dot.setVisibility(View.GONE); return; }
        long readTs = savedReadTs(mid);
        boolean unread = latestTs > 0 ? (latestTs > readTs) : (readTs <= 0);
        dot.setVisibility(unread ? View.VISIBLE : View.GONE);
    }

    private void selectUp(int idx) {
        cancelPendingUpSwitch();
        if (idx < 0 || idx >= upViews.size()) return;
        // 点开/切到该 UP 查看其视频即视为已读：立即去掉小绿点并持久化
        if (idx > 0 && idx < upMids.size()) {
            long um = upMids.get(idx);
            long ts = upLatestTs.get(idx);
            if (um > 0) {
                markUpRead(um, ts);
                upDots.get(idx).setVisibility(View.GONE);
            }
        }
        if (idx == selectedUpIdx) return;
        selectedUpIdx = idx;
        for (int i = 0; i < upViews.size(); i++) upViews.get(i).setSelected(i == selectedUpIdx);
        updateUpColors();
        offset = "";
        reload();
    }

    // ---------------- UP 列表：按最近更新视频时间从新到旧排序 ----------------

    private static final class UpsPack {
        final List<Api.User> users;
        final java.util.HashMap<Long, Long> newest;
        UpsPack(List<Api.User> u, java.util.HashMap<Long, Long> n) { users = u; newest = n; }
    }

    private void loadUps() {
        if (upsLoaded || loadingUps) return;
        loadingUps = true;
        final long mid = Api.myMid();
        Core.async(new Core.Task<UpsPack>() {
            @Override public UpsPack run() throws Exception {
                List<Api.User> users = Api.followings(mid, 1, 50);
                final java.util.HashMap<Long, Long> newest = new java.util.HashMap<Long, Long>();
                // 拉最近 3 页「全部」视频动态，统计每个 UP 最新一条投稿的时间戳（秒）
                String off = "";
                for (int p = 0; p < 3; p++) {
                    Api.DynamicPage dp;
                    try { dp = Api.dynamic(off); } catch (Throwable t) { break; }
                    if (dp == null || dp.list == null) break;
                    for (com.litebili.tv.core.Video v : dp.list) {
                        if (v.mid <= 0) continue;
                        long ts = v.pubdate;
                        Long prev = newest.get(v.mid);
                        if (prev == null || ts > prev) newest.put(v.mid, ts);
                    }
                    if (!dp.hasMore || dp.offset == null || dp.offset.isEmpty() || dp.offset.equals(off)) break;
                    off = dp.offset;
                }
                final List<Api.User> copy = new ArrayList<Api.User>(users);
                java.util.Collections.sort(copy, new java.util.Comparator<Api.User>() {
                    @Override public int compare(Api.User a, Api.User b) {
                        Long ta = newest.get(a.mid), tb = newest.get(b.mid);
                        long va = ta == null ? 0L : ta, vb = tb == null ? 0L : tb;
                        return Long.compare(vb, va); // 最新发布在前，时间相同保持原关注顺序（稳定排序）
                    }
                });
                return new UpsPack(copy, newest);
            }
        }, new Core.Done<UpsPack>() {
            @Override public void ok(UpsPack pack) {
                loadingUps = false;
                upsLoaded = true;
                // 若焦点已在 UP 列，记住焦点所在 UP 以便重排后恢复焦点
                View curFocus = act.getCurrentFocus();
                boolean focusInUps = false;
                View walk = curFocus;
                while (walk != null) { if (walk == upList) { focusInUps = true; break; } walk = (walk.getParent() instanceof View) ? (View) walk.getParent() : null; }
                long focusedMid = -1;
                if (focusInUps) {
                    for (int i = 0; i < upViews.size(); i++) if (upViews.get(i) == curFocus) { focusedMid = upMids.get(i); break; }
                }

                upList.removeAllViews();
                upViews.clear(); upMids.clear(); upLatestTs.clear(); upDots.clear();
                selectedUpIdx = 0;
                addUpItem(-1, "☰  所有", "", 0);
                upViews.get(0).setSelected(true);
                if (pack.users != null) {
                    for (Api.User u : pack.users) {
                        if (u.mid <= 0) continue;
                        Long t = pack.newest.get(u.mid);
                        addUpItem(u.mid, u.name, u.face, t == null ? 0L : t);
                    }
                }
                if (focusInUps && act.isTop(DynamicScreen.this)) {
                    int ni = focusedMid > 0 ? upMids.indexOf(focusedMid) : 0;
                    if (ni >= 0 && ni < upViews.size()) upViews.get(ni).requestFocus();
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
