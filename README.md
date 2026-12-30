<div align="center">

<img src="docs/versa-icon.png" width="96" height="96" alt="Versa Logo">

# Versa

**跨平台原生全能音视频客户端（Windows / macOS / Android / iOS / Android TV）**

统一聚合短视频、长视频、影视聚合、多屏直播、音乐舞台、小说与有声书，支持自定义平台扩展、跨平台全局搜索、内置代理分流与静默自动更新。

[![Latest Release](https://img.shields.io/github/v/release/Liuyu0320/Versa?style=flat-square&label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=2563eb)](https://github.com/Liuyu0320/Versa/releases/latest)
[![Android Phone APK](https://img.shields.io/badge/Android%20%E6%89%8B%E6%9C%BA%E7%89%88-v1.0.29%20APK-3ddc84?style=flat-square&logo=android&logoColor=white)](https://github.com/Liuyu0320/Versa/releases/tag/android-latest)
[![Android TV APK](https://img.shields.io/badge/Android%20TV%20%2F%20%E6%8A%95%E5%BD%B1%E4%BB%AA-v1.3.0%20APK-6366f1?style=flat-square&logo=android&logoColor=white)](https://github.com/Liuyu0320/Versa/releases/tag/tv-latest)
[![iOS Mobile IPA](https://img.shields.io/badge/iOS%20%E6%89%8B%E6%9C%BA%E7%89%88-IPA%20%E4%BE%A7%E8%BD%BD-111111?style=flat-square&logo=apple&logoColor=white)](https://github.com/Liuyu0320/Versa/releases/tag/ios-latest)
![Windows 10/11 x64](https://img.shields.io/badge/Windows-10%20%7C%2011%20x64-0078d4?style=flat-square)
![Go + MyGo](https://img.shields.io/badge/Go-MyGo%20Native-00add8?style=flat-square&logo=go&logoColor=white)
[![License](https://img.shields.io/badge/License-Apache%202.0-2563eb?style=flat-square)](LICENSE)

<p>
  <img src="docs/douyin-icon.png" width="42" height="42" alt="抖音">
  <img src="docs/hongguo-icon.png" width="42" height="42" alt="红果短剧">
  <img src="docs/tiktok-icon.png" width="42" height="42" alt="TikTok">
  <img src="docs/bilibili-icon.png" width="42" height="42" alt="Bilibili">
  <img src="docs/youtube-icon.png" width="42" height="42" alt="YouTube">
  <img src="docs/renren-icon.png" width="42" height="42" alt="Renren">
  <img src="docs/tvbox-icon.png" width="42" height="42" alt="TVbox">
  <img src="docs/mgtv-icon.png" width="42" height="42" alt="芒果TV">
  <img src="docs/tencent-icon.png" width="42" height="42" alt="腾讯视频">
  <img src="docs/iqiyi-icon.png" width="42" height="42" alt="爱奇艺">
  <img src="docs/live-icon.png" width="42" height="42" alt="聚合直播">
  <img src="docs/fanqie-icon.png" width="42" height="42" alt="番茄小说">
  <img src="docs/ximalaya-icon.png" width="42" height="42" alt="喜马拉雅">
</p>

**[立即下载全平台客户端](#立即下载)** · **[安卓手机版 APK](https://github.com/Liuyu0320/Versa/releases/tag/android-latest)** · **[电视 / 投影仪版 APK](https://github.com/Liuyu0320/Versa/releases/tag/tv-latest)** · **[全部 Releases](https://github.com/Liuyu0320/Versa/releases)** · [核心特性](#核心特性) · [内置平台矩阵](#内置平台矩阵) · [从源码构建](#从源码构建)

</div>

---

> [!IMPORTANT]
> **声明**：Versa 是个人开源学习与自用项目，与文中提及的各视频、音乐、直播、阅读平台无任何官方关联。应用所有数据（账号会话、收藏、历史记录与配置）均保存在本机私有目录，不收集任何遥测信息。请遵守各平台服务条款与当地法律法规，切勿用于任何违规用途。

## 立即下载

| 平台 | 推荐安装包 | 说明 | 下载入口 |
| --- | --- | --- | --- |
| **Android 手机端（推荐 64 位）** | `versa-android-1.0.29-arm64-v8a.apk` | 适用于绝大多数现代安卓手机，体积更小；内置多套亮/暗主题、抖音/红果/TikTok/B站原生样式、TVbox 静默预热与卡顿一键换源、手机端自动捕获登录、全平台后台 DLNA 投屏与国内免代理更新 | **[直接下载 64 位 APK](https://github.com/Liuyu0320/Versa/releases/download/android-latest/versa-android-1.0.29-arm64-v8a.apk)** · [发布页](https://github.com/Liuyu0320/Versa/releases/tag/android-latest) |
| **Android 手机端（全架构通用）** | `versa-android-1.0.29-universal.apk` | 兼容老机型（32 位 + 64 位通用） | **[直接下载通用版 APK](https://github.com/Liuyu0320/Versa/releases/download/android-latest/versa-android-1.0.29-universal.apk)** |
| **Android TV / 智能投影仪版（Android 6.0+）** | `versa-tv-1.3.0-universal.apk` | 专为电视与极米/坚果/当贝等智能投影仪打造（32/64 位通用，约 23 MB）：Apple TV Liquid Glass 液态玻璃与物理动效、日出日落自动亮暗主题与壁纸玻璃罩、全屏自定义屏保、TVbox 启动静默测速择优与卡顿一键秒切、跨平台全局搜索与国内免代理更新 | **[前往 TV 发布页下载](https://github.com/Liuyu0320/Versa/releases/tag/tv-latest)** |
| **老旧电视 / 投影仪兼容版（Android 5.1 / API 22）** | `versa-tv-api22-1.3.0-armeabi-v7a.apk` | 独立包名 `com.versa.tv.legacy`（约 13 MB），默认开启低配省内存流畅模式，适配老旧电视盒子与投影仪 | **[前往 TV 发布页下载](https://github.com/Liuyu0320/Versa/releases/tag/tv-latest)** |
| **Windows 桌面端** | `Versa.exe` | Windows 10 / 11 x64 单文件绿色运行，支持自动静默更新 | **[前往 Latest Release 下载](https://github.com/Liuyu0320/Versa/releases/latest)** |
| **iOS / iPad 手机端** | `versa-ios-*-unsigned.ipa` | iOS 17.0+，支持 TrollStore / AltStore / SideStore / Sideloadly 侧载 | **[前往 iOS 发布页下载](https://github.com/Liuyu0320/Versa/releases/tag/ios-latest)** |

> [!TIP]
> 在 GitHub 仓库右侧 **Releases** 页面中，最新正式版与 [`android-latest`](https://github.com/Liuyu0320/Versa/releases/tag/android-latest) 均已同步挂载安卓手机端 APK；安装后可在 App 内 **「我的 → 软件更新与关于」** 直接检测并一键覆盖升级。

## 核心特性

- **14 个原生内置平台 + 无限自定义平台扩展**
  - 单窗口覆盖 **抖音、红果短剧、TikTok、Bilibili、YouTube、Renren、TVbox、芒果TV、腾讯视频、爱奇艺、聚合直播（Live）、番茄小说、喜马拉雅、聚合音乐（Music）**，并支持自由添加自定义网页平台（独立登录态记忆 + 广告过滤 + 自动抓取站点图标）。
  - 左上角分组平台菜单支持 **iOS 风格自由拖拽排序**（分组内图标排序与分组间顺序调整）。
- **跨平台全局搜索（`Ctrl+K`）与聚合续播**
  - 所有平台顶部搜索栏前方均提供统一全局搜索图标入口（或随时按 `Ctrl+K` 唤起），支持一键查看跨平台「最近观看」并续播，或并发检索腾讯视频、爱奇艺、芒果TV、TVbox 全源聚合结果。
- **TVbox 全源聚合与精选融合**
  - 自动将多个内置及用户导入的 TVbox 订阅源合并为统一「全源聚合」视图，无需手动切换站点；
  - 首页「精选」融合豆瓣/TMDB、腾讯视频、爱奇艺、芒果TV 与海外流媒体热门片单；
  - 播放页底部支持 **一键无缝换源**（自动保持当前集数与播放进度），搜索结果按相关度与画质综合排序。
- **沉浸式聚合音乐舞台（Music）**
  - 集成多平台音乐账号同步、联合搜索、多风格沉浸歌词舞台与无感隐匿顶部控件。
- **内置托管代理内核与分平台分流**
  - 在 **设置 → 网络与互联** 填入订阅链接（支持 Clash YAML / Base64 / VMess / VLESS / Trojan / SS / Hysteria2），按需自动拉取并静默托管 **Mihomo（Clash Meta）** 内核（不修改系统全局代理）；
  - 支持 **自由勾选每个平台（含自定义平台）是否走代理**，并提供 **自动优选 / 手动指定地区节点 / 一键延迟测速**。
- **轻量化与自动维护**
  - 原生硬件解码，所有运行时配置集中存放在 `%APPDATA%\Douyin\`，保持可执行文件目录单文件洁净；
  - 后台闲置超过 10 分钟的 WebView 自动休眠释放内存（保留登录态），设置页提供一键释放内存、清理临时缓存与打开日志目录；
  - 内置 **GitHub Releases 静默自动更新**：检测到新版本自动弹窗展示更新内容，点击更新后后台静默下载并完成替换。
- **多风格 Versa 图标切换**
  - 内置 4 套 Versa 图标风格（极净瓷白 / 极光流影 / 鎏金琥珀 / 暗夜曜石），可在 **设置 → 外观与窗口** 中实时切换窗口与任务栏图标。

## 内置平台矩阵

| 分组 | 包含平台 | 核心能力 |
| --- | --- | --- |
| **短视频 · 短剧** | 抖音、红果、TikTok | 引力场画布、原生硬解上下滑切、红果免登录短剧与漫剧、TikTok 多语言字幕与代理分流 |
| **影视 · 视频** | Bilibili、YouTube、Renren、TVbox、芒果TV、腾讯视频、爱奇艺 | 统一 4×3 现代片库视图、弹幕与评论抽屉、TVbox 全源聚合与一键换源、爱优腾芒独立「我的」收藏与续播 |
| **直播** | Live（虎牙 / 斗鱼 / B站 / 抖音） | 多平台聚合、`1x1 / 1x2 / 2x1 / 1+2 / 2x2` 多屏硬解同看与实时弹幕 |
| **阅读 · 听书** | 番茄、喜马拉雅 | 番茄小说原生排版阅读与听书、喜马拉雅跨模式后台常驻续播 |
| **音乐** | Music | 沉浸式歌词视觉舞台、多平台账号记忆与联合搜歌 |
| **自定义扩展** | 用户自定义任意平台 | 独立登录态持久化、自动拉取官网图标、右键元素屏蔽与去广告 |

## 从源码构建

环境要求：Go 1.24+（Windows 推荐 64 位环境）。

```powershell
# 运行单元测试
go test -short ./internal/...

# 编译 Windows 单文件可执行程序（自动链接根目录 rsrc_windows_amd64.syso 嵌入 Versa 图标）
go build -ldflags "-H=windowsgui -X douyin/internal/app.BuildVersion=1.0.1" -o Versa.exe .
```

### Android 手机端构建与特性

安卓手机端位于 `mobile/android`（Kotlin + Jetpack Compose + Media3 ExoPlayer，最低要求 **Android 8.0 / API 26+**），通过 JNI 内嵌同一套 Go 核心（`cmd/mobilecore` → `libversa_core.so`）：

- **主流视频软件交互**：顶部搜索栏 + 平台一键直达切换栏 + 双列（B站/直播）/ 三列（影视）卡片流 + 下拉刷新 + 折叠分层「我的 / 设置」页面。
- **Bilibili 风格视频播放器**：竖屏 16:9 吸顶播放 + 下方「简介 / 选集 / 换源 / 相关推荐」与行内弹幕开关；横屏全屏支持系统时间/电量、锁屏、右侧半透明抽屉、长按 2.0× 倍速与滑动调节亮度/音量/进度。
- **全平台后台投屏到电视（DLNA/UPnP）**：覆盖影视、B 站、红果、人人、YouTube、抖音、TikTok、直播、喜马拉雅与番茄听书/图文，借助前台保活服务，投屏后切到其他软件仍稳定续播。
- **片源自动导入 & 远程更新**：首次启动自动导入内置片源并开启「全源聚合」，支持一键导入全部精选源与 GitHub Releases 远程检测更新。

```bash
# 本地或 GitHub Actions 一键编译 Go NDK 内核、运行单测并输出 arm64-v8a / armeabi-v7a / universal APK
./scripts/build-android-mobile.sh --test --version 1.0.29 --out-dir dist-android debug
```

仓库已配置 [.github/workflows/build-android-mobile.yml](.github/workflows/build-android-mobile.yml)，每次推送 `main` 或打 `v*` 标签都会自动构建并同步到 GitHub Releases。

### Android TV / 智能投影仪版构建与特性

电视 / 投影仪端位于 `tv/android`（Kotlin + Jetpack Compose for TV + Media3 ExoPlayer，通过 JNI 内嵌 Go 核心 `cmd/tvcore` → `libversa_tv_core.so`），同时提供 **标准版（Android 6.0+ / API 23+，`com.versa.tv`）** 与 **老设备兼容版（Android 5.1 / API 22，`com.versa.tv.legacy`）**：

- **Apple TV Liquid Glass 影院交互**：液态玻璃质感界面、真实物理 Metaball 液态粘连导航、按需降频旋转流光焦点边框、全幅海报沉浸背景、四象限无缝循环平台切换与小米电视式直觉方向键返回逻辑。
- **多主题、自由调色与全屏自定义屏保**：内置亮/暗多套三字主题与日出日落自动切换、HSV 自由调色与自定义壁纸玻璃罩（模糊/遮罩无极调节）；内置全屏屏保系统（支持单图/单视频/轮播、5 套时间/日期/农历/节气布局与手机扫码上传素材）及 4 档屏幕安全区过扫校准、低配省内存流畅模式。
- **TVbox 智能全源聚合 & 播放体验升级**：首次启动自动导入内置精选源并开启「全源聚合」，后台静默测速择优并自动隔离失效站点；详情页静默检索并按多维度评分展示全部可用源；卡顿/失败自动弹出「一键换源」并保进度无缝切换；提供抖音/红果原生流式播放与短/长视频统一遥控交互。
- **跨平台全局搜索 & 手机/电脑协同**：支持电视 A–Z / T9 键盘、汉字联想及手机扫码直接输入，全平台并发检索按关联度与当前平台优先排序；支持局域网桌面伴侣同步与国内免代理多镜像 OTA 自动更新。

```bash
# 构建标准版（Android 6.0+ / API 23+）并运行 JVM 单元测试
./scripts/build-android-tv.sh --test --version 1.3.0 --out-dir dist-tv release

# 构建老电视/投影仪兼容版（Android 5.1 / API 22）
./scripts/build-android-tv.sh --api22 --version 1.3.0 --out-dir dist-tv release
```

```powershell
# Windows 本地一键构建（支持 -Api22 切换 Android 5.1 兼容版，-DeployToEmulator 自动装入模拟器）
.\scripts\build-android-tv.ps1 -Variant release -Version 1.3.0 -RunTests
.\scripts\build-android-tv.ps1 -Api22 -Variant release -Version 1.3.0
```

仓库已配置 [.github/workflows/build-android-tv.yml](.github/workflows/build-android-tv.yml)，推送 `main` 或手动触发即自动编译并同步 **标准通用版 + API 22 兼容版** 共 2 个精简 APK 至 `tv-latest` Release 与 `releases/android-tv.json`。

### iOS 手机 / iPad 版构建与侧载

iOS 端位于 `mobile/ios`（Swift 6 + SwiftUI + UIKit `AVPlayerLayer` / `WKWebView`，最低要求 **iOS 17.0+**），复用同一套 Go 核心（`cmd/ioscore` → `VersaCore.xcframework`），内置回环代理绕过（兼容 Shadowrocket / Surge / Clash）、DLNA 电视投屏 + AirPlay、画中画（PiP）、后台听视频/有声书以及桌面客厅伴侣同步。

```bash
# macOS 本地或 GitHub Actions (macos-15) 一键编译 Go 内核并打包未签名 .ipa
./scripts/build-ios-ipa.sh --version 1.0.2 --out dist-ios
```

产出的 `versa-ios-<version>-unsigned.ipa` 可通过 TrollStore、SideStore、AltStore、Sideloadly 或自签证书安装至 iPhone / iPad；仓库同时配置了 [.github/workflows/build-ios-mobile.yml](.github/workflows/build-ios-mobile.yml) 支持云端自动单测与打包。

## 开源致谢与参考项目

Versa 的诞生离不开以下优秀开源社区项目与作者的贡献，在此致以诚挚敬意与感谢（完整第三方许可声明请参阅 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)）：

| 项目 | 仓库地址 | 开源协议 | 参考与使用说明 |
| --- | --- | --- | --- |
| **MyDouyin** | [margbug01/MyDouyin](https://github.com/margbug01/MyDouyin) | Apache-2.0 | **核心上游基础项目**。Versa 基于 MyDouyin 的 Go + MyGo 桌面与 Android TV 原生架构二次开发，承袭并扩展了抖音、红果、TikTok、B 站、YouTube、人人视频、TVBox、番茄、聚合直播与喜马拉雅等核心能力。 |
| **MyGo** | [egoist/mygo](https://github.com/egoist/mygo) | — | 轻量级 Go 原生 GUI 框架与跨平台硬件解码渲染引擎。 |
| **Mineradio** | [XxHuberrr/Mineradio-paused](https://github.com/XxHuberrr/Mineradio-paused) | — | 聚合音乐（Music）模块的沉浸式电影镜头视觉、动态歌词舞台与交互设计灵感来源。 |
| **Mihomo (Clash Meta)** | [MetaCubeX/mihomo](https://github.com/MetaCubeX/mihomo) | GPL-3.0 | 代理订阅功能的底层协议内核。未静态编译进源码，而是在用户启用代理订阅时按需从官方 Release 下载至本地应用数据目录作为独立外部子进程运行。 |
| **YourOwn Live** | [Gyf0402/yourown-live](https://github.com/Gyf0402/yourown-live) | MIT | 多平台直播流解析与实时弹幕协议实现（随 MyDouyin 上游引入）。 |

## 开源协议

本项目沿用上游的 [Apache License 2.0](LICENSE) 协议开源。基于本项目的二次分发与衍生作品，请务必保留 [LICENSE](LICENSE) 与 [NOTICE](NOTICE) 中的上游及第三方版权声明。
