# Versa（MyDouyin）项目共用约束与规范

Go 桌面端 + 共享内核（`internal/core`、`internal/tvbox`）+ Android 手机（`mobile/android`）+ Android TV / 投影仪（`tv/android`）+ iOS（`mobile/ios`、`mobile/web-ui`）。
Go 变更统一验证：`go test -short . ./internal/...`。

---

## 一、全端软件内更新规范（尽量无感更新）

所有平台（Desktop / Android 手机 / Android TV / iOS）的软件内更新必须以 Android 手机版 OTA 体系为标杆保持一致：

1. **统一发布清单与国内免代理多镜像竞速**
   - 统一归属 `Liuyu0320/Versa` GitHub Releases，禁止指向旧上游域名（如 `dl.imclawd.tech`）。
   - 各端在仓库 `releases/` 下维护轻量 JSON 清单：
     - `releases/desktop.json`（Windows / macOS / Linux）
     - `releases/android-mobile.json`（Android 手机）
     - `releases/android-tv.json`（Android TV 标准版 + API 22 兼容版，严格隔离包名与前缀）
     - `releases/ios.json`（iOS 原生壳 `.ipa`）与 `releases/ios-webui.json`（iOS Web UI 热更包）
   - `.github/workflows/refresh-ota-mirrors.yml` 每 12 小时自动测活并轮换所有上述清单中的国内可用 GitHub 加速镜像列表。
   - 客户端检查更新必须并发竞速拉取对应 CDN/镜像清单（国内免代理秒级响应），并以 GitHub Releases API / Web 作为兜底。

2. **强校验与容灾下载**
   - 所有通过第三方镜像下载的更新包**必须**经过 SHA-256 校验；下载阶段支持多镜像自动容灾、文件头魔数校验（拦截镜像返回的 HTML 错误页）、卡死/低速自动切换镜像及 HTTP Range 断点续传。

3. **各端尽量无感更新体验**
   - **Desktop**：启动与定时后台静默检查 → 发现新版后后台静默下载、校验并原子替换可执行文件（下次启动生效），不强制弹窗打断观看；仅在顶栏提供非侵入式轻提示「重启生效」（重启携带 `--resume=` 断点续播）。
   - **Android 手机 & Android TV**：启动静默检查 → 发现新版后自动后台静默下载并完成 SHA-256 校验与包名/签名一致性预检 → 就绪后非侵入式提示，用户点击一键直接经 `PackageInstaller.Session` 拉起系统安装确认；CI 强制校验固定签名证书确保覆盖安装不冲突。
   - **iOS**：
     - **Web UI 层**：启动后台静默并发走国内镜像拉取 `releases/ios-webui.json`、校验 SHA-256 并原子切换，下次冷启或空闲刷新自动无感生效，异常自动回滚内置包。
     - **原生 `.ipa` 层**：通过 `releases/ios.json` + 国内镜像检测新版本并提供一键下载/侧载更新引导。

---

## 二、全端片源处理与社区汇总规范

所有平台（Desktop / Android 手机 / Android TV / iOS）的 TVBox 影视订阅与 M3U/TXT 直播源处理必须统一参考安卓端体验并接入社区自动汇总闭环：

1. **首次启动即用与全源聚合一致**
   - 全端首次启动（当本地尚无订阅时）自动引导离线内置源（`builtin://cineflow` + 编译内嵌的 `internal/tvbox/community_sources.json`）并默认启用「全源聚合」（`builtin://all-sources`），同时后台静默并发拉取云端最新汇总包 `sources/community.json`（经国内多镜像并发竞速）与精选预设。
   - 共享内核 `internal/core`（Android 手机 / Android TV / iOS 共用）与桌面端 `internal/app` 的「全源聚合」加载逻辑必须一致：合并本地已存订阅 + 编译内嵌社区源 + 云端最新社区源 + 内置 CineFlow，并合并社区汇总的公开直播源。

2. **默认开启自动收集用户上传的公开片源（含 TVBox 订阅与 M3U/TXT 直播源）**
   - 全端「自动收集/同步上传公开片源」开关**默认开启**，并在设置页提供明显开关供用户手动关闭。
   - 用户在任意端手动新增并校验成功的公开 TVBox 订阅或公开 M3U/TXT 直播源，在开关开启时异步上报至社区中继服务（`scripts/community-relay-worker.js` → GitHub `community-source` Issue）。
   - **严格隐私过滤（不可绕过）**：本地文件路径、`builtin://`、`localhost` / `.local` / `.lan` / `.internal`、私有/回环/链路本地 IP、带账号密码的 URL、以及包含 `token` / `key` / `apikey` / `secret` / `auth` / `password` / `passwd` / `pwd` / `cookie` / `sign` / `uid` / `user` / `pass` 等敏感查询参数的链接一律拦截，绝不上报。

3. **云端自动测活与打包汇总**
   - `.github/workflows/sync-sources.yml` 定期（及发版/手动触发时）自动抓取 `community-source` Issues 与现有清单，对 TVBox 订阅与 M3U/TXT 直播源分别去重、测活、剔除失效源，同步写回：
     - `sources/community.json`（供全端客户端在线秒级拉取）
     - `internal/tvbox/community_sources.json`（随构建编译进全端二进制作为离线兜底）
   - 客户端与云端汇总包均支持影视订阅（`sources`）与公开直播源（`lives`）双清单结构，且向后兼容旧版客户端。

4. **片源内容限制开关（仅过滤成人色情内容）**
   - 全端片源设置界面均提供「内容限制」开关（默认开启，可随时手动关闭）。
   - **开启时**：筛除并隐藏片源中的成人色情内容（覆盖影视站点、分类标签、影片条目、搜索结果及直播分组/频道），**仅限色情/成人内容**，不得误伤普通影视、动漫、悬疑、恐怖、犯罪、爱情或纪录片。
   - **关闭时**：不做色情过滤，正常展示全部片源内容；切换开关后即时生效并刷新当前片源视图。
