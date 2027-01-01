package com.litebili.tv.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.litebili.tv.core.Ui;

import java.util.ArrayList;
import java.util.List;

/** 横向筛选条（分区 / 搜索历史 / 热门搜索 共用），自动横向滚动跟随焦点。 */
public class ChipBar extends HorizontalScrollView {
    public interface OnSelect { void onSelect(int index, String text); }

    private final LinearLayout row;
    private final ArrayList<TextView> chips = new ArrayList<TextView>();
    private final List<String> items = new ArrayList<String>();
    private int selected = -1;
    private OnSelect listener;

    public ChipBar(Context c) {
        super(c);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setClipToPadding(false);
        setFillViewport(false);
        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.u(56), Ui.u(10), Ui.u(56), Ui.u(10));
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    public void setOnSelect(OnSelect l) { listener = l; }

    public void setItems(List<String> list, int selectedIndex) {
        items.clear();
        items.addAll(list);
        selected = selectedIndex;
        row.removeAllViews();
        chips.clear();
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            TextView t = Ui.text(getContext(), items.get(i), 23, Ui.SUB);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.chipBg());
            t.setPadding(Ui.u(24), 0, Ui.u(24), 0);
            t.setLayoutParams(Ui.lpM(LayoutParams.WRAP_CONTENT, Ui.u(48), 0, 0, Ui.u(14), 0));
            t.setFocusable(true);
            t.setFocusableInTouchMode(true);
            t.setClickable(true);
            // 状态顺序必须把「选中+聚焦」放最前：选中态粉字在实心粉底上会完全看不见
            int[][] states = new int[][]{
                    {android.R.attr.state_selected, android.R.attr.state_focused},
                    {android.R.attr.state_selected},
                    {android.R.attr.state_focused},
                    {}
            };
            int[] colors = new int[]{ Ui.WHITE, Ui.PINK, Ui.WHITE, Ui.SUB };
            t.setTextColor(new ColorStateList(states, colors));
            t.setSelected(i == selected);
            t.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { choose(idx); }
            });
            row.addView(t);
            chips.add(t);
        }
    }

    private void choose(int idx) {
        if (idx < 0 || idx >= items.size()) return;
        selected = idx;
        for (int i = 0; i < chips.size(); i++) chips.get(i).setSelected(i == idx);
        if (listener != null) listener.onSelect(idx, items.get(idx));
    }

    public int selectedIndex() { return selected; }

    public TextView chipAt(int i) { return (i >= 0 && i < chips.size()) ? chips.get(i) : null; }

    public void focusSelected() {
        int i = selected >= 0 ? selected : 0;
        if (i < chips.size()) chips.get(i).requestFocus();
    }
}
