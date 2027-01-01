package com.litebili.tv.screen;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Dbg;
import com.litebili.tv.core.Ui;

/** 播放诊断：展示本机解码器真实能力 + 最近播放日志，供截图回传定位 1080P 问题。 */
public class DiagScreen extends BaseScreen {
    private final ScrollView scroll;
    private final TextView body;

    public DiagScreen(MainActivity a) {
        super(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.u(28), Ui.u(20), Ui.u(28), Ui.u(20));

        TextView title = Ui.text(a, "播放诊断（请整屏截图发回）", 28, Ui.TEXT, true);
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        body = new TextView(a);
        body.setTextColor(Ui.SUB);
        body.setTextSize(15);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setPadding(Ui.u(8), Ui.u(12), Ui.u(8), Ui.u(24));
        body.setTextIsSelectable(true);
        scroll.addView(body, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = Ui.u(12);
        col.addView(scroll, slp);

        root.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        refresh();
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        sb.append(Dbg.codecCaps());
        sb.append("\n== 最近播放日志 ==\n");
        sb.append(Dbg.read());
        body.setText(sb.toString());
        scroll.post(new Runnable() {
            @Override public void run() { scroll.fullScroll(View.FOCUS_UP); }
        });
    }

    @Override public void onShow() {
        super.onShow();
        refresh();
    }

    @Override public View defaultFocus() {
        return scroll;
    }

    @Override public String hint() {
        return "方向键 滚动   返回 退出";
    }
}
