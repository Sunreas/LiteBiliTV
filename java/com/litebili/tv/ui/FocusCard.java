package com.litebili.tv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.litebili.tv.core.Img;
import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Utils;
import com.litebili.tv.core.Video;

/** 视频卡片：封面 + 时长角标 + 标题 + UP/播放量；聚焦描边并轻微放大。 */
public class FocusCard extends LinearLayout {
    public final Video video;
    public final ImageView image;
    private final TextView title;
    private final int imgW, imgH;
    private final String imgUrl;
    private View progress;
    private boolean focused = false;
    public Runnable onFocusAction;
    public Runnable onBlurAction;

    public FocusCard(Context c, Video v, int width, int thumbH) {
        this(c, v, width, thumbH, false);
    }

    /** dynamicStyle=true：动态页卡片（封面左下角播放/弹幕数、两行标题、底部 UP 名 + 发布时间） */
    public FocusCard(Context c, Video v, int width, int thumbH, boolean dynamicStyle) {
        super(c);
        video = v;
        setOrientation(VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackground(Ui.cardBg());
        int pad = Ui.u(dynamicStyle ? 6 : 8);
        setPadding(pad, pad, pad, pad);
        LayoutParams self = new LayoutParams(width, LayoutParams.WRAP_CONTENT);
        setLayoutParams(self);

        imgW = width - pad * 2;
        imgH = thumbH;
        imgUrl = v.cover;

        FrameLayout frame = new FrameLayout(c);
        frame.setBackground(Ui.round(Ui.CARD, 8));
        addView(frame, new LayoutParams(LayoutParams.MATCH_PARENT, imgH));

        image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(image, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 历史进度条
        progress = new View(c);
        progress.setBackgroundColor(Ui.PINK);
        progress.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(0, Ui.u(5), Gravity.BOTTOM);
        frame.addView(progress, plp);

        if (dynamicStyle && (v.play > 0 || v.danmaku > 0)) {
            TextView stat = Ui.text(c, "▶ " + Utils.fmtCount(v.play) + "  弹 " + Utils.fmtCount(v.danmaku), 15, Ui.WHITE);
            stat.setBackground(Ui.round(0x99000000, 4));
            stat.setPadding(Ui.u(8), Ui.u(2), Ui.u(8), Ui.u(2));
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            slp.setMargins(Ui.u(6), 0, 0, Ui.u(6));
            frame.addView(stat, slp);
        }

        String dur = v.durStr();
        if (!dur.isEmpty()) {
            TextView badge = Ui.text(c, dur, 15, Ui.WHITE);
            badge.setBackground(Ui.round(0xAA000000, 4));
            badge.setPadding(Ui.u(7), Ui.u(3), Ui.u(7), Ui.u(3));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            blp.setMargins(0, 0, Ui.u(6), Ui.u(6));
            frame.addView(badge, blp);
        }

        title = Ui.text(c, v.title, dynamicStyle ? 21 : 24, Ui.TEXT);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLineSpacing(Ui.u(4), 1f);
        title.setMinHeight(Ui.u(dynamicStyle ? 54 : 62));
        addView(title, Ui.lpM(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 2, dynamicStyle ? 7 : 8, 2, 0));

        if (dynamicStyle) {
            LinearLayout bottom = new LinearLayout(c);
            bottom.setOrientation(LinearLayout.HORIZONTAL);
            bottom.setGravity(Gravity.CENTER_VERTICAL);
            TextView up = Ui.text(c, "UP " + v.author, 17, Ui.SUB);
            up.setSingleLine(true);
            up.setEllipsize(android.text.TextUtils.TruncateAt.END);
            bottom.addView(up, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            if (!v.pubTimeText.isEmpty()) {
                TextView tm = Ui.text(c, v.pubTimeText, 16, Ui.DIM);
                tm.setSingleLine(true);
                LinearLayout.LayoutParams tlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                tlp.leftMargin = Ui.u(10);
                bottom.addView(tm, tlp);
            }
            addView(bottom, Ui.lpM(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 2, 5, 2, 1));
        } else {
            String metaText = v.author;
            if (v.play > 0) metaText = (metaText.isEmpty() ? "" : metaText + " · ") + Utils.fmtCount(v.play) + "播放";
            TextView meta = Ui.text(c, metaText, 17, Ui.SUB);
            meta.setSingleLine(true);
            meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            addView(meta, Ui.lpM(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 2, 5, 2, 1));
        }

        if (v.progressSec > 0 && v.durationSec > 0) {
            int pct = (int) Math.min(100, v.progressSec * 100 / v.durationSec);
            showProgress(pct);
        }

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View view, boolean has) {
                focused = has;
                // 直接缩放，不做属性动画：弱 CPU 上焦点快速移动时省掉每帧位图重采样
                setScaleX(has ? 1.045f : 1f);
                setScaleY(has ? 1.045f : 1f);
                title.setTextColor(has ? Ui.PINK : Ui.TEXT);
                if (has) { if (onFocusAction != null) onFocusAction.run(); }
                else { if (onBlurAction != null) onBlurAction.run(); }
            }
        });
    }

    public void showProgress(int pct) {
        pct = Math.max(2, Math.min(100, pct));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) progress.getLayoutParams();
        lp.width = Math.max(Ui.u(6), imgW * pct / 100);
        progress.setLayoutParams(lp);
        progress.setVisibility(View.VISIBLE);
    }

    public void loadImage() {
        loadImage(100);
    }

    /** priority 越小越优先（焦点行传 0，相邻行传 1…） */
    public void loadImage(int priority) {
        if (imgUrl != null && !imgUrl.isEmpty()) Img.load(image, imgUrl, imgW, imgH, priority);
    }

    public void releaseImage() {
        image.setImageDrawable(null);
        image.setTag("");
    }
}
