package com.litebili.tv.screen;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Ui;
import com.litebili.tv.ui.RowsView;

import java.util.List;

/** 我的关注：UP 主列表，点进去看 TA 最近的视频动态。 */
public class FollowingScreen extends BaseScreen {
    private final RowsView rows;
    private View firstRow;
    private View moreRow;
    private TextView loadingView;
    private int page = 1;
    private boolean loading = false;
    private boolean dead = false;

    public FollowingScreen(MainActivity a) {
        super(a);
        rows = new RowsView(a);
        root.addView(rows, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        loadingView = Ui.text(a, "正在加载关注列表…", 26, Ui.SUB);
        Ui.focusable(loadingView);
        loadingView.setBackground(Ui.focusBg());
        loadingView.setPadding(Ui.u(20), Ui.u(14), Ui.u(20), Ui.u(14));
        loadingView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (loading || firstRow != null) return;
                loadingView.setText("正在加载关注列表…");
                load();
            }
        });
        rows.addView(loadingView, Ui.lpM(rows.rowW, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 4, 24, 0, 0));
        load();
    }

    private void load() {
        if (loading) return;
        loading = true;
        final int p = page;
        Core.async(() -> Api.followings(Api.myMid(), p), new Core.Done<List<Api.User>>() {
            @Override public void ok(List<Api.User> list) {
                if (dead) return;
                loading = false;
                if (moreRow != null) {
                    rows.col.removeView(moreRow);
                    moreRow = null;
                }
                if (p == 1 && (list == null || list.isEmpty())) {
                    if (loadingView != null) rows.col.removeView(loadingView);
                    loadingView = null;
                    rows.addNote("还没有关注任何 UP 主");
                    return;
                }
                if (p == 1 && loadingView != null) {
                    rows.col.removeView(loadingView);
                    loadingView = null;
                }
                if (list != null) {
                    for (final Api.User u : list) {
                        View r = rows.addRow(u.name, u.sign == null ? "" : u.sign, new Runnable() {
                            @Override public void run() {
                                act.push(new SpaceScreen(act, u.mid, u.name), u.name + " 的视频");
                            }
                        });
                        if (firstRow == null) firstRow = r;
                    }
                    if (list.size() >= 20) {
                        page = p + 1;
                        moreRow = rows.addRow("加载更多关注…", "", new Runnable() {
                            @Override public void run() { load(); }
                        });
                    }
                }
                if (firstRow != null && act.isTop(FollowingScreen.this) && p == 1) firstRow.requestFocus();
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (dead) return;
                loading = false;
                if (loadingView != null) loadingView.setText("加载失败：" + msg + "\n按 OK 重试");
            }
        });
    }

    @Override public void onDestroy() { dead = true; }

    @Override public View defaultFocus() {
        return firstRow != null ? firstRow : loadingView;
    }

    @Override public String hint() {
        return "方向键 选择   OK 查看 TA 的视频   返回 上级";
    }
}
