package com.litebili.tv.core;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * 极简 HTTP 客户端：HttpURLConnection + 自管 Cookie，不依赖任何第三方库。
 * 会话 Cookie 持久化到 SharedPreferences，重启 App 后仍保持登录。
 */
public class Http {
    public static final String UA = "Mozilla/5.0 (Linux; Android 9; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/90.0.4430.0 Safari/537.36";
    /**
     * 媒体 CDN 专用 PC 浏览器 UA（参考 BLBL AppPrefs.DEFAULT_UA 的注释与实现）。
     * 实测 B 站 CDN WAF 会按 UA 拦截 Android/TV WebView UA：50 个 host 中 TV UA 约 1/3 可用，
     * 而 PC 浏览器 UA 首包与 Range 请求均 49/50 通过、0 个 403。
     */
    public static final String CDN_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Safari/537.36";
    public static final String REFERER = "https://www.bilibili.com/";

    private static final LinkedHashMap<String, String> COOKIES = new LinkedHashMap<String, String>();
    private static boolean loaded = false;

    public static synchronized void init(Context c) {
        load();
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        String s = Prefs.cookieStore();
        if (s == null || s.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(s);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                COOKIES.put(k, o.optString(k, ""));
            }
        } catch (Exception ignored) { }
    }

    private static void save() {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, String> e : COOKIES.entrySet()) o.put(e.getKey(), e.getValue());
            Prefs.saveCookieStore(o.toString());
        } catch (Exception ignored) { }
    }

    public static synchronized String cookieHeader() {
        if (COOKIES.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : COOKIES.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    public static synchronized void setCookie(String k, String v) {
        if (k == null || k.isEmpty()) return;
        v = v == null ? "" : v.trim();
        if (v.isEmpty() || "deleted".equalsIgnoreCase(v)) COOKIES.remove(k);
        else COOKIES.put(k, v);
        save();
    }

    public static synchronized String getCookie(String k) { return COOKIES.get(k); }
    public static synchronized boolean hasCookie(String k) { return COOKIES.containsKey(k); }

    public static synchronized void clearCookies() {
        COOKIES.clear();
        save();
    }

    private static void absorbCookies(HttpURLConnection c) {
        Map<String, List<String>> h = c.getHeaderFields();
        if (h == null) return;
        for (Map.Entry<String, List<String>> e : h.entrySet()) {
            if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Set-Cookie") || e.getValue() == null) continue;
            for (String v : e.getValue()) {
                if (v == null) continue;
                int sc = v.indexOf(';');
                String kv = sc > 0 ? v.substring(0, sc) : v;
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                String k = kv.substring(0, eq).trim();
                String val = kv.substring(eq + 1).trim();
                boolean del = v.toLowerCase().contains("max-age=0");
                setCookie(k, del ? "" : val);
            }
        }
    }

    public static class Raw {
        public int http;
        public byte[] bytes;
    }

    public static Raw request(String method, String url, String formBody) throws IOException {
        return request(method, url, formBody, true);
    }

    public static Raw request(String method, String url, String formBody, boolean withCookie) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", REFERER);
            c.setRequestProperty("Origin", "https://www.bilibili.com");
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            String ck = withCookie ? cookieHeader() : null;
            if (ck != null) c.setRequestProperty("Cookie", ck);
            if (formBody != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                byte[] b = formBody.getBytes("UTF-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                os.write(b);
                os.flush();
                os.close();
            }
            int code = c.getResponseCode();
            absorbCookies(c);
            InputStream is;
            try {
                is = c.getInputStream();
            } catch (IOException e) {
                is = c.getErrorStream();
            }
            Raw r = new Raw();
            r.http = code;
            r.bytes = is == null ? new byte[0] : readAll(is);
            return r;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    public static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        } finally {
            try { is.close(); } catch (Exception ignored) { }
        }
        return bos.toByteArray();
    }

    public static byte[] getBytes(String url) throws IOException {
        Raw r = request("GET", url, null);
        if (r.http != 200) throw new IOException("HTTP " + r.http);
        return r.bytes;
    }

    /**
     * 封面专用请求：不带登录 Cookie、不解析 Set-Cookie、成功后不 disconnect，
     * 以复用 HTTP keep-alive 连接（省掉每张封面的 TCP + TLS 握手，弱 CPU 上提速明显）。
     */
    public static byte[] getImageBytes(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        boolean ok = false;
        try {
            c.setConnectTimeout(5000);
            c.setReadTimeout(9000);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", REFERER);
            c.setRequestProperty("Accept", "image/jpeg,image/*;q=0.8,*/*;q=0.5");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            byte[] data = readAll(c.getInputStream());
            ok = true;
            return data;
        } finally {
            if (!ok) c.disconnect();
        }
    }

    public static JSONObject getJson(String url) throws IOException {
        Raw r = request("GET", url, null);
        return parse(r);
    }

    /** 不带 Cookie 的 GET：搜索等接口携带新 buvid 时会被风控返回空结果 */
    public static JSONObject getJsonAnon(String url) throws IOException {
        Raw r = request("GET", url, null, false);
        return parse(r);
    }

    public static JSONObject postJson(String url, String form) throws IOException {
        Raw r = request("POST", url, form);
        return parse(r);
    }

    private static JSONObject parse(Raw r) throws IOException {
        String s = new String(r.bytes, "UTF-8");
        if (r.http != 200) {
            if (r.http == 412) throw new Core.ApiError(-412, "请求被风控拦截，请稍后再试");
            throw new IOException("服务器错误 " + r.http);
        }
        try {
            return new JSONObject(s);
        } catch (Exception e) {
            throw new IOException("数据解析失败");
        }
    }

    /**
     * 弹幕/字幕 XML 接口可能返回 gzip、zlib deflate、裸 deflate 或明文，逐一尝试解压。
     */
    public static String maybeDecompress(byte[] b) {
        if (b == null || b.length == 0) return "";
        if (b.length > 2 && (b[0] & 0xff) == 0x1f && (b[1] & 0xff) == 0x8b) {
            try {
                return new String(readAll(new GZIPInputStream(new java.io.ByteArrayInputStream(b))), "UTF-8");
            } catch (Exception ignored) { }
        }
        // 明文 XML 直接返回
        String probe = new String(b, 0, Math.min(b.length, 64), java.nio.charset.Charset.forName("UTF-8"));
        if (probe.contains("<?xml") || probe.contains("<i>")) return new String(b, java.nio.charset.Charset.forName("UTF-8"));
        // 裸 deflate
        String s = inflate(b, true);
        if (s != null && (s.contains("<?xml") || s.contains("<i>"))) return s;
        // zlib 包装
        s = inflate(b, false);
        if (s != null) return s;
        return new String(b, java.nio.charset.Charset.forName("UTF-8"));
    }

    private static String inflate(byte[] b, boolean nowrap) {
        Inflater inf = new Inflater(nowrap);
        try {
            InflaterInputStream in = new InflaterInputStream(new java.io.ByteArrayInputStream(b), inf);
            byte[] out = readAll(in);
            return new String(out, "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            inf.end();
        }
    }
}
