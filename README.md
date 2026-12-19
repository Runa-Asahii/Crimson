<div align="center">

<img src="docs/assets/hero-banner.jpg" alt="Crimson — 暗夜沉浸剧场 AI 角色扮演客户端" width="100%" />

<br />

<img src="desktop/mark.svg" alt="Crimson Logo" width="76" height="76" />

# Crimson

**Android & Windows 双端原生全功能离线 AI 角色扮演客户端**

*暗夜沉浸剧场美学 × SillyTavern（酒馆）100% 完整底层能力 × 同 Wi-Fi 双端加密互通*

<p>
  <a href="https://github.com/Runa-Asahii/Crimson/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/Runa-Asahii/Crimson?style=flat-square&color=B3122D&label=release" /></a>
  <a href="https://github.com/Runa-Asahii/Crimson/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/Runa-Asahii/Crimson/total?style=flat-square&color=EE7596" /></a>
  <a href="https://github.com/Runa-Asahii/Crimson/stargazers"><img alt="Stars" src="https://img.shields.io/github/stars/Runa-Asahii/Crimson?style=flat-square&color=D6B283" /></a>
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B%20%7C%20Windows%20x64-3DDC84?style=flat-square" />
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-8B7CF6?style=flat-square" /></a>
  <img alt="SillyTavern" src="https://img.shields.io/badge/SillyTavern-100%25%20Parity-D6B283?style=flat-square" />
  <img alt="LAN Sync" src="https://img.shields.io/badge/LAN%20Sync-E2EE%20Manual%20%2B%20Realtime-8B7CF6?style=flat-square" />
  <img alt="Privacy" src="https://img.shields.io/badge/Storage-100%25%20Local%20Offline-24252A?style=flat-square" />
</p>

<p>
  <a href="#-下载最新安装包">下载安装</a> ·
  <a href="#-视觉与体验亮点">视觉画廊</a> ·
  <a href="#-同-wi-fi-双端数据互通android--windows">双端同步</a> ·
  <a href="#-内置安全更新机制">安全更新</a> ·
  <a href="#-完整功能矩阵">完整功能</a> ·
  <a href="#-本地构建与测试">本地构建</a> ·
  <a href="#-常见问题faq">FAQ</a>
</p>

</div>

---

## ✨ 项目简介

**Crimson**（原名 Bar Route）是一款同时覆盖 **Android（Kotlin + Jetpack Compose + Material 3）** 与 **Windows 桌面端（Tauri 2 + Vue 3 + TypeScript + Rust）** 的全功能单机 AI 角色扮演客户端。

它以**暗夜沉浸剧场美学**与**零门槛开箱即用**为设计起点，同时 100% 原生复刻 **SillyTavern（酒馆）** 的全部核心能力——涵盖 V1/V2/V3/`.charx` 角色卡、多层级世界书、Prompt 积木管线、4MB 级重前端正则与 `TavernHelper` 沙箱、Git URL 一键安装第三方扩展、离线向量 RAG、多模态发图、语音朗读、局域网直连本地大模型，以及 **Android ↔ Windows 同 Wi-Fi 端到端加密同步**。

> **核心承诺**：100% 本机离线存储、无账号体系、无云端中转、无内置内容审查、无隐藏系统提示词。只有在你主动发送对话、测试连接、使用 AI 助手、扫描局域网、安装扩展、触发同 Wi-Fi 双端同步，或主动开启「启动时自动检查更新」/ 点击「检查更新」时，应用才会向你指定的目标发起网络通信。

---

## 📦 下载最新安装包

前往 **[GitHub Releases](https://github.com/Runa-Asahii/Crimson/releases/latest)** 获取最新版本：

| 平台 | 适用场景 | 文件名 | 说明 |
| :--- | :--- | :--- | :--- |
| 🪟 Windows x64 | 常规安装 | `crimson-v<版本>-windows-x64-setup.exe` | NSIS 安装包，按向导安装，可覆盖升级并保留数据 |
| 🪟 Windows x64 | 免安装 / U 盘携带 | `crimson-v<版本>-windows-x64-portable.zip` | 解压后运行 `crimson.exe`，数据保存在同目录 `data/` |
| 🤖 Android 8.0+ | 手机 / 平板 | `crimson-v<版本>-android-universal.apk` | 通用 APK，正式 Release 签名 |
| ✅ 校验 | 所有平台 | `SHA256SUMS.txt` | 各文件的 SHA-256 校验值 |

校验下载文件（Windows PowerShell）：

```powershell
Get-FileHash .\crimson-v1.3.2-windows-x64-setup.exe -Algorithm SHA256
# 将输出的 Hash 与 SHA256SUMS.txt 中对应行比对（不区分大小写）
```

---

## 🎨 视觉与体验亮点

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/assets/feature-theater.jpg" alt="剧场级沉浸阅读体验" width="100%" />
      <h3 align="center">🎭 剧场级沉浸阅读与开场幕布</h3>
      <p>开场剧场幕布动画、多路线 <code>alternate_greetings</code> 自由切换、沉浸立绘 / 文学窄栏剧场 / 经典对话气泡三种阅读模式。角色立绘与聊天背景彻底解耦，背景暗度、虚化、卡片透明度与自定义 TTF/OTF 字体均可实时微调。</p>
    </td>
    <td width="50%" valign="top">
      <img src="docs/assets/feature-sync.jpg" alt="同 Wi-Fi 端到端加密双端同步" width="100%" />
      <h3 align="center">🔄 同 Wi-Fi 端到端加密双端互通</h3>
      <p>Android 手机与 Windows 电脑在局域网内自动发现、6 位 PIN / 二维码配对、P-256 ECDH + AES-256-GCM + HMAC 加密传输。支持手动三模式与 WebSocket 500ms 实时增量同步，流式生成中自动延后写入（<code>409</code> 保护）。</p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/assets/feature-engine.jpg" alt="SillyTavern 全量同构引擎" width="100%" />
      <h3 align="center">🍺 SillyTavern 100% 底层能力复刻</h3>
      <p>完整兼容 PNG（V1/V2/V3）/ JSON / <code>.charx</code> / ST JSONL 对话树无损导入导出；原生支持递归世界书、4MB 级重前端正则与 <code>TavernHelper</code> 沙箱、Git URL 一键安装第三方扩展、离线中英日韩 TF-IDF RAG 与 Prompt 透视镜。</p>
    </td>
    <td width="50%" valign="top">
      <img src="docs/assets/feature-atelier.jpg" alt="AI 调校助手与形象工坊" width="100%" />
      <h3 align="center">✨ AI 调校助手 &amp; 多通道生图工坊</h3>
      <p>内置「连线医生 / 一句话捏卡 / 文风调优」三大自然语言工具，支持 Diff 预览与快照自动备份；提供复用聊天连接、OpenAI / 硅基流动生图、局域网 SD / ComfyUI、公共 Flux 及 5 套离线本地美学封面。</p>
    </td>
  </tr>
</table>

<p align="center">
  <img src="docs/assets/themes-palette.svg" alt="Crimson 五套剧场主题双端精确配色预览" width="100%" />
</p>

> 💡 *实机界面截图（PC 聊天室 / 手机聊天室 / 双端同步页 / 酒馆扩展中心）欢迎后续补录至 `docs/screenshots/`，上方为概念视觉插画与源码精确导出的设计规范图。*

---

## 🚀 核心能力总览

| 维度 | 核心能力 |
| :--- | :--- |
| 🖥️📱 **双端原生全功能对等** | Android 原生 Compose 与 Windows 原生 Tauri 2 + Rust 共享完全一致的数据模型、引擎语义、ZIP 备份格式与 5 套剧场主题。 |
| 📡 **全协议与局域网模型直连** | 原生接入 **OpenAI 兼容 / Claude / Gemini / Ollama / KoboldCpp / Text Generation WebUI** 六大协议；同一 Wi-Fi 下自动探测电脑端 `llama.cpp`、`Strata`、`Ollama`、`LM Studio`、`KoboldCpp` 与生图服务 `SD WebUI` / `ComfyUI`。 |
| 🧩 **重/轻前端与第三方扩展** | 隔离 WebView / WebView2 沙箱运行重前端 HTML/CSS/JS 状态栏，桥接 `TavernHelper`、`triggerSlash`、MVU 变量深合并与斜杠命令；支持 GitHub / GitLab / Gitee / GitCode Git URL 与 `.zip` 一键安装扩展（如 `JS-Slash-Runner`）。 |
| 🔒 **本机安全与隐私保护** | Android 使用 KeyStore AES-GCM 硬件级加密，Windows 使用 DPAPI `CryptProtectData` 本机用户态加密；默认拦截公网明文 HTTP；重前端沙箱默认离线拦截外部 CDN（可按需放行）；备份与同步均默认剥离敏感密钥。 |
| ⬆️ **内置安全更新** | 双端内置下载官方 GitHub Release 安装包，强制 `SHA256SUMS.txt` 校验通过后才拉起系统安装器；自动检查默认关闭。 |

### 与传统方案的差异

| 对比项 | 传统网页端酒馆部署 | Crimson |
| :--- | :--- | :--- |
| 运行环境 | 需要 Node.js 服务与浏览器 | 原生安装包，开箱即用 |
| 数据位置 | 本机服务目录 / 浏览器存储 | 100% 本机离线存储，双端格式互通 |
| 手机与电脑互通 | 需手动导出导入或借助云盘 | 同 Wi-Fi 端到端加密同步（手动 + 实时） |
| 酒馆功能完整度 | 完整 | 完整，100% 兼容酒馆数据格式 |
| 更新方式 | 手动拉取 | 内置下载 + SHA-256 强制校验，默认不联网检查 |

---

## 🔄 同 Wi-Fi 双端数据互通（Android ↔ Windows）

<p align="center">
  <img src="docs/assets/sync-architecture.svg" alt="Android 与 Windows 同 Wi-Fi 端到端加密同步架构" width="100%" />
</p>

1. 确保手机与 Windows 电脑处于**同一私有 Wi-Fi / 局域网**内（首次在 Windows 开启服务时，请在 Windows Defender 防火墙弹窗中仅勾选「私有网络」放行 UDP `47291` 与 TCP `47292`）。
2. 在任意一端进入 **「工坊 → 双端同 Wi-Fi 同步」**，开启「允许同 Wi-Fi 设备发现与同步」，点击 **「展示配对码」** 获取 6 位一次性 PIN（5 分钟过期）与配对二维码。
3. 在另一端点击自动发现的设备（或手动输入 `IP:47292`）并输入 6 位配对码完成安全配对。
4. 配对完成后可自由选择：
   - **手动同步**：随时点击 **「智能双向合并」**（按节点级树合并、翻译映射合并与 LWW 确定性裁决，保护未删除历史）、**「推送到对方」** 或 **「从对方拉取」**。
   - **实时自动增量同步**：开启对应设备的「实时自动增量同步」开关后，任一端的新增消息、角色卡编辑、世界书修改或媒体上传会在 500ms 防抖后通过 WebSocket 自动增量同步至另一端；当任意一端正在流式生成时会自动延后写入（HTTP `409 Conflict` 保护），绝不打断生成。
   - **密钥同步策略**：默认仅同步资料库、媒体与扩展；若希望同步 API Key 与自定义请求头，需**双方设备同时开启**「同步密钥与自定义请求头」开关。

---

## ⬆️ 内置安全更新机制

<table align="center">
  <tr>
    <td width="38%" align="center" valign="middle">
      <img src="docs/assets/feature-updater.jpg" alt="官方域名锁定与 SHA-256 完整性校验更新" width="100%" />
    </td>
    <td width="62%" valign="top">
      <ul>
        <li><b>手动检查</b>：进入「工坊 → 应用更新」，点击「检查更新」立即查询最新正式版。</li>
        <li><b>自动检查（默认关闭）</b>：开启「启动时自动检查更新」后，最多每 24 小时请求一次 GitHub Releases API，仅获取版本号与更新日志，不上传任何本地数据。</li>
        <li><b>严格域名与 DNS 锁</b>：仅允许 HTTPS 443 端口与官方域名（<code>api.github.com</code> / <code>github.com/Runa-Asahii/Crimson/releases/download/</code> / GitHub 资产 CDN），逐跳解析 DNS 并拒绝本机与内网地址。</li>
        <li><b>强制完整性门禁</b>：缺失 <code>SHA256SUMS.txt</code>、缺少对应条目或实际 SHA-256 不一致时，立即删除临时包并终止安装。</li>
        <li><b>隐私隔离</b>：更新偏好仅保存本机，不参与双端同步，也不写入 ZIP 备份。</li>
      </ul>
    </td>
  </tr>
</table>

<p align="center">
  <img src="docs/assets/updater-flow.svg" alt="双端内置安全更新防线流程图" width="100%" />
</p>

- **Windows 安装版**校验通过后拉起 NSIS 安装向导；**便携版**在文件资源管理器中定位已校验的 zip 包，由你解压覆盖 `crimson.exe`（保留 `portable.flag` 与 `data/`）。
- **Android** 校验通过后通过 `FileProvider` 调起系统安装器（首次需授予「安装未知应用」权限）。

---

## 🧩 完整功能矩阵

<p align="center">
  <img src="docs/assets/tavern-pipeline.svg" alt="SillyTavern 双端同构引擎管线" width="100%" />
</p>

### 1. 角色卡、开场路线与沉浸阅读
- **全格式兼容**：支持批量拖拽 / 选择导入与导出 SillyTavern PNG（V1/V2/V3）、JSON 及 `.charx` 资源包，无损保留 `extensions` 未知字段、内嵌世界书、角色专属正则、`depth_prompt` 与多资产。
- **开场剧场与多路线**：支持多条 `alternate_greetings` 自由切换与重命名；新对话支持开场剧场幕布，进入前可一步选定开场路线、默认连接、预设与我的人设。
- **动态视觉分层**：角色立绘与聊天背景彻底解耦，支持角色专属背景、全局背景、5 款内置氛围画布，以及背景暗度、虚化、卡片透明度、圆角、细边框、字号、行距与紧凑段落实时微调。
- **多分支对话树**：每条回复支持多版本 Swipe、原地编辑、续写、润色、灵感建议、从任意节点创建剧情分支书签、消息隐藏/恢复、自动行动选项 `<options>` 与绘画标签 `<draw>` 识别。

### 2. SillyTavern 核心引擎与扩展中心
- **Prompt 编排管线**：积木式系统/角色/世界书/历史/深度注入拖拽排序；6 套 Instruct 模板（ChatML、Llama 3、Mistral、Alpaca、Gemma、Raw）；5 种后处理策略（`NONE` / `MERGE_CONSECUTIVE` / `SEMI_STRICT` / `STRICT` / `SINGLE_USER`）；内置 **Prompt 透视镜** 查看每块 Token 预算、裁剪状态与最终发送给服务端的 JSON 请求体。
- **世界书（Lorebook）**：全局 / 角色内嵌 / 单聊绑定三层世界书，支持常驻（Constant）、组合关键词逻辑（`AND_ANY` / `AND_ALL` / `NOT_ALL` / `NOT_ANY`）、正则与中英文全词匹配、递归扫描、概率、Token 预算、持续（Sticky）/ 冷却（Cooldown）/ 延迟（Delay）计时器及多行实时触发测试器。
- **正则与重前端沙箱**：支持单条超 2.5MB–4MB 重前端正则脚本；完整支持 `trimStrings`、`substituteRegex`、`{{match}}`、深度区间、JS 正则标志与 lookaround；重前端透明无缝渲染（无白底闪烁、无无限撑高循环）。
- **酒馆扩展中心**：
  - **第三方扩展**：支持 Git URL（自动识别 `main`/`master` 或自定义分支与直接 `.zip`）和本地 `.zip` 安装，提供扩展设置面板、在线更新、活跃 Prompt 注入监控、运行日志与安全卸载。
  - **8 大内置核心扩展**：快速回复（Quick Reply）、聊天翻译（双语/单语与收发双向翻译）、图像描述与原生多模态发图、剧情长期总结（手动/按轮次自动）、正则脚本管理、100% 离线中英日韩 TF-IDF 向量存储（RAG + 实时语义召回测试）、语音朗读（Android 离线 TTS / Windows SAPI / OpenAI 兼容 TTS）、情绪差分立绘自动匹配（Expressions）。

---

## 🏗️ 跨端系统架构

```mermaid
flowchart TB
    subgraph ANDROID["Android 原生端 (Kotlin + Compose)"]
        AUI[":app · Compose UI · WebView 沙箱 · SyncCoordinator"]
        ADATA[":core-data · Room v2 · KeyStore · SyncRepository"]
        ANET[":core-network · 6大LLM协议 · Ktor/OkHttp LAN Sync"]
        AENG[":core-engine · 纯 Kotlin 酒馆领域引擎"]
        AUI --> ADATA & ANET & AENG
        ADATA --> AENG
        ANET --> AENG
    end

    subgraph WINDOWS["Windows 桌面端 (desktop/ · Tauri 2 + Vue 3 + Rust)"]
        WUI["Vue 3 + TypeScript + Pinia + WebView2 沙箱"]
        WCMD["Rust Tauri IPC + 自定义安全协议 barroute-card / barroute-ext"]
        WDB["SQLite (WAL) + Windows DPAPI + 媒体/备份/同步追踪"]
        WNET["reqwest LLM/生图/TTS/扩展安装 + Axum/WS LAN Sync"]
        WENG["Rust 全量酒馆引擎 (宏/世界书/fancy-regex/管线/RAG/CCv3)"]
        WUI --> WCMD
        WCMD --> WDB & WNET & WENG
        WDB --> WENG
        WNET --> WENG
    end

    ANET <== "LAN Sync v1 (UDP 47291 + HTTP/WS 47292 · ECDH/AES-GCM)" ==> WNET
    ADATA -. "兼容 ZIP 全量备份/恢复" .- WDB
```

### 目录结构

```text
Crimson/  (本地目录名仍为 BarRoute)
├── app/                     # Android 主应用：Compose 页面、WebView 沙箱、前台服务、更新协调与跨端联调测试
├── core-engine/             # Android 纯 Kotlin 核心引擎：编解码、宏、世界书、正则、管线、斜杠命令、RAG、AI 助手
├── core-network/            # Android 网络与同步层：6 大 LLM 协议、生图、局域网扫描、扩展安装、LAN Sync、更新检查
├── core-data/               # Android 持久化层：Room v2（sync_meta/tombstones/paired_devices）、KeyStore、ZIP 备份
├── desktop/                 # Windows 原生桌面端（Tauri 2 + Vue 3 + TypeScript + Rust）
│   ├── src/                 # Vue 3 页面、聊天室、工坊、更新弹窗、重前端/扩展沙盒桥接、5 套主题 CSS
│   ├── src-tauri/           # Rust 后端：SQLite、DPAPI、完整酒馆引擎、网络协议、LAN Sync、内置更新与回归测试
│   └── environment.ps1      # 便携 Rust + MSVC + Windows SDK + JDK 构建环境初始化脚本
├── scripts/release.ps1      # 本地一键打包、生成 SHA256SUMS.txt 与可选 gh 发布脚本（PowerShell 5.1 UTF-8 BOM）
├── docs/
│   ├── assets/              # README 视觉插画与矢量架构图（SVG / JPG）
│   └── SYNC_PROTOCOL_V1.md  # 双端同 Wi-Fi 同步协议规范
├── LICENSE                  # MIT License
└── gradle/libs.versions.toml
```

---

## 💻 本地构建与测试

### 一、Windows 桌面端（Tauri 2 + Vue 3 + Rust）

项目支持使用 `desktop/environment.ps1` 自动配置便携式 Rust / MSVC / Windows SDK 环境（位于 `build/win-tools/`，无需全局污染系统 PATH），也支持已安装系统 Rust 工具链的机器直接构建。

```powershell
# 进入 desktop 目录并加载构建环境
Set-Location "desktop"
. .\environment.ps1

# 1. 运行 Rust 后端全部单元与集成测试（引擎 / 6大协议 / 局域网加密同步 / 内置更新）
Set-Location "src-tauri"
cargo test
cargo build --example interop   # 可选：构建供 Android SyncInteropTest 联调的跨端测试进程

# 2. Vue 3 类型检查与前端构建
Set-Location ".."
npm run typecheck
npm run build

# 3. 构建 Windows Release 可执行程序与 NSIS 安装包
npm run tauri build
```

- **绿色单文件程序**：`desktop/src-tauri/target/release/bar-route.exe`（发布打包脚本会将其重命名为 `crimson.exe`；在同目录新建空文件 `portable.flag` 即可启用免安装便携模式，所有数据保存在同目录 `data/` 下）
- **Windows 安装包**：`desktop/src-tauri/target/release/bundle/nsis/Crimson_1.3.2_x64-setup.exe`

### 二、Android 端（Kotlin + Jetpack Compose）与双端实时联调测试

- **JDK**：JDK 21（推荐使用 Android Studio 自带的 JBR 21，请勿使用 JDK 25）
- **Android SDK**：Compile SDK 35 / Build Tools 35.0.0 / Min SDK 26

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

# 可选：指向已构建的 Windows Rust interop.exe，自动运行真进程双向同步 & ZIP 互导测试
$env:BAR_ROUTE_INTEROP = "$PWD\desktop\src-tauri\target\debug\examples\interop.exe"

# 1. 运行全部单元测试（引擎 / 网络 / 同步协议 / 应用更新 / Android 端到端 & Rust↔Android 双向联调）
.\gradlew.bat :core-engine:test :core-network:test :app:testDebugUnitTest --no-daemon

# 2. 构建 Debug APK 并校验签名
.\gradlew.bat :app:assembleDebug --no-daemon
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose "app\build\outputs\apk\debug\app-debug.apk"

# 3. 可选：通过 ADB 安装至已连接真机
& "$env:ANDROID_HOME\platform-tools\adb.exe" install -r "app\build\outputs\apk\debug\app-debug.apk"
```

### 三、Release 签名与本地发版

Android 正式版使用长期固定的 Release 签名。密钥库请自行生成并**离线妥善备份，切勿提交到仓库**：

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -v -keystore "$env:USERPROFILE\.crimson-release.jks" -alias crimson -keyalg RSA -keysize 4096 -validity 10000

$env:CRIMSON_KEYSTORE = "$env:USERPROFILE\.crimson-release.jks"
$env:CRIMSON_STORE_PASS = "<密钥库口令>"
$env:CRIMSON_KEY_ALIAS = "crimson"
$env:CRIMSON_KEY_PASS = "<密钥口令>"

.\scripts\release.ps1            # 构建双端产物，整理到 release-assets\v<版本>\ 并生成 SHA256SUMS.txt
.\scripts\release.ps1 -Publish   # 额外使用 gh CLI 创建 GitHub Release 并上传资产
```

未设置 `CRIMSON_KEYSTORE` 时，普通开发构建（Debug）不受影响。

---

## ⚠️ 升级注意事项

- **Android 首次升级到 Release 签名版**：早期版本的 APK 使用 Debug 签名。Android 要求新旧安装包的包名与签名证书一致才能覆盖升级，因此从旧 Debug 签名 APK 升级到 Release 签名版时，请先在「工坊 → 备份与回收站」**导出 ZIP 备份**，**卸载旧版**，再安装新版 APK，最后在新版中恢复备份。此后各 Release 签名版本之间均可直接覆盖升级并保留数据。
- **Windows**：直接运行新版安装包覆盖安装即可保留数据；便携版请用新版 `crimson.exe` 覆盖旧文件，并保留 `portable.flag` 与 `data/`。
- **更名说明**：产品展示名由 Bar Route 更名为 Crimson，Android 包名 `com.barroute.app`、Windows 数据目录 `%APPDATA%\BarRoute`、数据库结构与同 Wi-Fi 同步协议 `barroute-sync-v1` 均保持不变，老数据与双端互通不受影响。
- 升级前建议始终先导出一份 ZIP 备份。

---

## ❓ 常见问题（FAQ）

<details>
<summary><b>「工坊」里的「详情展开 / 清爽视图」有什么区别？</b></summary>

Crimson 不会隐藏任何酒馆功能，该开关仅影响**高阶信息的默认展开状态**：
- **详情展开**：聊天消息下方显示 `Token 消耗 · 生成耗时 · 模型简称` 角标；进入聊天室「控制面板」与预设编辑器时自动展开 19 项底层采样参数。
- **清爽视图**：隐藏聊天消息底部 Token 角标，高级参数区块默认折叠（仍可随时一键点开）。

</details>

<details>
<summary><b>重前端角色卡样式或脚本加载不完整怎么办？</b></summary>

部分社区重前端角色卡会依赖外部 CDN（如 jsDelivr、FontAwesome 或在线字体）。出于离线隐私保护，应用默认拦截沙箱的外部网络请求；如信任当前角色卡，可在聊天室「美化」面板或「工坊 → 酒馆扩展中心」中开启 **「允许重前端加载外部 HTTPS 资源」**（或在卡片顶部拦截提示栏一键放行）。

</details>

<details>
<summary><b>Windows 与 Android 双端同步搜不到对方怎么办？</b></summary>

1. 确认手机和电脑连接的是**同一路由器的同一局域网**，且路由器未开启「AP 隔离 / 访客网络隔离」。
2. 在 Windows 防火墙中确认已允许 `bar-route.exe`（便携版为 `crimson.exe`）访问**私有网络**（UDP `47291` 与 TCP `47292`）。
3. 若网络环境禁用了 UDP 广播，可直接在「双端同 Wi-Fi 同步」页手动输入对方页面显示的 `局域网IP:47292` 与 6 位配对码完成配对，后续同步与实时推送完全不依赖 UDP 广播。

</details>

<details>
<summary><b>ZIP 备份文件的安全注意事项</b></summary>

- 导出 ZIP 备份时，默认**剥离 API Key 与自定义请求头**；若手动勾选「包含明文密钥和请求头」，请妥善保管压缩包。
- 所有备份 ZIP 均包含未加密的对话正文、世界书、自定义扩展与媒体素材，且在 Android 与 Windows 端之间完全通用。
- 恢复备份会完整替换本机数据库与扩展目录，建议操作前先保留一份独立备份。

</details>

<details>
<summary><b>为什么默认不会自动检查更新？</b></summary>

Crimson 默认保持完全离线。只有你在「工坊 → 应用更新」中开启「启动时自动检查更新」或手动点击「检查更新」时，才会访问 GitHub Releases 接口。

</details>

---

## 📄 开源协议与免责声明

本项目基于 [MIT License](LICENSE) 开源。

- Crimson 是独立开发的客户端，兼容 SillyTavern（酒馆）的角色卡、世界书、正则、预设等数据格式；SillyTavern 是其各自权利人的项目与商标。
- 本应用不内置任何模型或内容服务。你自行配置的模型接口、第三方扩展与导入的角色卡内容由相应提供方负责，请遵守当地法律法规与相关服务条款。
- 请仅从本仓库的 GitHub Releases 下载安装包，并使用 `SHA256SUMS.txt` 校验完整性。

<div align="center">

<br />

*选一条路线，让故事从这里开始。*

</div>
