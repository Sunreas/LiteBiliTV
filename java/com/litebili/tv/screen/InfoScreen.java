package com.litebili.tv.screen;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Ui;
import com.litebili.tv.ui.RowsView;

/** 关于与帮助（每段可聚焦，方便遥控器上下滚动）。 */
public class InfoScreen extends BaseScreen {
    private View firstBlock;

    public InfoScreen(MainActivity a) {
        super(a);
        RowsView rows = new RowsView(a);
        root.addView(rows, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        TextView title = Ui.text(a, "轻哔TV  v1.0.6", 34, Ui.TEXT, true);
        rows.addView(title, Ui.lpM(rows.rowW, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 4, 10, 0, 6));
        firstBlock = rows.addBlock("专为 1GB 内存 / ARMv7 低配投影仪打造的第三方哔哩哔哩 TV 客户端。纯 Java 编写，无任何原生 so、无 AndroidX、无复杂动效。");

        rows.addHeader("遥控器按键");
        rows.addBlock("· 方向键：移动焦点；播放中控制栏隐藏时，左右键快退/快进 10 秒\n· OK 确认键：播放、暂停、显示控制栏\n· 返回键：关闭面板 / 退出播放 / 返回上一级\n· 菜单键：播放中呼出控制栏\n· 音量键：系统音量\n· 播放/暂停、快进、快退等媒体键：直接生效");

        rows.addHeader("播放器功能");
        rows.addBlock("· 清晰度切换（最高 4K，视视频规格与账号权益而定；自动档 1080P 优先，新视频高清首次播放会自动合流并显示进度）\n· 倍速播放 0.5x ~ 2.0x（Android 6.0 及以上）\n· 弹幕开关、不透明度、显示区域（1/4 屏 / 半屏 / 全屏）、字号\n· 发送弹幕、点赞、投币、收藏（需登录）\n· 多 P 选集、相关推荐连播、自动续播\n· 观看历史：本地记录与云端历史合并，支持续播");

        rows.addHeader("低配优化说明");
        rows.addBlock("· 视频走 B 站 HTML5 单文件 MP4 线路，由系统硬件解码器直接解码\n· 列表封面统一请求 480×270 小图，RGB_565 解码（每张约 260KB）\n· 列表只保留焦点行上下各一行的封面位图，其余立即释放\n· 图片内存缓存上限约 9MB，磁盘缓存最多 320 张\n· 弹幕使用 Canvas 30fps 轻量绘制，过多时自动丢弃\n· 全应用仅 3 个网络线程 + 2 个图片线程，无常驻大对象\n· APK 体积约 0.3MB，无原生库，32 位 ARMv7 设备可直接安装");

        rows.addHeader("声明");
        rows.addBlock("本应用为非官方第三方客户端，所有视频、弹幕、用户信息均来自哔哩哔哩网页端公开接口，版权归哔哩哔哩及各 UP 主所有，仅供学习与个人使用。若接口调整导致部分功能失效，请更新版本。");
    }

    @Override public View defaultFocus() {
        return firstBlock;
    }

    @Override public String hint() {
        return "方向键 上下滚动   返回 上级";
    }
}
