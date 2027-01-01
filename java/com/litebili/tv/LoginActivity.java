package com.litebili.tv;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Ui;

import org.json.JSONObject;

import java.util.Hashtable;

/** 扫码登录：手机哔哩哔哩 App 扫一扫，Cookie 自动保存到本地。 */
public class LoginActivity extends Activity {
    private ImageView qr;
    private TextView status;
    private String key = "";
    private int gen = 0;
    private boolean dead = false;
    private boolean expired = false;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = Ui.text(this, "扫码登录哔哩哔哩", 36, Ui.TEXT, true);
        box.addView(title);

        TextView tip = Ui.text(this, "打开手机上的 哔哩哔哩 App → 右上角“扫一扫”", 22, Ui.SUB);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.u(12);
        box.addView(tip, tlp);

        FrameLayout qrCard = new FrameLayout(this);
        qrCard.setBackground(Ui.round(Ui.WHITE, 18));
        int qp = Ui.u(18);
        qrCard.setPadding(qp, qp, qp, qp);
        qr = new ImageView(this);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrCard.addView(qr, new FrameLayout.LayoutParams(Ui.u(400), Ui.u(400)));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = Ui.u(26);
        box.addView(qrCard, qlp);

        status = Ui.text(this, "正在获取二维码…", 25, Ui.PINK);
        status.setGravity(Gravity.CENTER);
        status.setMaxWidth(Ui.u(760));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.u(26);
        box.addView(status, slp);

        TextView tip2 = Ui.text(this, "扫码后请在手机上点击“确认登录”  ·  按 OK 键刷新二维码  ·  返回键取消", 19, Ui.DIM);
        LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        t2lp.topMargin = Ui.u(12);
        box.addView(tip2, t2lp);

        root.addView(box, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
        newQr();
    }

    private void newQr() {
        if (dead) return;
        expired = false;
        key = "";
        status.setText("正在获取二维码…");
        qr.setImageDrawable(null);
        final int g = ++gen;
        Core.async(() -> Api.loginQrGenerate(), new Core.Done<JSONObject>() {
            @Override public void ok(JSONObject d) {
                if (dead || g != gen) return;
                String url = d.optString("url", "");
                String k = d.optString("qrcode_key", "");
                if (url.isEmpty() || k.isEmpty()) {
                    status.setText("获取二维码失败，按 OK 键重试");
                    expired = true;
                    return;
                }
                key = k;
                if (!showQr(url)) {
                    status.setText("二维码生成失败，按 OK 键重试");
                    expired = true;
                    return;
                }
                status.setText("请用哔哩哔哩 App 扫描二维码");
                schedulePoll(g, 1200);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                if (dead || g != gen) return;
                status.setText("获取二维码失败：" + msg + "\n按 OK 键重试");
                expired = true;
            }
        });
    }

    private boolean showQr(String url) {
        try {
            int size = Ui.u(400);
            if (size > 720) size = 720;
            Hashtable<EncodeHintType, Object> hints = new Hashtable<EncodeHintType, Object>();
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size, hints);
            int w = m.getWidth(), h = m.getHeight();
            int[] pix = new int[w * h];
            for (int y = 0; y < h; y++) {
                int off = y * w;
                for (int x = 0; x < w; x++) pix[off + x] = m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.setPixels(pix, 0, w, 0, 0, w, h);
            qr.setImageBitmap(bmp);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void schedulePoll(final int g, long delay) {
        if (dead || g != gen) return;
        Core.uiDelayed(new Runnable() {
            @Override public void run() {
                if (dead || g != gen || key.isEmpty()) return;
                Core.async(() -> Api.loginQrPoll(key), new Core.Done<JSONObject>() {
                    @Override public void ok(JSONObject r) {
                        if (dead || g != gen) return;
                        JSONObject d = r.optJSONObject("data");
                        if (r.optInt("code", -1) != 0 || d == null) {
                            status.setText("网络异常，重试中…");
                            schedulePoll(g, 2000);
                            return;
                        }
                        int code = d.optInt("code", -1);
                        if (code == 0) {
                            String url = d.optString("url", "");
                            Api.applyLoginUrl(url);
                            if (Api.isLogin()) {
                                status.setText("登录成功！");
                                Ui.toast(LoginActivity.this, "登录成功");
                                Core.uiDelayed(new Runnable() {
                                    @Override public void run() { finish(); }
                                }, 700);
                            } else {
                                expired = true;
                                status.setText("登录确认成功但未获取到凭证，按 OK 键重试");
                            }
                        } else if (code == 86090) {
                            status.setText("已扫码，请在手机上点击“确认登录”");
                            schedulePoll(g, 1800);
                        } else if (code == 86038) {
                            expired = true;
                            status.setText("二维码已过期，按 OK 键刷新");
                        } else if (code == 86101) {
                            schedulePoll(g, 1800);
                        } else {
                            status.setText("等待扫码…");
                            schedulePoll(g, 2000);
                        }
                    }
                }, new Core.Fail() {
                    @Override public void fail(String msg) {
                        if (dead || g != gen) return;
                        status.setText("网络异常，重试中…");
                        schedulePoll(g, 2000);
                    }
                });
            }
        }, delay);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_MENU) {
            if (expired) newQr();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override protected void onDestroy() {
        dead = true;
        gen++;
        super.onDestroy();
    }
}
