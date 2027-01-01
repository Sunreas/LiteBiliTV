package com.litebili.tv.screen;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Http;
import com.litebili.tv.core.Ui;
import com.litebili.tv.ui.RowsView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 更新日志：实时从 GitHub Releases 拉取发布说明；API 受限时回退仓库 README 更新记录。 */
public class ChangelogScreen extends BaseScreen {
    private static final String RELEASES_API =
            "https://api.github.com/repos/Sunreas/LiteBiliTV/releases?per_page=15";
    private static final String[] README_URLS = {
            "https://fastly.jsdelivr.net/gh/Sunreas/LiteBiliTV@main/README.md",
            "https://cdn.jsdelivr.net/gh/Sunreas/LiteBiliTV@main/README.md",
            "https://raw.githubusercontent.com/Sunreas/LiteBiliTV/main/README.md"
    };

    private static final class Entry {
        final String title;
        final String body;
        Entry(String t, String b) { title = t; body = b; }
    }

    private final RowsView rows;
    private View firstFocus;
    private boolean loading = false;

    public ChangelogScreen(MainActivity a) {
        super(a);
        rows = new RowsView(a);
        root.addView(rows, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        TextView loadingView = rows.addBlock("正在从 GitHub 获取更新日志…");
        firstFocus = loadingView;
        loadChangelog();
    }

    private void loadChangelog() {
        if (loading) return;
        loading = true;
        Core.async(new Core.Task<List<Entry>>() {
            @Override public List<Entry> run() throws Exception {
                return fetchChangelog();
            }
        }, new Core.Done<List<Entry>>() {
            @Override public void ok(List<Entry> list) {
                loading = false;
                render(list, null);
            }
        }, new Core.Fail() {
            @Override public void fail(String msg) {
                loading = false;
                render(null, msg);
            }
        });
    }

    private void render(List<Entry> list, String error) {
        rows.clear();
        firstFocus = null;
        if (error != null || list == null || list.isEmpty()) {
            TextView err = rows.addBlock("从 GitHub 获取更新日志失败" + (error != null ? "：" + error : "")
                    + "\n\n可按 OK 重试，或稍后在 GitHub Releases 页面查看。");
            rows.addRow("重新获取", "从 GitHub Releases 拉取", new Runnable() {
                @Override public void run() { loadChangelog(); }
            });
            firstFocus = err;
        } else {
            rows.addNote("来自 GitHub Releases（Sunreas/LiteBiliTV），方向键上下滚动查看。");
            for (int i = 0; i < list.size(); i++) {
                Entry e = list.get(i);
                rows.addHeader(e.title);
                TextView b = rows.addBlock(e.body);
                if (firstFocus == null) firstFocus = b;
            }
            rows.addRow("刷新更新日志", "重新从 GitHub 拉取", new Runnable() {
                @Override public void run() { loadChangelog(); }
            });
        }
        rows.post(new Runnable() {
            @Override public void run() { rows.scrollTo(0, 0); }
        });
        if (firstFocus != null && root.getParent() != null && root.getWindowToken() != null) {
            firstFocus.requestFocus();
        }
    }

    private List<Entry> fetchChangelog() throws IOException {
        String curVer = currentVersionName();
        // 1. 优先 GitHub Releases API（与 GitHub Releases 网页上的发布说明一致）
        try {
            Http.Raw r = Http.request("GET", RELEASES_API, null, false);
            if (r.http == 200) {
                JSONArray arr = new JSONArray(new String(r.bytes, "UTF-8"));
                List<Entry> out = new ArrayList<Entry>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String tag = o.optString("tag_name", "未知版本");
                    String date = o.optString("published_at", "");
                    if (date.length() >= 10) date = date.substring(0, 10);
                    String suffix = i == 0 ? "（最新）" : "";
                    if (!curVer.isEmpty() && tag.equalsIgnoreCase("v" + curVer)) suffix += "（当前版本）";
                    String title = tag + (date.isEmpty() ? "" : "   " + date) + suffix;
                    out.add(new Entry(title, cleanMd(o.optString("body", ""))));
                }
                if (!out.isEmpty()) return out;
            }
        } catch (Throwable ignored) { }

        // 2. 兜底：GitHub 仓库 README.md 的「更新记录」章节
        for (String u : README_URLS) {
            try {
                Http.Raw r = Http.request("GET", u, null, false);
                if (r.http != 200) continue;
                String md = new String(r.bytes, "UTF-8").replace("\r", "");
                int idx = md.indexOf("## 八、更新记录");
                if (idx < 0) idx = md.indexOf("更新记录");
                if (idx < 0) continue;
                String sec = md.substring(idx);
                int next = sec.indexOf("\n## ", 5);
                if (next > 0) sec = sec.substring(0, next);
                String[] parts = sec.split("\n### ");
                List<Entry> out = new ArrayList<Entry>();
                for (int i = 1; i < parts.length; i++) {
                    String part = parts[i].trim();
                    int nl = part.indexOf('\n');
                    String ver = nl > 0 ? part.substring(0, nl).trim() : part;
                    String body = nl > 0 ? part.substring(nl + 1).trim() : "";
                    out.add(new Entry(ver, cleanMd(body)));
                }
                if (!out.isEmpty()) return out;
            } catch (Throwable ignored) { }
        }
        throw new IOException("网络请求失败（GitHub API 与镜像均无响应）");
    }

    private static String cleanMd(String md) {
        if (md == null) return "";
        md = md.replace("\r", "").replace("**", "").replace("`", "");
        StringBuilder sb = new StringBuilder();
        for (String line : md.split("\n")) {
            String s = line.trim();
            if (s.startsWith("### ")) s = s.substring(4);
            else if (s.startsWith("## ")) s = s.substring(3);
            else if (s.startsWith("# ")) s = s.substring(2);
            if (s.startsWith("- ")) s = "· " + s.substring(2);
            if (s.startsWith("* ")) s = "· " + s.substring(2);
            sb.append(s).append('\n');
        }
        String res = sb.toString().trim();
        while (res.contains("\n\n\n")) res = res.replace("\n\n\n", "\n\n");
        return res.isEmpty() ? "（该版本暂无发布说明）" : res;
    }

    private String currentVersionName() {
        try {
            return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
        } catch (Throwable t) { return ""; }
    }

    @Override public View defaultFocus() {
        return firstFocus;
    }

    @Override public String hint() {
        return "方向键 上下滚动   OK 选中项/刷新   返回 上级";
    }
}
