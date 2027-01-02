# R8 死代码裁剪规则（配合 --no-minification 使用，不做名称混淆，杜绝反射失效）
# 应用自身代码体积小，整体保留，确保 AndroidManifest 入口、监听器回调完整
-keep class com.litebili.tv.** { *; }
-keep class android.support.multidex.** { *; }
-keep public class * extends android.app.Activity { public <init>(); }
-keep public class * extends android.app.Application { public <init>(); }
# 标准 Parcelable / Enum 成员规则
-keepclassmembers class * implements android.os.Parcelable {
    static ** CREATOR;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
# 忽略可选依赖缺失警告（如 Guava/ExoPlayer 引用的非 Android 类与扩展模块）
-dontwarn **
-ignorewarnings
