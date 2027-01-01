package com.litebili.tv.core;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 界面单位与样式工具。
 * 所有尺寸以 1080p 为基准（u 单位），按屏幕高度等比缩放：
 * 720p 设备自动乘 0.667，1080p 为 1，2K/4K 自动放大，避免不同投影仪 DPI 混乱。
 */
public class Ui {
    public static int W, H;
    public static float DENSITY = 1f;
    public static float S = 1f;

    public static final int BG = 0xFF0E0F13;
    public static final int PANEL = 0xFF15171E;
    public static final int CARD = 0xFF1E212B;
    public static final int FOCUS_BG = 0xFF2B3040;
    public static final int PINK = 0xFFFB7299;
    public static final int PINK_DIM = 0x33FB7299;
    public static final int TEXT = 0xFFF3F4F6;
    public static final int SUB = 0xFF9CA3B2;
    public static final int DIM = 0xFF6B7280;
    public static final int WHITE = 0xFFFFFFFF;

    public static void init(Context c) {
        refresh(c);
    }

    public static void refresh(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        W = dm.widthPixels;
        H = dm.heightPixels;
        DENSITY = dm.density;
        // 以 900 为基准（而非 1080）：电视/投影观看距离远，字号整体放大约 1.2 倍
        S = H / 900f;
    }

    /** 设计单位 -> 像素（以 1080p 为基准等比缩放） */
    public static int u(float v) {
        return Math.max(1, Math.round(v * S));
    }

    public static int dp(float v) {
        return Math.round(v * DENSITY);
    }

    public static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius * S);
        return g;
    }

    public static GradientDrawable roundStroke(int fill, float radius, float stroke, int strokeColor) {
        GradientDrawable g = round(fill, radius);
        g.setStroke(Math.max(1, Math.round(stroke * S)), strokeColor);
        return g;
    }

    /** 普通/聚焦两态圆角背景：聚焦时填充 FOCUS_BG + 粉色描边 */
    public static StateListDrawable focusBg() {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_focused}, roundStroke(FOCUS_BG, 10, 2.5f, PINK));
        sd.addState(new int[]{android.R.attr.state_pressed}, roundStroke(FOCUS_BG, 10, 2.5f, PINK));
        sd.addState(new int[]{}, round(0x00000000, 10));
        return sd;
    }

    /** 卡片聚焦背景：半透明粉底 + 描边 */
    public static StateListDrawable cardBg() {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_focused}, roundStroke(0x26FB7299, 12, 2.5f, PINK));
        sd.addState(new int[]{android.R.attr.state_pressed}, roundStroke(0x26FB7299, 12, 2.5f, PINK));
        sd.addState(new int[]{}, round(0x00000000, 12));
        return sd;
    }

    /** 实心按钮背景：普通 FOCUS_BG，聚焦粉色 */
    public static StateListDrawable btnBg() {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_focused}, round(PINK, 10));
        sd.addState(new int[]{android.R.attr.state_pressed}, round(PINK, 10));
        sd.addState(new int[]{}, round(FOCUS_BG, 10));
        return sd;
    }

    public static StateListDrawable chipBg() {
        StateListDrawable sd = new StateListDrawable();
        // 选中+聚焦用半透明粉底 + 白字，避免实心粉底配粉字把文字吞掉
        sd.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused}, roundStroke(0x55FB7299, 22, 2, PINK));
        sd.addState(new int[]{android.R.attr.state_selected}, roundStroke(0x22FB7299, 22, 2, PINK));
        sd.addState(new int[]{android.R.attr.state_focused}, roundStroke(FOCUS_BG, 22, 2.5f, PINK));
        sd.addState(new int[]{}, round(CARD, 22));
        return sd;
    }

    public static TextView text(Context c, String s, float sizeU, int color) {
        return text(c, s, sizeU, color, false);
    }

    public static TextView text(Context c, String s, float sizeU, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(1, sizeU * S));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpM(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(u(l), u(t), u(r), u(b));
        return p;
    }

    public static void scaleOnFocus(View v, final float s) {
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View view, boolean has) {
                view.animate().scaleX(has ? s : 1f).scaleY(has ? s : 1f).setDuration(110).start();
            }
        });
    }

    /** 让普通容器 View 在按方向键时能找到上下左右的焦点 */
    public static void focusable(View v) {
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
    }

    public static void toast(Context c, String msg) {
        try { Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) { }
    }

    public static int full() { return ViewGroup.LayoutParams.MATCH_PARENT; }
    public static int wrap() { return ViewGroup.LayoutParams.WRAP_CONTENT; }
}
