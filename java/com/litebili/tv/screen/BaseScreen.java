package com.litebili.tv.screen;

import android.view.View;
import android.widget.FrameLayout;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Ui;

/** 所有页面的基类：一个全屏 FrameLayout + 生命周期回调。 */
public abstract class BaseScreen {
    protected final MainActivity act;
    protected final FrameLayout root;

    public BaseScreen(MainActivity a) {
        act = a;
        root = new FrameLayout(a);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Ui.BG);
    }

    public View getView() { return root; }

    public void onShow() { }
    public void onResume() { }
    public void onHide() { }
    public void onDestroy() { }

    public View defaultFocus() { return null; }

    public String hint() { return "方向键 选择   OK 确认   返回 上级"; }
}
