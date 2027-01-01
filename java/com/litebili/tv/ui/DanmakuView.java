package com.litebili.tv.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;

import com.litebili.tv.core.DanmakuItem;
import com.litebili.tv.core.Ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 轻量弹幕层：Canvas 直接绘制，30fps，无 OpenGL、无第三方库。
 *
 * 性能优化：每条「文字 + 颜色 + 字号」的描边文字只光栅化一次并缓存为小位图，
 * 之后每帧只做 drawBitmap（内存 blit），避免 90 条弹幕 × 每帧 2 次 drawText 的光栅化开销；
 * 缓存总上限 3MB，按 LRU 淘汰，弹幕高频重复文本命中率极高。
 * 支持滚动/顶部/底部弹幕、透明度、显示区域、字号调节、本地发送即时上屏。
 */
public class DanmakuView extends View {
    private static class Active {
        String text;
        float tw;
        long start;   // 弹幕时间轴时间(ms)
        int lane;
        int kind;     // 0 滚动 1 顶部 2 底部
        int color;
        boolean dark;
        Bitmap bmp;   // 预渲染文字位图，null 时退回 drawText
        int pad;
    }

    private final List<DanmakuItem> items = new ArrayList<DanmakuItem>();
    private final ArrayList<Active> active = new ArrayList<Active>();
    private int nextIdx = 0;

    private long clockMs = 0;
    private long baseRealtime = 0;
    private boolean playing = false;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blitPaint = new Paint();

    private final LruCache<String, Bitmap> textCache = new LruCache<String, Bitmap>(3 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private float textSize = 40f;
    private float laneH = 54f;
    private float topMargin = 0f;
    private float bottomMargin = 0f;
    private float speed = 0.25f; // px/ms
    private int lanes = 6;

    private float alpha = 1f;
    private float area = 0.5f;
    private float sizeScale = 1f;
    private boolean enabled = true;

    private long[] laneStart = new long[1];
    private float[] laneTw = new float[1];
    private long[] fixedTopUntil = new long[1];
    private long[] fixedBottomUntil = new long[1];

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!playing || !enabled || getVisibility() != VISIBLE) return;
            step(currentTime());
            invalidate();
            postDelayed(this, 33);
        }
    };

    public DanmakuView(Context c) {
        super(c);
        fillPaint.setTextAlign(Paint.Align.LEFT);
        strokePaint.setTextAlign(Paint.Align.LEFT);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        measurePaint.setTextAlign(Paint.Align.LEFT);
        setWillNotDraw(false);
        textSize = 44f * Ui.S;
        measurePaint.setTextSize(textSize);
        fillPaint.setTextSize(textSize);
        strokePaint.setTextSize(textSize);
        strokePaint.setStrokeWidth(Math.max(2f, textSize * 0.085f));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        speed = Math.max(0.12f, w / 7500f);
        layoutMetrics();
        reset();
    }

    private void layoutMetrics() {
        int h = getHeight() > 0 ? getHeight() : Ui.H;
        topMargin = h * 0.02f;
        bottomMargin = h * 0.03f;
        laneH = textSize * 1.34f;
        float usable = Math.max(laneH, h * area - topMargin);
        lanes = Math.max(1, (int) (usable / laneH));
        if (lanes > 16) lanes = 16;
        if (laneStart.length < lanes) {
            laneStart = new long[lanes];
            laneTw = new float[lanes];
            fixedTopUntil = new long[lanes];
            fixedBottomUntil = new long[lanes];
        }
        Arrays.fill(laneStart, -1L);
        Arrays.fill(fixedTopUntil, 0L);
        Arrays.fill(fixedBottomUntil, 0L);
    }

    /** @param on 开关 @param alpha 透明度 @param area 占屏比例 @param size 字号倍数 */
    public void configure(boolean on, float alpha, float area, float size) {
        boolean changed = (this.area != area || this.sizeScale != size);
        this.enabled = on;
        this.alpha = alpha;
        this.area = area;
        this.sizeScale = size;
        textSize = 44f * Ui.S * size;
        measurePaint.setTextSize(textSize);
        fillPaint.setTextSize(textSize);
        strokePaint.setTextSize(textSize);
        strokePaint.setStrokeWidth(Math.max(2f, textSize * 0.085f));
        if (changed || lanes == 0) {
            textCache.evictAll();
            layoutMetrics();
            reset();
        }
        if (on && playing) startLoop(); else stopLoop();
        invalidate();
    }

    public void setDanmaku(List<DanmakuItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        reset();
        invalidate();
    }

    public void clear() {
        items.clear();
        reset();
        invalidate();
    }

    /** 本地发送的弹幕立即上屏（白字 + 深色描边） */
    public void addLocal(String text, long posMs, int color) {
        if (text == null || text.isEmpty()) return;
        DanmakuItem d = new DanmakuItem();
        d.time = posMs / 1000f;
        d.mode = 1;
        d.color = color;
        d.text = text;
        int pos = 0;
        while (pos < items.size() && items.get(pos).time <= d.time) pos++;
        items.add(pos, d);
        if (pos < nextIdx) nextIdx = pos;
    }

    /** 播放器每 0.5 秒同步一次进度；跳跃超过 0.8 秒视为 seek，重置轨道 */
    public void setPlayState(long posMs, boolean isPlaying) {
        long cur = currentTime();
        boolean jump = Math.abs(posMs - cur) > 800;
        clockMs = posMs;
        baseRealtime = SystemClock.uptimeMillis();
        playing = isPlaying;
        if (jump) reset();
        if (playing && enabled && getVisibility() == VISIBLE) startLoop();
        else stopLoop();
        invalidate();
    }

    private long currentTime() {
        return playing ? clockMs + (SystemClock.uptimeMillis() - baseRealtime) : clockMs;
    }

    private void startLoop() {
        removeCallbacks(tick);
        post(tick);
    }

    private void stopLoop() {
        removeCallbacks(tick);
    }

    private void reset() {
        active.clear();
        if (laneStart.length < lanes) layoutMetrics();
        Arrays.fill(laneStart, -1L);
        Arrays.fill(fixedTopUntil, 0L);
        Arrays.fill(fixedBottomUntil, 0L);
        float nowSec = currentTime() / 1000f;
        nextIdx = lowerBound(nowSec - 0.15f);
    }

    private int lowerBound(float tSec) {
        int lo = 0, hi = items.size();
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (items.get(m).time < tSec) lo = m + 1;
            else hi = m;
        }
        return lo;
    }

    private void step(long now) {
        if (items.isEmpty()) {
            if (!active.isEmpty()) active.clear();
            return;
        }
        float horizon = now + 60f;
        int guard = 0;
        while (nextIdx < items.size() && items.get(nextIdx).time * 1000f <= horizon && guard++ < 80) {
            DanmakuItem d = items.get(nextIdx++);
            long t = (long) (d.time * 1000f);
            if (t < now - 2000) continue;
            spawn(d, t);
        }
        for (int i = active.size() - 1; i >= 0; i--) {
            Active a = active.get(i);
            boolean end;
            if (a.kind == 0) {
                float x = getWidth() - speed * (now - a.start);
                end = x + a.tw < 0;
            } else {
                end = now > a.start + 4000;
            }
            if (end) active.remove(i);
        }
    }

    /** 预渲染一条弹幕（描边 + 填充）并缓存；超长弹幕不缓存以免撑爆内存 */
    private Bitmap render(String text, int color, boolean dark) {
        String key = text + "|" + (0xFF000000 | color) + "|" + (int) textSize;
        Bitmap cached = textCache.get(key);
        if (cached != null) return cached;
        float w = measurePaint.measureText(text);
        if (w > Ui.W * 1.6f) return null;
        int pad = Math.max(2, (int) Math.ceil(textSize * 0.12f));
        int bw = (int) Math.ceil(w) + pad * 2;
        int bh = (int) Math.ceil(textSize * 1.45f) + pad * 2;
        if (bw <= 0 || bh <= 0) return null;
        try {
            Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            float baseline = pad + textSize;
            strokePaint.setColor(dark ? 0xFFFFFFFF : 0xFF000000);
            strokePaint.setAlpha(210);
            fillPaint.setColor(0xFF000000 | color);
            fillPaint.setAlpha(255);
            cv.drawText(text, pad, baseline, strokePaint);
            cv.drawText(text, pad, baseline, fillPaint);
            textCache.put(key, b);
            return b;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private void spawn(DanmakuItem d, long t) {
        int kind = d.mode == 4 ? 2 : (d.mode == 5 ? 1 : 0);
        float tw = measurePaint.measureText(d.text);
        Active a = new Active();
        a.text = d.text;
        a.tw = tw;
        a.start = t;
        a.color = d.color;
        a.dark = luminance(d.color) < 70;
        if (kind == 0) {
            if (active.size() > 90) return;
            int lane = -1;
            float gap = textSize * 0.85f;
            for (int l = 0; l < lanes; l++) {
                if (laneStart[l] < 0) { lane = l; break; }
                float prevRight = getWidth() - speed * (t - laneStart[l]) + laneTw[l];
                if (prevRight + gap <= getWidth()) { lane = l; break; }
            }
            if (lane < 0) return;
            laneStart[lane] = t;
            laneTw[lane] = tw;
            a.lane = lane;
            a.kind = 0;
        } else if (kind == 1) {
            int lane = -1;
            for (int l = 0; l < lanes; l++) {
                if (fixedTopUntil[l] <= t) { lane = l; break; }
            }
            if (lane < 0) return;
            fixedTopUntil[lane] = t + 4000;
            a.lane = lane;
            a.kind = 1;
        } else {
            int lane = -1;
            for (int l = 0; l < lanes; l++) {
                if (fixedBottomUntil[l] <= t) { lane = l; break; }
            }
            if (lane < 0) return;
            fixedBottomUntil[lane] = t + 4000;
            a.lane = lane;
            a.kind = 2;
        }
        a.bmp = render(d.text, d.color, a.dark);
        a.pad = a.bmp == null ? 0 : Math.max(2, (int) Math.ceil(textSize * 0.12f));
        active.add(a);
    }

    private static int luminance(int color) {
        int r = (color >> 16) & 0xff, g = (color >> 8) & 0xff, b = color & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!enabled || active.isEmpty()) return;
        long now = currentTime();
        int w = getWidth();
        int h = getHeight() > 0 ? getHeight() : Ui.H;
        int fillAlpha = (int) (255 * alpha);
        int strokeAlpha = (int) (210 * alpha);
        blitPaint.setAlpha(fillAlpha);
        for (int i = 0; i < active.size(); i++) {
            Active it = active.get(i);
            float x, baseline;
            if (it.kind == 0) {
                x = w - speed * (now - it.start);
                baseline = topMargin + it.lane * laneH + textSize;
            } else if (it.kind == 1) {
                x = (w - it.tw) / 2f;
                baseline = topMargin + it.lane * laneH + textSize;
            } else {
                x = (w - it.tw) / 2f;
                baseline = h - bottomMargin - it.lane * laneH - (laneH - textSize) * 0.35f;
            }
            if (it.bmp != null) {
                canvas.drawBitmap(it.bmp, x - it.pad, baseline - it.pad - textSize, blitPaint);
            } else {
                strokePaint.setColor(it.dark ? 0xCCFFFFFF : 0xCC000000);
                strokePaint.setAlpha(strokeAlpha);
                fillPaint.setColor(0xFF000000 | it.color);
                fillPaint.setAlpha(fillAlpha);
                canvas.drawText(it.text, x, baseline, strokePaint);
                canvas.drawText(it.text, x, baseline, fillPaint);
            }
        }
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopLoop();
    }
}
