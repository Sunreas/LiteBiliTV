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

/** 收藏夹列表。 */
public class FavFolderScreen extends BaseScreen {
    private final RowsView rows;
    private View firstRow;
    private TextView loading;
    private boolean loadingNow = false;
    private boolean dead = false;

    public FavFolderScreen(MainActivity a) {
        super(a);
        rows = new RowsView(a);
        root.addView(rows, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        loading = Ui.text(a, "正在加载收藏夹…", 26, Ui.SUB);
        Ui.focusable(loading);
        loading.setBackground(Ui.focusBg());
        loading.setPadding(Ui.u(20), Ui.u(14), Ui.u(20), Ui.u(14));
        loading.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { load(); }
        });
        rows.addView(loading, Ui.lpM(rows.rowW, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 4, 24, 0, 0));
        load();
    }

    private void load() {
        if (loadingNow || dead || firstRow != null) return;
        loadingNow = true;
        loading.setVisibility(View.VISIBLE);
        loading.setText("正在加载收藏夹…");
        Core.async(() -> Api.favFolders(Api.myMid()), new Core.Done<List<Api.Folder>>() {
            @Override public void ok(List<Api.Folder> list) {
                if (dead) return;
                loadingNow = false;
                loading.setVisibility(View.GONE);
                if (list == null || list.isEmpty()) {
                    rows.addNote("没有找到收藏夹");
                    return;
                }
                for (final Api.Folder f : list) {
                    final long id = f.id;
                    final String title = f.title;
                    View r = rows.addRow(title, "共 " + f.count + " 个视频", new Runnable() {
                        @Override public void run() {
                            act.push(new FavVideoScreen(act, id, title), title);
                        }
                    });
                    if (firstRow == null) firstRow = r;
                }
                if (firstRow != null && act.isTop(FavFolderScreen.this)) firstRow.requestFocus();
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (dead) return;
                loadingNow = false;
                loading.setVisibility(View.VISIBLE);
                loading.setText("加载失败：" + msg + "\n按 OK 重试");
            }
        });
    }

    @Override public void onDestroy() { dead = true; }

    @Override public View defaultFocus() {
        return firstRow != null ? firstRow : loading;
    }

    @Override public String hint() {
        return "方向键 选择   OK 打开收藏夹   返回 上级";
    }
}
