# GravityRemote

<p align="center">
  <img src="MacBridge/web/assets/logo.png" width="112" height="112" alt="GravityRemote Logo" />
</p>

<p align="center">
  <strong>把电脑上的 Antigravity 装进口袋：用手机随时随地远程对话、审代码、看配额、管项目。</strong>
</p>

<p align="center">
  <a href="https://github.com/miracle09140327/GravityRemote/releases"><img src="https://img.shields.io/badge/Release-v1.0.0-3b82f6?style=flat-square" alt="Release v1.0.0" /></a>
  <img src="https://img.shields.io/badge/Platform-Windows%20%7C%20macOS%20%7C%20iOS%20%7C%20Android-10b981?style=flat-square" alt="Platforms" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-f59e0b?style=flat-square" alt="MIT License" /></a>
</p>

---

## 写在前面：为什么做这个项目（为爱发电）

这个项目纯属**个人为爱发电**折腾出来的产物。

平时重度用 **Antigravity** 写代码、跑复杂多步骤任务的时候，经常会遇到这样的场景：任务正在跑着，人却得离开电脑桌去休息、出门或者躺在床上；要么是想看一眼刚才那轮修改到底改了哪些文件、代码 Diff 对不对；要么是半夜突然想到一个新灵感，想立刻给电脑上的桌面端发一句指令让它先干着——总不能每次都为了回一句话特意爬起来坐回电脑前。

但市面上的方案要么太重、要么依赖电脑亮屏不休眠、要么外网连接必须让手机装一堆会抢占系统代理槽位的 VPN 客户端。于是我干脆自己从头撸了一套**真正按日常高频手感打磨的跨端远程伴侣**：

- 电脑端做成一个**下载即开、零繁琐配置**的 Mac 与 Windows 桌面控制台；
- 手机端同时原生写了 **iOS（SwiftUI Liquid Glass）** 与 **Android（Jetpack Compose Material 3）** 两套客户端，拒绝套壳网页将就；
- 在 Markdown 渲染、多语言代码高亮、单轮 Diff 对比、断线重连幂等续传、微交互动效这些平时最影响阅读体验的地方死磕到底。

现在把各端源码和已有的打包产物开源出来，希望能帮到同样喜欢折腾、想把生产力装进口袋里的朋友。

<a id="windows"></a>

## Windows 10 / 11 控制台

此 [Fork](https://github.com/dsavdai/GravityRemote) 在 [上游 GravityRemote](https://github.com/miracle09140327/GravityRemote) 的基础上增加了 WinBridge，Android 客户端已内置**灵动岛 / 流体云实时更新通知**（Android 16 Live Updates，已针对 ColorOS 优化）。

- **自己启动**　打开并登录 Antigravity 桌面端，准备 Python 3.10+。[下载 ZIP](https://github.com/dsavdai/GravityRemote/archive/refs/heads/main.zip) 并完整解压，双击 [启动Windows控制台.bat](启动Windows控制台.bat)。首次启动会在本机编译托盘程序，不修改登录自启。
- **交给 Agent 部署**　复制下面的提示词。默认部署会注册当前用户登录自启，并打开 [本机控制台](http://127.0.0.1:8765/console) 供手机扫码。

<a id="windows-agent"></a>

### 🤖 AI Agent 一键部署到 Windows 指南

直接发给 Antigravity、Codex、Claude Code 或 Cursor 👇

```text
请在这台 Windows 10/11 电脑上部署 https://github.com/dsavdai/GravityRemote 的 main 分支。
按 README 的 Windows Agent 步骤操作。复用已有的本 Fork 工作目录，保护未提交改动。
首次安装请克隆到固定目录，没有 Git 就下载 ZIP。检查 Python 3.10+，缺少时用 winget 安装 Python 3.12。
在仓库根目录执行 powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\setup.ps1
允许为当前用户注册登录自启。不要停止现有服务、开放公网、修改防火墙或代理配置。
验证 8765 的 bridgeOnline、antigravity.online、preventSleepActive 和本机控制台二维码。
只报告安装目录、控制台地址、检查结果和失败时的处理建议。不要输出完整状态、令牌、配对码或二维码。
若 Antigravity 未登录，请提示我登录后复检。
```

[Agent 执行步骤与验收命令](#windows-deploy) · [托盘、手机配对与网络排查](#windows-pairing)

---

## 核心亮点与界面实景

### 1. 电脑端连接中心与后台守护
Windows 10/11 的 [WinBridge](WinBridge/) 提供以下功能。

- **WinForms 系统托盘**可打开 Edge / Chrome 应用窗口、复制配对码、查看日志和重启桥接。可选登录自启。
- **息屏防休眠**通过 Windows `SetThreadExecutionState` 阻止系统空闲休眠，仍允许息屏和锁屏。手动睡眠和合盖策略仍然有效。
- **局域网发现**用纯 Python 在 UDP 5353 上发布 mDNS 服务 `_antigravity._tcp.local`，手机可直接发现电脑，无需另装 Bonjour。
- **远程连接**支持 Windows 版 Tailscale Funnel。本机控制台和 `/local/api/*` 只允许环回直连，拒绝转发请求。手机通过独立的令牌认证接口连接。[查看 Clash / TUN 分流建议](#windows-pairing)。

在 Mac 上下载 `.dmg` 拖进「应用程序」直接双击就能用，不需要本地折腾 Python 依赖。首次启动会自动在本地释放桥接引擎并托管后台守护：

- **息屏锁屏不断连**：自动绑定系统级 `caffeinate -i -s -w` 电源断言，允许 Mac 正常息屏与锁屏省电，但阻止系统深度休眠，手机随时唤起。
- **开机常驻自启**：支持在控制台一键开启 `LaunchAgent` 后台保活，重启电脑后无需手动重开。
- **零配置扫码 / 一键配对**：内置零第三方依赖的 ISO 18004 矢量二维码引擎，打开手机相机扫一下或者复制 `gravityremote://pair?...` 配对码，1 秒自动填好主机地址与令牌。
- **出门外网加密直连（手机免装 VPN）**：集成 Tailscale Funnel 一键引导，只需在电脑端登录 Tailscale 并点一下开启转发（自动避让本机已被占用的 `443 / 8443 / 10000` 端口），**手机端无需安装 Tailscale，不抢占手机代理槽位**，5G 照样丝滑连回电脑；同时支持自定义 Cloudflare Tunnel 或自建域名。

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
- **局域网零配置自动发现**：同一 Wi-Fi 下通过 Bonjour / NSD 自动扫描发现多台在线电脑，点击即可配对。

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
| **Windows 桌面控制台** | WinForms 托盘、Edge / Chrome 应用窗口、登录自启、息屏保活、二维码、局域网发现、Tailscale Funnel 与更新检测 |
| **Mac 桌面控制台** | 独立 Universal `.app` / `.dmg`、零依赖内嵌 Web 控制台、深浅主题、状态检测、一键开启开机自启、息屏防休眠守护、重置访问令牌、GitHub 新版本检测 |
| **配对与发现** | Bonjour / mDNS（`_antigravity._tcp`）自动扫描、ISO 18004 矢量二维码扫码、Deep Link（`gravityremote://pair`）、剪贴板一键配对码导入、多主机管理与切换 |
| **网络连接与穿透** | 局域网 / 外网双通道并发竞速探测、Tailscale Funnel 自动化部署与多端口冲突防护、自定义 HTTPS 域名支持、代理 VPN 兼容在线判断 |
| **远程 AI 交互** | SSE 实时流式响应、断线幂等续传、思考过程与耗时展开、执行步骤与计划进度卡片、多图片/截图附件上传、斜杠 `/` 快捷指令、队列插话与随时取消 |
| **代码与项目** | 多语言词法高亮代码块、GFM 自适应表格、`file://` 文件芯片跳转、单轮/单步代码 Diff 审查、远程文件目录安全浏览器、分支状态与 Git 仓库识别 |
| **数据与配额** | 近 26 周热力图、按「全部 / 30 天 / 7 天」及「项目工作区」下钻统计、分模型成本/缓存率趋势、5h 与 Weekly 配额池实时刷新与耗尽预测 |

---

## 安全与隐私设计

远程控制类工具最让人担心的就是公网暴露风险，GravityRemote 从架构底层做了严格隔离：

1. **本机控制台严苛锁死 `127.0.0.1`**：所有涉及查看/重置令牌、启停开机自启、配置隧道的 `/local/api/*` 管理接口与控制台页面，仅允许本机环回地址直连访问，并主动拦截包含 `X-Forwarded-For`、`Tailscale-User-Login`、`Cf-Connecting-Ip` 等任何代理转发头的请求。请勿将控制台页面或管理接口交给会重写来源并剥离代理头的反向代理。
2. **高强度随机 `Bearer Token` + 系统级加密存储**：首次启动生成 24 字节随机 URL 安全令牌（macOS 使用 `0o600`，Windows 新建与轮换令牌时用 NTFS ACL 限定当前用户），移动端统一加密存储于 **iOS Keychain** 与 **Android Keystore（AES-256-GCM）** 中，服务端使用常量时间比对（`hmac.compare_digest`）。
3. **远程目录浏览敏感路径屏蔽**：远程浏览项目目录时，自动屏蔽 `.ssh`、`.gnupg`、`.aws`、`.kube`、`Keychains`、`.env*`、`bridge_token` 等高危目录与凭证文件。
4. **公开发布包零个人信息**：公开版安装包不夹带任何开发者个人证书或设备描述文件。

---

## 安装与使用指南

Windows 请使用[本 Fork 的源码部署步骤](#windows-deploy)。Android 统一版请从 [GitHub Actions](https://github.com/dsavdai/GravityRemote/actions/workflows/android-build.yml) 下载。Mac 和 iOS 安装包请前往[上游 Releases 页面](https://github.com/miracle09140327/GravityRemote/releases)下载。

### 1a. Mac 电脑端（macOS 13+，Apple Silicon & Intel 通用）
1. 下载 **`GravityRemote-macOS-v1.0.0.dmg`**，双击打开并将 `GravityRemote.app` 拖入「应用程序」。
2. 首次启动若提示“无法验证开发者”（因为开源独立包未做苹果付费公证），在「应用程序」中**按住 `Control` 键点击应用图标 → 选择「打开」**即可放行（或在终端执行 `xattr -cr /Applications/GravityRemote.app`）。
3. 打开后会自动部署并启动后台桥接服务，弹出连接控制台；确保本机已安装并登录 **Antigravity** 桌面端。

> **如果电脑或手机同时开了小火箭（Shadowrocket）等代理工具**：  
> 请确保代理配置放行 `100.64.0.0/10`、`*.ts.net` 与局域网段（开启对应兼容 / 局域网分流模式），避免虚拟网卡拦截导致局域网搜不到电脑或 Tailscale 无法签发公网证书。

### 1b. Windows 电脑端（Windows 10 / 11）

<a id="windows-deploy"></a>

#### Agent 执行步骤（Machine-Friendly）

在当前用户的 Windows PowerShell 中执行。请先打开并登录 Antigravity 桌面端。下例使用默认端口 `8765`，脚本无需安装 Python 第三方包。

**1. 获取源码。** 已有此 Fork 的用户直接进入仓库根目录，跳到第 2 步。首次安装从以下两种方式任选一种，在固定目录中执行，请使用尚不存在的目标目录。

有 Git 时执行

```powershell
git clone --branch main https://github.com/dsavdai/GravityRemote.git
if ($LASTEXITCODE -ne 0) { throw 'Git clone 失败，请检查网络或目标目录。' }
Set-Location -LiteralPath .\GravityRemote
```

没有 Git 时执行

```powershell
$ErrorActionPreference = 'Stop'
if (Test-Path -LiteralPath .\GravityRemote-main) { throw '目标目录已存在，请检查后复用。' }
$zip = Join-Path $env:TEMP ("GravityRemote-{0}.zip" -f [guid]::NewGuid())
try {
    Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/dsavdai/GravityRemote/archive/refs/heads/main.zip' -OutFile $zip
    Expand-Archive -LiteralPath $zip -DestinationPath .
} finally {
    Remove-Item -LiteralPath $zip -ErrorAction SilentlyContinue
}
Set-Location -LiteralPath .\GravityRemote-main
```

**2. 检查 Python。** 启动器跳过 Microsoft Store 的 `WindowsApps` 占位程序，依次探测指定解释器、`py -3`、PATH 和常用安装目录，验证版本和标准库。只有未找到可用解释器时才安装。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\WinBridge\start_bridge.ps1 -CheckPython
if ($LASTEXITCODE -ne 0) {
    winget install -e --id Python.Python.3.12 --silent --accept-package-agreements --accept-source-agreements --disable-interactivity
    if ($LASTEXITCODE -ne 0) { throw 'Python 安装失败。请检查 winget，或设置 BRIDGE_PYTHON_BIN。' }
}
```

若没有 `winget`，请安装 [Python 3.12](https://www.python.org/downloads/windows/) 或通过 `$env:BRIDGE_PYTHON_BIN` 指向现有的 `python.exe`。

**3. 一键部署。** 在包含 `setup.ps1` 的目录执行

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\setup.ps1
if ($LASTEXITCODE -ne 0) { throw '部署失败，请根据上方错误处理后重试。' }
```

脚本检查 Python，调用 Windows 自带的 .NET Framework `csc.exe` 编译 `WinBridge\GravityRemoteWin.exe`，启动或复用桥接，注册当前用户登录自启并启动托盘。仓库不分发 EXE。重复部署会复用未过期的编译产物。若 C# 源码或图标有更新且托盘正在运行，先从托盘选择「仅退出托盘」，再重新部署。

| 用途 | 在命令末尾追加 |
| --- | --- |
| 后台启动，不打开控制台窗口 | `-Silent` |
| 保留现有登录自启设置 | `-SkipAutoStart` 或兼容参数 `-NoAutoStart` |
| 只检查 Python 和构建，不启动、不注册 | `-NoLaunch` |

安装脚本不等待按键。退出码 `0` 表示所选步骤完成，失败返回非零值。桥接可以在 Antigravity 尚未登录时先运行，连接状态需要单独验收。

**4. 验收。** 对 `http://127.0.0.1:8765/local/api/status` 和 `/console` 发起本机 GET。状态响应含有配对凭据，切勿直接打印、保存或粘贴完整 JSON。

```powershell
$ErrorActionPreference = 'Stop'
$base = 'http://127.0.0.1:8765'
$client = New-Object System.Net.WebClient
$client.Proxy = $null
$client.Encoding = [Text.Encoding]::UTF8
try {
    $status = $client.DownloadString("$base/local/api/status") | ConvertFrom-Json
    $page = $client.DownloadString("$base/console")
    $checks = [ordered]@{
        'bridgeOnline'       = $status.bridgeOnline -eq $true
        'antigravity.online' = $status.antigravity.online -eq $true
        'preventSleepActive' = $status.preventSleepActive -eq $true
        'consoleQR'          = ($page -match 'id="qrContainer"') -and ($status.lan.qrSvg -match '<svg')
    }
    [pscustomobject]$checks | ConvertTo-Json
    if ($checks.Values -contains $false) { throw '验收未通过，请按下方说明排查。' }
} finally {
    $client.Dispose()
    Remove-Variable status -ErrorAction SilentlyContinue
}
```

四项应均为 `true`。最后一项检查页面容器和二维码 SVG。打开 [http://127.0.0.1:8765/console](http://127.0.0.1:8765/console) 应看到可扫描的配对二维码。若使用了 `-Silent`，可运行 `Start-Process 'http://127.0.0.1:8765/console'` 打开页面。

- 连接失败时检查 `%USERPROFILE%\.gravityremote\bridge.log` 和端口占用，不要直接终止占用进程。
- 若仅 `antigravity.online` 为 `false`，确认桌面端已登录并打开工作区，等待几秒后复检。若 `preventSleepActive` 为 `false`，检查 `BRIDGE_DISABLE_PREVENT_SLEEP` 和系统电源策略。

<a id="windows-pairing"></a>

#### 双击启动、托盘操作与手机配对

1. 打开并登录 Antigravity 桌面端。安装 Python 3.10+，无需安装 Python 第三方包。将完整仓库解压到固定的本地目录。
2. 双击根目录的 **启动Windows控制台.bat**。启动器优先使用现成的 `WinBridge\GravityRemoteWin.exe`，缺失时自动编译，编译不可用时通过 PowerShell 启动。请保留整个 WinBridge 文件夹。
3. 控制台默认地址为 [http://127.0.0.1:8765/console](http://127.0.0.1:8765/console)。确认已连接 Antigravity 后，手机与电脑连接同一局域网，扫码或粘贴配对码。配对码包含访问令牌，请勿公开。局域网直连使用 HTTP，请只在可信网络上使用。
4. 关闭窗口后，托盘和桥接继续运行。托盘右键可打开控制台、复制配对码或地址、查看日志、重启服务、仅退出托盘或停止两者。服务运行期间允许息屏并阻止自动休眠，手动睡眠和合盖电源策略仍可能中断连接。
5. 双击启动的用户可按需点击「启用登录自启」。安装器优先为当前用户创建 `GravityRemoteBridge` 登录计划任务，权限不足时使用 HKCU Run。登录时静默启动，不弹出控制台。移动目录前请先关闭自启。

如果自动发现失败，请检查 Windows 防火墙是否允许 Python 访问专用网络（TCP 8765 和 mDNS UDP 5353），也可手动配对。Clash Verge、Clash、v2rayN 等启用代理或 TUN 时，建议将 `127.0.0.1`、局域网、`100.64.0.0/10` 和 `*.ts.net` 设为直连。外网可用 [Windows 版 Tailscale](https://tailscale.com/download/windows) 登录后在控制台开启 Funnel，或配置自定义 HTTPS 地址。开启 Funnel 会使移动端接口可从公网访问，请保护好令牌。

### 2. Android 手机端（Android 8.0+）
1. 登录 GitHub，在 [Android APK 工作流](https://github.com/dsavdai/GravityRemote/actions/workflows/android-build.yml) 中打开 `main` 分支最近一次成功的构建，从 **Artifacts** 下载并解压，安装 `GravityRemote-Android.apk`（Debug 签名，产物保留 30 天）。
2. 确保手机与电脑在同一 Wi-Fi 下，打开 App → **「设置」→「新建设备」**，从「自动发现」中点选你的电脑 并填入令牌；或者用手机相机直接扫电脑控制台上的二维码一键自动配对。
3. 在「设置 → 灵动岛实时通知」中允许通知，点「测试上岛」查看效果。Android 16 上可在胶囊中查看「处理中」「待确认」「已完成」，展开通知可看任务列表，单个任务可点按直达会话。较早版本使用普通通知。

### 3. iPhone 端（iOS 27+）
1. 本次发布的 **`GravityRemote-iOS-v1.0.0.ipa`** 为**不含任何个人签名与描述文件的纯正开源通用 IPA**（已剔除 Watch 扩展以减小体积并避免免费账号 App ID 数量受限）。
2. 安装方式任选其一：
   - **TrollStore（巨魔）用户**：下载 `.ipa` 后直接分享至 TrollStore 一键永久安装；
   - **AltStore / SideStore / Sideloadly / 爱思助手等自签用户**：直接导入 `.ipa` 并使用你自己的 Apple ID 签名安装；
   - **拥有 Mac 与 Xcode 的用户**：也可以直接克隆仓库源码用自己的苹果账号真机编译运行。

---

## 从源码自行构建

如果你希望二次开发或自己动手编译全套工程：

### Windows 控制台（源码模式）

在仓库根目录打开 Windows PowerShell。完整步骤与可选参数见 [Agent 部署指南](#windows-deploy)。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\setup.ps1
```

也可以按需单独执行以下命令。编译脚本使用系统 .NET Framework 的 `v4.0.30319\csc.exe`，优先使用 `Framework64` 目录。重新构建前先退出托盘。

```powershell
# 单独编译并打开托盘
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\WinBridge\build_win_app.ps1
.\WinBridge\GravityRemoteWin.exe

# 检查 Python，或直接前台运行。后台模式可追加 -Background -OpenConsole
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\WinBridge\start_bridge.ps1 -CheckPython
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\WinBridge\start_bridge.ps1

# 查看自启状态。将 status 换成 install 或 uninstall 可注册或移除自启
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\WinBridge\install_service.ps1 status
# 停止本次运行，不改登录自启
.\WinBridge\GravityRemoteWin.exe --stop
```

- 可用 `$env:BRIDGE_PYTHON_BIN` 指定解释器完整路径。脚本也探测 `py -3`、PATH、用户 Python 安装目录、`C:\Python3*` 和 Codex 运行时，跳过 WindowsApps 占位程序并验证标准库。
- `BRIDGE_PORT` 默认为 8765，`BRIDGE_WORKSPACE` 默认为仓库目录，`BRIDGE_DATA_DIR` 默认为 `%USERPROFILE%\.gravityremote`，内含 `bridge.log`、`bridge_token` 和缓存。登录任务记录安装时的端口，其他自定义变量如需在登录后保留，请设为用户环境变量。
- 标题自动翻译会将符合条件的英文标题发送到翻译服务并可能写回 Antigravity。可设置 `BRIDGE_DISABLE_TITLE_TRANSLATION=1` 禁用。设置 `BRIDGE_DISABLE_PREVENT_SLEEP=1` 或 `BRIDGE_DISABLE_BONJOUR=1` 可关闭对应功能。
- 实机回归测试需要已启动的 Antigravity、现有会话和局域网。测试使用临时目录和端口 18765，关闭标题翻译，结束时清理测试进程。

```powershell
$python = powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\WinBridge\start_bridge.ps1 -CheckPython
& $python .\WinBridge\test_windows.py
```

### Mac 控制台（源码模式）
```bash
git clone https://github.com/miracle09140327/GravityRemote.git
cd GravityRemote

# 方式一：直接在访达双击根目录下的「启动控制台.command」
# 方式二：终端一键部署后台守护与开机自启
chmod +x setup.sh && ./setup.sh
```
> 注：如需将 Mac 端打成类似 Release 的独立可分发 `.app` / `.dmg`，只需使用 `swiftc` 双架构编译 `MacBridge/GravityRemoteMacApp.swift` 并将 `MacBridge/` 全部文件打包进 `GravityRemote.app/Contents/Resources/MacBridge/` 即可。

### Android 客户端（Android SDK 36，CI 使用 JDK 17 构建、JDK 21 运行单元测试）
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
├── setup.ps1                 # Windows 一键构建与登录自启部署
├── 启动Windows控制台.bat       # Windows 双击启动入口
├── WinBridge/                # Windows 桥接服务、Web 控制台、托盘和实机测试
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

## 欢迎参与贡献

如果这个小工具刚好帮到了你，欢迎点个 **Star** 支持一下！非常欢迎各种 Issue 反馈与 Pull Request：

- 🖥️ **桌面端兼容性**：欢迎反馈 Windows 与 macOS 不同版本、网络和代理环境下的使用体验。
- 🌍 **多语言本地化**：补充英文等更多语言界面适配；
- ✨ **客户端交互与特性优化**：更多视图微调与新协议特性跟进。

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
