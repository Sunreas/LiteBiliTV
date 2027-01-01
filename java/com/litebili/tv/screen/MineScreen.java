package com.litebili.tv.screen;

import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Img;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Ui;
import com.litebili.tv.ui.RowsView;

import org.json.JSONObject;

import java.util.Locale;

/** 我的：账号信息、历史/收藏/关注入口、默认清晰度/倍速、缓存清理、关于。 */
public class MineScreen extends BaseScreen {
    private static final String[] Q_LABELS = {"自动 (1080P 优先)", "1080P", "720P", "480P", "360P"};
    private static final int[] Q_VALUES = {0, 80, 64, 32, 16};
    private static final String[] S_LABELS = {"1.0x", "1.25x", "1.5x", "2.0x"};
    private static final float[] S_VALUES = {1f, 1.25f, 1.5f, 2f};

    private final RowsView rows;
    private final ImageView avatar;
    private final TextView name, sub, loginBtn;
    private TextView qualityVal, speedVal, cacheVal;
    private boolean lastLogin = false;
    private boolean lastKnown = false;
    private final View firstEntry;

    public MineScreen(MainActivity a) {
        super(a);
        rows = new RowsView(a);
        root.addView(rows, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

        // 头部账号卡片
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.u(20), Ui.u(14), Ui.u(20), Ui.u(24));

        avatar = new ImageView(a);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(Ui.round(Ui.CARD, 12));
        head.addView(avatar, new LinearLayout.LayoutParams(Ui.u(104), Ui.u(104)));

        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        name = Ui.text(a, "未登录", 30, Ui.TEXT, true);
        sub = Ui.text(a, "", 20, Ui.SUB);
        info.addView(name);
        info.addView(sub, Ui.lpM(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = Ui.u(24);
        head.addView(info, ilp);

        loginBtn = Ui.text(a, "扫码登录", 24, Ui.WHITE, true);
        loginBtn.setGravity(Gravity.CENTER);
        loginBtn.setBackground(Ui.btnBg());
        loginBtn.setPadding(Ui.u(30), 0, Ui.u(30), 0);
        Ui.focusable(loginBtn);
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleLogin(); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.u(56));
        head.addView(loginBtn, blp);
        Ui.scaleOnFocus(loginBtn, 1.03f);

        rows.addView(head, new LinearLayout.LayoutParams(rows.rowW, LinearLayout.LayoutParams.WRAP_CONTENT));

        rows.addHeader("我的内容");
        firstEntry = rows.addRow("观看历史", "本地 + 云端", new Runnable() {
            @Override public void run() { act.push(new HistoryScreen(act), "观看历史"); }
        });
        rows.addRow("我的收藏", "收藏夹", new Runnable() {
            @Override public void run() {
                if (requireLogin()) act.push(new FavFolderScreen(act), "我的收藏");
            }
        });
        rows.addRow("我的关注", "关注的 UP 主", new Runnable() {
            @Override public void run() {
                if (requireLogin()) act.push(new FollowingScreen(act), "我的关注");
            }
        });

        rows.addHeader("播放设置");
        LinearLayout qRow = rows.addRow("默认清晰度", qText(), new Runnable() {
            @Override public void run() { cycleQuality(); }
        });
        qualityVal = (TextView) qRow.getChildAt(1);
        LinearLayout sRow = rows.addRow("默认倍速", sText(), new Runnable() {
            @Override public void run() { cycleSpeed(); }
        });
        speedVal = (TextView) sRow.getChildAt(1);

        rows.addHeader("其他");
        LinearLayout cRow = rows.addRow("清除图片缓存", cacheText(), new Runnable() {
            @Override public void run() {
                Img.clearAll();
                cacheVal.setText("0 KB");
                Ui.toast(act, "图片缓存已清除");
            }
        });
        cacheVal = (TextView) cRow.getChildAt(1);
        rows.addRow("检查更新", "当前 v" + currentVersionName(), new Runnable() {
            @Override public void run() { checkUpdate(); }
        });
        rows.addRow("播放诊断", "解码能力/日志", new Runnable() {
            @Override public void run() { act.push(new DiagScreen(act), "播放诊断"); }
        });
        rows.addRow("更新日志", "GitHub Releases", new Runnable() {
            @Override public void run() { act.push(new ChangelogScreen(act), "更新日志"); }
        });

        refreshUser();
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
        lastLogin = Api.isLogin();
        lastKnown = false;
        if (!lastLogin) {
            name.setText("未登录");
            sub.setText("登录后可同步收藏、关注与动态");
            loginBtn.setText("扫码登录");
            avatar.setTag("");
            avatar.setImageDrawable(null);
            return;
        }
        loginBtn.setText("退出登录");
        if (!lastKnown) name.setText("加载中…");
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
                if (!face.isEmpty()) Img.load(avatar, face, Ui.u(104), Ui.u(104));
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
        final int cur = currentVersionCode();
        final String curName = currentVersionName();
        Core.async(() -> com.litebili.tv.core.Updater.check(cur, curName), new Core.Done<com.litebili.tv.core.Updater.Info>() {
            @Override public void ok(com.litebili.tv.core.Updater.Info i) {
                if (i.versionCode <= cur) {
                    Ui.toast(act, "已是最新版本 v" + currentVersionName());
                    return;
                }
                Ui.toast(act, "发现新版本 v" + i.versionName + "，开始自动下载…");
                com.litebili.tv.core.Updater.downloadAndInstall(act, i);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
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
        refreshUser();
    }

    @Override public void onResume() {
        super.onResume();
        if (Api.isLogin() != lastLogin) refreshUser();
    }

    @Override public View defaultFocus() {
        return firstEntry;
    }

    @Override public String hint() {
        return "方向键 选择   OK 确认   返回 退出";
    }
}
