package com.litebili.tv;

import android.app.Application;

import com.litebili.tv.core.Dbg;
import com.litebili.tv.core.Http;
import com.litebili.tv.core.Img;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Ui;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;

public class App extends Application {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        // ExoPlayer 使方法数超过 64K，分 dex 后 Android 4.4(dalvik) 需要手动加载
        android.support.multidex.MultiDex.install(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        enableTls12();
        Prefs.init(this);
        Dbg.init(this);
        Http.init(this);
        Ui.init(this);
        Img.init(this);
    }

    /** Android 4.4(API 19) 默认不启用 TLS 1.2，这里统一打开，保证老投影仪也能访问 B 站接口 */
    private static void enableTls12() {
        try {
            SSLContext sc = SSLContext.getInstance("TLSv1.2");
            sc.init(null, null, null);
            HttpsURLConnection.setDefaultSSLSocketFactory(sc.getSocketFactory());
        } catch (Throwable ignored) { }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE) Img.trim();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Img.trim();
    }
}
