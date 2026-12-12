# GravityRemote

<p align="center">
  <img src="MacBridge/web/assets/logo.png" width="112" height="112" alt="GravityRemote Logo" />
</p>

<p align="center">
  <strong>把电脑上的 Antigravity 装进口袋：用手机随时随地远程对话、审代码、看配额、管项目。</strong>
</p>

<p align="center">
  <a href="https://github.com/miracle09140327/GravityRemote/releases"><img src="https://img.shields.io/badge/Release-v1.0.0-3b82f6?style=flat-square" alt="Release v1.0.0" /></a>
  <img src="https://img.shields.io/badge/Platform-macOS%20%7C%20iOS%20%7C%20Android-10b981?style=flat-square" alt="Platforms" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-f59e0b?style=flat-square" alt="MIT License" /></a>
</p>

---

## 写在前面：为什么做这个项目（为爱发电）

这个项目纯属**个人为爱发电**折腾出来的产物。

平时重度用 **Antigravity** 写代码、跑复杂多步骤任务的时候，经常会遇到这样的场景：任务正在跑着，人却得离开电脑桌去休息、出门或者躺在床上；要么是想看一眼刚才那轮修改到底改了哪些文件、代码 Diff 对不对；要么是半夜突然想到一个新灵感，想立刻给电脑上的桌面端发一句指令让它先干着——总不能每次都为了回一句话特意爬起来坐回电脑前。

但市面上的方案要么太重、要么依赖电脑亮屏不休眠、要么外网连接必须让手机装一堆会抢占系统代理槽位的 VPN 客户端。于是我干脆自己从头撸了一套**真正按日常高频手感打磨的跨端远程伴侣**：

- 电脑端做成一个**下载即开、零繁琐配置**的 Mac 桌面控制台；
- 手机端同时原生写了 **iOS（SwiftUI Liquid Glass）** 与 **Android（Jetpack Compose Material 3）** 两套客户端，拒绝套壳网页将就；
- 在 Markdown 渲染、多语言代码高亮、单轮 Diff 对比、断线重连幂等续传、微交互动效这些平时最影响阅读体验的地方死磕到底。

现在把源码与三端打包产物完整开源出来，希望能帮到同样喜欢折腾、想把生产力装进口袋里的朋友。

> **关于桌面端平台适配（诚邀共建 Windows 版！）**  
> 因为我自己的主力开发环境是 Mac，所以目前电脑端伴侣与桌面控制台**只有 macOS 版本**。  
> 不过整套架构的通信层（REST + SSE 流式转发）和核心 Python 桥接逻辑本身都是高度解耦、跨平台的——**如果你日常使用 Windows，或者熟悉 Windows 下的进程保活、托盘壳与内网穿透适配，非常欢迎直接 Fork 并提交 PR 一起共建 Windows 端！**

---

## 核心亮点与界面实景

### 1. 开箱即用的 Mac 连接中心与后台守护
下载 `.dmg` 拖进「应用程序」直接双击就能用，不需要本地折腾 Python 依赖。首次启动会自动在本地释放桥接引擎并托管后台守护：

- **息屏锁屏不断连**：自动绑定系统级 `caffeinate -i -s -w` 电源断言，允许 Mac 正常息屏与锁屏省电，但阻止系统深度休眠，手机随时唤起。
- **开机常驻自启**：支持在控制台一键开启 `LaunchAgent` 后台保活，重启电脑后无需手动重开。
- **零配置扫码 / 一键配对**：内置零第三方依赖的 ISO 18004 矢量二维码引擎，打开手机相机扫一下或者复制 `gravityremote://pair?...` 配对码，1 秒自动填好主机地址与令牌。
- **出门外网加密直连（手机免装 VPN）**：集成 Tailscale Funnel 一键引导，只需在 Mac 端登录 Tailscale 并点一下开启转发（自动避让本机已被占用的 `443 / 8443 / 10000` 端口），**手机端无需安装 Tailscale，不抢占手机代理槽位**，5G 照样丝滑连回电脑；同时支持自定义 Cloudflare Tunnel 或自建域名。

<p align="center">
  <img src="docs/images/mac_console.png" width="760" alt="GravityRemote Mac 连接控制台" />
</p>

---

### 2. 精细到像素的 Markdown 渲染、代码高亮与 Diff 审查
远程办公最核心的痛点是「在手机小屏上也能舒服地读长汇报、审代码改动」。GravityRemote 在 iOS 与 Android 两端都自研了原生块级 Markdown 解析与代码视图：

- **富文本与表格排版**：完整支持 GFM 对齐表格（宽表自动横滑不挤碎文字）、多层嵌套列表与完成态勾选清单、高亮引用块，以及折叠的「已思考时长」与「执行计划 / 工具调用」进度卡片。
- **可点击文件芯片徽章**：回答中出现的 `file://` 本地文件引用会自动识别语言类型并渲染为带行号徽章（如 `SW MarkdownBlockParser.swift #L1-120`），点击即可在手机上直接调取电脑端对应源码切片预览。
- **语义级多语言代码高亮**：代码块内置行号显示、一键切换自动换行、全屏看码与一键复制。
- **单步 / 单轮代码改动审查（Diff Viewer）**：每轮代码修改底部自动汇总增删文件数与行数统计（`+22 -6`），点进「审查」即可用双栏行号对照查看红绿增删 Diff，并支持顶部多文件胶囊切换及跳转查看完整文件。

<p align="center">
  <img src="docs/images/markdown_rich.png" width="275" alt="Markdown 表格、思考过程与文件芯片渲染" />
  &nbsp;&nbsp;
  <img src="docs/images/markdown_code.png" width="275" alt="代码块高亮与回归清单渲染" />
  &nbsp;&nbsp;
  <img src="docs/images/code_diff_review.png" width="275" alt="单轮代码 Diff 增删对比审查视图" />
</p>

---

### 3. 跟手微交互动效与模型 / 思考强度调控
无论是 iOS 原生 Liquid Glass 液态玻璃质感，还是 Android Material 3 柔雾半透胶囊导航，都在视觉与交互细节上反复打磨：

- **星尘粒子思考强度滑杆**：支持在 **低 / 中 / 高 / 极高（xhigh）** 四档思考深度间丝滑拖动切换，带粒子闪烁与光波反馈（并在静止时智能降频省电）。
- **多阵营模型与编排切换**：实时同步桌面端可用模型目录，支持一键切换 Gemini 系列、Claude 系列或编排器规划核，以及工具执行权限策略预设。

<p align="center">
  <img src="docs/images/effort_slider_motion.gif" width="320" alt="思考强度星尘粒子滑杆交互动效" />
</p>

---

### 4. Studio 实时看台、四态会话流与多端自动发现
- **工作台实时数据看台**：直观掌握当前桌面端在线状态、运行中/待命会话数、**5 小时窗口与每周配额池剩余节奏预警**、**近 26 周活动热力图**、分模型每日调用趋势与缓存命中率，以及趣味 Token 折算阅读量。
- **四态工作流与实时提醒**：清晰区分「运行中」「后台待命」「等待决策」「新汇报待查看」四种会话状态，底部「会话」标签页自动同步未读角标；支持英文会话标题自动后台翻译并写回桌面端。
- **SSE 断点续传与幂等去重**：出门切换 Wi-Fi / 5G 导致网络抖动时，客户端自动携带 `Last-Event-ID` 与 `runId` 发起并发竞速重连（同时探测局域网与外网端点），流式输出不断档不重复；支持运行中向当前会话继续发送排队消息，也支持随时中断生成。
- **局域网零配置自动发现**：同一 Wi-Fi 下通过 Bonjour / NSD 自动扫描发现多台在线 Mac，点击即可配对。

<p align="center">
  <img src="docs/images/workspace_dark.png" width="215" alt="Studio 工作台总览" />
  &nbsp;
  <img src="docs/images/models_trend.png" width="215" alt="分模型用量趋势图" />
  &nbsp;
  <img src="docs/images/conversations_list.png" width="215" alt="四态会话分组列表" />
  &nbsp;
  <img src="docs/images/auto_discovery_light.png" width="215" alt="局域网多主机自动发现" />
</p>

---

## 全功能清单

| 模块 | 核心能力 |
| :--- | :--- |
| **Mac 桌面控制台** | 独立 Universal `.app` / `.dmg`、零依赖内嵌 Web 控制台、深浅主题、状态检测、一键开启开机自启、息屏防休眠守护、重置访问令牌、GitHub 新版本检测 |
| **配对与发现** | Bonjour / mDNS（`_antigravity._tcp`）自动扫描、ISO 18004 矢量二维码扫码、Deep Link（`gravityremote://pair`）、剪贴板一键配对码导入、多主机管理与切换 |
| **网络连接与穿透** | 局域网 / 外网双通道并发竞速探测、Tailscale Funnel 自动化部署与多端口冲突防护、自定义 HTTPS 域名支持、代理 VPN 兼容在线判断 |
| **远程 AI 交互** | SSE 实时流式响应、断线幂等续传、思考过程与耗时展开、执行步骤与计划进度卡片、多图片/截图附件上传、斜杠 `/` 快捷指令、队列插话与随时取消 |
| **代码与项目** | 多语言词法高亮代码块、GFM 自适应表格、`file://` 文件芯片跳转、单轮/单步代码 Diff 审查、远程文件目录安全浏览器、分支状态与 Git 仓库识别 |
| **数据与配额** | 近 26 周热力图、按「全部 / 30 天 / 7 天」及「项目工作区」下钻统计、分模型成本/缓存率趋势、5h 与 Weekly 配额池实时刷新与耗尽预测 |

---

## 安全与隐私设计

远程控制类工具最让人担心的就是公网暴露风险，GravityRemote 从架构底层做了严格隔离：

1. **本机控制台严苛锁死 `127.0.0.1`**：所有涉及查看/重置令牌、启停开机自启、配置隧道的 `/local/api/*` 管理接口与控制台页面，仅允许本机环回地址直连访问，并主动拦截包含 `X-Forwarded-For`、`Tailscale-User-Login`、`Cf-Connecting-Ip` 等任何代理转发头的请求，外网绝无可能穿透进入控制台。
2. **高强度随机 `Bearer Token` + 系统级加密存储**：首次启动生成 24 字节随机 URL 安全令牌（权限 `0o600` 落盘），移动端统一加密存储于 **iOS Keychain** 与 **Android Keystore（AES-256-GCM）** 中，服务端使用常量时间比对（`hmac.compare_digest`）。
3. **远程目录浏览敏感路径屏蔽**：远程浏览项目目录时，自动屏蔽 `.ssh`、`.gnupg`、`.aws`、`.kube`、`Keychains`、`.env*`、`bridge_token` 等高危目录与凭证文件。
4. **公开发布包零个人信息**：公开版安装包不夹带任何开发者个人证书或设备描述文件。

---

## 安装与使用指南

前往 [**Releases 页面**](https://github.com/miracle09140327/GravityRemote/releases) 下载对应安装包：

### 1. Mac 电脑端（macOS 13+，Apple Silicon & Intel 通用）
1. 下载 **`GravityRemote-macOS-v1.0.0.dmg`**，双击打开并将 `GravityRemote.app` 拖入「应用程序」。
2. 首次启动若提示“无法验证开发者”（因为开源独立包未做苹果付费公证），在「应用程序」中**按住 `Control` 键点击应用图标 → 选择「打开」**即可放行（或在终端执行 `xattr -cr /Applications/GravityRemote.app`）。
3. 打开后会自动部署并启动后台桥接服务，弹出连接控制台；确保本机已安装并登录 **Antigravity** 桌面端。

> **如果电脑或手机同时开了小火箭（Shadowrocket）等代理工具**：  
> 请确保代理配置放行 `100.64.0.0/10`、`*.ts.net` 与局域网段（开启对应兼容 / 局域网分流模式），避免虚拟网卡拦截导致局域网搜不到电脑或 Tailscale 无法签发公网证书。

### 2. Android 手机端（Android 8.0+）
1. 下载 **`GravityRemote-Android-v1.0.0.apk`** 并直接安装。
2. 确保手机与 Mac 在同一 Wi-Fi 下，打开 App → **「设置」→「新建设备」**，从「自动发现」中点选你的 Mac 并填入令牌；或者用手机相机直接扫 Mac 控制台上的二维码一键自动配对。

### 3. iPhone 端（iOS 27+）
1. 本次发布的 **`GravityRemote-iOS-v1.0.0.ipa`** 为**不含任何个人签名与描述文件的纯正开源通用 IPA**（已剔除 Watch 扩展以减小体积并避免免费账号 App ID 数量受限）。
2. 安装方式任选其一：
   - **TrollStore（巨魔）用户**：下载 `.ipa` 后直接分享至 TrollStore 一键永久安装；
   - **AltStore / SideStore / Sideloadly / 爱思助手等自签用户**：直接导入 `.ipa` 并使用你自己的 Apple ID 签名安装；
   - **拥有 Mac 与 Xcode 的用户**：也可以直接克隆仓库源码用自己的苹果账号真机编译运行。

---

## 从源码自行构建

如果你希望二次开发或自己动手编译全套工程：

### Mac 控制台（源码模式）
```bash
git clone https://github.com/miracle09140327/GravityRemote.git
cd GravityRemote

# 方式一：直接在访达双击根目录下的「启动控制台.command」
# 方式二：终端一键部署后台守护与开机自启
chmod +x setup.sh && ./setup.sh
```
> 注：如需将 Mac 端打成类似 Release 的独立可分发 `.app` / `.dmg`，只需使用 `swiftc` 双架构编译 `MacBridge/GravityRemoteMacApp.swift` 并将 `MacBridge/` 全部文件打包进 `GravityRemote.app/Contents/Resources/MacBridge/` 即可。

### Android 客户端（需要 JDK 17 或 JDK 21）
```bash
cd GravityRemoteAndroid
./gradlew testDebugUnitTest assembleDebug
```
编译产物位于 `GravityRemoteAndroid/app/build/outputs/apk/debug/app-debug.apk`。如打正式签名包，可在 `GravityRemoteAndroid/keystore/` 自行配置 `keystore.properties` 与 `.jks`（均已加入 `.gitignore`，不会误传仓库）。

### iOS（与可选 watchOS 源码）
1. 使用 Xcode 打开 `GravityRemote.xcodeproj`。
2. 在 **Signing & Capabilities** 中将 Team 切换为你自己的 Apple 账号，并修改唯一的 Bundle Identifier。
3. 仓库内另完整保留了 `GravityRemoteWatch`（独立 watchOS 表端客户端源码，支持表冠调节思考强度与快捷回复），有 Apple Watch 调试需求可直接在 Xcode 中切换 Scheme 编译至真机或模拟器。

---

## 目录结构

```text
GravityRemote/
├── setup.sh                  # Mac 端一键配置与后台服务安装脚本
├── 启动控制台.command         # Mac 源码模式下双击启动控制台入口
├── MacBridge/                # Mac 伴侣桥接服务（Connect-RPC / SSE / 控制台前后端 / 原生窗口壳）
├── GravityRemote/            # iOS 原生 SwiftUI 客户端（Liquid Glass 设计系统）
├── GravityRemoteAndroid/     # Android Jetpack Compose 客户端（Material 3 柔雾胶囊）
├── GravityRemoteWatch/       # watchOS 独立表端客户端源码（按需自编）
├── GravityRemote.xcodeproj/  # Xcode 工程配置
└── docs/images/              # README 展示截图与交互动效素材
```

---

## 欢迎参与贡献（特别是 Windows 端！）

如果这个小工具刚好帮到了你，欢迎点个 **Star** 支持一下！非常欢迎各种 Issue 反馈与 Pull Request：

- 🖥️ **桌面端适配 Windows**：将 `MacBridge/antigravity_bridge.py` 中的电源保活（`SetThreadExecutionState`）、自启注册（计划任务 / 启动项）及托盘控制台窗口适配到 Windows 10/11；
- 🌍 **多语言本地化**：补充英文等更多语言界面适配；
- ✨ **客户端交互与特性优化**：更多视图微调与新协议特性跟进。

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
