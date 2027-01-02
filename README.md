<div align="center">

# 轻哔TV · LiteBiliTV

**专为超低配投影仪与电视盒子打造的轻量哔哩哔哩第三方 TV 客户端**

[![最新版本](https://img.shields.io/github/v/release/Sunreas/LiteBiliTV?label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=FB7299)](https://github.com/Sunreas/LiteBiliTV/releases/latest)
![Android](https://img.shields.io/badge/Android-4.4%2B%20(API%2019)-3DDC84)
![架构](https://img.shields.io/badge/架构-ARMv7%20%2F%20ARM64%20%E9%80%9A%E7%94%A8-5B8DEF)
![依赖](https://img.shields.io/badge/纯%20Java-无%20so%20%2F%20无%20AndroidX-orange)

**1GB 运存 · ARMv7 联发科芯片也能流畅跑 · 1080P/4K 边下边播秒开 · 完整遥控器适配**

</div>

---

> 市面上主流哔哩哔哩 TV 客户端越来越吃内存，老投影仪、电视盒子开一会儿就卡死。轻哔TV 从底层为 1GB 内存设备设计：**纯 Java 原生 View 界面、零 `.so` 原生库、APK 仅约 2 MB**，内置轻量 ExoPlayer 硬解内核，兼顾体积、功耗与高清播放体验。

## 下载与安装

| 版本 | 下载方式 | 说明 |
|---|---|---|
| **最新版（推荐）** | [前往 Releases 下载最新 APK](https://github.com/Sunreas/LiteBiliTV/releases/latest) | 每个 Release 下方 `Assets` 中的 `.apk` 附件 |
| **当前版本** | [LiteBiliTV-1.4.0.apk 直链](https://github.com/Sunreas/LiteBiliTV/releases/download/v1.4.0/LiteBiliTV-1.4.0.apk) | v1.4.0（versionCode 28，约 2.0 MB） |
| **历史版本** | [仓库 `apk/` 目录](https://github.com/Sunreas/LiteBiliTV/tree/main/apk) 或 [Releases 归档](https://github.com/Sunreas/LiteBiliTV/releases) | 所有历史安装包均保留，可随时回退 |

**安装步骤（U 盘最简单）：**
1. 下载 `.apk` 拷入 U 盘，插到投影仪 / 电视上，用系统自带「文件管理」点击安装（首次需在系统设置中允许「安装未知来源应用」）。
2. 也可以用 ADB 安装：
   ```bash
   adb connect 设备IP:5555
   adb install -r LiteBiliTV-1.4.0.apk
   ```
3. 所有版本**签名一致，直接覆盖安装即可**，登录状态、观看记录与设置都会保留。
4. 以后升级无需再插 U 盘：在 **「我的 → 检查更新」** 即可自动检测、下载并安装新版本。

## 功能一览

| 模块 | 功能 |
|---|---|
| **高清播放** | 720P/MP4 走系统硬解，1080P / 1080P+ / 4K 走内置 ExoPlayer **DASH 边下边播秒开**（音视频双流实时合流，无需等整片下载完）；按设备硬解能力智能选择 H.264 / HEVC，自动避开无硬解导致的「有声音黑屏」 |
| **稳定不断流** | 媒体流采用 PC 浏览器标识 + 同轨道多 CDN 备用地址自动故障切换，单线路 403 不影响观看；全部失败才依次回退本地合流与清晰度降级 |
| **画面比例** | 默认按视频真实宽高比**自动适应**（手机竖屏、4:3 留黑边居中不拉伸），控制栏「比例」按钮可一键切换 `适应 / 拉伸 / 填满` |
| **首页与搜索** | 左侧竖排导航：推荐、热门、排行（20 个分区筛选）、分区、搜索（热门搜索词 + 历史记录，纯遥控器输入）、我的 |
| **关注动态** | 左侧「全部 + 关注 UP 主」头像列表，右侧 3 列动态卡片；**焦点移到 UP 主即自动切换右侧内容**，无需反复按 OK |
| **弹幕** | 自研轻量 Canvas 弹幕（30fps），文字描边预渲染成位图缓存；支持开关、不透明度、显示区域、字号调节与登录后发弹幕 |
| **播放交互** | 清晰度实时切换、倍速（0.5x~2.0x，Android 6.0+）、多 P 选集自动连播、相关推荐、本地+云端进度续播、实际分辨率 OSD 提示 |
| **账号与互动** | 手机哔哩哔哩 App 扫码登录（支持大会员身份与权限）；登录后可看动态、我的收藏、我的关注、云端观看历史，支持点赞 / 投币 / 收藏 |
| **系统与维护** | 内置应用内检查更新（自动下载安装）、**更新日志页（实时同步 GitHub Releases）**、播放诊断（解码器能力 + 播放日志一键查看）、双列全宽「我的」面板 |

## 为低配硬件做的优化

| 方向 | 设计 |
|---|---|
| 轻体积 / 全兼容 | 纯 Java 编写，不含任何 `.so`、无 AndroidX、不用 Gradle；ARMv7 / ARM64 通吃，`minSdk 19`（Android 4.4 起），APK 约 2 MB |
| 界面跟手 | 原生 `View` 自绘与轻量容器（无 RecyclerView 嵌套开销）；**全局取消焦点缩放动画**，焦点描边与底色瞬时切换，按键不拖影 |
| 省内存 | 封面统一请求 CDN 缩略小图 + `RGB_565` 半内存解码（内存减半）；4~8MB 自适应内存缓存 + 磁盘缓存（上限 320 张），系统内存紧张时自动清理；磁盘缓存直接从文件流采样解码 |
| 少抢 CPU | 图片固定 **2 线程 + 优先级队列**（焦点行插队最先加载），同图多卡片共享一次下载并同时回填；列表焦点行居中、接近尾部自动预取下一页与封面 |
| 高清也省电 | 1080P/4K 交给 ExoPlayer `MediaCodec` 硬件解码；弹幕文字位图化（每帧只做 `drawBitmap`），暂停或隐藏时弹幕定时器完全停止 |

## 遥控器按键速查

**主界面 / 列表**

| 按键 | 作用 |
|---|---|
| 方向键 `↑↓←→` | 移动焦点；左侧频道栏按 `→` 进入内容区，内容区按 `←` 回到频道栏 |
| `OK / 确认` | 打开视频 / 切换频道 / 执行当前菜单 |
| `返回` | 返回上一级（在首页连按两次退出应用） |
| 动态页 UP 列 | `↑↓` 移到目标 UP 主自动刷新右侧，按 `→` 进入右侧视频网格 |

**播放页**

| 按键 | 作用 |
|---|---|
| 控制栏隐藏时 `OK` / `MENU` | 呼出控制栏 |
| 控制栏隐藏时 `← / →` | 快退 / 快进 10 秒 |
| 控制栏显示时 `↑↓←→` | 在 暂停、快退/快进、清晰度、比例、倍速、弹幕、选集、推荐、点赞、投币、收藏 间切换 |
| `返回` | 优先关闭面板 / 隐藏控制栏，再按一次退出播放 |
| 系统媒体键 | 播放 / 暂停 / 快进 / 快退直接生效 |

## 使用须知（请先看这里）

1. **高清权限取决于账号与片源**：1080P+ / 4K 需要账号有对应大会员权益且视频本身提供该档位（H.264 或本机支持硬解的 HEVC）。未登录或权限不足时服务端只返回较低清晰度，客户端会自动降级并提示。
2. **番剧 / 港剧 / 付费版权片**：部分剧集接口权限严格，可能无法直接播放，非播放器故障。
3. **接口风控**：B 站网页接口偶有风控（提示 `-412` / 请求被拦截或搜索无结果），返回重试或稍等片刻即可；搜索已默认使用匿名请求降低风控概率。
4. **弹幕与收藏限制**：发送弹幕固定为白色普通滚动弹幕；云端收藏支持浏览与加入默认收藏夹，不支持在 TV 端新建/删除收藏夹。
5. **倍速要求**：Android 6.0（API 23）以下系统不支持变速播放。
6. **免责说明**：本项目为非官方第三方客户端，视频、弹幕与数据均来自哔哩哔哩公开接口，版权归原作者所有。仅供个人学习与自用，请勿商用。

<details>
<summary><b>开发者：项目结构与手动构建（点击展开）</b></summary>

### 工程特点
- 不使用 Gradle / Android Studio / AndroidX；纯 Java 源码 + 原生 Android `View`。
- 内置依赖位于 `libs/`：ExoPlayer 2.18.7（core / common / datasource / decoder / extractor / database 六个模块，纯 Java 无 native 库）、zxing-core（仅生成登录二维码）、guava / checker-qual / multidex（支持方法数超限自动多 dex，兼容 Android 4.4）。

### 目录结构
```text
├─ AndroidManifest.xml          # minSdk 19 / targetSdk 28，包名 com.litebili.tv
├─ build.sh                     # 一键脚本：aapt2 → javac → d8 → 多 dex 合并 → zipalign → apksigner
├─ res/                         # 图标、Leanback 横幅、strings、theme
├─ libs/                        # 预编译 jar（ExoPlayer / zxing / guava / multidex）
├─ update.json                  # 应用内检查更新配置（versionCode / versionName / apk 路径 / notes）
├─ apk/                         # 历史版本 APK 归档
└─ java/com/litebili/tv/
   ├─ App.java                  # 初始化、Cookie 加载、内存回收回调
   ├─ MainActivity.java         # 单 Activity 左侧导航 + 页面栈管理
   ├─ PlayerActivity.java       # 双内核播放器（MediaPlayer + ExoPlayer 流式/本地）与弹幕同步
   ├─ LoginActivity.java        # 扫码登录与二维码刷新
   ├─ core/                     # Http、Api（WBI/取流/接口）、Img、Mp4Muxer（合流兜底）、Updater、Ui、Prefs、Dbg
   ├─ ui/                       # GridView、FocusCard、DanmakuView、RowsView、ChipBar、ProgressView
   └─ screen/                   # 各功能页面（推荐/热门/排行/分区/搜索/动态/我的/更新日志/播放诊断等）
```

### 手动构建说明
- 默认脚本面向 **Windows Git Bash (MSYS)** 环境，读取仓库上一级的 `../sdk/` 工具链：
  - `../sdk/android-10/`：`aapt2.exe`、`d8.jar` / d8、`zipalign.exe`、`apksigner` 等 build-tools
  - `../sdk/android-11/android.jar`：编译用 Android 平台 jar
  - `../sdk/jdk8u514-b01/`：JDK 8（`javac` 按 Java 8 语法编译，`d8` 负责字节码转换与 lambda 脱糖）
  - 需要 `python` 用于清理构建产物与合并多个 dex。若你的 SDK/JDK 路径不同，修改 `build.sh` 顶部的 `SDK`、`BT`、`ANDROID_JAR`、`JDK` 变量即可。
- 签名密钥：`litebili.keystore` 出于安全原因未提交到仓库（`.gitignore` 已忽略 `*.keystore`）。自行构建前请放置同名 keystore，或修改 `build.sh` 中的 `KS`、`KS_PASS` 参数（自行编译的版本与官方版本签名不同，覆盖安装需先卸载官方版）。
- 构建产物输出到 `dist/LiteBiliTV-<版本>.apk`。

### 接口维护备忘
- **WBI 签名**：取 `nav` 接口 `img_url/sub_url` 文件名拼 key，按固定 `MIXIN_TAB` 混排取前 32 位，与排序后参数串拼接做 MD5 得到 `w_rid` 与 `wts`。
- **取流与防盗链**：先取 `fnval=0` MP4 直链，再取 WBI 签名 DASH（`fnval=4048`）；B 站 CDN WAF 会封禁 TV/Android UA（返回 403），媒体请求需使用 PC 浏览器 UA + `Referer: https://www.bilibili.com/`。
- **弹幕解压**：`/x/v1/dm/list.so` 返回裸 deflate，代码兼容 gzip / zlib / 裸 deflate / 明文四种格式。

</details>

## 更新记录

各版本的 APK 安装包与「**增加了什么 / 优化了什么 / 删减了什么**」分类说明均在 [GitHub Releases](https://github.com/Sunreas/LiteBiliTV/releases) 发布；应用内 **「我的 → 更新日志」** 也会实时拉取该页面内容。下方为相同版本的简要归档。

### v1.4.0
- 新增：动态页 UP 主焦点移到即自动切换右侧视频（防抖）；检查更新行实时状态显示。
- 优化：全局取消焦点缩放动画；图片 2 线程优先队列与流式磁盘解码；修复同图并发加载部分卡片空白；「我的」改为全宽双列布局。
- 删减：移除列表/按钮缩放动画与「我的」重复账号刷新请求，功能无删减。

### v1.3.9
- 新增：播放控制栏「比例」按钮（适应/拉伸/填满）；「更新日志」页（实时拉取 GitHub Releases，失败回退仓库记录）。
- 优化：视频按真实宽高比自动适应显示，修复竖屏/4:3 被拉伸变形。
- 删减：移除旧的静态「关于与帮助」页，由「更新日志」替代。

### v1.3.8
- 新增：播放诊断记录成功 CDN 线路与完整异常根因链。
- 优化：媒体流统一使用 PC 浏览器 UA 破解 CDN 403；引入同轨道 CDN 故障切换数据源（单次连接内换备用地址、记忆可用线路），高清播放恢复稳定。
- 删减：移除媒体流的 TV UA、手动 Cookie 与跨轨道 URL 混排逻辑。

### v1.3.7
- 新增：诊断日志区分带/不带 Cookie 请求；多线路 403 时提示网络风控可能。
- 优化：流式与合流增加 Cookie 备选头；刷新 playurl 时交替 `fnval=4048 / 16` 换一批 CDN 节点。
- 删减：无。

### v1.3.6
- 新增：按设备硬解能力动态放开 HEVC（hev1/hvc1）高清轨。
- 优化：候选线路按 CDN host 交错并自动拉黑 403 host，音视频优先同 host，减少单域名 403 导致的全线路失败。
- 删减：移除无对应硬解设备上不支持的编码清晰度选项（无 H.264 轨时保留兜底）。

### v1.3.5
- 新增：流式数据源 `RetryHttpDataSource` 组内请求头自动重试与状态码诊断日志。
- 优化：CDN 全候选失败时先刷新 playurl 再流式重试一轮，减少误触发完整下载回退。
- 删减：无。

### v1.3.4
- 新增：黑屏看门狗（起播 2.5 秒无视频尺寸自动降级清晰度）。
- 优化：DASH 优先选择可硬解 H.264(avc1) 轨并排除 AV1，修复 1080P 有声音黑屏；调整 CDN 请求超时与 Referer。
- 删减：暂时移除对 HEVC/AV1 轨的兜底（后续 1.3.6 已按硬解能力重新支持 HEVC）。

### v1.3.3
- 新增：无（稳定性修复版本）。
- 优化：修复检查更新误判最新版——三镜像全部查询取最高版本，Release 更新时确保计算出的目标版本严格大于当前已装版本，彻底免疫 CDN 缓存滞后。
- 删减：移除「第一个镜像返回成功就用它」的旧逻辑。

### v1.3.2
- 新增：无（体验优化版本）。
- 优化：修复 ExoPlayer 播放时进度条/倒计时不走；降低起播缓冲门槛（2500ms→600ms），起播与恢复更快。
- 删减：菜单隐藏仅 HEVC/AV1、低配硬解无法播放的高码率档位。

### v1.3.1
- 新增：无（修复版本）。
- 优化：检查更新改为 Releases API 与多镜像 update.json 双通道并行比对、按语义化版本取最新，缓解镜像缓存滞后。
- 删减：无。

### v1.3.0
- 新增：DASH 1080P/4K 边下边播（ExoPlayer `MergingMediaSource` 双流合流），无需等待整片下载即可秒开。
- 优化：三级兜底（换 CDN 线路 → 本地合流下载 → 清晰度降级）；流式路径完整支持倍速、续播、弹幕同步与实际分辨率显示。
- 删减：移除「整片下载合流后才能播放」的旧主流程，本地合流改为兜底手段。

### v1.2.3
- 新增：混合检查更新方案——同时读取仓库 `update.json`（三镜像）与 GitHub Releases，优先使用 Releases 正式附件下载与正文说明。
- 优化：单通道不可达时自动切换另一通道，更新判断更可靠。
- 删减：无。

### v1.2.2
- 新增：应用内「检查更新」与自动下载安装（系统下载器 + 自动弹安装界面）。
- 优化：更新配置走 jsDelivr / fastly / raw 三镜像分发，提高国内可达性。
- 删减：无。

### v1.2.0
- 新增：接入 ExoPlayer 2.18.7 纯 Java 播放内核（无 `.so`）与自动多 dex，合流 MP4 改由 ExoPlayer 硬解播放。
- 优化：绕开部分厂商系统 MediaPlayer 拒绝播放合流 MP4 的问题（MP4 直链仍走 MediaPlayer），包体保持约 2 MB。
- 删减：DASH 合流文件不再走系统 MediaPlayer 解码链路。
