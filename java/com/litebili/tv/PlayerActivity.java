package com.litebili.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.DanmakuItem;
import com.litebili.tv.core.Dbg;
import com.litebili.tv.core.HistoryStore;
import com.litebili.tv.core.Http;
import com.litebili.tv.core.Img;
import com.litebili.tv.core.Mp4Muxer;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Ui;
import com.litebili.tv.core.Utils;
import com.litebili.tv.core.Video;
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackParameters;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.extractor.DefaultExtractorsFactory;
import com.google.android.exoplayer2.source.MergingMediaSource;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.google.android.exoplayer2.upstream.HttpDataSource;
import com.google.android.exoplayer2.upstream.FileDataSource;
import com.google.android.exoplayer2.video.VideoSize;
import com.litebili.tv.ui.DanmakuView;
import com.litebili.tv.ui.ProgressView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 全屏播放器：系统 MediaPlayer 硬解 HTML5 MP4 线路 + 轻量弹幕层 + 遥控器控制栏。
 * 支持：清晰度切换、倍速、弹幕（开关/透明度/区域/字号/发送）、选集、相关推荐、
 * 点赞/投币/收藏、续播、本地+云端历史。
 */
public class PlayerActivity extends Activity {
    private interface PanelCb { void onPick(int index); }

    private static final long SEEK_STEP = 10000;
    private static final long HIDE_DELAY = 5000;

    // ---------- 数据 ----------
    private String bvid = "", title = "", author = "", cover = "";
    private long aid = 0, cid = 0;
    private long timelengthMs = 0, durationMs = 0, startAtMs = 0, lastPosMs = 0, durlOffsetMs = 0, segmentDur = 0;
    private int requestQn = 64, curQn = 0, curPageIdx = 0, durlIdx = 0;
    private int dmGen = 0, urlAttempt = 0, fallbackTried = 0, tickCount = 0, playGen = 0;
    private float speed = 1f;
    private boolean liked = false, coined = false, faved = false, completed = false;
    private boolean dead = false, prepared = false, pausedForRestart = false;
    private Mp4Muxer.Cancel muxCancel;
    private int realW = 0, realH = 0;
    /** 像素宽高比（SAR），一般 1.0；按真实显示宽高 = realW * realSar : realH 计算 */
    private float realSar = 1f;
    /** 画面比例模式：0=自动适应（完整显示不拉伸，默认） 1=拉伸全屏 2=裁切填满 */
    private int scaleMode = 0;
    private TextView btnScale;
    /** 本机可用的合流布局（0 faststart+elst / 1 faststart / 2 faststart 无ctts / 3 moov-at-end） */
    private int muxVariant = 0;
    /** CDN 抖动重试轮次（下载全部线路失败后换新地址重试） */
    private int cdnRound = 0;
    /** 流式全部 CDN 候选失败后，重新请求 playurl 换新签名地址重试的轮次 */
    private int streamRetryRound = 0;
    /** 本次播放中 3 组请求头全 403 的 CDN host：整条域名被拒时立即跳过，不再逐个 backup_url 空转 */
    private static final Set<String> BAD_HOSTS = new HashSet<String>();
    /** DASH 合流文件专用：ExoPlayer（自带提取器 + MediaCodec），绕开系统 MediaPlayer 兼容性问题 */
    private SimpleExoPlayer exo;
    private long exoStart = 0;
    /** 当前 ExoPlayer 播放的内容类型：dash=流式 DASH / local=本地合流 MP4 / 其他=直链（不经 ExoPlayer） */
    private String exoTag = "";
    /** DASH 流式播放：视频/音频候选 CDN 与当前候选下标 */
    private boolean dashStream = false;
    private int dashIdx = 0;
    /** 流式播放失败后是否已回退到"下载+本地合流"模式 */
    private boolean muxFallbackTried = false;
    private final List<String> dashV = new ArrayList<String>();
    private final List<String> dashA = new ArrayList<String>();
    /** 按单条轨道分组的候选 URL 列表（同组内字节偏移一致，可在组内做位置保持故障切换） */
    private final List<List<String>> dashVG = new ArrayList<List<String>>();
    private final List<List<String>> dashAG = new ArrayList<List<String>>();
    private final List<Api.PageInfo> pages = new ArrayList<Api.PageInfo>();
    private final List<Integer> qIds = new ArrayList<Integer>();
    private final List<String> qDescs = new ArrayList<String>();
    private final List<String> durls = new ArrayList<String>();
    private final List<String> backups = new ArrayList<String>();
    private final List<Video> related = new ArrayList<Video>();

    // ---------- 播放器 ----------
    private MediaPlayer mp;
    private SurfaceHolder surfaceHolder;
    private boolean surfaceReady = false;
    private boolean wantPrepare = false;
    private long wantStart = 0;
    private int wantAttempt = 0;

    // ---------- 视图 ----------
    private FrameLayout root, ctrlLayer, panel;
    private SurfaceView surface;
    private DanmakuView danmaku;
    private LinearLayout panelList, topBar, bottomBar;
    private TextView titleTop, authorTop, osd, buffering, timeCur, timeDur, panelTitle, errorView;
    private ProgressView progress;
    private EditText sendEdit;
    private TextView btnPlay, btnRew, btnFwd, btnQuality, btnSpeed, btnDm, btnEpisodes, btnRelated, btnLike, btnCoin, btnFav;

    // ---------- 状态 ----------
    private boolean ctrlVisible = false, panelOpen = false, errorShowing = false;
    private View lastCtrlBtn, panelReturnFocus, lastPanelRow;
    private final Handler H = new Handler(Looper.getMainLooper());

    private final Runnable hideTask = new Runnable() {
        @Override public void run() {
            if (!dead && !panelOpen && ctrlVisible && isPlaying()) showCtrl(false, false);
        }
    };

    /** prepare 兜底超时：部分硬解 prepare 卡死不回调，超时按错误处理并触发布局自适应 */
    private final Runnable prepTimeout = new Runnable() {
        @Override public void run() {
            if (!dead && !prepared && mp != null) {
                Dbg.log("prepare timeout");
                onMpError(-110, 0);
            }
        }
    };

    /**
     * 黑屏看门狗：STATE_READY 后若一直没有视频尺寸（realW=0），说明视频轨未被解码，
     * 音频照常播放即"有声音黑屏"。直接触发清晰度降级，避免长时间黑屏无声提示。
     */
    private final Runnable videoCheck = new Runnable() {
        @Override public void run() {
            if (dead || exo == null || !prepared) return;
            if (realW > 0 && realH > 0) return;
            Dbg.log("black screen watchdog: no video size, qn=" + curQn + " tag=" + exoTag
                    + " v=" + (dashV.isEmpty() ? "?" : hostOf(dashV.get(Math.min(dashIdx, dashV.size() - 1)))));
            onMpError(1, -90);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (dead) return;
            // ExoPlayer 路径（DASH 流式 / 本地合流）与 MediaPlayer 路径都要刷新进度
            if (prepared && (mp != null || exo != null)) {
                long pos = currentPos();
                lastPosMs = pos;
                long total = totalMs();
                updateProgress(pos, total);
                danmaku.setPlayState(pos, isPlaying());
                tickCount++;
                if (tickCount % 20 == 0) saveHistory(pos / 1000, false);
                if (tickCount % 60 == 0 && Api.isLogin() && aid > 0 && cid > 0) {
                    final long a = aid, c = cid, p = pos, played = pos / 1000;
                    Core.io(new Runnable() { @Override public void run() { Api.reportHistory(a, c, p, played); } });
                }
            }
            H.postDelayed(this, 500);
        }
    };

    private static class SpeedHelper {
        static void apply(MediaPlayer mp, float s) {
            try {
                PlaybackParams pp = mp.getPlaybackParams();
                if (pp == null) pp = new PlaybackParams();
                pp.setSpeed(s);
                mp.setPlaybackParams(pp);
            } catch (Throwable ignored) { }
        }
    }

    // ======================================================================
    // 生命周期
    // ======================================================================

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Ui.init(this);

        Intent it = getIntent();
        bvid = safe(it.getStringExtra("bvid"));
        title = safe(it.getStringExtra("title"));
        author = safe(it.getStringExtra("author"));
        cover = safe(it.getStringExtra("cover"));
        aid = it.getLongExtra("aid", 0);
        long progSec = it.getLongExtra("progress", -1);
        speed = Prefs.speed();
        muxVariant = Prefs.getInt("mux_variant", 0);
        if (muxVariant < 0 || muxVariant > 3) muxVariant = 0;
        requestQn = Prefs.quality() == 0 ? 80 : Prefs.quality();
        if (progSec > 0) startAtMs = progSec * 1000;
        else startAtMs = HistoryStore.resumeMs(bvid);

        buildUi();
        applyDanmakuSettings();
        updatePlayBtn();
        btnSpeed.setText("倍速 " + speedLabel(speed));
        showCtrl(true, true);
        // 关键修复：此前 tick 从未被 post 启动，进度条/时间只在 seek 或暂停时刷新一次
        H.postDelayed(tick, 500);
        root.post(new Runnable() {
            @Override public void run() {
                if (!dead && ctrlVisible && !panelOpen && !hasCtrlFocus()) showCtrl(true, true);
            }
        });
        loadView();
    }

    private static String safe(String s) { return s == null ? "" : s; }

    @Override protected void onStart() {
        super.onStart();
        if (pausedForRestart && !dead) {
            pausedForRestart = false;
            if (!durls.isEmpty()) {
                prepared = false;
                startAtMs = lastPosMs;
                wantPrepare = false;
                preparePlayer(Math.max(0, lastPosMs - durlOffsetMs), 0);
                showCtrl(true, true);
            }
        }
    }

    @Override protected void onStop() {
        super.onStop();
        if (dead) return;
        if ((mp != null || exo != null) && prepared) {
            lastPosMs = currentPos();
            saveHistory(lastPosMs / 1000, totalMs() > 0 && lastPosMs >= totalMs() - 3000);
            if (Api.isLogin() && aid > 0 && cid > 0) {
                final long a = aid, c = cid, p = lastPosMs, played = lastPosMs / 1000;
                Core.io(new Runnable() { @Override public void run() { Api.reportHistory(a, c, p, played); } });
            }
        }
        pausedForRestart = true;
        releasePlayer();
        // Surface 是否失效由 surfaceDestroyed 回调维护：若只是被短暂遮挡（Surface 未销毁），
        // 回到前台时可立即恢复播放，避免一直卡在“缓冲中…”
    }

    @Override protected void onDestroy() {
        dead = true;
        cancelMux();
        H.removeCallbacksAndMessages(null);
        releasePlayer();
        super.onDestroy();
    }

    // ======================================================================
    // 界面构建
    // ======================================================================

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        surface = new SurfaceView(this);
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) {
                surfaceHolder = holder;
                surfaceReady = true;
                if (wantPrepare && !dead) {
                    wantPrepare = false;
                    preparePlayer(wantStart, wantAttempt);
                }
            }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                if (surfaceHolder == holder) {
                    surfaceReady = false;
                    surfaceHolder = null;
                }
            }
        });
        root.addView(surface, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                applyVideoScale();
            }
        });

        danmaku = new DanmakuView(this);
        root.addView(danmaku, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        buffering = Ui.text(this, "缓冲中…", 24, Ui.WHITE);
        buffering.setBackground(Ui.round(0xAA000000, 20));
        buffering.setPadding(Ui.u(30), Ui.u(12), Ui.u(30), Ui.u(12));
        buffering.setVisibility(View.GONE);
        root.addView(buffering, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        osd = Ui.text(this, "", 32, Ui.WHITE, true);
        osd.setBackground(Ui.round(0xAA000000, 14));
        osd.setPadding(Ui.u(40), Ui.u(16), Ui.u(40), Ui.u(16));
        osd.setVisibility(View.GONE);
        root.addView(osd, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // ---------- 控制层 ----------
        ctrlLayer = new FrameLayout(this);
        ctrlLayer.setVisibility(View.GONE);
        root.addView(ctrlLayer, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setBackgroundColor(0x88000000);
        topBar.setPadding(Ui.u(52), Ui.u(24), Ui.u(52), Ui.u(20));
        titleTop = Ui.text(this, title, 28, Ui.WHITE, true);
        titleTop.setSingleLine(true);
        titleTop.setEllipsize(android.text.TextUtils.TruncateAt.END);
        topBar.addView(titleTop);
        authorTop = Ui.text(this, author, 20, 0xFFCFD3DC);
        LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        atlp.topMargin = Ui.u(8);
        topBar.addView(authorTop, atlp);
        ctrlLayer.addView(topBar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setBackgroundColor(0x99000000);
        bottomBar.setPadding(Ui.u(48), Ui.u(12), Ui.u(48), Ui.u(18));

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        timeCur = Ui.text(this, "00:00", 20, Ui.WHITE);
        timeCur.setGravity(Gravity.CENTER);
        timeRow.addView(timeCur, new LinearLayout.LayoutParams(Ui.u(120), Ui.u(36)));
        progress = new ProgressView(this);
        timeRow.addView(progress, new LinearLayout.LayoutParams(0, Ui.u(36), 1f));
        timeDur = Ui.text(this, "00:00", 20, 0xFFCFD3DC);
        timeDur.setGravity(Gravity.CENTER);
        timeRow.addView(timeDur, new LinearLayout.LayoutParams(Ui.u(120), Ui.u(36)));
        bottomBar.addView(timeRow);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.setClipToPadding(false);
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, Ui.u(8), 0, 0);

        btnPlay = makeBtn("暂停", new Runnable() { @Override public void run() { togglePlay(); } });
        btnRew = makeBtn("-10s", new Runnable() { @Override public void run() { seekBy(-SEEK_STEP); } });
        btnFwd = makeBtn("+10s", new Runnable() { @Override public void run() { seekBy(SEEK_STEP); } });
        btnQuality = makeBtn("清晰度", new Runnable() { @Override public void run() { openQualityPanel(); } });
        btnScale = makeBtn("比例:适应", new Runnable() { @Override public void run() {
            scaleMode = (scaleMode + 1) % 3;
            updateScaleBtn();
            applyVideoScale();
            showOsd("画面比例：" + scaleModeLabel());
        } });
        btnSpeed = makeBtn("倍速", new Runnable() { @Override public void run() { openSpeedPanel(); } });
        btnDm = makeBtn("弹幕", new Runnable() { @Override public void run() { openDmPanel(); } });
        btnEpisodes = makeBtn("选集", new Runnable() { @Override public void run() { openEpisodesPanel(); } });
        btnRelated = makeBtn("推荐", new Runnable() { @Override public void run() { openRelatedPanel(); } });
        btnLike = makeBtn("点赞", new Runnable() { @Override public void run() { doLike(); } });
        btnCoin = makeBtn("投币", new Runnable() { @Override public void run() { doCoin(); } });
        btnFav = makeBtn("收藏", new Runnable() { @Override public void run() { doFav(); } });

        btnRow.addView(btnPlay); btnRow.addView(btnRew); btnRow.addView(btnFwd);
        btnRow.addView(btnQuality); btnRow.addView(btnScale); btnRow.addView(btnSpeed); btnRow.addView(btnDm);
        btnRow.addView(btnEpisodes); btnRow.addView(btnRelated);
        btnRow.addView(btnLike); btnRow.addView(btnCoin); btnRow.addView(btnFav);
        hs.addView(btnRow, new HorizontalScrollView.LayoutParams(HorizontalScrollView.LayoutParams.WRAP_CONTENT, HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        bottomBar.addView(hs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ctrlLayer.addView(bottomBar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // ---------- 右侧面板 ----------
        panel = new FrameLayout(this);
        panel.setBackgroundColor(0xF2181A22);
        panel.setClickable(true);
        panel.setVisibility(View.GONE);
        LinearLayout panelBox = new LinearLayout(this);
        panelBox.setOrientation(LinearLayout.VERTICAL);
        panelTitle = Ui.text(this, "", 26, Ui.WHITE, true);
        panelTitle.setPadding(Ui.u(28), Ui.u(26), Ui.u(28), Ui.u(16));
        panelBox.addView(panelTitle);
        ScrollView ps = new ScrollView(this);
        ps.setVerticalScrollBarEnabled(false);
        ps.setClipToPadding(false);
        panelList = new LinearLayout(this);
        panelList.setOrientation(LinearLayout.VERTICAL);
        panelList.setPadding(Ui.u(20), Ui.u(4), Ui.u(20), Ui.u(28));
        ps.addView(panelList, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        panelBox.addView(ps, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        panel.addView(panelBox, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Ui.u(580), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END);
        root.addView(panel, plp);

        // ---------- 错误覆盖层 ----------
        errorView = Ui.text(this, "", 26, Ui.WHITE);
        errorView.setGravity(Gravity.CENTER);
        errorView.setBackground(Ui.round(0xEE000000, 18));
        errorView.setPadding(Ui.u(48), Ui.u(36), Ui.u(48), Ui.u(36));
        errorView.setLineSpacing(Ui.u(10), 1f);
        errorView.setFocusable(true);
        errorView.setFocusableInTouchMode(true);
        errorView.setVisibility(View.GONE);
        root.addView(errorView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        setContentView(root);
    }

    private TextView makeBtn(String label, final Runnable action) {
        final TextView b = Ui.text(this, label, 22, Ui.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.btnBg());
        b.setPadding(Ui.u(19), 0, Ui.u(19), 0);
        Ui.focusable(b);
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.u(54));
        lp.rightMargin = Ui.u(11);
        b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                if (has) {
                    lastCtrlBtn = v;
                    H.removeCallbacks(hideTask);
                }
            }
        });
        return b;
    }

    // ======================================================================
    // 按键分发
    // ======================================================================

    // ---------------- 按住右方向键 2 倍速快进 ----------------
    private boolean holdFF = false;
    private boolean rightDownHeld = false;
    private float savedFFSpeed = 1f;
    private final Runnable ffStartTask = new Runnable() {
        @Override public void run() { startHoldFF(); }
    };

    private boolean canHoldFF() {
        return !dead && !errorShowing && !panelOpen && !(ctrlVisible && hasCtrlFocus());
    }

    private void startHoldFF() {
        if (holdFF || dead || !rightDownHeld || !canHoldFF()) return;
        if (!prepared || (exo == null && mp == null)) return;
        if (exo == null && Build.VERSION.SDK_INT < 23) { Ui.toast(this, "当前系统不支持倍速快进"); return; }
        savedFFSpeed = speed;
        holdFF = true;
        resetSmoothStats(6000);
        if (!isPlaying()) {
            if (exo != null) exo.setPlayWhenReady(true);
            else try { mp.start(); } catch (Throwable ignored) { }
        }
        try {
            if (exo != null) exo.setPlaybackParameters(new PlaybackParameters(2f));
            else if (mp != null && Build.VERSION.SDK_INT >= 23) SpeedHelper.apply(mp, 2f);
        } catch (Throwable ignored) { }
        updatePlayBtn();
        danmaku.setPlayState(currentPos(), true);
        if (ctrlVisible) showCtrl(false, false);
        showOsd("2倍速快进中（松开恢复 " + speedLabel(savedFFSpeed) + "）");
        Dbg.log("hold FF 2x start saved=" + savedFFSpeed + " at=" + currentPos());
    }

    private void stopHoldFF() {
        if (!holdFF) return;
        holdFF = false;
        resetSmoothStats(5000);
        float restore = savedFFSpeed;
        try {
            if (exo != null && prepared) exo.setPlaybackParameters(new PlaybackParameters(restore));
            else if (mp != null && prepared && Build.VERSION.SDK_INT >= 23) SpeedHelper.apply(mp, restore);
        } catch (Throwable ignored) { }
        updatePlayBtn();
        danmaku.setPlayState(currentPos(), isPlaying());
        updateProgress(currentPos(), totalMs());
        showOsd("恢复 " + speedLabel(restore) + " · " + Utils.fmtTime(currentPos()));
        resetHideTimer();
        Dbg.log("hold FF stop -> speed " + restore + " at=" + currentPos());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        // 严格状态机：DOWN 只处理第一次；550ms 内松开只做一次 +10s，进入 2x 后松开只恢复原速，两者绝不重叠
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (!canHoldFF()) {
                    rightDownHeld = false;
                    H.removeCallbacks(ffStartTask);
                    return super.dispatchKeyEvent(e);
                }
                if (rightDownHeld || holdFF) return true; // 吞掉一切重复 DOWN
                rightDownHeld = true;
                H.removeCallbacks(ffStartTask);
                H.postDelayed(ffStartTask, 550);
                return true;
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                H.removeCallbacks(ffStartTask);
                boolean wasHeld = rightDownHeld;
                rightDownHeld = false;
                if (holdFF) { stopHoldFF(); return true; }
                if (wasHeld && !dead && !errorShowing && !panelOpen) seekBy(SEEK_STEP);
                return true;
            }
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            // 媒体控制键全局生效
            switch (code) {
                case KeyEvent.KEYCODE_MEDIA_PLAY: play(); return true;
                case KeyEvent.KEYCODE_MEDIA_PAUSE: pause(); return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: togglePlay(); return true;
                case KeyEvent.KEYCODE_MEDIA_STOP: finish(); return true;
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: seekBy(15000); return true;
                case KeyEvent.KEYCODE_MEDIA_REWIND: seekBy(-15000); return true;
                case KeyEvent.KEYCODE_MENU:
                    if (!errorShowing) {
                        if (panelOpen) closePanel(); else showCtrl(true, true);
                    }
                    return true;
            }
            if (errorShowing) {
                if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                    retryAfterError();
                } else if (code == KeyEvent.KEYCODE_BACK) {
                    finish();
                }
                return true;
            }
            if (panelOpen) {
                if (code == KeyEvent.KEYCODE_BACK) {
                    closePanel();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT && !(sendEdit != null && sendEdit.hasFocus())) return true;
                resetHideTimer();
                return super.dispatchKeyEvent(e);
            }
            if (ctrlVisible && hasCtrlFocus()) {
                if (code == KeyEvent.KEYCODE_BACK) {
                    showCtrl(false, false);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    return true; // 焦点保持在底部按钮行
                }
                resetHideTimer();
                return super.dispatchKeyEvent(e);
            }
            // 控制栏隐藏时
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    showCtrl(true, true);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    seekBy(-SEEK_STEP);
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    seekBy(SEEK_STEP);
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    showCtrl(true, true);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    finish();
                    return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean hasCtrlFocus() {
        View f = getCurrentFocus();
        if (f == null) return false;
        View p = f;
        while (p != null) {
            if (p == ctrlLayer) return true;
            if (!(p.getParent() instanceof View)) break;
            p = (View) p.getParent();
        }
        return false;
    }

    private void showCtrl(boolean show, boolean focusBtn) {
        if (panelOpen || errorShowing) return;
        ctrlVisible = show;
        ctrlLayer.setVisibility(show ? View.VISIBLE : View.GONE);
        H.removeCallbacks(hideTask);
        if (show) {
            if (focusBtn) {
                View target = lastCtrlBtn != null ? lastCtrlBtn : btnPlay;
                target.requestFocus();
            }
            resetHideTimer();
        } else {
            root.requestFocus();
        }
    }

    private void resetHideTimer() {
        H.removeCallbacks(hideTask);
        if (ctrlVisible && isPlaying()) H.postDelayed(hideTask, HIDE_DELAY);
    }

    // ======================================================================
    // 加载视频信息 / 播放地址
    // ======================================================================

    private void loadView() {
        final String reqBvid = bvid;
        Core.async(() -> Api.view(reqBvid), new Core.Done<JSONObject>() {
            @Override public void ok(JSONObject d) {
                if (dead || !reqBvid.equals(bvid)) return;
                applyView(d);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (dead || !reqBvid.equals(bvid)) return;
                showError("视频信息加载失败：" + msg, true);
            }
        });
    }

    private void applyView(JSONObject d) {
        aid = d.optLong("aid", aid);
        String t = Utils.stripHtml(d.optString("title", title));
        if (!t.isEmpty()) title = t;
        JSONObject owner = d.optJSONObject("owner");
        if (owner != null && !owner.optString("name", "").isEmpty()) author = owner.optString("name", author);
        durationMs = d.optLong("duration", 0) * 1000;
        pages.clear();
        JSONArray pa = d.optJSONArray("pages");
        if (pa != null) {
            for (int i = 0; i < pa.length(); i++) {
                JSONObject o = pa.optJSONObject(i);
                if (o == null) continue;
                Api.PageInfo pg = new Api.PageInfo();
                pg.cid = o.optLong("cid", 0);
                pg.page = o.optInt("page", i + 1);
                pg.part = o.optString("part", "P" + (i + 1));
                pg.duration = o.optLong("duration", 0);
                if (pg.cid != 0) pages.add(pg);
            }
        }
        if (curPageIdx >= pages.size()) curPageIdx = 0;
        cid = pages.isEmpty() ? d.optLong("cid", 0) : pages.get(curPageIdx).cid;
        if (cid == 0) { showError("没有找到视频分P信息", true); return; }

        titleTop.setText(title);
        authorTop.setText(author);
        if (pages.size() > 1) btnEpisodes.setText("选集(" + pages.size() + ")");

        // 相关推荐（异步，失败不影响播放）
        final String reqBvid = bvid;
        Core.async(() -> Api.related(reqBvid), new Core.Done<List<Video>>() {
            @Override public void ok(List<Video> list) {
                if (dead || !reqBvid.equals(bvid)) return;
                related.clear();
                related.addAll(list);
            }
        }, null);

        loadDanmaku(cid);
        resumeNewSource();
        loadPlayurl();
    }

    private void resumeNewSource() {
        // 初始续播位置夹紧，太靠近结尾则从头播放
        long total = durationMs;
        if (total > 0 && startAtMs > total - 5000) startAtMs = 0;
        lastPosMs = startAtMs;
    }

    private void loadPlayurl() {
        if (cid == 0) return;
        cancelMux();
        BAD_HOSTS.clear();
        final String reqBvid = bvid;
        final long reqCid = cid;
        int cap = deviceMaxQn();
        if (requestQn > cap) {
            if (Prefs.quality() != 0) Ui.toast(this, "设备解码能力上限 " + qnLabel(cap) + "，已自动调整");
            requestQn = cap;
        }
        final int qn = requestQn;
        final int g = ++playGen;
        final boolean fd = forceDashMarker();
        Core.async(() -> Api.playurl(reqBvid, reqCid, qn, fd), new Core.Done<Api.PlayInfo>() {
            @Override public void ok(Api.PlayInfo p) {
                if (dead || g != playGen || reqCid != cid || !reqBvid.equals(bvid)) return;
                Dbg.log("playurl req=" + qn + " got=" + p.quality + " dash=" + p.dash
                        + " mp4=" + p.urls.size() + " dashV=" + p.dashVideoUrls.size());
                applyPlayInfo(p);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (dead || g != playGen || reqCid != cid) return;
                if (requestQn != 16 && curQn > 16) {
                    requestQn = 16;
                    loadPlayurl();
                    Ui.toast(PlayerActivity.this, "获取播放地址失败，已尝试切换 360P");
                    return;
                }
                showError("获取播放地址失败：" + msg, true);
            }
        });
    }

    private void applyPlayInfo(Api.PlayInfo p) {
        // 新视频的 1080P/4K 只有 DASH 音视频分流：优先直接把两条流交给 ExoPlayer
        // 边下边播（fMP4 分片天然支持流式播放），秒开，不再等整片下载；
        // 流式失败自动回退到"下载 + 本地合流"兜底模式。
        if (p.dash) {
            dashStream = true;
            muxFallbackTried = false;
            cdnRound = 0;
            dashVG.clear();
            dashVG.addAll(p.dashVideoGroups);
            dashAG.clear();
            dashAG.addAll(p.dashAudioGroups);
            if (dashVG.isEmpty() && !p.dashVideoUrls.isEmpty()) dashVG.add(p.dashVideoUrls);
            if (dashAG.isEmpty() && !p.dashAudioUrls.isEmpty()) dashAG.add(p.dashAudioUrls);
            dashV.clear();
            if (!dashVG.isEmpty()) dashV.addAll(dashVG.get(0));
            dashA.clear();
            if (!dashAG.isEmpty()) dashA.addAll(dashAG.get(0));
            dashIdx = 0;
            int wantQn = requestQn;
            durls.clear();
            backups.clear();
            qIds.clear();
            qDescs.clear();
            qIds.addAll(p.ids);
            qDescs.addAll(p.descs);
            curQn = p.quality > 0 ? p.quality : (qIds.contains(wantQn) ? wantQn : 0);
            timelengthMs = p.timelength;
            durlIdx = 0;
            durlOffsetMs = 0;
            urlAttempt = 0;
            fallbackTried = 0;
            completed = false;
            prepared = false;

            updateQualityLabel(false);
            if (wantQn > curQn && curQn > 0 && Prefs.quality() != 0) {
                final String wantL = qualityLabel(wantQn);
                final String gotL = qualityLabel(curQn);
                Core.async(() -> Api.nav(), d -> {
                    if (dead) return;
                    boolean srvLogin = d.optBoolean("isLogin", false);
                    if (Api.isLogin() && !srvLogin) {
                        Api.logout();
                        Ui.toast(this, "登录状态已过期，请重新扫码登录后再选 " + wantL);
                    } else if (srvLogin) {
                        Ui.toast(this, "该视频/账号当前最高可用 " + gotL + "，" + wantL + " 暂不可用");
                    } else {
                        Ui.toast(this, wantL + " 需登录或大会员，当前以 " + gotL + " 播放");
                    }
                }, e -> Ui.toast(this, "当前以 " + gotL + " 播放，" + wantL + " 暂不可用"));
            }

            long total = totalMs();
            long start = startAtMs;
            if (total > 0 && start > total - 4000) start = 0;
            if (start < 0) start = 0;
            startAtMs = start;
            lastPosMs = start;
            Dbg.log("dash stream qn=" + curQn + " v=" + dashV.size() + " a=" + dashA.size());
            preparePlayer(start, 0);
            return;
        }
        dashStream = false;
        int wantQn = requestQn;
        durls.clear();
        backups.clear();
        durls.addAll(p.urls);
        backups.addAll(p.backupUrls);
        qIds.clear();
        qDescs.clear();
        qIds.addAll(p.ids);
        qDescs.addAll(p.descs);
        curQn = p.quality > 0 ? p.quality : (qIds.contains(wantQn) ? wantQn : 0);
        timelengthMs = p.timelength;
        durlIdx = 0;
        durlOffsetMs = 0;
        urlAttempt = 0;
        fallbackTried = 0;
        completed = false;
        prepared = false;

        updateQualityLabel(false);
        // 服务器实际下发的清晰度低于用户选择的清晰度时，查一次服务端登录态再给出准确提示，
        // 避免明明已登录大会员却误报“需登录/大会员”。
        if (wantQn > curQn && curQn > 0 && Prefs.quality() != 0) {
            final String wantL = qualityLabel(wantQn);
            final String gotL = qualityLabel(curQn);
            Core.async(() -> Api.nav(), d -> {
                if (dead) return;
                boolean srvLogin = d.optBoolean("isLogin", false);
                if (Api.isLogin() && !srvLogin) {
                    Api.logout();
                    Ui.toast(this, "登录状态已过期，请重新扫码登录后再选 " + wantL);
                } else if (srvLogin) {
                    Ui.toast(this, "该视频/账号当前最高可用 " + gotL + "，" + wantL + " 暂不可用");
                } else {
                    Ui.toast(this, wantL + " 需登录或大会员，当前以 " + gotL + " 播放");
                }
            }, e -> Ui.toast(this, "当前以 " + gotL + " 播放，" + wantL + " 暂不可用"));
        }

        long total = totalMs();
        long start = startAtMs;
        if (total > 0 && start > total - 4000) start = 0;
        if (start < 0) start = 0;
        startAtMs = start;
        lastPosMs = start;
        preparePlayer(start, 0); // durlOffsetMs 此时为 0，start 即分段内位置
    }

    private long totalMs() {
        if (timelengthMs > 0) return timelengthMs;
        if (durationMs > 0) return durationMs;
        return segmentDur;
    }

    private static String shortQ(String desc) {
        if (desc == null) return "";
        if (desc.contains("8K")) return "8K";
        if (desc.contains("4K") || desc.contains("2160")) return "4K";
        if (desc.contains("1080")) {
            if (desc.contains("60")) return "1080P60";
            if (desc.contains("+")) return "1080P+";
            return "1080P";
        }
        if (desc.contains("720")) {
            if (desc.contains("60")) return "720P60";
            return "720P";
        }
        if (desc.contains("480")) return "480P";
        if (desc.contains("360")) return "360P";
        return desc;
    }

    private static String qnLabel(int qn) {
        if (qn >= 127) return "8K";
        if (qn >= 120) return "4K";
        if (qn == 116) return "1080P60";
        if (qn == 112) return "1080P+";
        if (qn == 80) return "1080P";
        if (qn == 74) return "720P60";
        if (qn == 64) return "720P";
        if (qn == 32) return "480P";
        if (qn == 16) return "360P";
        return "";
    }

    /** 底部清晰度按钮文字：优先取服务端描述，越界/缺失时按 qn 值兜底 */
    private void updateQualityLabel(boolean switching) {
        if (btnQuality == null) return;
        String label = qualityLabel(curQn);
        btnQuality.setText(label.isEmpty() ? "清晰度" : (switching ? label + "…" : label));
    }

    private String qualityLabel(int qn) {
        int qi = qIds.indexOf(qn);
        if (qi >= 0 && qi < qDescs.size()) {
            String s = shortQ(qDescs.get(qi));
            if (!s.isEmpty()) return s;
        }
        return qnLabel(qn);
    }

    private void preparePlayer(long startPos, int attempt) {
        releasePlayer();
        if (dead) return;
        // DASH 流式播放：直接把视频/音频两条 fMP4 流交给 ExoPlayer，边下边播
        if (dashStream) { startExoDash(startPos); return; }
        if (durls.isEmpty()) { showError("没有可用的视频地址", true); return; }
        if (durlIdx >= durls.size()) durlIdx = 0;
        if (!surfaceReady || surfaceHolder == null) {
            wantPrepare = true;
            wantStart = startPos;
            wantAttempt = attempt;
            showBuffering(true);
            return;
        }
        wantPrepare = false;
        final long seekPos = startPos;
        final String url = (attempt % 2 == 1 && durlIdx < backups.size() && !backups.get(durlIdx).isEmpty())
                ? backups.get(durlIdx) : durls.get(durlIdx);
        // DASH 合流的本地文件走 ExoPlayer（自带 MP4 提取器 + MediaCodec），
        // 彻底绕开部分厂商 MediaPlayer 对我们合流文件的兼容性问题
        if (url.startsWith("/")) {
            MediaSource msrc = new ProgressiveMediaSource.Factory(
                    new FileDataSource.Factory(), new DefaultExtractorsFactory())
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(new java.io.File(url))));
            startExo(msrc, startPos, "local");
            return;
        }
        MediaPlayer p = null;
        try {
            p = new MediaPlayer();
            p.setAudioStreamType(AudioManager.STREAM_MUSIC);
            p.setDisplay(surfaceHolder);
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Referer", "https://www.bilibili.com/");
            headers.put("User-Agent", Http.CDN_UA);
            if (url.startsWith("/")) p.setDataSource(url);
            else p.setDataSource(this, Uri.parse(url), headers);
            p.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) {
                    if (dead || m != mp) return;
                    onMpPrepared(seekPos);
                }
            });
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) {
                    if (dead || m != mp) return;
                    onMpCompletion();
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int what, int extra) {
                    if (dead || m != mp) return true;
                    onMpError(what, extra);
                    return true;
                }
            });
            p.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override public boolean onInfo(MediaPlayer m, int what, int extra) {
                    if (dead || m != mp) return false;
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) showBuffering(true);
                    else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) showBuffering(false);
                    return false;
                }
            });
            p.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override public void onVideoSizeChanged(MediaPlayer m, int w, int h) {
                    if (w > 0 && h > 0) realSar = 1f;
                    realW = w; realH = h;
                    applyVideoScale();
                    if (dead || m != mp) return;
                    realW = w; realH = h;
                    Dbg.log("videoSize=" + w + "x" + h + " qn=" + curQn);
                }
            });
            mp = p;
            showBuffering(true);
            H.removeCallbacks(prepTimeout);
            H.postDelayed(prepTimeout, 15000);
            p.prepareAsync();
        } catch (Throwable t) {
            releasePlayer();
            if (p != null) {
                try { p.reset(); } catch (Throwable ignored) { }
                try { p.release(); } catch (Throwable ignored) { }
            }
            onMpError(-100, 0);
        }
    }

    /** DASH 流式播放：视频 + 音频两条 fMP4 流用 MergingMediaSource 合并，边下边播、秒开 */
    private void startExoDash(final long startPos) {
        releasePlayer();
        if (dead || dashVG.isEmpty() || dashAG.isEmpty()) return;
        try {
            if (dashIdx >= dashVG.size()) dashIdx = 0;
            final List<String> vCands = dashVG.get(dashIdx);
            final List<String> aCands = dashAG.get(0);
            Dbg.log("exo dash start vgrp=" + (dashIdx + 1) + "/" + dashVG.size()
                    + " vUrls=" + vCands.size() + " aUrls=" + aCands.size()
                    + " v0=" + hostOf(vCands.get(0)) + " a0=" + hostOf(aCands.get(0)) + " at=" + startPos);
            // 参考 BLBL CdnFailoverState：同一轨道多个实例共享首选线路下标，后续 Range 请求直连可用节点
            final int[] vPref = new int[1];
            final int[] aPref = new int[1];
            DataSource.Factory vf = dashHttpFactory(vCands, "v", vPref);
            DataSource.Factory af = dashHttpFactory(aCands, "a", aPref);
            ProgressiveMediaSource vms = new ProgressiveMediaSource.Factory(vf, new DefaultExtractorsFactory())
                    .createMediaSource(MediaItem.fromUri(Uri.parse(vCands.get(0))));
            ProgressiveMediaSource ams = new ProgressiveMediaSource.Factory(af, new DefaultExtractorsFactory())
                    .createMediaSource(MediaItem.fromUri(Uri.parse(aCands.get(0))));
            startExo(new MergingMediaSource(true, true, vms, ams), startPos, "dash");
        } catch (Throwable t) {
            Dbg.log("exo dash setup fail " + t);
            onMpError(-100, 0);
        }
    }

    private static String hostOf(String url) {
        try {
            String s = url.startsWith("http") ? url.substring(url.indexOf("//") + 2) : url;
            return s.substring(0, s.indexOf('/'));
        } catch (Throwable t) { return "?"; }
    }

    /**
     * 移植 BLBL CdnFailoverDataSource 设计：
     * 在单次 open() 内部直接遍历"同一轨道"的全部候选 URL（dataSpec 只替换 uri，保留 position/length），
     * 成功一个就记住下标供后续 Range 使用；不再每 403 一次就销毁重建整台 ExoPlayer。
     * 请求头使用 BLBL 验证的 PC 浏览器 UA（super 的 userAgent）+ Referer + Accept-Encoding: identity，
     * 不带 Cookie；v0 不带 Origin，v1 带 Origin 兜底。
     */
    private static final class CdnFailoverDataSource extends DefaultHttpDataSource {
        private final List<String> candidates;
        private final String tag;
        private final int[] pref;
        private long curPos = 0;
        private DataSpec lastSpec = null;

        CdnFailoverDataSource(List<String> candidates, String tag, int[] pref) {
            super(Http.CDN_UA, 5000, 8000, true, new HttpDataSource.RequestProperties());
            this.candidates = candidates;
            this.tag = tag;
            this.pref = pref;
        }

        @Override public long open(DataSpec dataSpec) throws HttpDataSourceException {
            IOException last = null;
            int n = candidates.size();
            if (n == 0) throw new HttpDataSourceException("empty candidates", dataSpec, HttpDataSourceException.TYPE_OPEN);
            int start = ((pref[0] % n) + n) % n;
            // 第一遍优先跳过被 403 拉黑的 host；若全被拉黑（例如误伤），仍允许重试，绝不无日志秒抛异常
            for (int pass = 0; pass < 2; pass++) {
                int nonBad = 0;
                for (String u : candidates) if (!BAD_HOSTS.contains(hostOf(u))) nonBad++;
                if (pass == 0 && nonBad == 0) continue;
                for (int step = 0; step < n; step++) {
                    int idx = (start + step) % n;
                    String url = candidates.get(idx);
                    String host = hostOf(url);
                    // pass 0 先试未拉黑 host；pass 1 只补试被拉黑的 host（若全被拉黑则 pass 0 已全试过）
                    if (pass == 0 && nonBad > 0 && BAD_HOSTS.contains(host)) continue;
                    if (pass == 1 && nonBad > 0 && !BAD_HOSTS.contains(host)) continue;
                    int forbidden = 0;
                    for (int v = 0; v < 2; v++) {
                        clearAllRequestProperties();
                        setRequestProperty("Referer", Http.REFERER);
                        setRequestProperty("Accept", "*/*");
                        if (v == 1) setRequestProperty("Origin", "https://www.bilibili.com");
                        try {
                            DataSpec spec = dataSpec.buildUpon().setUri(Uri.parse(url)).build();
                            long opened = super.open(spec);
                            pref[0] = idx;
                            curPos = dataSpec.position;
                            lastSpec = spec;
                            if (step == 0 && v == 0 && pass == 0) {
                                Dbg.log("exo " + tag + " open ok " + host);
                            } else {
                                Dbg.log("exo " + tag + " failover ok cand=" + idx + " v" + v + " " + host);
                            }
                            return opened;
                        } catch (HttpDataSource.InvalidResponseCodeException e) {
                            last = e;
                            Dbg.log("exo cdn HTTP " + e.responseCode + " " + tag + " v" + v + " " + host);
                            if (e.responseCode == 403) {
                                forbidden++;
                                if (v == 0) continue; // 换一组头再试一次
                            }
                            if (forbidden >= 2) BAD_HOSTS.add(host);
                            try { close(); } catch (Throwable ignored) { }
                            if (v == 0 && e.responseCode != 403) break;
                            if (v == 0) continue;
                            break; // 非 403 直接换下一条；两组 403 也换下一条
                        } catch (HttpDataSourceException e) {
                            last = e;
                            Dbg.log("exo cdn io " + tag + " " + host + " " + causeDesc(e));
                            try { close(); } catch (Throwable ignored) { }
                            break; // 连接超时/拒绝/重置：立即换下一条候选 URL
                        } catch (IOException e) {
                            last = e;
                            Dbg.log("exo cdn io2 " + tag + " " + host + " " + e.getClass().getSimpleName());
                            try { close(); } catch (Throwable ignored) { }
                            break;
                        }
                    }
                }
            }
            Dbg.log("exo " + tag + " ALL " + n + " urls failed last=" + causeDesc(last));
            if (last instanceof HttpDataSourceException) throw (HttpDataSourceException) last;
            throw new HttpDataSourceException("CDN 请求全部失败", last, dataSpec,
                    HttpDataSourceException.TYPE_OPEN);
        }

        /** 读取中途遇到断流/超时/连接重置时，直接在组内换其他 CDN 备用地址并从当前字节偏移无缝续传，不触发播放器重建 */
        @Override public int read(byte[] buffer, int offset, int length) throws HttpDataSourceException {
            try {
                int n = super.read(buffer, offset, length);
                if (n > 0) curPos += n;
                return n;
            } catch (IOException e) {
                int total = candidates.size();
                if (total == 0 || lastSpec == null) {
                    if (e instanceof HttpDataSourceException) throw (HttpDataSourceException) e;
                    throw new HttpDataSourceException(e, lastSpec, HttpDataSourceException.TYPE_READ);
                }
                Dbg.log("exo " + tag + " read fail at=" + curPos + " (" + e.getClass().getSimpleName() + ") -> mid-stream failover");
                int start = (pref[0] + 1) % total;
                for (int step = 0; step < total; step++) {
                    int idx = (start + step) % total;
                    if (idx == pref[0] && total > 1) continue; // 优先换别的候选线路
                    String url = candidates.get(idx);
                    String host = hostOf(url);
                    try { close(); } catch (Throwable ignored) { }
                    clearAllRequestProperties();
                    setRequestProperty("Referer", Http.REFERER);
                    setRequestProperty("Accept", "*/*");
                    try {
                        DataSpec spec = lastSpec.buildUpon().setUri(Uri.parse(url)).setPosition(curPos).build();
                        super.open(spec);
                        pref[0] = idx;
                        int n = super.read(buffer, offset, length);
                        if (n > 0) curPos += n;
                        lastSpec = spec;
                        Dbg.log("exo " + tag + " read failover ok cand=" + idx + " " + host + " at=" + curPos);
                        return n;
                    } catch (Throwable t2) {
                        Dbg.log("exo " + tag + " read failover fail " + host);
                        try { close(); } catch (Throwable ignored) { }
                    }
                }
                // 最后兜底再试一次首选原线路（可能是短暂抖动）
                try {
                    String url = candidates.get(pref[0]);
                    clearAllRequestProperties();
                    setRequestProperty("Referer", Http.REFERER);
                    setRequestProperty("Accept", "*/*");
                    DataSpec spec = lastSpec.buildUpon().setUri(Uri.parse(url)).setPosition(curPos).build();
                    super.open(spec);
                    lastSpec = spec;
                    int n = super.read(buffer, offset, length);
                    if (n > 0) curPos += n;
                    return n;
                } catch (Throwable t3) {
                    try { close(); } catch (Throwable ignored) { }
                }
                throw e instanceof HttpDataSourceException ? (HttpDataSourceException) e
                        : new HttpDataSourceException(e, lastSpec, HttpDataSourceException.TYPE_READ);
            }
        }
    }

    private static String causeDesc(Throwable e) {
        if (e == null) return "null";
        String s = e.getClass().getSimpleName();
        if (e instanceof HttpDataSource.InvalidResponseCodeException) {
            s += "(" + ((HttpDataSource.InvalidResponseCodeException) e).responseCode + ")";
        } else if (e.getCause() != null) {
            s += "(" + e.getCause().getClass().getSimpleName() + ")";
        }
        return s;
    }

    private DataSource.Factory dashHttpFactory(final List<String> candidates, final String tag, final int[] pref) {
        return new HttpDataSource.Factory() {
            @Override public HttpDataSource createDataSource() {
                return new CdnFailoverDataSource(candidates, tag, pref);
            }
            @Override public HttpDataSource.Factory setDefaultRequestProperties(Map<String, String> props) {
                return this;
            }
        };
    }

    /** 流式失败兜底：下载两条流并本地合流为单个 MP4（慢但最可靠） */
    private void startMuxFallback() {
        final int gen = playGen;
        final int qn = curQn;
        final String qName = qualityLabel(qn);
        final Mp4Muxer.Cancel c = new Mp4Muxer.Cancel();
        muxCancel = c;
        Log.i("LiteBili", "DASH mux fallback qn=" + qn + " variant=" + muxVariant);
        Dbg.log("mux fallback start qn=" + qn + " variant=" + muxVariant);
        showBufferingText("正在准备 " + qName + " 画面…（流式线路不稳，已切换完整下载）");
        showBuffering(true);
        final long t0 = System.currentTimeMillis();
        final int mvar = muxVariant;
        Core.asyncLong(() -> Mp4Muxer.mux(this, dashV, dashA,
                bvid + "_" + cid + "_" + qn, c, bytes -> {
                    long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);
                    final int mb = (int) (bytes / (1024 * 1024));
                    final String rate = String.format(Locale.US, "%.1f", mb / (float) sec);
                    Core.ui(() -> {
                        if (dead || gen != playGen) return;
                        buffering.setText("正在准备 " + qName + " 画面…已缓存 " + mb + " MB（" + rate + " MB/s）");
                    });
                }, timelengthMs, mvar), new Core.Done<Mp4Muxer.Result>() {
            @Override public void ok(Mp4Muxer.Result r) {
                if (muxCancel == c) muxCancel = null;
                if (dead || gen != playGen) return;
                Log.i("LiteBili", "DASH mux ok file=" + r.file.getAbsolutePath()
                        + " size=" + r.file.length() + " cache=" + r.fromCache);
                Dbg.log("mux ok size=" + r.file.length() + " cache=" + r.fromCache + " qn=" + qn);
                cdnRound = 0;
                Api.PlayInfo local = new Api.PlayInfo();
                local.quality = qn;
                local.timelength = timelengthMs;
                local.ids.addAll(qIds);
                local.descs.addAll(qDescs);
                local.urls.add(r.file.getAbsolutePath());
                applyPlayInfo(local);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (muxCancel == c) muxCancel = null;
                if (dead || gen != playGen || "已取消".equals(msg)) return;
                Log.e("LiteBili", "DASH mux fail: " + msg);
                Dbg.log("mux fail: " + msg);
                // CDN 防盗链是间歇性的：换一轮新地址再试（最多 2 轮）
                if (msg.startsWith("所有视频线路均不可用") && cdnRound < 2) {
                    cdnRound++;
                    final int gen2 = playGen;
                    Dbg.log("cdn retry round " + cdnRound);
                    H.postDelayed(() -> {
                        if (!dead && gen2 == playGen) loadPlayurl();
                    }, 1500);
                    return;
                }
                Ui.toast(PlayerActivity.this, "高清线路准备失败：" + msg
                        + (requestQn > 64 ? "，已切换 720P" : ""));
                if (requestQn > 64) {
                    requestQn = 64;
                    loadPlayurl();
                } else {
                    showError("无法准备播放文件：" + msg, true);
                }
            }
        });
    }

    /** 缓冲策略：稳定缓冲 15s~30s，起播门槛 1.2s、重缓冲门槛提高到 3.0s，避免 1080P60 一断流就立刻开播再丢帧追时钟的顿挫循环 */
    private DefaultLoadControl loadControl() {
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 30000, 1200, 3000)
                .setTargetBufferBytes(C.LENGTH_UNSET)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();
    }

    /** ExoPlayer 播放（DASH 流式 / 本地合流 MP4 共用） */
    private void startExo(final MediaSource ms, final long startPos, final String tag) {
        releasePlayer();
        if (dead) return;
        try {
            exoTag = tag;
            Dbg.log("exo start " + tag + " at=" + startPos);
            DefaultTrackSelector ts = new DefaultTrackSelector(this);
            DefaultTrackSelector.ParametersBuilder tsb = new DefaultTrackSelector.ParametersBuilder(this);
            if (Api.hevcHwSupported()) {
                tsb.setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265);
            } else {
                tsb.setPreferredVideoMimeType(MimeTypes.VIDEO_H264);
            }
            ts.setParameters(tsb.build());
            DefaultRenderersFactory renderers = new DefaultRenderersFactory(this);
            renderers.setEnableDecoderFallback(true);
            // 异步 MediaCodec 队列：解耦送帧与取帧阻塞，提升高帧率（1080P60）硬解流水线吞吐
            renderers.forceEnableMediaCodecAsynchronousQueueing();
            SimpleExoPlayer p = new SimpleExoPlayer.Builder(this, renderers)
                    .setTrackSelector(ts)
                    .setLoadControl(loadControl())
                    .build();
            p.setVideoSurfaceView(surface);
            p.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT);
            // 统计丢帧：解码器跟不上 60 帧时 ExoPlayer 会大量丢帧追音频时钟，表现为「一顿一顿然后突然加速」
            p.addAnalyticsListener(new AnalyticsListener() {
                @Override public void onDroppedVideoFrames(AnalyticsListener.EventTime eventTime, int droppedFrames, long elapsedMs) {
                    if (dead) return;
                    // 兼容累计值/批次增量两种语义，算出本次新增丢帧数
                    // PlaybackStatsListener 源码证实参数为累计丢帧数（putfield 赋值），直接取差值
                    int delta;
                    boolean ignore;
                    synchronized (PlayerActivity.this) {
                        delta = Math.max(0, droppedFrames - lastDropCum);
                        lastDropCum = droppedFrames;
                        // seek/2倍速快进期间及宽限期内的丢帧只推进基线，绝不当成卡顿计入统计
                        ignore = holdFF || SystemClock.uptimeMillis() < smoothIgnoreUntil;
                    }
                    if (delta <= 0 || ignore) return;
                    final int fd = delta;
                    H.post(new Runnable() { @Override public void run() { onVideoDrops(fd); } });
                }
            });
            p.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int state) {
                    if (dead || exo == null) return;
                    if (state == Player.STATE_READY) {
                        prepared = true;
                        H.removeCallbacks(prepTimeout);
                        showBuffering(false);
                        long dur = exo.getDuration();
                        VideoSize vsz = exo.getVideoSize();
                        if (vsz.width > 0) {
                            realW = vsz.width; realH = vsz.height;
                            if (vsz.pixelWidthHeightRatio > 0) realSar = vsz.pixelWidthHeightRatio;
                            applyVideoScale();
                        }
                        Dbg.log("exo ready dur=" + dur + " real=" + realW + "x" + realH
                                + " qn=" + curQn + " tag=" + exoTag);
                        if (dur > 0) segmentDur = dur;
                        exo.setPlayWhenReady(true);
                        if (Build.VERSION.SDK_INT >= 23 && Math.abs(speed - 1f) > 0.01f)
                            exo.setPlaybackParameters(new PlaybackParameters(speed));
                        lastPosMs = startPos;
                        completed = false;
                        // 若无视频尺寸，2500ms 后判定黑屏并直接降级清晰度
                        H.removeCallbacks(videoCheck);
                        if (realW <= 0) H.postDelayed(videoCheck, 2500);
                        showOsd((realW > 0 ? realW + "x" + realH : "画面就绪中") + " · " + qualityLabel(curQn));
                        updatePlayBtn();
                        updateProgress(currentPos(), totalMs());
                        danmaku.setPlayState(currentPos(), true);
                        saveHistory(currentPos() / 1000, false);
                        if ("local".equals(tag)) Prefs.putInt("mux_variant", muxVariant);
                        // 快进/缓冲恢复后只刷新进度，不主动弹出控制栏、不把焦点抢到底部按钮
                        if (ctrlVisible) resetHideTimer();
                    } else if (state == Player.STATE_ENDED) {
                        onMpCompletion();
                    } else if (state == Player.STATE_BUFFERING) {
                        showBuffering(true);
                        long bp = exo.getCurrentPosition();
                        long rem = exo.getBufferedPosition() - bp;
                        Dbg.log("exo rebuffer at pos=" + bp + " remainMs=" + rem + " qn=" + curQn + " tag=" + exoTag);
                        if (prepared && !holdFF) onMidRebuffer();
                    }
                }

                @Override public void onPlayerError(PlaybackException e) {
                    StringBuilder sb = new StringBuilder("exo error code=").append(e.errorCode)
                            .append(" ").append(e.getMessage());
                    Throwable c = e.getCause();
                    for (int depth = 0; c != null && depth < 6; depth++) {
                        sb.append(" <- ").append(causeDesc(c));
                        c = c.getCause();
                    }
                    Dbg.log(sb.toString());
                    onMpError(1, 0);
                }

                @Override public void onVideoSizeChanged(VideoSize vs) {
                    realW = vs.width; realH = vs.height;
                    if (vs.pixelWidthHeightRatio > 0) realSar = vs.pixelWidthHeightRatio;
                    applyVideoScale();
                    if (realW > 0 && realH > 0) {
                        H.removeCallbacks(videoCheck);
                        Dbg.log("exo videoSize=" + realW + "x" + realH + " qn=" + curQn);
                    }
                }
            });
            exo = p;
            prepared = false;
            showBuffering(true);
            H.removeCallbacks(prepTimeout);
            H.postDelayed(prepTimeout, 20000);
            p.setMediaSource(ms);
            p.setPlayWhenReady(true);
            p.seekTo(Math.max(0, startPos));
            p.prepare();
        } catch (Throwable t) {
            Dbg.log("exo start fail " + t);
            onMpError(-100, 0);
        }
    }

    private void onMpPrepared(long seekPos) {
        prepared = true;
        H.removeCallbacks(prepTimeout);
        showBuffering(false);
        String curUrl = durlIdx < durls.size() ? durls.get(durlIdx) : "";
        if (curUrl.startsWith("/")) {
            Prefs.putInt("mux_variant", muxVariant);
            Dbg.log("mux variant " + muxVariant + " works on this device");
        }
        try {
            int dur = mp.getDuration();
            int vw = mp.getVideoWidth(), vh = mp.getVideoHeight();
            if (vw > 0) { realW = vw; realH = vh; }
            applyVideoScale();
            Dbg.log("prepared dur=" + dur + " real=" + realW + "x" + realH + " qn=" + curQn);
            // 直接把"实际解码分辨率"显示出来，验证是否真的播到了所选清晰度
            showOsd(realW + "x" + realH + " · " + qualityLabel(curQn));
            if (dur > 0) segmentDur = dur;
            if (seekPos > 0) {
                long target = seekPos;
                if (dur > 0 && target > dur - 1500) target = Math.max(0, dur - 1500);
                if (target > 0) mp.seekTo((int) target);
            }
            mp.start();
        } catch (Throwable ignored) { }
        lastPosMs = durlOffsetMs + seekPos;
        completed = false;
        if (Build.VERSION.SDK_INT >= 23 && Math.abs(speed - 1f) > 0.01f) SpeedHelper.apply(mp, speed);
        updatePlayBtn();
        updateProgress(currentPos(), totalMs());
        danmaku.setPlayState(currentPos(), isPlaying());
        saveHistory(currentPos() / 1000, false);
        // seek/重备完成不主动弹出控制栏，避免连续快进时焦点被打断到底部按钮上
        if (ctrlVisible) resetHideTimer();
    }

    private void onMpCompletion() {
        // 同一清晰度的下一个分段
        if (durlIdx + 1 < durls.size()) {
            prepared = false;
            durlOffsetMs += Math.max(0, segmentDur);
            durlIdx++;
            startAtMs = 0;
            preparePlayer(0, 0);
            return;
        }
        // 自动播放下一 P
        if (curPageIdx + 1 < pages.size()) {
            Ui.toast(this, "即将播放下一集");
            switchPage(curPageIdx + 1, true);
            return;
        }
        // 整片播完：保持 MediaPlayer 在 PlaybackCompleted 状态，方便“重播”
        completed = true;
        long total = totalMs();
        lastPosMs = total;
        updateProgress(total, total);
        updatePlayBtn();
        danmaku.setPlayState(total, false);
        saveHistory(total / 1000, true);
        showCtrl(true, true);
        Ui.toast(this, "播放完成");
        if (!related.isEmpty()) openRelatedPanel();
    }

    private void onMpError(int what, int extra) {
        Log.e("LiteBili", "MediaPlayer error what=" + what + " extra=" + extra
                + " qn=" + requestQn + " curQn=" + curQn
                + " url=" + (durlIdx < durls.size() ? durls.get(durlIdx) : "?"));
        Dbg.log("mpError what=" + what + " extra=" + extra + " req=" + requestQn
                + " cur=" + curQn + " real=" + realW + "x" + realH + " tag=" + exoTag
                + " url=" + (dashStream && !dashV.isEmpty()
                    ? hostOf(dashV.get(Math.min(dashIdx, dashV.size() - 1)))
                    : (durlIdx < durls.size() ? hostOf(durls.get(durlIdx)) : "?")));
        releasePlayer();
        showBuffering(false);
        if (dead || errorShowing) return;
        // 黑屏看门狗触发：视频轨不支持/未渲染，纯声音黑屏。
        // 直接降级到可硬解的清晰度，不要浪费时间轮换 CDN 或本地合流。
        if (extra == -90) {
            Dbg.log("black screen -> downgrade quality directly");
            if (fallbackTried == 0 && requestQn > 64) {
                fallbackTried = 1;
                requestQn = 64;
                startAtMs = lastPosMs;
                Ui.toast(this, "该清晰度仅提供本机不支持的编码，已自动切换 720P");
                loadPlayurl();
                return;
            }
            if (fallbackTried <= 1 && requestQn > 16) {
                fallbackTried = 2;
                requestQn = 16;
                startAtMs = lastPosMs;
                Ui.toast(this, "画面解码失败，已自动切换 360P");
                loadPlayurl();
                return;
            }
            showError("当前视频画面无法在本机解码，请切换其他视频", true);
            return;
        }
        // DASH 流式播放出错：先换下一条 CDN 候选，候选用尽再回退"下载+本地合流"，
        // 兜底合流也失败才走清晰度降级
        if (dashStream && !dashVG.isEmpty() && !dashAG.isEmpty()) {
            int cands = dashVG.size();
            if (dashIdx + 1 < cands) {
                dashIdx++;
                Dbg.log("dash stream fail -> next video track group " + (dashIdx + 1) + "/" + cands);
                startAtMs = Math.max(0, lastPosMs);
                preparePlayer(Math.max(0, lastPosMs), 0);
                return;
            }
            // 全部 CDN 候选失败：先换新 playurl（新 gen/签名与新线路）再流式试一轮，
            // 避免直接跳到"完整下载"；两轮流式都失败才进入合流兜底。
            if (streamRetryRound < 1) {
                streamRetryRound++;
                Dbg.log("dash all cdn failed -> refresh playurl round " + streamRetryRound);
                startAtMs = Math.max(0, lastPosMs);
                showBufferingText("正在切换播放线路…");
                showBuffering(true);
                loadPlayurl();
                return;
            }
            if (!muxFallbackTried) {
                muxFallbackTried = true;
                dashStream = false;
                startMuxFallback();
                return;
            }
        }
        // 本地合流文件被本机提取器拒绝时，先换一种 MP4 布局重试（自适配不同硬解厂商），
        // 全部布局失败才走清晰度降级
        String curUrl = durlIdx < durls.size() ? durls.get(durlIdx) : "";
        if (curUrl.startsWith("/") && muxVariant < 3) {
            muxVariant++;
            Dbg.log("local mp4 rejected -> try mux variant " + muxVariant);
            startAtMs = lastPosMs;
            loadPlayurl();
            return;
        }
        // 1) 清晰度过高导致硬解失败 → 逐级降级：1080P+ → 720P → 360P
        if (fallbackTried == 0 && requestQn > 64) {
            fallbackTried = 1;
            requestQn = 64;
            startAtMs = lastPosMs;
            Ui.toast(this, "播放失败(" + what + "/" + extra + ")，自动切换 720P 重试");
            loadPlayurl();
            return;
        }
        if (fallbackTried <= 1 && requestQn > 16) {
            fallbackTried = 2;
            requestQn = 16;
            startAtMs = lastPosMs;
            Ui.toast(this, "播放失败(" + what + "/" + extra + ")，自动切换 360P 重试");
            loadPlayurl();
            return;
        }
        // 2) 换备用线路重试一次
        if (urlAttempt == 0) {
            urlAttempt = 1;
            fallbackTried = 1;
            startAtMs = lastPosMs;
            preparePlayer(Math.max(0, lastPosMs - durlOffsetMs), 1);
            return;
        }
        String tip = BAD_HOSTS.size() >= 2
                ? "\n\n多条 CDN 均返回 403，可能是当前网络出口被风控，可切换网络后重试" : "";
        showError("播放失败（" + what + " / " + extra + "）" + tip, true);
    }

    private void releasePlayer() {
        H.removeCallbacks(ffStartTask);
        holdFF = false;
        rightDownHeld = false;
        H.removeCallbacks(prepTimeout);
        H.removeCallbacks(videoCheck);
        realW = 0;
        realH = 0;
        realSar = 1f;
        applyVideoScale();
        SimpleExoPlayer e = exo;
        exo = null;
        prepared = false;
        if (e != null) {
            try { e.setVideoSurfaceView(null); } catch (Throwable ignored) { }
            try { e.stop(); } catch (Throwable ignored) { }
            try { e.release(); } catch (Throwable ignored) { }
        }
        MediaPlayer p = mp;
        mp = null;
        if (p != null) {
            try { p.setOnPreparedListener(null); } catch (Throwable ignored) { }
            try { p.setOnCompletionListener(null); } catch (Throwable ignored) { }
            try { p.setOnErrorListener(null); } catch (Throwable ignored) { }
            try { p.setOnInfoListener(null); } catch (Throwable ignored) { }
            try { p.reset(); } catch (Throwable ignored) { }
            try { p.release(); } catch (Throwable ignored) { }
        }
    }

    // ======================================================================
    // 播放控制
    // ======================================================================

    private long currentPos() {
        if (exo != null) {
            try {
                long p = exo.getCurrentPosition();
                return p < 0 ? lastPosMs : p;
            } catch (Throwable t) {
                return lastPosMs;
            }
        }
        if (mp == null || !prepared) return lastPosMs;
        try {
            long p = mp.getCurrentPosition();
            if (p < 0) p = 0;
            return durlOffsetMs + p;
        } catch (Throwable t) {
            return lastPosMs;
        }
    }

    private boolean isPlaying() {
        if (exo != null) {
            try { return prepared && exo.isPlaying(); } catch (Throwable t) { return false; }
        }
        try { return mp != null && prepared && mp.isPlaying(); } catch (Throwable t) { return false; }
    }

    private void play() {
        if (isPlaying()) return;
        if (exo != null && prepared) {
            exo.setPlayWhenReady(true);
            updatePlayBtn();
            danmaku.setPlayState(currentPos(), true);
            resetHideTimer();
            return;
        }
        if (mp != null && prepared) {
            try { mp.start(); if (Build.VERSION.SDK_INT >= 23 && Math.abs(speed - 1f) > 0.01f) SpeedHelper.apply(mp, speed); } catch (Throwable ignored) { }
            updatePlayBtn();
            danmaku.setPlayState(currentPos(), true);
            resetHideTimer();
        }
    }

    private void pause() {
        if (!isPlaying()) return;
        if (exo != null) {
            exo.setPlayWhenReady(false);
            saveHistory(currentPos() / 1000, false);
            updatePlayBtn();
            danmaku.setPlayState(currentPos(), false);
            resetHideTimer();
            return;
        }
        try { mp.pause(); } catch (Throwable ignored) { }
        saveHistory(currentPos() / 1000, false);
        updatePlayBtn();
        danmaku.setPlayState(currentPos(), false);
        resetHideTimer();
    }

    private void togglePlay() {
        if (exo == null && (mp == null || !prepared)) return;
        if (isPlaying()) {
            pause();
        } else {
            if (completed) {
                completed = false;
                lastPosMs = 0;
                if (exo != null) exo.seekTo(0);
                else try { mp.seekTo(0); } catch (Throwable ignored) { }
            }
            if (exo != null) {
                exo.setPlayWhenReady(true);
            } else {
                try {
                    mp.start();
                    if (Build.VERSION.SDK_INT >= 23 && Math.abs(speed - 1f) > 0.01f) SpeedHelper.apply(mp, speed);
                } catch (Throwable ignored) { }
            }
            updatePlayBtn();
            danmaku.setPlayState(currentPos(), true);
            resetHideTimer();
        }
    }

    private void seekBy(long delta) {
        if (exo == null && (mp == null || !prepared)) return;
        // 主动快进/快退引起的重新缓冲与解码器 flush 丢帧不计入卡顿守护（宽限 6 秒）
        resetSmoothStats(6000);
        long total = totalMs();
        long pos = currentPos() + delta;
        if (pos < 0) pos = 0;
        if (total > 0 && pos > total - 800) pos = Math.max(0, total - 1200);
        // 多分段线路：拖到别的分段时切换分段并重新准备
        if (exo == null && durls.size() > 1 && segmentDur > 0) {
            int targetIdx = (int) Math.min(durls.size() - 1, pos / segmentDur);
            if (targetIdx != durlIdx) {
                durlIdx = targetIdx;
                durlOffsetMs = targetIdx * segmentDur;
                startAtMs = pos;
                lastPosMs = pos;
                prepared = false;
                danmaku.setPlayState(pos, false);
                preparePlayer(Math.max(0, pos - durlOffsetMs), 0);
                showOsd((delta > 0 ? "快进 " : "快退 ") + (Math.abs(delta) / 1000) + " 秒    " + Utils.fmtTime(pos) + " / " + Utils.fmtTime(total));
                updateProgress(pos, total);
                resetHideTimer();
                return;
            }
        }
        long local = pos - durlOffsetMs;
        long localMax = segmentDur > 0 ? segmentDur - 800 : Long.MAX_VALUE;
        if (local < 0) local = 0;
        if (local > localMax) local = Math.max(0, localMax);
        if (exo != null) {
            exo.seekTo(pos);
        } else {
            try {
                mp.seekTo((int) local);
            } catch (Throwable ignored) { }
        }
        lastPosMs = durlOffsetMs + local;
        danmaku.setPlayState(lastPosMs, isPlaying());
        showOsd((delta > 0 ? "快进 " : "快退 ") + (Math.abs(delta) / 1000) + " 秒    " + Utils.fmtTime(lastPosMs) + " / " + Utils.fmtTime(total));
        updateProgress(lastPosMs, total);
        resetHideTimer();
    }

    private void updateProgress(long pos, long total) {
        String cur = Utils.fmtTime(pos);
        String dur = Utils.fmtTime(total);
        if (!cur.contentEquals(timeCur.getText())) timeCur.setText(cur);
        if (!dur.contentEquals(timeDur.getText())) timeDur.setText(dur);
        progress.setProgress(pos, total);
    }

    private void updatePlayBtn() {
        if (btnPlay == null) return;
        if (completed) btnPlay.setText("重播");
        else if (isPlaying()) btnPlay.setText("暂停");
        else btnPlay.setText("播放");
    }

    private void showBuffering(final boolean show) {
        Core.ui(new Runnable() {
            @Override public void run() {
                if (buffering != null) {
                    if (!show) buffering.setText("缓冲中…");
                    buffering.setVisibility(show ? View.VISIBLE : View.GONE);
                }
            }
        });
    }

    private void showBufferingText(final String text) {
        Core.ui(new Runnable() {
            @Override public void run() {
                if (buffering != null) buffering.setText(text);
            }
        });
    }

    private static int cachedMaxQn = -1;

    /** 查询本机 H.264 硬解能力上限，避免请求设备根本解不了的分辨率/帧率 */
    private static int deviceMaxQn() {
        if (cachedMaxQn >= 0) return cachedMaxQn;
        int max = 80;
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                android.media.MediaCodecList list =
                        new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
                int bw = 0, bh = 0;
                double bf = 0;
                for (android.media.MediaCodecInfo info : list.getCodecInfos()) {
                    if (info.isEncoder()) continue;
                    String n = info.getName().toLowerCase(Locale.US);
                    if (n.contains("google") || n.contains("android") || n.contains("software")) continue;
                    for (String type : info.getSupportedTypes()) {
                        if (!type.equalsIgnoreCase("video/avc")) continue;
                        android.media.MediaCodecInfo.VideoCapabilities vc =
                                info.getCapabilitiesForType(type).getVideoCapabilities();
                        if (vc == null) continue;
                        int w = vc.getSupportedWidths().getUpper();
                        int h = vc.getSupportedHeights().getUpper();
                        double f = vc.getSupportedFrameRates().getUpper();
                        if (w * h > bw * bh) { bw = w; bh = h; bf = f; }
                    }
                }
                if (bw >= 3840 && bh >= 2160) max = 120;
                else if (bw >= 1920 && bh >= 1080) max = bf >= 59 ? 116 : 80;
                else if (bw >= 1280 && bh >= 720) max = 64;
                else if (bw > 0) max = 32;
            } catch (Throwable t) {
                max = 80;
            }
        }
        cachedMaxQn = max;
        Log.i("LiteBili", "deviceMaxQn=" + max);
        Dbg.log("deviceMaxQn=" + max);
        return max;
    }

    /** 自测开关：外部文件目录存在 force_dash 标记时强制走 DASH 合流（正常用户不会有此文件） */
    private boolean forceDashMarker() {
        try {
            java.io.File d = getExternalFilesDir(null);
            return d != null && new java.io.File(d, "force_dash").exists();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 中止正在进行的 DASH 合流（切换视频/清晰度/退出时调用），避免占着线程与带宽 */
    private void cancelMux() {
        Mp4Muxer.Cancel c = muxCancel;
        muxCancel = null;
        if (c != null) c.cancel();
    }

    /** 按当前比例模式与视频真实宽高比调整 SurfaceView 尺寸并居中，避免竖屏/4:3 被拉满变形 */
    private void applyVideoScale() {
        if (surface == null || root == null) return;
        int cw = root.getWidth(), ch = root.getHeight();
        if (cw <= 0 || ch <= 0) return;
        FrameLayout.LayoutParams lp;
        if (realW <= 0 || realH <= 0 || scaleMode == 1) {
            lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        } else {
            float vw = realW * (realSar > 0 ? realSar : 1f);
            float vh = realH;
            float s = scaleMode == 2
                    ? Math.max((float) cw / vw, (float) ch / vh)
                    : Math.min((float) cw / vw, (float) ch / vh);
            int w = Math.max(1, Math.round(vw * s));
            int h = Math.max(1, Math.round(vh * s));
            lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
        }
        surface.setLayoutParams(lp);
    }

    private String scaleModeLabel() {
        return scaleMode == 0 ? "自动适应" : (scaleMode == 1 ? "拉伸全屏" : "裁切填满");
    }

    private void updateScaleBtn() {
        if (btnScale == null) return;
        btnScale.setText("比例:" + (scaleMode == 0 ? "适应" : (scaleMode == 1 ? "拉伸" : "填满")));
    }

    private void showOsd(String text) {
        osd.setText(text);
        osd.setVisibility(View.VISIBLE);
        H.removeCallbacks(osdHide);
        H.postDelayed(osdHide, 1200);
    }

    private final Runnable osdHide = new Runnable() {
        @Override public void run() { if (osd != null) osd.setVisibility(View.GONE); }
    };

    private void showError(String msg, boolean retryable) {
        errorShowing = true;
        errorView.setText(msg + (retryable ? "\n\n按 OK 键重试   ·   按返回键退出" : ""));
        errorView.setVisibility(View.VISIBLE);
        showBuffering(false);
        H.removeCallbacks(hideTask);
        ctrlLayer.setVisibility(View.GONE);
        ctrlVisible = false;
        if (panelOpen) {
            panelOpen = false;
            panel.setVisibility(View.GONE);
        }
        errorView.requestFocus();
    }

    private void retryAfterError() {
        errorShowing = false;
        errorView.setVisibility(View.GONE);
        urlAttempt = 0;
        fallbackTried = 0;
        if (durls.isEmpty()) {
            if (pages.isEmpty() || cid == 0) loadView(); else loadPlayurl();
        } else {
            startAtMs = lastPosMs;
            preparePlayer(Math.max(0, lastPosMs - durlOffsetMs), 0);
            showCtrl(true, true);
        }
    }

    // ======================================================================
    // 弹幕
    // ======================================================================

    private void loadDanmaku(long forCid) {
        final int g = ++dmGen;
        danmaku.setDanmaku(null);
        Core.async(() -> Api.danmaku(forCid), new Core.Done<List<DanmakuItem>>() {
            @Override public void ok(List<DanmakuItem> list) {
                if (dead || g != dmGen) return;
                danmaku.setDanmaku(list);
                danmaku.setPlayState(currentPos(), isPlaying());
            }
        }, null);
    }

    private void applyDanmakuSettings() {
        boolean on = Prefs.dmOn();
        danmaku.configure(on, Prefs.dmAlpha(), Prefs.dmArea(), Prefs.dmSize());
        danmaku.setVisibility(on ? View.VISIBLE : View.GONE);
        btnDm.setText(on ? "弹幕 开" : "弹幕 关");
    }

    // ======================================================================
    // 选集 / 清晰度 / 倍速
    // ======================================================================

    private void switchPage(int idx, boolean auto) {
        if (idx < 0 || idx >= pages.size()) return;
        if (idx == curPageIdx && prepared) return;
        saveHistory(currentPos() / 1000, false);
        releasePlayer();
        danmaku.setPlayState(0, false);
        curPageIdx = idx;
        cid = pages.get(idx).cid;
        durls.clear();
        backups.clear();
        durlIdx = 0;
        durlOffsetMs = 0;
        startAtMs = 0;
        lastPosMs = 0;
        completed = false;
        requestQn = Prefs.quality() == 0 ? 80 : Prefs.quality();
        curQn = 0;
        btnQuality.setText("清晰度");
        loadDanmaku(cid);
        showBuffering(true);
        loadPlayurl();
    }

    private void switchQuality(int qn) {
        if (qn == curQn && qn == requestQn) return;
        // 立即把用户选择的清晰度同步到按钮与面板“（当前）”标记，
        // 避免请求尚未返回或服务端降级期间仍显示旧清晰度。
        curQn = qn;
        updateQualityLabel(true);
        lastPosMs = currentPos();
        startAtMs = lastPosMs;
        requestQn = qn;
        fallbackTried = 0;
        urlAttempt = 0;
        streamRetryRound = 0;
        smoothFallbackCount = 0;
        showBuffering(true);
        loadPlayurl();
    }

    private void openQualityPanel() {
        if (qIds.isEmpty()) { Ui.toast(this, "清晰度信息加载中，请稍候"); return; }
        List<String> labels = new ArrayList<String>();
        List<Integer> fids = new ArrayList<Integer>();
        int cap = deviceMaxQn();
        int sel = 0;
        for (int i = 0; i < qIds.size(); i++) {
            int id = qIds.get(i);
            if (id > cap) continue; // 隐藏设备硬解不支持的档位，避免选了必失败
            String desc = i < qDescs.size() && !qDescs.get(i).isEmpty()
                    ? qDescs.get(i) : ("清晰度 " + qnLabel(id));
            labels.add(desc + (id == curQn ? "  （当前）" : ""));
            if (id == curQn) sel = fids.size();
            fids.add(id);
        }
        if (fids.isEmpty()) { fids.addAll(qIds); labels.clear();
            for (int i = 0; i < qIds.size(); i++) labels.add(qDescs.get(i)); }
        final List<Integer> ids = fids;
        openPanel("清晰度", labels, sel, new PanelCb() {
            @Override public void onPick(int index) {
                int qn = ids.get(index);
                boolean same = (qn == curQn && qn == requestQn);
                closePanel();
                if (!same) {
                    Prefs.setQuality(qn);
                    switchQuality(qn);
                }
            }
        });
    }

    private void openSpeedPanel() {
        if (Build.VERSION.SDK_INT < 23) {
            Ui.toast(this, "倍速播放需要 Android 6.0 及以上系统");
            return;
        }
        final float[] vals = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
        List<String> labels = new ArrayList<String>();
        int sel = 2;
        for (int i = 0; i < vals.length; i++) {
            labels.add(vals[i] + "x" + (Math.abs(vals[i] - speed) < 0.01f ? "  （当前）" : ""));
            if (Math.abs(vals[i] - speed) < 0.01f) sel = i;
        }
        openPanel("播放倍速", labels, sel, new PanelCb() {
            @Override public void onPick(int index) {
                speed = vals[index];
                Prefs.setSpeed(speed);
                btnSpeed.setText("倍速 " + speedLabel(speed));
                if (exo != null && prepared) {
                    try { exo.setPlaybackParameters(new PlaybackParameters(speed)); } catch (Throwable ignored) { }
                } else if (mp != null && prepared && Build.VERSION.SDK_INT >= 23) {
                    boolean wasPlaying = isPlaying();
                    try {
                        SpeedHelper.apply(mp, speed);
                        if (!wasPlaying) mp.pause();
                    } catch (Throwable ignored) { }
                }
                closePanel();
            }
        });
    }

    // ---------------- 60 帧/高码率卡顿突跳自动守护 ----------------
    private long dropWindowStart = 0;
    private int droppedInWindow = 0;
    private long lastDropLogAt = 0;
    private int lastDropCum = 0;
    private long rbWindowStart = 0;
    private int rbCountInWindow = 0;
    private int smoothFallbackCount = 0;
    private long lastSmoothFallbackAt = 0;
    /** 卡顿统计宽限期截止时间（uptimeMillis）：主动快进、长按2倍速及其刚结束期间不计入卡顿降档守护 */
    private long smoothIgnoreUntil = 0;

    private void resetSmoothStats(long ignoreMs) {
        dropWindowStart = 0; droppedInWindow = 0;
        rbWindowStart = 0; rbCountInWindow = 0;
        smoothIgnoreUntil = SystemClock.uptimeMillis() + ignoreMs;
    }

    private void onVideoDrops(int delta) {
        if (dead || !prepared || holdFF || !isPlaying() || exo == null) return;
        if (SystemClock.uptimeMillis() < smoothIgnoreUntil) return;
        long now = SystemClock.uptimeMillis();
        if (now - dropWindowStart > 4000) { dropWindowStart = now; droppedInWindow = 0; }
        droppedInWindow += delta;
        // 限频打日志（每秒最多 1 条），便于在诊断屏区分「解码丢帧追赶」与「网络缓冲」
        if (now - lastDropLogAt > 1000) {
            lastDropLogAt = now;
            Dbg.log("exo dropFrames +" + (droppedInWindow) + "/4s pos=" + currentPos() + " qn=" + curQn);
        }
        if (droppedInWindow >= 45) {
            triggerSmoothFallback("解码掉帧追赶（4秒丢帧 " + droppedInWindow + "）");
        }
    }

    private void onMidRebuffer() {
        if (dead || holdFF || SystemClock.uptimeMillis() < smoothIgnoreUntil) return;
        long now = SystemClock.uptimeMillis();
        if (now - rbWindowStart > 12000) { rbWindowStart = now; rbCountInWindow = 0; }
        rbCountInWindow++;
        if (rbCountInWindow >= 3) {
            triggerSmoothFallback("播放中频繁重新缓冲（12秒内 " + rbCountInWindow + " 次）");
        }
    }

    /** 高帧率/高码率卡顿时自动切到更顺滑的档位（优先 1080P 普通 30fps，其次次低档位），保留当前播放进度 */
    private void triggerSmoothFallback(String reason) {
        if (dead || holdFF || !prepared || SystemClock.uptimeMillis() < smoothIgnoreUntil) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastSmoothFallbackAt < 20000) return; // 冷却 20s，避免连续抖动
        if (now - lastSmoothFallbackAt > 60000) smoothFallbackCount = 0;
        if (smoothFallbackCount >= 2) return;
        int nextQn = -1;
        if (curQn > 80 && qIdsOrQualityListContains(80)) {
            nextQn = 80; // 1080P60 / 1080P+ 优先降到普通 1080P30，比降分辨率更保画质
        } else {
            for (int i = 0; i < qIds.size(); i++) {
                int id = qIds.get(i);
                if (id < curQn && id > nextQn) nextQn = id;
            }
        }
        if (nextQn <= 0 || nextQn >= curQn) return;
        smoothFallbackCount++;
        lastSmoothFallbackAt = now;
        dropWindowStart = 0; droppedInWindow = 0;
        rbWindowStart = 0; rbCountInWindow = 0;
        long pos = currentPos();
        Dbg.log("smoothFallback reason=" + reason + " qn " + curQn + " -> " + nextQn + " at=" + pos);
        Ui.toast(this, "当前清晰度不够流畅（" + reason + "），已自动切换 " + qualityLabel(nextQn));
        requestQn = nextQn;
        startAtMs = pos;
        lastPosMs = pos;
        showBuffering(true);
        loadPlayurl();
    }

    private boolean qIdsOrQualityListContains(int q) {
        for (int i = 0; i < qIds.size(); i++) if (qIds.get(i) == q) return true;
        return false;
    }

    private static String speedLabel(float s) {
        if (Math.abs(s - Math.round(s)) < 0.01f) return ((int) Math.round(s)) + "x";
        return String.format(Locale.US, "%.2fx", s).replace("0x", "x");
    }

    private void openEpisodesPanel() {
        if (pages.size() <= 1) { Ui.toast(this, "这个视频只有一个分P"); return; }
        List<String> labels = new ArrayList<String>();
        for (int i = 0; i < pages.size(); i++) {
            Api.PageInfo p = pages.get(i);
            labels.add("P" + p.page + "  " + Utils.ellipsis(p.part, 20) + "  (" + Utils.dur(p.duration) + ")" + (i == curPageIdx ? "  ●" : ""));
        }
        openPanel("选集（共 " + pages.size() + " P）", labels, curPageIdx, new PanelCb() {
            @Override public void onPick(int index) {
                boolean same = index == curPageIdx && prepared;
                closePanel();
                if (!same) {
                    requestQn = Prefs.quality() == 0 ? 80 : Prefs.quality();
                    switchPage(index, false);
                }
            }
        });
    }

    private void openRelatedPanel() {
        if (related.isEmpty()) { Ui.toast(this, "相关推荐还在加载中"); return; }
        final List<Video> list = new ArrayList<Video>(related);
        openVideoCoverPanel("相关推荐", list, new PanelCb() {
            @Override public void onPick(int index) {
                if (index < 0 || index >= list.size()) return;
                playNewVideo(list.get(index));
            }
        });
    }

    /** 带封面缩略图的视频列表面板（用于相关推荐） */
    private void openVideoCoverPanel(String title, final List<Video> items, final PanelCb cb) {
        if (errorShowing || items == null || items.isEmpty()) return;
        View cur = getCurrentFocus();
        if (!panelOpen) panelReturnFocus = (cur != null && hasCtrlFocus()) ? cur : (lastCtrlBtn != null ? lastCtrlBtn : btnPlay);
        panelOpen = true;
        H.removeCallbacks(hideTask);
        ctrlLayer.setVisibility(View.GONE);
        ctrlVisible = false;
        panelTitle.setText(title);
        panelList.removeAllViews();
        lastPanelRow = null;

        int cw = Ui.u(164), ch = Ui.u(92);
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            Video v = items.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.focusBg());
            row.setPadding(Ui.u(16), Ui.u(12), Ui.u(16), Ui.u(12));

            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(Ui.CARD, 8));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(cw, ch);
            row.addView(iv, ilp);
            Img.load(iv, v.cover, cw, ch, 80);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            TextView tvTitle = Ui.text(this, v.title, 20, Ui.WHITE);
            tvTitle.setMaxLines(2);
            tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textCol.addView(tvTitle, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            TextView tvMeta = Ui.text(this, v.author + "  ·  " + v.durStr(), 17, Ui.SUB);
            tvMeta.setSingleLine(true);
            tvMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = Ui.u(8);
            textCol.addView(tvMeta, mlp);

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Ui.u(16);
            row.addView(textCol, tlp);

            row.setTag(tvTitle);
            Ui.focusable(row);
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { cb.onPick(idx); }
            });
            row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View view, boolean has) {
                    if (has) lastPanelRow = view;
                    Object tag = view.getTag();
                    if (tag instanceof TextView) ((TextView) tag).setTextColor(has ? Ui.PINK : Ui.WHITE);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.u(10);
            panelList.addView(row, lp);
        }
        panel.setVisibility(View.VISIBLE);
        if (panelList.getChildCount() > 0) panelList.getChildAt(0).requestFocus();
    }

    private void playNewVideo(Video v) {
        closePanel();
        saveHistory(currentPos() / 1000, completed);
        bvid = v.bvid;
        title = v.title;
        author = v.author;
        aid = v.aid;
        cid = 0;
        curPageIdx = 0;
        durlIdx = 0;
        durlOffsetMs = 0;
        timelengthMs = 0;
        durationMs = 0;
        startAtMs = 0;
        lastPosMs = 0;
        segmentDur = 0;
        completed = false;
        errorShowing = false;
        errorView.setVisibility(View.GONE);
        fallbackTried = 0;
        urlAttempt = 0;
        streamRetryRound = 0;
        BAD_HOSTS.clear();
        requestQn = Prefs.quality() == 0 ? 80 : Prefs.quality();
        curQn = 0;
        pages.clear();
        durls.clear();
        backups.clear();
        related.clear();
        qIds.clear();
        qDescs.clear();
        danmaku.setDanmaku(null);
        dmGen++;
        titleTop.setText(title);
        authorTop.setText(author);
        btnEpisodes.setText("选集");
        btnQuality.setText("清晰度");
        liked = false;
        coined = false;
        faved = false;
        btnLike.setText("点赞");
        btnCoin.setText("投币");
        btnFav.setText("收藏");
        updatePlayBtn();
        updateProgress(0, 0);
        releasePlayer();
        danmaku.setPlayState(0, false);
        showCtrl(true, true);
        loadView();
    }

    // ======================================================================
    // 右侧面板
    // ======================================================================

    private void openPanel(String title, List<String> labels, int selected, final PanelCb cb) {
        openPanel(title, labels, selected, selected, cb);
    }

    private void openPanel(String title, List<String> labels, int selected, int focusIndex, final PanelCb cb) {
        if (errorShowing) return;
        View cur = getCurrentFocus();
        if (!panelOpen) panelReturnFocus = (cur != null && hasCtrlFocus()) ? cur : (lastCtrlBtn != null ? lastCtrlBtn : btnPlay);
        panelOpen = true;
        H.removeCallbacks(hideTask);
        ctrlLayer.setVisibility(View.GONE);
        ctrlVisible = false;
        panelTitle.setText(title);
        panelList.removeAllViews();
        lastPanelRow = null;

        for (int i = 0; i < labels.size(); i++) {
            final int idx = i;
            String text = labels.get(i);
            TextView t = Ui.text(this, text, 23, idx == selected ? Ui.PINK : Ui.TEXT);
            t.setLineSpacing(Ui.u(5), 1f);
            t.setBackground(Ui.focusBg());
            t.setPadding(Ui.u(22), Ui.u(18), Ui.u(22), Ui.u(18));
            Ui.focusable(t);
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { cb.onPick(idx); }
            });
            t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) lastPanelRow = v; }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.u(10);
            panelList.addView(t, lp);
        }
        panel.setVisibility(View.VISIBLE);
        int idx = Math.max(0, Math.min(labels.size() - 1, focusIndex));
        if (idx < panelList.getChildCount()) panelList.getChildAt(idx).requestFocus();
    }

    private void closePanel() {
        if (!panelOpen) return;
        panelOpen = false;
        panel.setVisibility(View.GONE);
        panelList.removeAllViews();
        sendEdit = null;
        ctrlLayer.setVisibility(View.VISIBLE);
        ctrlVisible = true;
        View t = panelReturnFocus != null ? panelReturnFocus : btnPlay;
        if (t.getVisibility() == View.VISIBLE) t.requestFocus();
        resetHideTimer();
    }

    // ---------- 弹幕设置面板 ----------

    private void openDmPanel() {
        openDmPanel(0);
    }

    private void openDmPanel(int focusRow) {
        final int alphaIdx = Prefs.dmAlpha() > 0.8f ? 0 : (Prefs.dmAlpha() > 0.45f ? 1 : 2);
        final int areaIdx = Prefs.dmArea() < 0.3f ? 0 : (Prefs.dmArea() < 0.8f ? 1 : 2);
        final int sizeIdx = Prefs.dmSize() < 0.9f ? 0 : (Prefs.dmSize() > 1.1f ? 2 : 1);
        final String[] alphas = {"100%", "60%", "30%"};
        final String[] areas = {"1/4 屏", "半屏", "全屏"};
        final String[] sizes = {"小", "中", "大"};
        List<String> labels = new ArrayList<String>();
        labels.add("弹幕开关：" + (Prefs.dmOn() ? "开" : "关"));
        labels.add("不透明度：" + alphas[alphaIdx]);
        labels.add("显示区域：" + areas[areaIdx]);
        labels.add("字号：" + sizes[sizeIdx]);
        labels.add("发送弹幕…");
        openPanel("弹幕设置", labels, 0, focusRow, new PanelCb() {
            @Override public void onPick(int index) {
                if (index == 0) {
                    Prefs.setDmOn(!Prefs.dmOn());
                } else if (index == 1) {
                    Prefs.setDmAlpha(alphaIdx == 0 ? 0.6f : (alphaIdx == 1 ? 0.3f : 1.0f));
                } else if (index == 2) {
                    Prefs.setDmArea(areaIdx == 0 ? 0.5f : (areaIdx == 1 ? 1.0f : 0.25f));
                } else if (index == 3) {
                    Prefs.setDmSize(sizeIdx == 0 ? 1.0f : (sizeIdx == 1 ? 1.25f : 0.8f));
                } else if (index == 4) {
                    openSendPanel();
                    return;
                }
                applyDanmakuSettings();
                if (prepared) danmaku.setPlayState(currentPos(), isPlaying());
                openDmPanel(index);
            }
        });
    }

    private void openSendPanel() {
        if (!Api.isLogin()) {
            Ui.toast(this, "发送弹幕需要先登录");
            return;
        }
        if (cid == 0) return;
        final View opener = panelReturnFocus;
        panelOpen = true;
        H.removeCallbacks(hideTask);
        ctrlLayer.setVisibility(View.GONE);
        panelTitle.setText("发送弹幕");
        panelList.removeAllViews();
        panel.setVisibility(View.VISIBLE);

        sendEdit = new EditText(this);
        sendEdit.setSingleLine(true);
        sendEdit.setHint("发一条友善的弹幕吧");
        sendEdit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24 * Ui.S);
        sendEdit.setTextColor(Ui.TEXT);
        sendEdit.setHintTextColor(Ui.DIM);
        sendEdit.setBackground(Ui.roundStroke(Ui.FOCUS_BG, 10, 2.5f, Ui.PINK));
        sendEdit.setPadding(Ui.u(20), Ui.u(14), Ui.u(20), Ui.u(14));
        sendEdit.setInputType(InputType.TYPE_CLASS_TEXT);
        sendEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        elp.bottomMargin = Ui.u(22);
        panelList.addView(sendEdit, elp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView send = Ui.text(this, "发送", 24, Ui.WHITE, true);
        send.setGravity(Gravity.CENTER);
        send.setBackground(Ui.btnBg());
        Ui.focusable(send);
        send.setClickable(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Ui.u(56), 1f);
        slp.rightMargin = Ui.u(14);
        row.addView(send, slp);
        TextView cancel = Ui.text(this, "取消", 24, Ui.TEXT, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setBackground(Ui.btnBg());
        Ui.focusable(cancel);
        cancel.setClickable(true);
        row.addView(cancel, new LinearLayout.LayoutParams(0, Ui.u(56), 1f));
        panelList.addView(row);

        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSendDanmaku(sendEdit == null ? "" : sendEdit.getText().toString()); }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closePanel(); }
        });
        sendEdit.requestFocus();
        try {
            H.postDelayed(new Runnable() {
                @Override public void run() {
                    if (sendEdit != null && sendEdit.isFocused()) {
                        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(sendEdit, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            }, 250);
        } catch (Throwable ignored) { }

        sendEdit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                doSendDanmaku(v.getText().toString());
                return true;
            }
        });
    }

    private void doSendDanmaku(String raw) {
        final String msg = raw == null ? "" : raw.trim();
        if (msg.isEmpty()) { Ui.toast(this, "弹幕内容不能为空"); return; }
        if (!Api.isLogin()) { Ui.toast(this, "请先登录"); return; }
        final long prog = currentPos();
        final long useCid = cid;
        final String useBvid = bvid;
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && sendEdit != null) imm.hideSoftInputFromWindow(sendEdit.getWindowToken(), 0);
        } catch (Throwable ignored) { }
        Core.async(() -> { Api.sendDanmaku(useBvid, useCid, msg, prog); return Boolean.TRUE; }, new Core.Done<Boolean>() {
            @Override public void ok(Boolean b) {
                if (dead) return;
                Ui.toast(PlayerActivity.this, "弹幕已发送");
                if (!Prefs.dmOn()) {
                    Prefs.setDmOn(true);
                    applyDanmakuSettings();
                }
                danmaku.addLocal(msg, prog, 0xFFFFFF);
                danmaku.setPlayState(currentPos(), isPlaying());
                closePanel();
            }
        }, new Core.Fail() {
            @Override public void fail(String m) { Ui.toast(PlayerActivity.this, "发送失败：" + m); }
        });
    }

    // ======================================================================
    // 点赞 / 投币 / 收藏
    // ======================================================================

    private boolean requireLogin() {
        if (Api.isLogin()) return true;
        Ui.toast(this, "请先登录（我的 → 扫码登录）");
        return false;
    }

    private void doLike() {
        if (!requireLogin()) return;
        if (aid <= 0) { Ui.toast(this, "视频信息加载中"); return; }
        final int target = liked ? 2 : 1;
        final long useAid = aid;
        Core.async(() -> { Api.like(useAid, target); return Boolean.TRUE; }, new Core.Done<Boolean>() {
            @Override public void ok(Boolean b) {
                liked = !liked;
                btnLike.setText(liked ? "已赞" : "点赞");
                Ui.toast(PlayerActivity.this, liked ? "点赞成功" : "已取消点赞");
            }
        }, new Core.Fail() {
            @Override public void fail(String m) { Ui.toast(PlayerActivity.this, "操作失败：" + m); }
        });
    }

    private void doCoin() {
        if (!requireLogin()) return;
        if (aid <= 0) { Ui.toast(this, "视频信息加载中"); return; }
        if (coined) { Ui.toast(this, "已经投过币了"); return; }
        final long useAid = aid;
        Core.async(() -> { Api.coin(useAid); return Boolean.TRUE; }, new Core.Done<Boolean>() {
            @Override public void ok(Boolean b) {
                coined = true;
                btnCoin.setText("已投币");
                Ui.toast(PlayerActivity.this, "投币成功");
            }
        }, new Core.Fail() {
            @Override public void fail(String m) { Ui.toast(PlayerActivity.this, "投币失败：" + m); }
        });
    }

    private void doFav() {
        if (!requireLogin()) return;
        if (aid <= 0) { Ui.toast(this, "视频信息加载中"); return; }
        if (faved) { Ui.toast(this, "已经收藏过了"); return; }
        final long useAid = aid;
        final long mid = Api.myMid();
        Core.async(() -> { Api.favAdd(useAid, mid); return Boolean.TRUE; }, new Core.Done<Boolean>() {
            @Override public void ok(Boolean b) {
                faved = true;
                btnFav.setText("已收藏");
                Ui.toast(PlayerActivity.this, "已收藏到默认收藏夹");
            }
        }, new Core.Fail() {
            @Override public void fail(String m) { Ui.toast(PlayerActivity.this, "收藏失败：" + m); }
        });
    }

    // ======================================================================
    // 历史记录
    // ======================================================================

    private void saveHistory(long posSec, boolean finished) {
        if (bvid == null || bvid.isEmpty()) return;
        HistoryStore.record(bvid, title, cover, author, aid, cid, totalMs() / 1000, posSec, finished);
    }
}
