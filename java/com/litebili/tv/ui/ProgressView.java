package com.litebili.tv.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.litebili.tv.core.Ui;

/** 极简播放进度条（Canvas 绘制，非交互，不抢焦点）。 */
public class ProgressView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint prog = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float ratio = 0f;

    public ProgressView(Context c) {
        super(c);
        track.setColor(0x55FFFFFF);
        prog.setColor(Ui.PINK);
        knob.setColor(Ui.WHITE);
    }

    public void setProgress(long pos, long total) {
        float r = total > 0 ? pos / (float) total : 0f;
        if (r < 0) r = 0;
        if (r > 1) r = 1;
        // 0.0005 阈值会让长视频累计好几秒才重绘一次，导致看起来「进度条不走」；改为 0.00002（由 500ms tick 限频）
        if (Math.abs(r - ratio) > 0.00002f) {
            ratio = r;
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cy = h / 2f;
        float th = Math.max(2f, Ui.u(6));
        float r = th / 2f;
        rect.set(0, cy - r, w, cy + r);
        canvas.drawRoundRect(rect, r, r, track);
        float px = w * ratio;
        if (px > 0) {
            rect.set(0, cy - r, Math.max(th, px), cy + r);
            canvas.drawRoundRect(rect, r, r, prog);
        }
        float kr = Math.max(3f, Ui.u(9));
        float kx = Math.max(kr, Math.min(w - kr, px));
        canvas.drawCircle(kx, cy, kr, knob);
    }
}
