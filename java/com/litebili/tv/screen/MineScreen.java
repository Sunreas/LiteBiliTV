package com.litebili.tv.screen;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Img;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Ui;

import org.json.JSONObject;

import java.util.Locale;

/** 我的：全宽账号头卡 + 左右双列功能面板，消除右侧大片空白且一屏完整展示全部入口。 */
public class MineScreen extends BaseScreen {
    private static final String[] Q_LABELS = {"自动 (1080P 优先)", "1080P", "720P", "480P", "360P"};
    private static final int[] Q_VALUES = {0, 80, 64, 32, 16};
    private static final String[] S_LABELS = {"1.0x", "1.25x", "1.5x", "2.0x"};
    private static final float[] S_VALUES = {1f, 1.25f, 1.5f, 2f};

    private final ImageView avatar;
    private final TextView name, sub, loginBtn;
    private TextView qualityVal, speedVal, cacheVal, updateVal;
    private boolean lastLogin = false;
    private boolean userInited = false;
    private final View firstEntry;

    public MineScreen(MainActivity a) {
        super(a);
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.u(36), Ui.u(18), Ui.u(48), Ui.u(28));
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        // ---- 顶部全宽账号卡片 ----
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackground(Ui.round(Ui.CARD, 16));
        head.setPadding(Ui.u(26), Ui.u(20), Ui.u(26), Ui.u(20));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Ui.u(20);
        content.addView(head, hlp);

        avatar = new ImageView(a);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(Ui.round(0xFF222631, 12));
        head.addView(avatar, new LinearLayout.LayoutParams(Ui.u(100), Ui.u(100)));

        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        name = Ui.text(a, "未登录", 30, Ui.TEXT, true);
        sub = Ui.text(a, "", 20, Ui.SUB);
        info.addView(name);
        info.addView(sub, Ui.lpM(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = Ui.u(24);
        head.addView(info, ilp);

        LinearLayout rightHead = new LinearLayout(a);
        rightHead.setOrientation(LinearLayout.VERTICAL);
        rightHead.setGravity(Gravity.END);
        TextView ver = Ui.text(a, "版本 v" + currentVersionName(), 19, Ui.DIM);
        rightHead.addView(ver);

        loginBtn = Ui.text(a, "扫码登录", 23, Ui.WHITE, true);
        loginBtn.setGravity(Gravity.CENTER);
        loginBtn.setBackground(Ui.btnBg());
        loginBtn.setPadding(Ui.u(28), 0, Ui.u(28), 0);
        Ui.focusable(loginBtn);
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleLogin(); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.u(54));
        blp.topMargin = Ui.u(12);
        rightHead.addView(loginBtn, blp);
        head.addView(rightHead);

        // ---- 下方左右两列等宽面板 ----
        LinearLayout cols = new LinearLayout(a);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams colsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        content.addView(cols, colsLp);

        LinearLayout leftCol = new LinearLayout(a);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lclp.rightMargin = Ui.u(14);
        cols.addView(leftCol, lclp);

        LinearLayout rightCol = new LinearLayout(a);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rclp.leftMargin = Ui.u(14);
        cols.addView(rightCol, rclp);

        // 左列：个人内容 + 播放设置（5 行 + 2 标题）
        addSection(leftCol, "我的内容");
        firstEntry = addItem(leftCol, "观看历史", "本地 + 云端", new Runnable() {
            @Override public void run() { act.push(new HistoryScreen(act), "观看历史"); }
        });
        addItem(leftCol, "我的收藏", "收藏夹", new Runnable() {
            @Override public void run() {
                if (requireLogin()) act.push(new FavFolderScreen(act), "我的收藏");
            }
        });
        addItem(leftCol, "我的关注", "关注的 UP 主", new Runnable() {
            @Override public void run() {
                if (requireLogin()) act.push(new FollowingScreen(act), "我的关注");
            }
        });

        addSection(leftCol, "播放设置");
        LinearLayout qRow = addItem(leftCol, "默认清晰度", qText(), new Runnable() {
            @Override public void run() { cycleQuality(); }
        });
        qualityVal = (TextView) qRow.getChildAt(1);
        LinearLayout sRow = addItem(leftCol, "默认倍速", sText(), new Runnable() {
            @Override public void run() { cycleSpeed(); }
        });
        speedVal = (TextView) sRow.getChildAt(1);

        // 右列：应用与维护（4 行 + 1 标题 + 优化说明卡）
        addSection(rightCol, "应用与维护");
        LinearLayout uRow = addItem(rightCol, "检查更新", "当前 v" + currentVersionName(), new Runnable() {
            @Override public void run() { checkUpdate(); }
        });
        updateVal = (TextView) uRow.getChildAt(1);
        addItem(rightCol, "播放诊断", "解码能力 / 日志", new Runnable() {
            @Override public void run() { act.push(new DiagScreen(act), "播放诊断"); }
        });
        addItem(rightCol, "更新日志", "GitHub Releases", new Runnable() {
            @Override public void run() { act.push(new ChangelogScreen(act), "更新日志"); }
        });
        LinearLayout cRow = addItem(rightCol, "清除图片缓存", cacheText(), new Runnable() {
            @Override public void run() {
                Img.clearAll();
                if (cacheVal != null) cacheVal.setText("0 KB");
                Ui.toast(act, "图片缓存已清除");
            }
        });
        cacheVal = (TextView) cRow.getChildAt(1);

        LinearLayout tipCard = new LinearLayout(a);
        tipCard.setOrientation(LinearLayout.VERTICAL);
        tipCard.setBackground(Ui.round(Ui.CARD, 12));
        tipCard.setPadding(Ui.u(22), Ui.u(16), Ui.u(22), Ui.u(16));
        LinearLayout.LayoutParams tclp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tclp.topMargin = Ui.u(2);
        rightCol.addView(tipCard, tclp);
        TextView tipTitle = Ui.text(a, "低配优化已开启", 20, Ui.PINK, true);
        TextView tipBody = Ui.text(a, "焦点零缩放动画 · 2 线程小图优先队列\nRGB_565 半内存解码 · 内存不足自动清缓存", 18, Ui.SUB);
        tipBody.setLineSpacing(Ui.u(6), 1.12f);
        tipCard.addView(tipTitle);
        tipCard.addView(tipBody, Ui.lpM(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));

        refreshUser();
    }

    private void addSection(LinearLayout col, String s) {
        TextView t = Ui.text(act, s, 22, Ui.DIM, true);
        col.addView(t, Ui.lpM(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 6, 8, 0, 12));
    }

    /** 与全局 RowsView 风格一致的菜单行：child0=标题 child1=右侧值 child2=箭头 */
    private LinearLayout addItem(LinearLayout parent, String title, String subText, Runnable onClick) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.focusBg());
        Ui.focusable(row);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.u(74));
        rlp.bottomMargin = Ui.u(12);
        row.setLayoutParams(rlp);
        row.setPadding(Ui.u(26), 0, Ui.u(20), 0);

        TextView t = Ui.text(act, title, 25, Ui.TEXT);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView s = Ui.text(act, subText == null ? "" : subText, 19, Ui.SUB);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.u(14);
        row.addView(s, slp);

        TextView arrow = Ui.text(act, "›", 28, Ui.PINK);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.u(14);
        row.addView(arrow, alp);

        row.setOnClickListener(v -> onClick.run());
        parent.addView(row);
        return row;
    }

    private boolean requireLogin() {
        if (Api.isLogin()) return true;
        Ui.toast(act, "请先扫码登录");
        loginBtn.requestFocus();
        return false;
    }

    private void toggleLogin() {
        if (Api.isLogin()) {
            Api.logout();
            Prefs.putInt("fav_default_id", 0);
            Ui.toast(act, "已退出登录");
            refreshUser();
        } else {
            act.openLogin();
        }
    }

    private void refreshUser() {
        userInited = true;
        lastLogin = Api.isLogin();
        if (!lastLogin) {
            name.setText("未登录");
            sub.setText("登录后可同步收藏、关注与动态");
            loginBtn.setText("扫码登录");
            avatar.setTag("");
            avatar.setImageDrawable(null);
            return;
        }
        loginBtn.setText("退出登录");
        name.setText("加载中…");
        Core.async(() -> Api.nav(), new Core.Done<JSONObject>() {
            @Override public void ok(JSONObject d) {
                if (!Api.isLogin()) return;
                String n = d.optString("uname", "");
                if (!n.isEmpty()) name.setText(n);
                int lv = 0;
                JSONObject li = d.optJSONObject("level_info");
                if (li != null) lv = li.optInt("current_level", 0);
                long coin = d.optLong("money", 0);
                String vip = d.optInt("vipStatus", 0) == 1 ? "  ·  大会员" : "";
                sub.setText("LV" + lv + "  ·  硬币 " + coin + vip);
                String face = d.optString("face", "");
                if (!face.isEmpty()) Img.load(avatar, face, Ui.u(100), Ui.u(100));
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (lastLogin && name.getText().toString().equals("加载中…")) name.setText("已登录");
            }
        });
    }

    private String qText() {
        int q = Prefs.quality();
        for (int i = 0; i < Q_VALUES.length; i++) if (Q_VALUES[i] == q) return Q_LABELS[i];
        return Q_LABELS[0];
    }

    private void cycleQuality() {
        int q = Prefs.quality();
        int idx = 0;
        for (int i = 0; i < Q_VALUES.length; i++) if (Q_VALUES[i] == q) idx = i;
        idx = (idx + 1) % Q_VALUES.length;
        Prefs.setQuality(Q_VALUES[idx]);
        if (qualityVal != null) qualityVal.setText(Q_LABELS[idx]);
    }

    private String sText() {
        float s = Prefs.speed();
        for (int i = 0; i < S_VALUES.length; i++) if (Math.abs(S_VALUES[i] - s) < 0.01f) return S_LABELS[i];
        return S_LABELS[0];
    }

    private void cycleSpeed() {
        float s = Prefs.speed();
        int idx = 0;
        for (int i = 0; i < S_VALUES.length; i++) if (Math.abs(S_VALUES[i] - s) < 0.01f) idx = i;
        idx = (idx + 1) % S_VALUES.length;
        Prefs.setSpeed(S_VALUES[idx]);
        if (speedVal != null) speedVal.setText(S_LABELS[idx]);
    }

    private String currentVersionName() {
        try {
            return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    private int currentVersionCode() {
        try {
            return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void checkUpdate() {
        Ui.toast(act, "正在检查更新…");
        if (updateVal != null) updateVal.setText("正在检查…");
        final int cur = currentVersionCode();
        final String curName = currentVersionName();
        Core.async(() -> com.litebili.tv.core.Updater.check(cur, curName), new Core.Done<com.litebili.tv.core.Updater.Info>() {
            @Override public void ok(com.litebili.tv.core.Updater.Info i) {
                if (i.versionCode <= cur) {
                    if (updateVal != null) updateVal.setText("已是最新 v" + currentVersionName());
                    Ui.toast(act, "已是最新版本 v" + currentVersionName());
                    return;
                }
                if (updateVal != null) updateVal.setText("下载 v" + i.versionName);
                Ui.toast(act, "发现新版本 v" + i.versionName + "，开始自动下载…");
                com.litebili.tv.core.Updater.downloadAndInstall(act, i);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (updateVal != null) updateVal.setText("当前 v" + currentVersionName());
                Ui.toast(act, "检查更新失败：" + msg);
            }
        });
    }

    private String cacheText() {
        long kb = Img.cacheSizeKb();
        if (kb >= 1024) return String.format(Locale.US, "%.1f MB", kb / 1024f);
        return kb + " KB";
    }

    @Override public void onShow() {
        super.onShow();
        // 已在「我的」加载过且登录状态未变时不再重复请求 nav（返回子页面不触发网络请求）
        if (!userInited || Api.isLogin() != lastLogin) refreshUser();
    }

    @Override public void onResume() {
        super.onResume();
        if (Api.isLogin() != lastLogin) refreshUser();
        if (cacheVal != null) cacheVal.setText(cacheText());
    }

    @Override public View defaultFocus() {
        return firstEntry;
    }

    @Override public String hint() {
        return "方向键 选择   OK 确认   返回 退出";
    }
}
