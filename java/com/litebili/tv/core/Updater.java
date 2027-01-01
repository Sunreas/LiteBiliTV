package com.litebili.tv.core;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;

import org.json.JSONObject;

import java.io.IOException;

/**
 * 应用内更新：检查 GitHub 仓库中的 update.json（jsDelivr / raw 双通道，国内可达），
 * 有新版本时用系统 DownloadManager 下载（免权限、带通知栏进度），
 * 下载完成自动弹出系统安装器。
 */
public final class Updater {
    private static final String REPO = "Sunreas/LiteBiliTV";

    private static final String[] BASES = {
            "https://cdn.jsdelivr.net/gh/" + REPO + "@main/",
            "https://fastly.jsdelivr.net/gh/" + REPO + "@main/",
            "https://raw.githubusercontent.com/" + REPO + "/main/"
    };

    public static final class Info {
        public int versionCode;
        public String versionName = "";
        public String notes = "";
        public String apkUrl = "";
        public String apkName = "";
        public boolean ok;
    }

    /** 拉取远端 update.json；全部通道失败抛 IOException */
    public static Info check() throws IOException {
        IOException last = null;
        for (String base : BASES) {
            try {
                JSONObject o = Http.getJson(base + "update.json?t=" + System.currentTimeMillis());
                Info i = new Info();
                i.versionCode = o.optInt("versionCode", 0);
                i.versionName = o.optString("versionName", "");
                i.notes = o.optString("notes", "");
                String apk = o.optString("apk", "");
                if (apk.isEmpty()) continue;
                i.apkUrl = apk.startsWith("http") ? apk : base + apk;
                i.apkName = apk.substring(apk.lastIndexOf('/') + 1);
                i.ok = i.versionCode > 0 && i.versionName.length() > 0 && !i.apkUrl.isEmpty();
                if (i.ok) return i;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("更新服务器均不可达");
    }

    /** 下载新版本（系统下载器，免存储权限），完成自动弹安装 */
    public static synchronized void downloadAndInstall(final Context ctx, Info info) {
        final DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) {
            Ui.toast(ctx, "系统下载服务不可用");
            return;
        }
        // 已有下载完成的同名包：直接安装
        try {
            Cursor c = dm.query(new DownloadManager.Query()
                    .setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL));
            if (c != null) {
                int idIdx = c.getColumnIndex(DownloadManager.COLUMN_ID);
                int titleIdx = c.getColumnIndex(DownloadManager.COLUMN_TITLE);
                while (c.moveToNext()) {
                    String t = c.getString(titleIdx);
                    if (t != null && t.contains(info.versionName)) {
                        c.close();
                        install(ctx, dm, c.getLong(idIdx));
                        return;
                    }
                }
                c.close();
            }
        } catch (Throwable ignored) { }

        try {
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(info.apkUrl));
            req.setTitle("轻哔TV " + info.versionName);
            req.setDescription("下载完成后自动弹出安装，请留意通知栏");
            req.setMimeType("application/vnd.android.package-archive");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            try {
                req.setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, info.apkName);
            } catch (Throwable t) {
                // 使用系统默认位置
            }
            final long id = dm.enqueue(req);
            Prefs.putInt("update_dl_id", (int) id);
            IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
            ctx.getApplicationContext().registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    long done = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (done == id) install(ctx, dm, id);
                }
            }, f);
            Ui.toast(ctx, "已开始下载 " + info.versionName + "，完成后自动弹出安装");
        } catch (Throwable t) {
            Ui.toast(ctx, "下载失败：" + t.getMessage());
        }
    }

    /** 调起系统安装器 */
    public static void install(Context ctx, DownloadManager dm, long id) {
        try {
            Uri uri = dm.getUriForDownloadedFile(id);
            if (uri == null) {
                Ui.toast(ctx, "下载文件不可用，请重新检查更新");
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            Ui.toast(ctx, "请允许“安装未知应用”后重试：" + t.getMessage());
        }
    }
}
