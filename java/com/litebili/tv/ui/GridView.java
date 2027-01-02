package com.litebili.tv.ui;

import android.content.Context;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Video;

import java.util.ArrayList;
import java.util.List;

/**
 * 自适应列数网格（ScrollView + 行容器，不依赖 RecyclerView）。
 *
 * 设计要点（低配设备流畅滚动）：
 * 1. 焦点行始终垂直居中：每次卡片获得焦点时把该行平滑滚到视口中央（顶部/底部到极限时才停靠）；
 * 2. 提前预取：以焦点行为中心，向上 2 行、向下 3 行的封面都提前加载，滚过去不会出现空白占位；
 * 3. 提前翻页：焦点接近末尾（距最后一行 ≤ 2 行）或滚动到底部时自动通知加载下一页；
 *    底部只保留一条不可聚焦的小字提示（“正在加载更多…”），焦点永远只落在视频卡片上。
 */
public class GridView extends ScrollView {
    public interface OnCardClick { void onClick(Video v); }
    /** explicit=true 表示用户明确要求（在最底行按 ↓ 等），可忽略失败退避 */
    public interface OnMore { void onMore(boolean explicit); }

    public final ArrayList<FocusCard> cards = new ArrayList<FocusCard>();
    private final LinearLayout col;
    private LinearLayout curRow;
    private int curCount = 0;
    private int cols;
    private final int cardW, thumbH, gapX, gapY, padH;
    private TextView footer;
    private OnCardClick click;
    private OnMore more;
    private int focusedIdx = -1;
    private boolean filling = false;
    private boolean pendingCenter = false;

    private static final int PREFETCH_UP_ROWS = 2;
    private static final int PREFETCH_DOWN_ROWS = 3;
    private static final int LOAD_AHEAD_ROWS = 2;

    public GridView(Context c) {
        this(c, 300, 169, 26, 22, 56);
    }

    /** 允许子页面自定义卡片尺寸与间距（如动态页 3 列紧凑卡片） */
    protected GridView(Context c, float cardWU, float thumbHU, float gapXU, float gapYU, float padHU) {
        super(c);
        cardW = Ui.u(cardWU);
        thumbH = Ui.u(thumbHU);
        gapX = Ui.u(gapXU);
        gapY = Ui.u(gapYU);
        padH = Ui.u(padHU);
        cols = Math.max(2, (Ui.W - padH * 2 + gapX) / (cardW + gapX));

        setFillViewport(true);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);
        setClipToPadding(false);
        setClipChildren(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setPadding(padH, Ui.u(12), padH, Ui.u(20));
        setOverScrollMode(OVER_SCROLL_NEVER);

        col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(col, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 底部提示条：只是文字，永远不参与焦点
        footer = Ui.text(c, "", 20, Ui.DIM);
        footer.setGravity(Gravity.CENTER);
        footer.setFocusable(false);
        footer.setFocusableInTouchMode(false);
        footer.setClickable(false);
        footer.setLayoutParams(new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.u(60)));
        footer.setVisibility(INVISIBLE);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // 左侧竖列导航占了固定宽度，按实际内容宽度重算列数，避免最右一列被裁掉
        if (cards.isEmpty() && w > 0) {
            cols = Math.max(2, (w - padH * 2 + gapX) / (cardW + gapX));
        }
    }

    public int getColumns() { return cols; }
    public int getCardWidth() { return cardW; }

    protected FocusCard makeCard(Context c, Video v) {
        return new FocusCard(c, v, cardW, thumbH);
    }

    public void setOnCardClick(OnCardClick l) { click = l; }
    public void setOnMore(OnMore l) { more = l; }

    /** 追加视频卡片；clear=true 时先清空（并复位滚动与焦点记录）。 */
    public void addVideos(List<Video> list, boolean clear) {
        filling = true;
        if (clear) {
            col.removeAllViews();
            cards.clear();
            curRow = null;
            curCount = 0;
            focusedIdx = -1;
            if (footer.getParent() != null) col.removeView(footer);
            footer.setVisibility(INVISIBLE);
        } else if (footer.getParent() != null) {
            col.removeView(footer);
        }
        for (Video v : list) {
            if (curRow == null || curCount >= cols) {
                curRow = new LinearLayout(getContext());
                curRow.setOrientation(LinearLayout.HORIZONTAL);
                curRow.setClipChildren(false);
                curRow.setClipToPadding(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = gapY;
                col.addView(curRow, rlp);
                curCount = 0;
            }
            final FocusCard card = makeCard(getContext(), v);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = gapX;
            curRow.addView(card, clp);
            cards.add(card);
            curCount++;
            card.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View view) { if (click != null) click.onClick(card.video); }
            });
            card.onFocusAction = new Runnable() {
                @Override public void run() { onCardFocused(cards.indexOf(card)); }
            };
        }
        col.addView(footer);
        filling = false;
        // 封面加载不依赖焦点事件：数据加入后立即主动加载窗口内封面。
        // 修复未自动聚焦卡片（如动态页切 UP）或首卡尚未完成布局拿到焦点时封面空白、必须挪焦点才加载的问题。
        int anchor = (focusedIdx >= 0 && focusedIdx < cards.size()) ? focusedIdx : 0;
        if (!cards.isEmpty()) {
            windowAround(anchor);
            if (!clear && focusedIdx >= 0 && focusedIdx < cards.size()) {
                centerOnCard(cards.get(focusedIdx));
            }
        }
    }

    /** 内容总高度是否尚不足以铺满首屏（含底部一行的余量）。需在本轮布局完成后调用 */
    public boolean isContentShorterThanViewport() {
        int viewH = getHeight();
        if (viewH <= 0) return false;
        int contentH = col.getHeight() + getPaddingTop() + getPaddingBottom();
        return contentH <= viewH + Ui.u(160);
    }

    /** 底部提示文字（不可聚焦） */
    public void setFooter(String text, boolean visible) {
        footer.setText(text == null ? "" : text);
        footer.setVisibility(visible && text != null && text.length() > 0 ? VISIBLE : INVISIBLE);
    }

    public void clearFooter() {
        footer.setText("");
        footer.setVisibility(INVISIBLE);
    }

    public FocusCard cardAt(int index) {
        return (index >= 0 && index < cards.size()) ? cards.get(index) : null;
    }

    public int indexOf(FocusCard c) { return cards.indexOf(c); }

    private void onCardFocused(int index) {
        if (index < 0 || index >= cards.size()) return;
        focusedIdx = index;
        windowAround(index);
        centerOnCard(cards.get(index));
        // 接近末尾：提前加载下一页
        int rows = (cards.size() + cols - 1) / cols;
        int row = index / cols;
        if (rows - 1 - row <= LOAD_AHEAD_ROWS && more != null) more.onMore(false);
    }

    /** 只保留焦点行上下若干行的封面，其余释放；按距焦点行的远近提交加载优先级 */
    public void windowAround(int index) {
        if (index < 0 || cards.isEmpty()) return;
        if (index >= cards.size()) index = cards.size() - 1;
        int focusRow = index / cols;
        int lastRow = (cards.size() - 1) / cols;
        int fromRow = Math.max(0, focusRow - PREFETCH_UP_ROWS);
        int toRow = Math.min(lastRow, focusRow + PREFETCH_DOWN_ROWS);
        int from = fromRow * cols;
        int to = Math.min(cards.size() - 1, (toRow + 1) * cols - 1);
        for (int i = 0; i < cards.size(); i++) {
            FocusCard c = cards.get(i);
            if ((i < from || i > to) && c.image.getDrawable() != null) c.releaseImage();
        }
        // 焦点行 → 下一行 → 上一行 → 更远的行；配合 Img 的优先级队列，先出正在看的封面
        int span = Math.max(focusRow - fromRow, toRow - focusRow);
        for (int d = 0; d <= span; d++) {
            int down = focusRow + d;
            if (down <= toRow) loadRow(down, to, focusRow);
            int up = focusRow - d;
            if (d > 0 && up >= fromRow) loadRow(up, to, focusRow);
        }
    }

    private void loadRow(int row, int to, int focusRow) {
        int start = row * cols;
        int end = Math.min(to, start + cols - 1);
        int priority = Math.abs(row - focusRow);
        for (int i = start; i <= end; i++) {
            if (i >= 0 && i < cards.size()) cards.get(i).loadImage(priority);
        }
    }

    /** 页面重新显示时恢复预取窗口并重新居中 */
    public void restoreWindow() {
        if (cards.isEmpty()) return;
        int idx = (focusedIdx >= 0 && focusedIdx < cards.size()) ? focusedIdx : 0;
        windowAround(idx);
        if (focusedIdx >= 0 && focusedIdx < cards.size()) centerOnCard(cards.get(focusedIdx));
    }

    public void releaseAll() {
        for (FocusCard c : cards) {
            if (c.image.getDrawable() != null) c.releaseImage();
        }
    }

    public void focusCard(int index) {
        FocusCard c = cardAt(index);
        if (c != null) c.requestFocus();
    }

    /** 清空全部内容和图片 */
    public void clearAll() {
        for (FocusCard c : cards) c.releaseImage();
        addVideos(new ArrayList<Video>(), true);
        scrollTo(0, 0);
    }

    // ====================== 焦点行垂直居中 ======================

    /** 让指定卡片所在行居中；若尚未完成布局（高度为 0）则记下标记，等本次布局结束时直接定位 */
    private void centerOnCard(final FocusCard card) {
        if (filling || card == null || card.getParent() == null) return;
        if (getHeight() <= 0 || col.getHeight() <= 0 || card.getHeight() <= 0) {
            pendingCenter = true;
            return;
        }
        pendingCenter = false;
        scrollToCenter(contentTop(card) + card.getHeight() / 2);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (!pendingCenter) return;
        pendingCenter = false;
        if (focusedIdx < 0 || focusedIdx >= cards.size()) return;
        FocusCard c = cards.get(focusedIdx);
        if (c.getHeight() <= 0 || col.getHeight() <= 0 || getHeight() <= 0) return;
        int desired = contentTop(c) + c.getHeight() / 2 - getHeight() / 2;
        int max = Math.max(0, col.getHeight() + getPaddingTop() + getPaddingBottom() - getHeight());
        if (desired < 0) desired = 0;
        if (desired > max) desired = max;
        if (desired != getScrollY()) scrollTo(0, desired);
    }

    /** view 在本 ScrollView 内容坐标系中的 top（scrollY=0 时相对可视区顶部的偏移） */
    private int contentTop(View v) {
        int y = 0;
        while (v != null && v != this) {
            y += v.getTop();
            ViewParent p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        return y;
    }

    private void scrollToCenter(int centerY) {
        int viewH = getHeight();
        if (viewH <= 0 || col.getHeight() <= 0) return;
        int desired = centerY - viewH / 2;
        int max = Math.max(0, col.getHeight() + getPaddingTop() + getPaddingBottom() - viewH);
        if (desired < 0) desired = 0;
        if (desired > max) desired = max;
        if (desired == getScrollY()) return;
        smoothScrollTo(0, desired);
    }

    /**
     * 框架在焦点变化时也会请求“把焦点滚进可视区”，这里直接改成居中，
     * 避免和上面的居中逻辑互相拉扯。
     */
    @Override
    public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
        if (filling || cards.isEmpty()) return false;
        int centerY = -1;
        if (focusedIdx >= 0 && focusedIdx < cards.size()) {
            FocusCard c = cards.get(focusedIdx);
            if (c.getHeight() > 0) centerY = contentTop(c) + c.getHeight() / 2;
        }
        if (centerY < 0) {
            View f = findFocus();
            if (f != null && f != this) centerY = contentTop(f) + f.getHeight() / 2;
            else if (child != null && child != this && rectangle != null) centerY = contentTop(child) + rectangle.centerY();
            else return false;
        }
        scrollToCenter(centerY);
        return true;
    }

    // ====================== 接近底部自动加载 ======================

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (filling || cards.isEmpty() || col.getHeight() <= 0) return;
        int bottom = t + getHeight();
        int contentEnd = col.getHeight() + getPaddingTop() + getPaddingBottom();
        if (contentEnd - bottom <= Ui.u(320) && more != null) more.onMore(false);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN && !cards.isEmpty()) {
            // 焦点已在最后一行还按 ↓：明确请求加载下一页（也用于失败后重试）
            View f = findFocus();
            int idx = (f instanceof FocusCard) ? cards.indexOf(f) : -1;
            if (idx >= 0) {
                int rows = (cards.size() + cols - 1) / cols;
                if (idx / cols >= rows - 1 && more != null) more.onMore(true);
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void setOnClickListener(OnClickListener l) { /* ignore */ }
}
