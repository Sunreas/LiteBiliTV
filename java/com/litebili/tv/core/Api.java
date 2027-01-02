package com.litebili.tv.core;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** B 站网页端接口封装（免 appkey / 免原生 so，全靠公开 Web API + WBI 签名）。 */
public class Api {
    private static final String API = "https://api.bilibili.com";
    private static final String PASSPORT = "https://passport.bilibili.com";

    private static final int[] MIXIN_TAB = {
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };
    private static String mixinKey = null;
    private static long mixinAt = 0;

    // ---------------- 基础工具 ----------------

    public static boolean isLogin() {
        return Http.hasCookie("SESSDATA") && Http.hasCookie("DedeUserID");
    }

    public static long myMid() {
        try { return Long.parseLong(Http.getCookie("DedeUserID")); } catch (Exception e) { return 0; }
    }

    private static String csrf() {
        String s = Http.getCookie("bili_jct");
        return s == null ? "" : s;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    private static String clean(String v) {
        return v.replace("!", "").replace("'", "").replace("(", "").replace(")", "").replace("*", "");
    }

    private static synchronized String mixinKey() throws IOException {
        if (mixinKey != null && System.currentTimeMillis() - mixinAt < 12 * 3600 * 1000L) return mixinKey;
        JSONObject o = Http.getJson(API + "/x/web-interface/nav");
        JSONObject d = o.optJSONObject("data");
        JSONObject w = d == null ? null : d.optJSONObject("wbi_img");
        if (w == null) throw new IOException("WBI 初始化失败");
        String img = w.optString("img_url", "");
        String sub = w.optString("sub_url", "");
        String raw = baseName(img) + baseName(sub);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 32 && i < raw.length(); i++) sb.append(raw.charAt(MIXIN_TAB[i]));
        mixinKey = sb.toString();
        mixinAt = System.currentTimeMillis();
        return mixinKey;
    }

    private static String baseName(String url) {
        int p = url.lastIndexOf('/');
        String s = p >= 0 ? url.substring(p + 1) : url;
        int d = s.lastIndexOf('.');
        return d > 0 ? s.substring(0, d) : s;
    }

    private static Boolean hevcHw = null;
    private static int dashFnvalCounter = 0;

    /** 查询本机是否有 HEVC 硬件解码器（如麒麟 hisi）；只查一次并缓存，不依赖 Context */
    public static synchronized boolean hevcHwSupported() {
        if (hevcHw != null) return hevcHw;
        boolean ok = false;
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
                for (MediaCodecInfo info : list.getCodecInfos()) {
                    if (info.isEncoder()) continue;
                    boolean hw = Build.VERSION.SDK_INT >= 29
                            ? info.isHardwareAccelerated()
                            : !(info.getName().startsWith("OMX.google") || info.getName().startsWith("c2.android"));
                    if (!hw) continue;
                    for (String t : info.getSupportedTypes()) {
                        if ("video/hevc".equalsIgnoreCase(t)) { ok = true; break; }
                    }
                    if (ok) break;
                }
            } catch (Throwable ignored) { }
        }
        hevcHw = ok;
        return ok;
    }

    /** 本机可硬解的 DASH 视频编码：H.264 必有；HEVC 仅硬件支持时放开；AV1 始终排除 */
    private static boolean supportedCodec(String codecs) {
        if (codecs == null) return false;
        if (codecs.startsWith("avc1")) return true;
        if (hevcHwSupported() && (codecs.startsWith("hev1") || codecs.startsWith("hvc1"))) return true;
        return false;
    }

    /** 生成带 WBI 签名的完整 URL */
    private static String wbi(String path, Object... kv) throws IOException {
        TreeMap<String, String> p = new TreeMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) p.put(String.valueOf(kv[i]), String.valueOf(kv[i + 1]));
        return wbiMap(path, p);
    }

    private static String wbiMap(String path, TreeMap<String, String> p) throws IOException {
        p.put("wts", String.valueOf(System.currentTimeMillis() / 1000));
        StringBuilder q = new StringBuilder();
        for (Map.Entry<String, String> e : p.entrySet()) {
            if (q.length() > 0) q.append('&');
            q.append(enc(e.getKey())).append('=').append(enc(clean(e.getValue())));
        }
        String rid = Utils.md5(q.toString() + mixinKey());
        return API + path + "?" + q + "&w_rid=" + rid;
    }

    private static JSONObject check(JSONObject o) throws IOException {
        int code = o.optInt("code", -1);
        if (code != 0) {
            String m = o.optString("message", "请求失败");
            if (m == null || m.isEmpty()) m = "请求失败";
            if (code == -101) m = "账号未登录";
            else if (code == -412) m = "请求被风控拦截，请稍后再试";
            else if (code == -403) m = "没有访问权限";
            else if (code == -404) m = "内容不存在或已失效";
            else if (code == -509) m = "请求过于频繁，请稍后再试";
            throw new Core.ApiError(code, m);
        }
        JSONObject d = o.optJSONObject("data");
        return d == null ? new JSONObject() : d;
    }

    private static void ensureBuvid() {
        if (Http.hasCookie("buvid3")) return;
        try {
            JSONObject o = Http.getJson(API + "/x/frontend/finger/spi");
            JSONObject d = o.optJSONObject("data");
            if (d != null) {
                if (!d.optString("b_3", "").isEmpty()) Http.setCookie("buvid3", d.optString("b_3"));
                if (!d.optString("b_4", "").isEmpty()) Http.setCookie("buvid4", d.optString("b_4"));
            }
        } catch (Exception ignored) { }
    }

    // ---------------- 数据模型 ----------------

    public static class Folder {
        public long id;
        public String title;
        public int count;
    }

    public static class User {
        public long mid;
        public String name;
        public String face;
        public String sign;
    }

    public static class PageInfo {
        public long cid;
        public int page;
        public String part;
        public long duration;
    }

    public static class SearchResult {
        public final List<Video> list = new ArrayList<Video>();
        public int numPages = 1;
        public int numResults = 0;
    }

    public static class FavPage {
        public final List<Video> list = new ArrayList<Video>();
        public boolean hasMore;
        public String title = "";
    }

    public static class DynamicPage {
        public final List<Video> list = new ArrayList<Video>();
        public String offset = "";
        public boolean hasMore;
    }

    public static class PlayInfo {
        public int quality;
        public final List<Integer> ids = new ArrayList<Integer>();
        public final List<String> descs = new ArrayList<String>();
        public final List<String> urls = new ArrayList<String>();
        public final List<String> backupUrls = new ArrayList<String>();
        public long timelength;
        /** true 表示需要走 DASH 音视频合流（新视频 1080P 只有 DASH，没有 MP4 单文件） */
        public boolean dash;
        public final List<String> dashVideoUrls = new ArrayList<String>();
        public final List<String> dashAudioUrls = new ArrayList<String>();
        /** 按"单条轨道"分组的候选 URL（同组内全部是同一文件的 base_url + backup_url，字节偏移一致，可安全按 Range 故障切换） */
        public final List<List<String>> dashVideoGroups = new ArrayList<List<String>>();
        public final List<List<String>> dashAudioGroups = new ArrayList<List<String>>();
    }

    // ---------------- 解析辅助 ----------------

    private static Video archive(JSONObject o) {
        Video v = new Video();
        v.bvid = o.optString("bvid", "");
        v.aid = o.optLong("aid", o.optLong("id", 0));
        v.cid = o.optLong("cid", 0);
        v.title = Utils.stripHtml(o.optString("title", ""));
        v.cover = Utils.normalizePic(o.optString("pic", o.optString("cover", "")));
        v.durationSec = o.optLong("duration", 0);
        v.pubdate = o.optLong("pubdate", 0);
        JSONObject owner = o.optJSONObject("owner");
        if (owner != null) {
            v.author = owner.optString("name", "");
            v.mid = owner.optLong("mid", 0);
        } else {
            v.author = o.optString("author", "");
            v.mid = o.optLong("mid", 0);
        }
        JSONObject st = o.optJSONObject("stat");
        if (st != null) {
            v.play = st.optLong("view", st.optLong("play", 0));
            v.danmaku = st.optLong("danmaku", 0);
        } else {
            v.play = o.optLong("play", 0);
            v.danmaku = o.optLong("video_review", 0);
        }
        return v;
    }

    // ---------------- 账号 ----------------

    /** 返回 nav 接口的 data（未登录时 isLogin=false，但仍包含 wbi_img / face 等） */
    public static JSONObject nav() throws IOException {
        ensureBuvid();
        JSONObject o = Http.getJson(API + "/x/web-interface/nav");
        JSONObject d = o.optJSONObject("data");
        return d == null ? new JSONObject() : d;
    }

    public static JSONObject loginQrGenerate() throws IOException {
        JSONObject o = Http.getJson(PASSPORT + "/x/passport-login/web/qrcode/generate");
        return check(o);
    }

    /** 返回整个响应对象：外层 code=0；data.code: 0 成功 / 86101 未扫码 / 86090 已扫码待确认 / 86038 已过期 */
    public static JSONObject loginQrPoll(String key) throws IOException {
        return Http.getJson(PASSPORT + "/x/passport-login/web/qrcode/poll?qrcode_key=" + enc(key));
    }

    /** 登录成功后从跳转 url 中提取 Cookie（作为 Set-Cookie 之外的兜底） */
    public static boolean applyLoginUrl(String url) {
        if (url == null) return false;
        int q = url.indexOf('?');
        if (q < 0) return false;
        String query = url.substring(q + 1);
        int hash = query.indexOf('#');
        if (hash >= 0) query = query.substring(0, hash);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String k = pair.substring(0, eq);
            String v;
            try { v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8"); } catch (Exception e) { v = pair.substring(eq + 1); }
            if (k.equals("SESSDATA") || k.equals("bili_jct") || k.equals("DedeUserID")
                    || k.equals("DedeUserID__ckMd5") || k.equals("sid")) {
                Http.setCookie(k, v);
            }
        }
        return Http.hasCookie("SESSDATA");
    }

    public static void logout() {
        Http.clearCookies();
    }

    // ---------------- 首页 / 列表 ----------------

    public static List<Video> recommend(int idx) throws IOException {
        ensureBuvid();
        JSONObject o;
        try {
            String url = wbi("/x/web-interface/wbi/index/top/feed/rcmd",
                    "web_location", "1430650",
                    "ps", "12",
                    "fresh_idx", String.valueOf(idx),
                    "fresh_type", "4",
                    "feed_version", "V8",
                    "fresh_idx_1h", String.valueOf(idx),
                    "homepage_ver", "1",
                    "brush", String.valueOf(idx));
            o = Http.getJson(url);
        } catch (Core.ApiError e) {
            throw e;
        } catch (Exception e) {
            o = Http.getJson(API + "/x/web-interface/wbi/index/top/feed/rcmd?web_location=1430650&ps=12&fresh_idx="
                    + idx + "&fresh_type=4&feed_version=V8&fresh_idx_1h=" + idx + "&homepage_ver=1");
        }
        JSONObject d = check(o);
        ArrayList<Video> list = new ArrayList<Video>();
        JSONArray arr = d.optJSONArray("item");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                String gotoType = it.optString("goto", "av");
                String bvid = it.optString("bvid", "");
                if (bvid.isEmpty()) continue;
                if (!gotoType.isEmpty() && !gotoType.equals("av") && !gotoType.equals("archive")) continue;
                Video v = archive(it);
                if (v.bvid.isEmpty()) continue;
                list.add(v);
            }
        }
        return list;
    }

    private static final String WAP_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile/15E148 Safari/604.1";
    private static final String APP_UA_HD = "Mozilla/5.0 BiliDroid/6.80.0 (bbcallen@gmail.com) os/android model/Pixel 6 mobi_app/android build/6800300 channel/bili innerVer/6800300 osVer/13 network/2";
    private static final String APP_KEY_AN = "1d8b6e7d45233436";
    private static final String APP_SEC_AN = "560c52ccd288fed045859ed18bffd973";

    /** 带自定义 UA/Referer 的 JSON GET（App/WAP 推荐需要各自的端特征头，避免被 CDN/API 误判端类型） */
    private static JSONObject getJsonWithHeader(String url, String ua, String referer, boolean withCookie) throws IOException {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Referer", referer);
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (withCookie) {
                String ck = Http.cookieHeader();
                if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            }
            int code = c.getResponseCode();
            java.io.InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            byte[] b = is == null ? new byte[0] : Http.readAll(is);
            if (is != null) try { is.close(); } catch (Exception ignored) { }
            if (code != 200) throw new IOException("服务器错误 " + code);
            return new JSONObject(new String(b, "UTF-8"));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("数据解析失败");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void checkCodeOnly(JSONObject o) throws IOException {
        int code = o.optInt("code", -1);
        if (code != 0) {
            String m = o.optString("message", o.optString("msg", "请求失败"));
            throw new Core.ApiError(code, (m == null || m.isEmpty() ? "请求失败" : m));
        }
    }

    /**
     * WAP 端推荐（官方移动端网页 m.bilibili.com 首页推荐流接口 /x/web-interface/wx/hot）。
     * 无需 WBI 签名，每页 ps=20；返回 data 为 JSONArray，封面字段为 pic，author 为对象，自带 bvid。
     */
    public static List<Video> recommendWap(int page) throws IOException {
        int pn = Math.max(1, page);
        JSONObject o = getJsonWithHeader(API + "/x/web-interface/wx/hot?ps=20&pn=" + pn,
                WAP_UA, "https://m.bilibili.com/", true);
        checkCodeOnly(o);
        JSONArray arr = o.optJSONArray("data");
        ArrayList<Video> list = new ArrayList<Video>();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                Video v = new Video();
                v.bvid = it.optString("bvid", "");
                v.aid = it.optLong("aid", 0);
                v.title = Utils.stripHtml(it.optString("title", ""));
                v.cover = Utils.normalizePic(it.optString("pic", it.optString("cover", "")));
                v.durationSec = it.optLong("duration", 0);
                v.pubdate = it.optLong("pubdate", 0);
                JSONObject au = it.optJSONObject("author");
                if (au != null) {
                    v.author = au.optString("name", "");
                    v.mid = au.optLong("mid", 0);
                }
                JSONObject st = it.optJSONObject("stat");
                if (st != null) {
                    v.play = st.optLong("view", st.optLong("play", 0));
                    v.danmaku = st.optLong("danmaku", 0);
                }
                if (v.bvid.isEmpty()) continue;
                if (!seen.add(v.bvid)) continue;
                list.add(v);
            }
        }
        return list;
    }

    /**
     * APP 端推荐（官方手机 App 首页推荐流接口 app.bilibili.com/x/v2/feed/index）。
     * 采用公开 android appkey 做 MD5 参数签名（无需 App access_key 即可返回个性化推荐池内容），
     * 一页约 10 条 card_goto=av 的普通视频；条目不返回 bvid，使用新版 AV→BV 编码在本地无网络换算。
     */
    public static List<Video> recommendApp(int page) throws IOException {
        int idx = Math.max(0, page - 1);
        java.util.TreeMap<String, String> params = new java.util.TreeMap<String, String>();
        params.put("appkey", APP_KEY_AN);
        params.put("build", "6800300");
        params.put("idx", String.valueOf(idx));
        params.put("mobi_app", "android");
        params.put("platform", "android");
        params.put("pull", idx == 0 ? "true" : "false");
        params.put("ts", String.valueOf(System.currentTimeMillis() / 1000));
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : params.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        String sign = Utils.md5(sb.toString() + APP_SEC_AN);
        String url = "https://app.bilibili.com/x/v2/feed/index?" + sb.toString() + "&sign=" + sign;
        JSONObject o = getJsonWithHeader(url, APP_UA_HD, "https://app.bilibili.com", false);
        checkCodeOnly(o);
        JSONObject data = o.optJSONObject("data");
        JSONArray arr = data == null ? null : data.optJSONArray("items");
        ArrayList<Video> list = new ArrayList<Video>();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                String cg = it.optString("card_goto", it.optString("goto", ""));
                if (!cg.isEmpty() && !"av".equals(cg)) continue;
                String cardType = it.optString("card_type", "");
                if (cardType.startsWith("banner")) continue;
                if (it.optJSONObject("ad_info") != null) continue;
                JSONObject pa = it.optJSONObject("player_args");
                JSONObject args = it.optJSONObject("args");
                long aid = pa != null ? pa.optLong("aid", 0) : 0;
                if (aid <= 0 && args != null) aid = args.optLong("aid", 0);
                if (aid <= 0) {
                    try { aid = Long.parseLong(it.optString("param", "0").trim()); } catch (Exception ignored) { }
                }
                if (aid <= 0) continue;
                String bvid = it.optString("bvid", "");
                if (bvid.isEmpty()) bvid = av2bv(aid);
                Video v = new Video();
                v.aid = aid;
                v.bvid = bvid;
                v.cid = pa != null ? pa.optLong("cid", 0) : 0;
                v.title = Utils.stripHtml(it.optString("title", ""));
                v.cover = Utils.normalizePic(it.optString("cover", ""));
                long dur = pa != null ? pa.optLong("duration", 0) : 0;
                if (dur <= 0) dur = Utils.parseDur(it.optString("cover_right_text", "0:0"));
                v.durationSec = dur;
                if (v.title.isEmpty() || v.cover.isEmpty()) continue;
                if (args != null) {
                    v.author = args.optString("up_name", "");
                    v.mid = args.optLong("up_id", 0);
                }
                v.play = parseCount(it.optString("cover_left_text_1", ""));
                v.danmaku = parseCount(it.optString("cover_left_text_2", ""));
                if (!seen.add(v.bvid)) continue;
                list.add(v);
            }
        }
        return list;
    }

    private static long parseCount(String text) {
        if (text == null) return 0;
        String s = text.trim().replace(",", "");
        if (s.isEmpty()) return 0;
        double mult = 1.0;
        if (s.endsWith("万")) { mult = 10000.0; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("亿")) { mult = 100000000.0; s = s.substring(0, s.length() - 1); }
        StringBuilder num = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= '0' && ch <= '9') || (ch == '.' && num.indexOf(".") < 0)) num.append(ch);
        }
        if (num.length() == 0) return 0;
        try { return (long) (Double.parseDouble(num.toString()) * mult); } catch (Exception e) { return 0; }
    }

    /** 新版 AV 号转 BV 号（适配 17 位长 aid 号段），纯本地位运算无需网络请求 */
    public static String av2bv(long aid) {
        final long xorCode = 23442827791579L;
        final long maxAid = 1L << 51;
        final String chars = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf";
        char[] b = {'B', 'V', '1', '0', '0', '0', '0', '0', '0', '0', '0', '0'};
        int i = 11;
        long tmp = (maxAid | aid) ^ xorCode;
        while (tmp > 0 && i >= 0) {
            b[i--] = chars.charAt((int) (tmp % 58));
            tmp /= 58;
        }
        char t = b[3]; b[3] = b[9]; b[9] = t;
        t = b[4]; b[4] = b[7]; b[7] = t;
        return new String(b);
    }

    public static List<Video> popular(int pn) throws IOException {
        ensureBuvid();
        JSONObject d = check(Http.getJson(API + "/x/web-interface/popular?pn=" + pn + "&ps=20"));
        ArrayList<Video> list = new ArrayList<Video>();
        JSONArray arr = d.optJSONArray("list");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                Video v = archive(it);
                if (!v.bvid.isEmpty()) list.add(v);
            }
        }
        return list;
    }

    public static List<Video> ranking(int rid) throws IOException {
        ensureBuvid();
        JSONObject d = check(Http.getJson(API + "/x/web-interface/ranking/v2?rid=" + rid + "&type=all"));
        ArrayList<Video> list = new ArrayList<Video>();
        JSONArray arr = d.optJSONArray("list");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                Video v = archive(it);
                if (!v.bvid.isEmpty()) list.add(v);
            }
        }
        return list;
    }

    public static List<Video> related(String bvid) throws IOException {
        ensureBuvid();
        JSONObject o = Http.getJson(API + "/x/web-interface/archive/related?bvid=" + enc(bvid));
        ArrayList<Video> list = new ArrayList<Video>();
        if (o.optInt("code", -1) != 0) return list;
        JSONArray arr = o.optJSONArray("data");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                Video v = archive(it);
                if (!v.bvid.isEmpty()) list.add(v);
            }
        }
        return list;
    }

    public static JSONObject view(String bvid) throws IOException {
        ensureBuvid();
        return check(Http.getJson(API + "/x/web-interface/view?bvid=" + enc(bvid)));
    }

    public static SearchResult search(String keyword, int page) throws IOException {
        ensureBuvid();
        JSONObject o;
        try {
            // 搜索接口不带 Cookie（匿名搜索最稳定，携带新 buvid 会返回空结果）
            o = Http.getJsonAnon(wbi("/x/web-interface/wbi/search/type",
                    "search_type", "video", "keyword", keyword, "page", String.valueOf(page), "page_size", "20"));
        } catch (Core.ApiError e) {
            throw e;
        } catch (Exception e) {
            o = Http.getJsonAnon(API + "/x/web-interface/wbi/search/type?search_type=video&keyword=" + enc(keyword) + "&page=" + page);
        }
        JSONObject d = check(o);
        SearchResult r = new SearchResult();
        r.numPages = d.optInt("numPages", 1);
        r.numResults = d.optInt("numResults", 0);
        JSONArray arr = d.optJSONArray("result");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                String bvid = it.optString("bvid", "");
                if (bvid.isEmpty()) continue;
                Video v = new Video();
                v.bvid = bvid;
                v.aid = it.optLong("aid", 0);
                v.title = Utils.stripHtml(it.optString("title", ""));
                v.cover = Utils.normalizePic(it.optString("pic", ""));
                v.author = it.optString("author", "");
                v.mid = it.optLong("mid", 0);
                v.play = it.optLong("play", 0);
                v.danmaku = it.optLong("video_review", 0);
                v.durationText = it.optString("duration", "");
                v.durationSec = Utils.parseDur(v.durationText);
                v.pubdate = it.optLong("pubdate", 0);
                r.list.add(v);
            }
        }
        return r;
    }

    public static List<String> hotSearch() throws IOException {
        ArrayList<String> list = new ArrayList<String>();
        JSONObject o = Http.getJson(API + "/x/web-interface/search/square?limit=10");
        JSONObject d = o.optJSONObject("data");
        if (d == null) return list;
        JSONObject tr = d.optJSONObject("trending");
        JSONArray arr = tr != null ? tr.optJSONArray("list") : d.optJSONArray("list");
        if (arr != null) {
            for (int i = 0; i < arr.length() && list.size() < 12; i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                String k = it.optString("keyword", it.optString("show_name", ""));
                if (!k.isEmpty()) list.add(k);
            }
        }
        return list;
    }

    // ---------------- 播放 ----------------

    /**
     * 取播放地址：优先走 MP4 单文件直链（老视频可直接拿到 1080P）；
     * 若 MP4 达不到目标清晰度，则自动改走 DASH（新视频 1080P 仅提供音视频分流），
     * 由 Mp4Muxer 在本地低内存合成为单个 MP4 交给系统 MediaPlayer 硬解。
     */
    public static PlayInfo playurl(String bvid, long cid, int qn) throws IOException {
        return playurl(bvid, cid, qn, false);
    }

    /** forceDash=true 时强制走 DASH 合流（仅用于真机/模拟器自测，正常播放为 false） */
    public static PlayInfo playurl(String bvid, long cid, int qn, boolean forceDash) throws IOException {
        ensureBuvid();
        PlayInfo mp4 = null;
        try { mp4 = mp4Playurl(bvid, cid, qn); } catch (IOException ignored) { }

        // 需要 DASH 的两种情况：
        // 1) MP4 拿不到目标清晰度（新视频 1080P 只有 DASH）；
        // 2) MP4 列表里没有更高档位（新视频 accept_quality 只有 720P/360P），
        //    也要查一次 DASH 以补全清晰度菜单，否则用户永远选不到 1080P/4K。
        boolean needDash = forceDash || mp4 == null || mp4.quality < qn
                || (mp4.quality < 80 && maxQuality(mp4.ids) <= mp4.quality);
        PlayInfo dash = null;
        if (needDash) {
            try { dash = dashPlayurl(bvid, cid, qn); } catch (Exception ignored) { }
        }
        if (dash != null) {
            if (forceDash || mp4 == null || dash.quality > mp4.quality) {
                if (dash.timelength <= 0 && mp4 != null) dash.timelength = mp4.timelength;
                if (mp4 != null) mergeQualityList(dash, mp4);
                return dash;
            }
            // 当前播放仍用更快的 MP4 直链，但把 DASH 发现的 1080P/4K 档位补进菜单
            mergeQualityList(mp4, dash);
            return mp4;
        }
        if (mp4 != null) return mp4;
        throw new IOException("没有可用的视频地址");
    }

    private static int maxQuality(List<Integer> ids) {
        int m = 0;
        for (int i = 0; i < ids.size(); i++) if (ids.get(i) != null && ids.get(i) > m) m = ids.get(i);
        return m;
    }

    /** 把 src 中 dst 缺少的清晰度档位补进 dst，并按 qn 从高到低排序 */
    private static void mergeQualityList(PlayInfo dst, PlayInfo src) {
        for (int i = 0; i < src.ids.size(); i++) {
            int id = src.ids.get(i);
            if (id > 0 && !dst.ids.contains(id)) {
                dst.ids.add(id);
                dst.descs.add(i < src.descs.size() ? src.descs.get(i) : "");
            }
        }
        ArrayList<int[]> order = new ArrayList<int[]>();
        for (int i = 0; i < dst.ids.size(); i++) order.add(new int[]{i, dst.ids.get(i)});
        java.util.Collections.sort(order, new java.util.Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) { return Integer.compare(b[1], a[1]); }
        });
        ArrayList<Integer> ids = new ArrayList<Integer>();
        ArrayList<String> descs = new ArrayList<String>();
        for (int[] pair : order) {
            ids.add(dst.ids.get(pair[0]));
            descs.add(pair[0] < dst.descs.size() ? dst.descs.get(pair[0]) : "");
        }
        dst.ids.clear(); dst.ids.addAll(ids);
        dst.descs.clear(); dst.descs.addAll(descs);
    }

    /** 尝试三种参数组合获取 MP4 单文件直链，取其中的最高清晰度。 */
    private static PlayInfo mp4Playurl(String bvid, long cid, int qn) throws IOException {
        PlayInfo best = null;
        IOException lastErr = null;
        for (int mode = 0; mode < 3 && (best == null || best.quality < qn); mode++) {
            try {
                String url;
                if (mode == 0) {
                    url = API + "/x/player/playurl?bvid=" + enc(bvid) + "&cid=" + cid + "&qn=" + qn
                            + "&fnval=0&fnver=0&fourk=0&platform=html5&high_quality=1";
                } else if (mode == 1) {
                    TreeMap<String, String> p = new TreeMap<String, String>();
                    p.put("bvid", bvid);
                    p.put("cid", String.valueOf(cid));
                    p.put("qn", String.valueOf(qn));
                    p.put("fnval", "0");
                    p.put("fnver", "0");
                    p.put("fourk", "0");
                    p.put("platform", "html5");
                    p.put("high_quality", "1");
                    url = wbiMap("/x/player/wbi/playurl", p);
                } else {
                    url = API + "/x/player/playurl?bvid=" + enc(bvid) + "&cid=" + cid + "&qn=" + qn
                            + "&fnval=0&fnver=0&fourk=1&platform=web&high_quality=1";
                }
                PlayInfo cur = parsePlayInfo(check(Http.getJson(url)));
                if (best == null || cur.quality > best.quality) best = cur;
                // 三种 MP4 参数共用同一清晰度池：若首个结果里根本没有目标档位，
                // 说明该视频的 1080P 只在 DASH 里，直接交给 DASH 取流，省掉两次无谓请求
                if (!cur.ids.contains(qn)) break;
            } catch (IOException e) {
                lastErr = e;
            }
        }
        if (best == null) throw lastErr != null ? lastErr : new IOException("没有可用的视频地址");
        return best;
    }

    /** 获取 DASH 音视频分流地址（H.264 + AAC），供 Mp4Muxer 本地合成。 */
    private static PlayInfo dashPlayurl(String bvid, long cid, int qn) throws IOException {
        TreeMap<String, String> p = new TreeMap<String, String>();
        p.put("bvid", bvid);
        p.put("cid", String.valueOf(cid));
        p.put("qn", String.valueOf(qn));
        // 4048 与 16 分配到的 CDN 线路不同，交替使用可在刷新 playurl 时换一批节点
        p.put("fnval", (dashFnvalCounter++ & 1) == 0 ? "4048" : "16");
        p.put("fnver", "0");
        p.put("fourk", "1");
        p.put("platform", "web");
        p.put("high_quality", "1");
        JSONObject d = null;
        IOException lastErr = null;
        // 先走 WBI 签名接口，失败再用旧接口兜底（部分账号/节点对 WBI 风控更严）
        for (int attempt = 0; attempt < 2 && d == null; attempt++) {
            try {
                String url;
                if (attempt == 0) {
                    url = wbiMap("/x/player/wbi/playurl", p);
                } else {
                    StringBuilder sb = new StringBuilder(API + "/x/player/playurl?");
                    for (Map.Entry<String, String> e : p.entrySet()) {
                        if ("wts".equals(e.getKey())) continue;
                        sb.append(enc(e.getKey())).append('=').append(enc(e.getValue())).append('&');
                    }
                    url = sb.toString();
                }
                d = check(Http.getJson(url));
            } catch (IOException e) {
                lastErr = e;
            }
        }
        if (d == null) throw lastErr != null ? lastErr : new IOException("DASH 取流失败");
        JSONObject dash = d.optJSONObject("dash");
        if (dash == null) return null;
        JSONArray vids = dash.optJSONArray("video");
        JSONArray aids = dash.optJSONArray("audio");
        if (vids == null || vids.length() == 0 || aids == null || aids.length() == 0) return null;

        // 按本机真实硬解能力选轨：H.264(avc1) 必有；HEVC(hev1/hvc1) 仅在有硬件解码器
        // （如麒麟 OMX.hisi.video.decoder.hevc）时放开；AV1 始终排除（无硬解会黑屏）。
        // 同一清晰度下把 H.264 与 HEVC 两轨都作为候选，并按 CDN host 交错排列，
        // 避免像 solseed.cn 这类单域名整体 403 时把所有备用线路都押死在同一 host。
        int target = -1;
        for (int i = 0; i < vids.length(); i++) {
            JSONObject it = vids.optJSONObject(i);
            if (it == null || !supportedCodec(it.optString("codecs", ""))) continue;
            int id = it.optInt("id", 0);
            if (id <= 0 || id > qn) continue;
            if (id > target) target = id;
        }
        if (target < 0) return null;

        PlayInfo info = new PlayInfo();
        info.dash = true;
        info.quality = target;
        info.timelength = d.optLong("timelength", 0);
        // 按"单条轨道"分组候选 URL（参考 BLBL videoUrlCandidates/audioUrlCandidates）：
        // 同一组内的 URL 全部指向同一个文件（字节偏移一致），故障切换不会切到另一条编码轨；
        // 不同轨道之间用组索引 dashIdx 整组切换（ExoPlayer 重新从头读 init segment）。
        ArrayList<String> flatV = new ArrayList<String>();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < vids.length(); i++) {
                JSONObject it = vids.optJSONObject(i);
                if (it == null || it.optInt("id", 0) != target) continue;
                String codec = it.optString("codecs", "");
                boolean avc = codec.startsWith("avc1");
                boolean hevc = codec.startsWith("hev1") || codec.startsWith("hvc1");
                if (pass == 0 ? !avc : !hevc) continue;
                ArrayList<String> trackUrls = new ArrayList<String>();
                addUrlCandidates(trackUrls, it);
                List<String> grp = interleaveByHost(trackUrls);
                if (!grp.isEmpty()) {
                    info.dashVideoGroups.add(grp);
                    flatV.addAll(grp);
                }
            }
        }
        info.dashVideoUrls.addAll(flatV);
        // 音频轨：优先 mp4a.40.2，按码率从高到低，每条音轨独立一组
        ArrayList<String> flatA = new ArrayList<String>();
        for (int pass = 0; pass < 2; pass++) {
            ArrayList<JSONObject> cands = new ArrayList<JSONObject>();
            for (int i = 0; i < aids.length(); i++) {
                JSONObject it = aids.optJSONObject(i);
                if (it == null) continue;
                boolean aac = it.optString("codecs", "").startsWith("mp4a");
                if ((pass == 0) == aac) cands.add(it);
            }
            java.util.Collections.sort(cands, new java.util.Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return Long.compare(b.optLong("bandwidth", 0), a.optLong("bandwidth", 0));
                }
            });
            for (JSONObject it : cands) {
                ArrayList<String> trackUrls = new ArrayList<String>();
                addUrlCandidates(trackUrls, it);
                List<String> grp = interleaveByHost(trackUrls);
                if (!grp.isEmpty()) {
                    info.dashAudioGroups.add(grp);
                    flatA.addAll(grp);
                }
            }
        }
        info.dashAudioUrls.addAll(flatA);
        if (info.dashVideoUrls.isEmpty() || info.dashAudioUrls.isEmpty()) return null;

        // 清晰度菜单只保留本机可硬解的档位（AV1-only 或不支持 HEVC 时的 HEVC-only 档位隐藏）
        java.util.HashSet<Integer> supportedIds = new java.util.HashSet<Integer>();
        for (int i = 0; i < vids.length(); i++) {
            JSONObject it = vids.optJSONObject(i);
            if (it != null && supportedCodec(it.optString("codecs", ""))) {
                int id = it.optInt("id", 0);
                if (id > 0) supportedIds.add(id);
            }
        }
        boolean filterMenu = !supportedIds.isEmpty();
        JSONArray sf = d.optJSONArray("support_formats");
        JSONArray aq = d.optJSONArray("accept_quality");
        JSONArray ad = d.optJSONArray("accept_description");
        if (sf != null && sf.length() > 0) {
            ArrayList<int[]> order = new ArrayList<int[]>();
            for (int i = 0; i < sf.length(); i++) {
                JSONObject it = sf.optJSONObject(i);
                if (it == null) continue;
                int qid = it.optInt("quality", 0);
                if (filterMenu && !supportedIds.contains(qid)) continue;
                order.add(new int[]{i, qid});
            }
            java.util.Collections.sort(order, new java.util.Comparator<int[]>() {
                @Override public int compare(int[] a, int[] b) { return Integer.compare(b[1], a[1]); }
            });
            for (int[] pair : order) {
                JSONObject it = sf.optJSONObject(pair[0]);
                String desc = it.optString("new_description", it.optString("display_desc", ""));
                if (desc.isEmpty()) desc = it.optString("display_desc", "");
                if (desc.isEmpty()) desc = "清晰度 " + pair[1];
                info.ids.add(pair[1]);
                info.descs.add(desc);
            }
        } else if (aq != null) {
            for (int i = 0; i < aq.length(); i++) {
                int qid = aq.optInt(i);
                if (filterMenu && !supportedIds.contains(qid)) continue;
                info.ids.add(qid);
                info.descs.add(ad != null && i < ad.length() ? ad.optString(i, "") : "");
            }
        }
        return info;
    }

    private static String hostOfUrl(String u) {
        try {
            int p = u.indexOf("//");
            if (p < 0) return u;
            int e = u.indexOf('/', p + 2);
            return u.substring(p + 2, e > 0 ? e : u.length());
        } catch (Throwable t) { return u; }
    }

    /** 按 CDN host 分组后轮询交错：避免连续多条候选全落在同一个整体 403 的节点上 */
    private static List<String> interleaveByHost(List<String> urls) {
        LinkedHashMap<String, List<String>> groups = new LinkedHashMap<String, List<String>>();
        for (String u : urls) {
            String h = hostOfUrl(u);
            List<String> g = groups.get(h);
            if (g == null) { g = new ArrayList<String>(); groups.put(h, g); }
            g.add(u);
        }
        ArrayList<String> out = new ArrayList<String>();
        boolean added = true;
        while (added) {
            added = false;
            for (List<String> g : groups.values()) {
                if (!g.isEmpty()) { out.add(g.remove(0)); added = true; }
            }
        }
        return out;
    }

    private static void addUrlCandidates(List<String> out, JSONObject stream) {
        String u = stream.optString("base_url", "");
        if (!u.isEmpty() && !out.contains(u)) out.add(u);
        JSONArray bk = stream.optJSONArray("backup_url");
        if (bk != null) {
            for (int i = 0; i < bk.length(); i++) {
                String b = bk.optString(i, "");
                if (!b.isEmpty() && !out.contains(b)) out.add(b);
            }
        }
    }

    private static PlayInfo parsePlayInfo(JSONObject d) throws IOException {
        PlayInfo p = new PlayInfo();
        p.quality = d.optInt("quality", 0);
        p.timelength = d.optLong("timelength", 0);
        JSONArray aq = d.optJSONArray("accept_quality");
        JSONArray ad = d.optJSONArray("accept_description");
        if (aq != null) {
            for (int i = 0; i < aq.length(); i++) p.ids.add(aq.optInt(i));
        }
        if (ad != null) {
            for (int i = 0; i < ad.length(); i++) p.descs.add(ad.optString(i, ""));
        }
        JSONArray du = d.optJSONArray("durl");
        if (du != null) {
            for (int i = 0; i < du.length(); i++) {
                JSONObject it = du.optJSONObject(i);
                if (it == null) continue;
                String u = it.optString("url", "");
                if (u.isEmpty()) continue;
                p.urls.add(u);
                JSONArray bk = it.optJSONArray("backup_url");
                p.backupUrls.add(bk != null && bk.length() > 0 ? bk.optString(0, "") : "");
            }
        }
        if (p.urls.isEmpty()) throw new IOException("没有可用的视频地址");
        return p;
    }

    public static List<DanmakuItem> danmaku(long cid) throws IOException {
        byte[] raw = Http.getBytes(API + "/x/v1/dm/list.so?oid=" + cid);
        String xml = Http.maybeDecompress(raw);
        return DanmakuItem.parseXml(xml);
    }

    public static void reportHistory(long aid, long cid, long progressMs, long playedSec) {
        try {
            String form = "aid=" + aid + "&cid=" + cid + "&progress=" + progressMs + "&played_time=" + playedSec + "&csrf=" + enc(csrf());
            Http.postJson(API + "/x/v2/history/report", form);
        } catch (Exception ignored) { }
    }

    // ---------------- 互动 ----------------

    public static void like(long aid, int like) throws IOException {
        String form = "aid=" + aid + "&like=" + like + "&csrf=" + enc(csrf());
        check(Http.postJson(API + "/x/web-interface/archive/like", form));
    }

    public static void coin(long aid) throws IOException {
        String form = "aid=" + aid + "&multiply=1&select_like=0&csrf=" + enc(csrf());
        check(Http.postJson(API + "/x/web-interface/coin/add", form));
    }

    public static void sendDanmaku(String bvid, long cid, String msg, long progressMs) throws IOException {
        String form = "type=1&oid=" + cid + "&msg=" + enc(msg) + "&bvid=" + enc(bvid) + "&progress=" + progressMs
                + "&mode=1&fontsize=25&pool=0&color=16777215&csrf=" + enc(csrf());
        check(Http.postJson(API + "/x/v2/dm/post", form));
    }

    public static void favAdd(long aid, long mid) throws IOException {
        long fid = Prefs.getInt("fav_default_id", 0);
        if (fid == 0) {
            List<Folder> fs = favFolders(mid);
            if (fs.isEmpty()) throw new IOException("没有可用的收藏夹");
            fid = fs.get(0).id;
            Prefs.putInt("fav_default_id", (int) fid);
        }
        String form = "rid=" + aid + "&type=2&add_media_ids=" + fid + "&del_media_ids=&csrf=" + enc(csrf());
        check(Http.postJson(API + "/x/v3/fav/resource/deal", form));
    }

    // ---------------- 历史 / 收藏 / 关注 / 动态 ----------------

    public static List<Video> onlineHistory() throws IOException {
        ensureBuvid();
        JSONObject d = check(Http.getJson(API + "/x/web-interface/history/cursor?ps=30&business=archive"));
        ArrayList<Video> list = new ArrayList<Video>();
        JSONArray arr = d.optJSONArray("list");
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            JSONObject h = it.optJSONObject("history");
            if (h == null) continue;
            String biz = h.optString("business", "archive");
            String bvid = h.optString("bvid", it.optString("bvid", ""));
            if (bvid.isEmpty()) continue;
            if (!biz.isEmpty() && !biz.equals("archive")) continue;
            Video v = new Video();
            v.bvid = bvid;
            v.title = it.optString("title", "");
            v.cover = Utils.normalizePic(it.optString("cover", ""));
            v.aid = h.optLong("oid", 0);
            v.cid = h.optLong("cid", 0);
            v.durationSec = it.optLong("duration", 0);
            v.author = it.optString("author_name", "");
            long prog = it.optLong("progress", -1);
            v.progressSec = prog > 0 ? prog / 1000 : -1;
            v.ts = it.optLong("view_at", 0);
            list.add(v);
        }
        return list;
    }

    public static List<Folder> favFolders(long mid) throws IOException {
        ensureBuvid();
        JSONObject o = Http.getJson(API + "/x/v3/fav/folder/created/list-all?up_mid=" + mid);
        check(o);
        JSONObject d = o.optJSONObject("data");
        JSONArray arr = d != null ? d.optJSONArray("list") : null;
        if (arr == null) arr = o.optJSONArray("data");
        ArrayList<Folder> list = new ArrayList<Folder>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                Folder f = new Folder();
                f.id = it.optLong("id", it.optLong("fid", 0));
                f.title = it.optString("title", it.optString("name", "收藏夹"));
                f.count = it.optInt("media_count", 0);
                if (f.id != 0) list.add(f);
            }
        }
        return list;
    }

    public static FavPage favVideos(long mediaId, int pn) throws IOException {
        ensureBuvid();
        JSONObject d = check(Http.getJson(API + "/x/v3/fav/resource/list?media_id=" + mediaId + "&pn=" + pn + "&ps=20&platform=web"));
        FavPage p = new FavPage();
        p.hasMore = d.optBoolean("has_more", false);
        JSONObject info = d.optJSONObject("info");
        if (info != null) p.title = info.optString("title", "");
        JSONArray arr = d.optJSONArray("medias");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                String bvid = it.optString("bvid", "");
                if (bvid.isEmpty()) continue;
                Video v = new Video();
                v.bvid = bvid;
                v.aid = it.optLong("id", 0);
                v.title = it.optString("title", "");
                v.cover = Utils.normalizePic(it.optString("cover", ""));
                v.durationSec = it.optLong("duration", 0);
                JSONObject up = it.optJSONObject("upper");
                if (up != null) v.author = up.optString("name", "");
                JSONObject cnt = it.optJSONObject("cnt_info");
                if (cnt != null) {
                    v.play = cnt.optLong("play", 0);
                    v.danmaku = cnt.optLong("danmaku", 0);
                }
                p.list.add(v);
            }
        }
        return p;
    }

    public static List<User> followings(long mid, int pn) throws IOException {
        return followings(mid, pn, 20);
    }

    public static List<User> followings(long mid, int pn, int ps) throws IOException {
        ensureBuvid();
        JSONObject d = check(Http.getJson(API + "/x/relation/followings?vmid=" + mid + "&pn=" + pn + "&ps=" + ps + "&order=desc"));
        ArrayList<User> list = new ArrayList<User>();
        JSONArray arr = d.optJSONArray("list");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                User u = new User();
                u.mid = it.optLong("mid", 0);
                u.name = it.optString("uname", "");
                u.face = Utils.normalizePic(it.optString("face", ""));
                u.sign = it.optString("sign", "");
                if (u.mid != 0) list.add(u);
            }
        }
        return list;
    }

    private static DynamicPage parseDynamic(JSONObject o) throws IOException {
        JSONObject d = check(o);
        DynamicPage p = new DynamicPage();
        p.hasMore = d.optBoolean("has_more", false);
        p.offset = d.optString("offset", "");
        JSONArray arr = d.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                JSONObject modules = it.optJSONObject("modules");
                if (modules == null) continue;
                JSONObject dyn = modules.optJSONObject("module_dynamic");
                if (dyn == null) continue;
                JSONObject major = dyn.optJSONObject("major");
                JSONObject arc = major == null ? null : major.optJSONObject("archive");
                if (arc == null) continue;
                String bvid = arc.optString("bvid", "");
                if (bvid.isEmpty()) continue;
                Video v = new Video();
                v.bvid = bvid;
                v.aid = arc.optLong("aid", 0);
                v.cid = arc.optLong("cid", 0);
                v.title = Utils.stripHtml(arc.optString("title", ""));
                v.cover = Utils.normalizePic(arc.optString("cover", ""));
                String dt = arc.optString("duration_text", "");
                v.durationText = dt;
                v.durationSec = Utils.parseDur(dt);
                if (v.durationSec == 0) v.durationSec = arc.optLong("duration", 0);
                JSONObject author = modules.optJSONObject("module_author");
                if (author != null) {
                    v.author = author.optString("name", "");
                    v.mid = author.optLong("mid", 0);
                    // module_author.pub_time 通常是「几小时前」文案，秒级时间戳在 pub_ts 字段
                    long pt = author.optLong("pub_ts", 0);
                    if (pt <= 0) pt = author.optLong("pub_time", 0);
                    if (pt <= 0) pt = arc.optLong("pubdate", 0);
                    if (pt > 0) {
                        v.pubdate = pt;
                        v.pubTimeText = Utils.relTime(pt);
                    } else {
                        v.pubTimeText = author.optString("pub_time", "");
                    }
                }
                JSONObject st = arc.optJSONObject("stat");
                if (st != null) {
                    v.play = st.optLong("play", 0);
                    v.danmaku = st.optLong("danmaku", 0);
                }
                p.list.add(v);
            }
        }
        return p;
    }

    public static DynamicPage dynamic(String offset) throws IOException {
        ensureBuvid();
        JSONObject o = Http.getJson(API + "/x/polymer/web-dynamic/v1/feed/all?type=video&page=1&offset=" + enc(offset) + "&features=itemOpusStyle");
        return parseDynamic(o);
    }

    public static DynamicPage spaceDynamic(long mid) throws IOException {
        return spaceDynamic(mid, "");
    }

    public static DynamicPage spaceDynamic(long mid, String offset) throws IOException {
        ensureBuvid();
        String u = API + "/x/polymer/web-dynamic/v1/feed/space?host_mid=" + mid
                + "&type=video&offset=" + enc(offset) + "&features=itemOpusStyle";
        return parseDynamic(Http.getJson(u));
    }
}
