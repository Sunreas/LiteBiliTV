package com.litebili.tv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.litebili.tv.core.Ui;

/** 纵向列表容器：设置页 / 收藏夹 / 关注列表 / 说明页 通用。 */
public class RowsView extends ScrollView {
    public final LinearLayout col;
    public final int rowW;

    public RowsView(Context c) {
        super(c);
        setFillViewport(false);
        setVerticalScrollBarEnabled(false);
        setClipToPadding(false);
        setClipChildren(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setPadding(Ui.u(56), Ui.u(16), Ui.u(56), Ui.u(36));
        col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        addView(col, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        rowW = Ui.u(880);
    }

    public void clear() { col.removeAllViews(); }

    public TextView addHeader(String s) {
        TextView t = Ui.text(getContext(), s, 22, Ui.DIM);
        t.setPadding(Ui.u(4), Ui.u(20), 0, Ui.u(10));
        col.addView(t);
        return t;
    }

    public TextView addNote(String s) {
        TextView t = Ui.text(getContext(), s, 22, Ui.SUB);
        t.setLineSpacing(Ui.u(8), 1.15f);
        t.setPadding(Ui.u(4), Ui.u(16), Ui.u(4), Ui.u(8));
        col.addView(t, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return t;
    }

    /** 可聚焦的段落块（用于说明/免责声明，保证 D-pad 可滚动） */
    public TextView addBlock(String text) {
        TextView t = Ui.text(getContext(), text, 22, Ui.TEXT);
        t.setLineSpacing(Ui.u(9), 1.18f);
        t.setBackground(Ui.focusBg());
        t.setPadding(Ui.u(24), Ui.u(18), Ui.u(24), Ui.u(18));
        t.setFocusable(true);
        t.setFocusableInTouchMode(true);
        Ui.scaleOnFocus(t, 1.006f);
        LinearLayout.LayoutParams lp = Ui.lpM(rowW, LinearLayout.LayoutParams.WRAP_CONTENT, 0, 0, 0, Ui.u(12));
        col.addView(t, lp);
        return t;
    }

    public void addView(View v, LinearLayout.LayoutParams lp) { col.addView(v, lp); }

    /** 一行可聚焦条目：标题 + 右侧说明 + 箭头 */
    public LinearLayout addRow(String title, String sub, Runnable onClick) {
        final Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(onClick != null);
        row.setFocusableInTouchMode(false);
        row.setBackground(onClick != null ? Ui.focusBg() : null);
        row.setPadding(Ui.u(28), 0, Ui.u(22), 0);
        row.setLayoutParams(Ui.lpM(rowW, Ui.u(72), 0, 0, 0, Ui.u(12)));

        TextView t = Ui.text(c, title, 26, onClick != null ? Ui.TEXT : Ui.SUB);
        row.addView(t, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (sub != null && !sub.isEmpty()) {
            TextView s = Ui.text(c, sub, 19, Ui.SUB);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            slp.leftMargin = Ui.u(16);
            row.addView(s, slp);
        }
        if (onClick != null) {
            TextView arrow = Ui.text(c, "›", 30, Ui.PINK);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            alp.leftMargin = Ui.u(14);
            row.addView(arrow, alp);
            row.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { onClick.run(); } });
            Ui.scaleOnFocus(row, 1.012f);
        }
        col.addView(row);
        return row;
    }
}
