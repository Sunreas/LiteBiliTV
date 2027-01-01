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
 * 应用内更新（混合方案）：
 * 1) 版本号/说明以仓库 update.json（jsDelivr / fastly / raw 三通道，国内可达）为权威源；
 * 2) 同时查询 GitHub Releases API，若最新 Release 与 update.json 版本一致，
 *    APK 下载地址与更新说明优先采用 Release 正式发布资产；
 * 3) 任一通道失败自动回退到另一通道，两条都失败才报错。
 * 下载用系统 DownloadManager（免权限、带通知栏进度），完成后自动弹出系统安装器。
 */
public final class Updater {
    private static final String REPO = "Sunreas/LiteBiliTV";
    private static final String RELEASE_API = "https://api.github.com/repos/" + REPO + "/releases/latest";

    private static final String[] BASES = {
            // fastly 集群缓存刷新比主站 cdn.jsdelivr.net 及时的多，放第一位
            "https://fastly.jsdelivr.net/gh/" + REPO + "@main/",
            "https://cdn.jsdelivr.net/gh/" + REPO + "@main/",
            "https://raw.githubusercontent.com/" + REPO + "/main/"
    };

    public static final class Info {
        public int versionCode;
        public String versionName = "";
        public String notes = "";
        public String apkUrl = "";
        public String apkName = "";
        public boolean ok;
        /** APK 地址是否来自 Releases 正式发布资产 */
        public boolean fromRelease;
    }

    /** 混合检查：update.json 权威版本 + Releases 正式资产，互为回退 */
    public static Info check(int curCode, String curName) throws IOException {
        Info ui = null;
        Info ri = null;
        IOException errJson = null, errRel = null;
        try { ui = fromUpdateJson(); } catch (IOException e) { errJson = e; }
        try { ri = fromReleaseApi(); } catch (IOException e) { errRel = e; }

        // 两边都有：比较版本号，谁新用谁——update.json 各 CDN 缓存刷新时间不一致，
        // 可能滞后于 Releases；Release 更新时直接采用 Release 资产。
        // 版本号必须取「update.json 与当前已装版本」中较大者 +1，否则当 CDN 滞后
        // （ui 版本号 ≤ 当前版本号）时会算出 ≤cur 的值而误判"已是最新"。
        if (ui != null && ri != null) {
            int cmp = compareVer(ri.versionName, ui.versionName);
            if (cmp > 0) {
                ri.versionCode = Math.max(ui.versionCode, curCode) + 1;
                return ri;
            }
            if (cmp == 0) {
                ui.apkUrl = ri.apkUrl;
                ui.apkName = ri.apkName;
                if (ri.notes.length() > 0) ui.notes = ri.notes;
                ui.fromRelease = true;
                return ui;
            }
            return ui;
        }
        if (ui != null) return ui;
        if (ri != null) {
            // 仅 Release 可达时：版本号无法从 tag 得知，用版本名比较——
            // 与当前一致视为最新（versionCode 归当前值），否则视为新版本（+1 触发下载）
            if (sameName(ri.versionName, curName)) ri.versionCode = curCode;
            else ri.versionCode = curCode + 1;
            return ri;
        }
        IOException last = errJson != null ? errJson : errRel;
        throw last != null ? last : new IOException("更新服务器均不可达");
    }

    private static boolean sameName(String a, String b) {
        return a != null && b != null && a.replace("v", "").replace("V", "")
                .equalsIgnoreCase(b.replace("v", "").replace("V", ""));
    }

    /** 语义化版本比较：a>b 返回 1，相等返回 0，a<b 返回 -1；无法解析的段按 0 处理 */
    static int compareVer(String a, String b) {
        if (sameName(a, b)) return 0;
        int[] va = parseVer(a), vb = parseVer(b);
        for (int i = 0; i < Math.max(va.length, vb.length); i++) {
            int x = i < va.length ? va[i] : 0;
            int y = i < vb.length ? vb[i] : 0;
            if (x != y) return x > y ? 1 : -1;
        }
        return 0;
    }

    private static int[] parseVer(String s) {
        if (s == null) return new int[0];
        String t = s.replace("v", "").replace("V", "").trim();
        String[] parts = t.split("[.\\-+]");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { out[i] = Integer.parseInt(parts[i].trim()); } catch (Exception e) { out[i] = 0; }
        }
        return out;
    }

    /** 通道 1：仓库 update.json（三镜像全部查询，取版本最新的一个——单个 CDN 缓存可能滞后） */
    private static Info fromUpdateJson() throws IOException {
        Info best = null;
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
                if (!i.ok) continue;
                if (best == null || i.versionCode > best.versionCode
                        || (i.versionCode == best.versionCode && compareVer(i.versionName, best.versionName) > 0)) {
                    best = i;
                }
            } catch (IOException e) {
                last = e;
            }
        }
        if (best != null) return best;
        throw last != null ? last : new IOException("update.json 各通道均不可达");
    }

    /** 通道 2：GitHub Releases 最新正式发布（tag + 附件） */
    private static Info fromReleaseApi() throws IOException {
        JSONObject o = Http.getJsonAnon(RELEASE_API + "?t=" + System.currentTimeMillis());
        String tag = o.optString("tag_name", "");
        if (tag.startsWith("v") || tag.startsWith("V")) tag = tag.substring(1);
        if (tag.isEmpty()) throw new IOException("Release 无有效标签");
        org.json.JSONArray assets = o.optJSONArray("assets");
        String url = "", name = "";
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String n = a.optString("name", "");
                String u = a.optString("browser_download_url", "");
                if (n.endsWith(".apk") && u.startsWith("https://")) { url = u; name = n; break; }
            }
        }
        if (url.isEmpty()) throw new IOException("Release 无 APK 附件");
        Info i = new Info();
        i.versionName = tag;
        i.notes = o.optString("body", "");
        i.apkUrl = url;
        i.apkName = name;
        i.fromRelease = true;
        i.ok = true;
        return i;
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
