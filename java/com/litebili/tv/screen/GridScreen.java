package com.litebili.tv.screen;

import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Video;
import com.litebili.tv.ui.GridView;

import java.util.ArrayList;
import java.util.List;

/**
 * 通用分页网格页：加载中/失败重试/空状态/自动翻页 全部统一处理。
 * 翻页不再依赖底部的“加载更多”焦点条：焦点接近末尾时自动加载，底部仅显示不可聚焦的小字状态。
 */
public abstract class GridScreen extends BaseScreen {
    public static class P {
        public List<Video> list = new ArrayList<Video>();
        public boolean more = true;
        public P() { }
        public P(List<Video> l, boolean m) { list = l; more = m; }
    }

    protected GridView grid;
    protected TextView status;
    protected int page = 1;
    protected boolean loading = false;
    protected boolean hasMore = true;
    protected boolean started = false;
    protected boolean failed = false;
    protected int gen = 0;
    private long lastFailAt = 0;
    private int autoFillCount = 0;

    protected GridScreen(MainActivity a) {
        super(a);
        buildGrid();
    }

    protected GridView createGrid() {
        return new GridView(act);
    }

    private void buildGrid() {
        grid = createGrid();
        root.addView(grid, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        status = Ui.text(act, "", 26, Ui.SUB);
        status.setGravity(Gravity.CENTER);
        status.setLineSpacing(Ui.u(8), 1f);
        root.addView(status, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        grid.setOnCardClick(new GridView.OnCardClick() {
            @Override public void onClick(Video v) { openVideo(v, v.progressSec > 0 ? v.progressSec : -1); }
        });
        grid.setOnMore(new GridView.OnMore() {
            @Override public void onMore(boolean explicit) { loadMore(explicit); }
        });
    }

    /** 在网格上方放置固定条（如分区筛选条），并把网格下移 */
    protected void setTop(View v, int heightPx) {
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, heightPx, Gravity.TOP);
        root.addView(v, tlp);
        FrameLayout.LayoutParams glp = (FrameLayout.LayoutParams) grid.getLayoutParams();
        glp.topMargin = heightPx;
        grid.setLayoutParams(glp);
    }

    protected void openVideo(Video v, long progressSec) {
        act.openPlayer(v, progressSec);
    }

    /** 子类实现：后台线程请求第 page 页数据，通过 done/fail 回主线程 */
    protected abstract void fetch(int page, Core.Done<P> done, Core.Fail fail);

    @Override public void onShow() {
        super.onShow();
        grid.restoreWindow();
        if (!started) {
            started = true;
            reload();
        } else {
            scheduleAutoFill();
        }
    }

    @Override public void onHide() {
        super.onHide();
        grid.releaseAll();
    }

    @Override public void onDestroy() {
        gen++;
        grid.clearAll();
    }

    protected void reload() {
        gen++;
        page = 1;
        loading = false;
        hasMore = true;
        failed = false;
        lastFailAt = 0;
        autoFillCount = 0;
        grid.addVideos(new ArrayList<Video>(), true);
        grid.clearFooter();
        grid.scrollTo(0, 0);
        setStatus("加载中…", false);
        load();
    }

    /**
     * @param explicit true = 用户明确操作（最底行按 ↓ 等），忽略失败退避；false = 焦点/滚动触发的自动预加载
     */
    protected void loadMore(boolean explicit) {
        if (loading || !hasMore) return;
        if (!explicit && SystemClock.uptimeMillis() - lastFailAt < 3500) return;
        load();
    }

    @Override public View defaultFocus() {
        if (!grid.cards.isEmpty()) return grid.cards.get(0);
        return null;
    }

    private void load() {
        if (loading || !hasMore) return;
        loading = true;
        final int g = gen;
        final int p = page;
        if (grid.cards.isEmpty() && !failed) setStatus("加载中…", false);
        if (!grid.cards.isEmpty()) grid.setFooter("正在加载更多…", true);
        fetch(p, new Core.Done<P>() {
            @Override public void ok(final P r) { Core.ui(new Runnable() { @Override public void run() { onLoaded(g, p, r); } }); }
        }, new Core.Fail() {
            @Override public void fail(final String msg) { Core.ui(new Runnable() { @Override public void run() { onFailed(g, p, msg); } }); }
        });
    }

    protected void onLoaded(int g, int p, P r) {
        if (g != gen) return;
        loading = false;
        failed = false;
        if (r.list == null) r.list = new ArrayList<Video>();
        if (p == 1 && r.list.isEmpty()) {
            hasMore = false;
            grid.clearFooter();
            setStatus(emptyText(), false);
            return;
        }
        hideStatus();
        // 追加新卡片：GridView 内部会保持当前焦点卡片不动，并把新进入预取窗口的封面补载上
        grid.addVideos(r.list, p == 1);
        hasMore = r.more && !r.list.isEmpty();
        if (hasMore) grid.setFooter("", false);
        else grid.setFooter("— 已经到底啦 —", true);
        page = p + 1;
        if (p == 1 && act.isTop(this) && canAutoFocus()) grid.focusCard(0);
        scheduleAutoFill();
    }

    /** 首屏内容未铺满（如 APP 推荐每批仅 10 条=2 行）时自动续拉下一批补齐，无需用户先挪焦点；上限 3 批防死循环 */
    private void scheduleAutoFill() {
        if (!hasMore || autoFillCount >= 3) return;
        final int g = gen;
        grid.post(new Runnable() {
            @Override public void run() {
                if (g != gen || loading || !hasMore || autoFillCount >= 3) return;
                if (!act.isTop(GridScreen.this)) return;
                if (grid.isContentShorterThanViewport()) {
                    autoFillCount++;
                    loadMore(true);
                }
            }
        });
    }

    protected void onFailed(int g, int p, String msg) {
        if (g != gen) return;
        loading = false;
        if (p == 1 && grid.cards.isEmpty()) {
            failed = true;
            hasMore = true;
            setStatus("加载失败：" + msg + "\n按 OK 键重试", true);
            if (act.isTop(this) && canAutoFocus()) status.requestFocus();
        } else {
            lastFailAt = SystemClock.uptimeMillis();
            Ui.toast(act, "加载失败：" + msg);
            grid.setFooter("加载失败，再按一次 ↓ 重试", true);
        }
    }

    /** 子类可覆盖为 false：禁止加载完成/失败时把焦点自动移到右侧卡片或状态条 */
    protected boolean canAutoFocus() {
        // 焦点在左侧频道栏时，后台加载完成也不抢焦点
        return !act.isLeftTabFocused();
    }

    protected String emptyText() {
        return "这里暂时没有内容";
    }

    protected void setStatus(String text, final boolean retryable) {
        status.setText(text);
        status.setVisibility(View.VISIBLE);
        status.setFocusable(retryable);
        status.setFocusableInTouchMode(false);
        status.setBackground(retryable ? Ui.focusBg() : null);
        int p = Ui.u(30);
        status.setPadding(p, Ui.u(18), p, Ui.u(18));
        status.setOnClickListener(retryable ? new View.OnClickListener() {
            @Override public void onClick(View v) { reload(); }
        } : null);
    }

    protected void hideStatus() {
        status.setVisibility(View.GONE);
    }

    @Override public String hint() {
        return "方向键 选择   OK 播放   返回 上级";
    }
}
