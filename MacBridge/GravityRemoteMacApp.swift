import Cocoa
import WebKit

final class AppDelegate: NSObject, NSApplicationDelegate, WKNavigationDelegate, WKUIDelegate {
    var window: NSWindow!
    var webView: WKWebView!
    let targetURL: URL
    private let bootstrapQueue = DispatchQueue(label: "com.gravityremote.mac.bootstrap", qos: .userInitiated)
    private var isBootstrapping = false

    init(targetURL: URL) {
        self.targetURL = targetURL
        super.init()
    }

    private var consolePort: Int {
        if let p = targetURL.port { return p }
        if let raw = ProcessInfo.processInfo.environment["BRIDGE_PORT"], let p = Int(raw), p > 0 {
            return p
        }
        return 8765
    }

    private var dataDirURL: URL {
        if let raw = ProcessInfo.processInfo.environment["BRIDGE_DATA_DIR"]?.trimmingCharacters(in: .whitespacesAndNewlines),
           !raw.isEmpty {
            return URL(fileURLWithPath: (raw as NSString).expandingTildeInPath, isDirectory: true)
        }
        return FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".gravityremote", isDirectory: true)
    }

    private var bundledBridgeURL: URL? {
        guard let res = Bundle.main.resourceURL else { return nil }
        let dir = res.appendingPathComponent("MacBridge", isDirectory: true)
        let entry = dir.appendingPathComponent("antigravity_bridge.py")
        return FileManager.default.fileExists(atPath: entry.path) ? dir : nil
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        setupMainMenu()

        let contentRect = NSRect(x: 0, y: 0, width: 1060, height: 820)
        let style: NSWindow.StyleMask = [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView]
        window = NSWindow(contentRect: contentRect, styleMask: style, backing: .buffered, defer: false)
        window.title = "GravityRemote"
        window.titleVisibility = .hidden
        window.titlebarAppearsTransparent = true
        window.isMovableByWindowBackground = true
        window.minSize = NSSize(width: 760, height: 600)
        window.backgroundColor = NSColor(calibratedRed: 0.051, green: 0.055, blue: 0.067, alpha: 1.0)
        window.center()

        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        webView = WKWebView(frame: window.contentView!.bounds, configuration: config)
        webView.autoresizingMask = [.width, .height]
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.setValue(false, forKey: "drawsBackground")

        let container = NSView(frame: window.contentView!.bounds)
        container.autoresizingMask = [.width, .height]
        webView.frame = container.bounds
        container.addSubview(webView)
        window.contentView = container

        window.makeKeyAndOrderFront(nil)
        if ProcessInfo.processInfo.environment["GRAVITY_MAC_NO_ACTIVATE"] != "1" {
            NSApp.activate(ignoringOtherApps: true)
        }

        startConsoleOrBootstrap()
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        return true
    }

    private func startConsoleOrBootstrap() {
        if bundledBridgeURL == nil {
            loadConsolePage()
            return
        }
        guard !isBootstrapping else { return }
        isBootstrapping = true

        showStatusHTML(
            title: "正在准备 GravityRemote 控制台",
            subtitle: "首次启动将自动配置本地桥接与息屏防休眠守护服务…",
            actionHTML: ""
        )

        let url = targetURL
        let port = consolePort
        let dataDir = dataDirURL
        let bridgeSrc = bundledBridgeURL!

        bootstrapQueue.async { [weak self] in
            guard let self else { return }
            if self.isBridgeReady(port: port) {
                DispatchQueue.main.async {
                    self.isBootstrapping = false
                    self.loadConsolePage()
                }
                return
            }

            guard let pythonPath = self.findUsablePython3() else {
                DispatchQueue.main.async {
                    self.isBootstrapping = false
                    self.showMissingPythonPage()
                }
                return
            }

            do {
                let deployedBridge = try self.deployBundledBridge(from: bridgeSrc, toDataDir: dataDir)
                try self.launchBridgeService(deployedBridge: deployedBridge, dataDir: dataDir, port: port, pythonPath: pythonPath)
                let ready = self.waitForBridgeReady(port: port, maxWaitSeconds: 12.0)
                DispatchQueue.main.async {
                    self.isBootstrapping = false
                    if ready {
                        self.loadConsolePage()
                    } else {
                        let logPath = dataDir.appendingPathComponent("bridge.log").path
                        self.showStatusHTML(
                            title: "本地桥接服务启动超时",
                            subtitle: "请查看日志：\(logPath)",
                            actionHTML: "<button class='btn' onclick=\"location.href='gr-mac://retry'\">重新尝试启动</button>"
                        )
                    }
                }
            } catch {
                DispatchQueue.main.async {
                    self.isBootstrapping = false
                    self.showStatusHTML(
                        title: "初始化电脑端服务失败",
                        subtitle: error.localizedDescription,
                        actionHTML: "<button class='btn' onclick=\"location.href='gr-mac://retry'\">重试</button>"
                    )
                }
            }
            _ = url
        }
    }

    private func loadConsolePage() {
        webView.load(URLRequest(url: targetURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15))
    }

    private func isBridgeReady(port: Int) -> Bool {
        guard let probeURL = URL(string: "http://127.0.0.1:\(port)/local/api/status") else { return false }
        let sem = DispatchSemaphore(value: 0)
        var ok = false
        var req = URLRequest(url: probeURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 0.8)
        req.httpMethod = "GET"
        URLSession.shared.dataTask(with: req) { _, resp, _ in
            if let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) {
                ok = true
            }
            sem.signal()
        }.resume()
        _ = sem.wait(timeout: .now() + 1.0)
        return ok
    }

    private func waitForBridgeReady(port: Int, maxWaitSeconds: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(maxWaitSeconds)
        while Date() < deadline {
            if isBridgeReady(port: port) {
                return true
            }
            Thread.sleep(forTimeInterval: 0.25)
        }
        return false
    }

    private func findUsablePython3() -> String? {
        var candidates = [
            "/opt/homebrew/bin/python3",
            "/usr/local/bin/python3"
        ]
        if let fwItems = try? FileManager.default.contentsOfDirectory(atPath: "/Library/Frameworks/Python.framework/Versions") {
            for item in fwItems.sorted().reversed() {
                candidates.append("/Library/Frameworks/Python.framework/Versions/\(item)/bin/python3")
            }
        }
        if hasXcodeCLT() {
            candidates.append("/usr/bin/python3")
        }

        for path in candidates where FileManager.default.isExecutableFile(atPath: path) {
            if canRunPythonStdlib(at: path) {
                return path
            }
        }
        return nil
    }

    private func hasXcodeCLT() -> Bool {
        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: "/usr/bin/xcode-select")
        proc.arguments = ["-p"]
        proc.standardOutput = Pipe()
        proc.standardError = Pipe()
        do {
            try proc.run()
            proc.waitUntilExit()
            return proc.terminationStatus == 0
        } catch {
            return false
        }
    }

    private func canRunPythonStdlib(at path: String) -> Bool {
        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: path)
        proc.arguments = ["-c", "import http.server, json"]
        proc.standardOutput = Pipe()
        proc.standardError = Pipe()
        do {
            try proc.run()
            proc.waitUntilExit()
            return proc.terminationStatus == 0
        } catch {
            return false
        }
    }

    private func deployBundledBridge(from srcDir: URL, toDataDir dataDir: URL) throws -> URL {
        let fm = FileManager.default
        try fm.createDirectory(at: dataDir, withIntermediateDirectories: true)
        let dstDir = dataDir.appendingPathComponent("bridge", isDirectory: true)
        let stagingDir = dataDir.appendingPathComponent("bridge.staging.\(ProcessInfo.processInfo.processIdentifier)", isDirectory: true)
        if fm.fileExists(atPath: stagingDir.path) {
            try fm.removeItem(at: stagingDir)
        }
        try fm.copyItem(at: srcDir, to: stagingDir)
        if fm.fileExists(atPath: dstDir.path) {
            try fm.removeItem(at: dstDir)
        }
        try fm.moveItem(at: stagingDir, to: dstDir)

        for scriptName in ["install_service.sh", "start_bridge.sh", "antigravity_bridge.py"] {
            let fileURL = dstDir.appendingPathComponent(scriptName)
            if fm.fileExists(atPath: fileURL.path) {
                try? fm.setAttributes([.posixPermissions: 0o755], ofItemAtPath: fileURL.path)
            }
        }
        return dstDir
    }

    private func launchBridgeService(deployedBridge: URL, dataDir: URL, port: Int, pythonPath: String) throws {
        var env = ProcessInfo.processInfo.environment
        env["BRIDGE_PORT"] = String(port)
        env["BRIDGE_DATA_DIR"] = dataDir.path
        env["BRIDGE_PYTHON_BIN"] = pythonPath
        env["BRIDGE_WORKSPACE"] = env["BRIDGE_WORKSPACE"] ?? FileManager.default.homeDirectoryForCurrentUser.path

        let skipLaunchAgent = env["GRAVITY_MAC_SKIP_LAUNCHAGENT"] == "1"
        let installScript = deployedBridge.appendingPathComponent("install_service.sh")

        if !skipLaunchAgent && FileManager.default.fileExists(atPath: installScript.path) {
            let proc = Process()
            proc.executableURL = URL(fileURLWithPath: "/bin/bash")
            proc.arguments = [installScript.path, "install"]
            proc.environment = env
            proc.standardOutput = Pipe()
            proc.standardError = Pipe()
            try? proc.run()
            proc.waitUntilExit()
            if proc.terminationStatus == 0 {
                return
            }
        }

        // 回退模式：直接后台启动桥接脚本（窗口关闭后仍保持运行）
        let bridgePy = deployedBridge.appendingPathComponent("antigravity_bridge.py").path
        let logFile = dataDir.appendingPathComponent("bridge.log").path
        let cmd = "nohup \"\(pythonPath)\" \"\(bridgePy)\" >> \"\(logFile)\" 2>&1 < /dev/null &"
        let shellProc = Process()
        shellProc.executableURL = URL(fileURLWithPath: "/bin/sh")
        shellProc.arguments = ["-c", cmd]
        shellProc.environment = env
        try shellProc.run()
        shellProc.waitUntilExit()
    }

    private func showMissingPythonPage() {
        let html = """
        <p style="margin:8px 0 18px;color:#9aa3b2;font-size:14px;line-height:1.6;">
          GravityRemote 本地桥接引擎需要系统 Python 3 环境。请打开「终端」粘贴并运行下方命令完成安装（或安装 Homebrew Python 3），随后点击重试即可：
        </p>
        <div style="background:#151820;border:1px solid rgba(255,255,255,0.1);border-radius:10px;padding:12px 14px;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:13px;color:#dbe4ff;margin-bottom:18px;">
          xcode-select --install
        </div>
        <div style="display:flex;gap:10px;justify-content:center;flex-wrap:wrap;">
          <button class='btn' onclick="location.href='gr-mac://copy-xcode'">复制安装命令</button>
          <button class='btn secondary' onclick="location.href='gr-mac://retry'">我已安装，重试启动</button>
        </div>
        """
        showStatusHTML(
            title: "需要 Python 3 运行环境",
            subtitle: "",
            actionHTML: html
        )
    }

    private func showStatusHTML(title: String, subtitle: String, actionHTML: String) {
        let escapedTitle = title.replacingOccurrences(of: "<", with: "&lt;")
        let escapedSub = subtitle.replacingOccurrences(of: "<", with: "&lt;")
        let subHTML = escapedSub.isEmpty ? "" : "<p class='sub'>\(escapedSub)</p>"
        let html = """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
        <meta charset="UTF-8" />
        <style>
          body { margin:0; background:#0d0e11; color:#eef2f7; font-family:-apple-system,BlinkMacSystemFont,'SF Pro Text',sans-serif; display:flex; align-items:center; justify-content:center; height:100vh; -webkit-user-select:none; }
          .card { max-width:460px; padding:34px 30px; border-radius:20px; background:rgba(255,255,255,0.04); border:1px solid rgba(255,255,255,0.08); text-align:center; }
          .spinner { width:28px; height:28px; margin:0 auto 18px; border-radius:50%; border:2.5px solid rgba(91,148,255,0.22); border-top-color:#5b94ff; animation:spin 0.9s linear infinite; }
          h1 { margin:0 0 8px; font-size:18px; font-weight:600; }
          .sub { margin:0 0 18px; color:#9aa3b2; font-size:13.5px; line-height:1.6; word-break:break-all; }
          .btn { border:0; border-radius:999px; padding:9px 20px; font-size:13.5px; font-weight:600; background:#3b82f6; color:#fff; cursor:pointer; }
          .btn.secondary { background:rgba(255,255,255,0.1); color:#eef2f7; }
          @keyframes spin { to { transform:rotate(360deg); } }
        </style>
        </head>
        <body>
          <div class="card">
            \(actionHTML.isEmpty ? "<div class='spinner'></div>" : "")
            <h1>\(escapedTitle)</h1>
            \(subHTML)
            \(actionHTML)
          </div>
        </body>
        </html>
        """
        webView.loadHTMLString(html, baseURL: nil)
    }

    // 处理自定义引导动作 & 外部链接跳转
    func webView(
        _ webView: WKWebView,
        decidePolicyFor navigationAction: WKNavigationAction,
        decisionHandler: @escaping (WKNavigationActionPolicy) -> Void
    ) {
        if let url = navigationAction.request.url {
            if url.scheme == "gr-mac" {
                switch url.host {
                case "retry":
                    startConsoleOrBootstrap()
                case "copy-xcode":
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString("xcode-select --install", forType: .string)
                default:
                    break
                }
                decisionHandler(.cancel)
                return
            }
            if let host = url.host,
               host != "127.0.0.1" && host != "localhost" {
                NSWorkspace.shared.open(url)
                decisionHandler(.cancel)
                return
            }
        }
        decisionHandler(.allow)
    }

    func webView(
        _ webView: WKWebView,
        createWebViewWith configuration: WKWebViewConfiguration,
        for navigationAction: WKNavigationAction,
        windowFeatures: WKWindowFeatures
    ) -> WKWebView? {
        if let url = navigationAction.request.url {
            NSWorkspace.shared.open(url)
        }
        return nil
    }

    // 支持页面内 confirm() 弹窗
    func webView(
        _ webView: WKWebView,
        runJavaScriptConfirmPanelWithMessage message: String,
        initiatedByFrame frame: WKFrameInfo,
        completionHandler: @escaping (Bool) -> Void
    ) {
        let alert = NSAlert()
        alert.messageText = "GravityRemote"
        alert.informativeText = message
        alert.addButton(withTitle: "确认")
        alert.addButton(withTitle: "取消")
        completionHandler(alert.runModal() == .alertFirstButtonReturn)
    }

    @objc func reloadPage() {
        if webView.url?.host == "127.0.0.1" || webView.url?.host == "localhost" {
            webView.reload()
        } else {
            startConsoleOrBootstrap()
        }
    }

    private func setupMainMenu() {
        let mainMenu = NSMenu()

        let appItem = NSMenuItem()
        mainMenu.addItem(appItem)
        let appMenu = NSMenu()
        appMenu.addItem(withTitle: "关于 GravityRemote", action: #selector(NSApplication.orderFrontStandardAboutPanel(_:)), keyEquivalent: "")
        appMenu.addItem(NSMenuItem.separator())
        appMenu.addItem(withTitle: "刷新控制台", action: #selector(reloadPage), keyEquivalent: "r")
        appMenu.addItem(NSMenuItem.separator())
        appMenu.addItem(withTitle: "退出 GravityRemote", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")
        appItem.submenu = appMenu

        let editItem = NSMenuItem()
        mainMenu.addItem(editItem)
        let editMenu = NSMenu(title: "编辑")
        editMenu.addItem(withTitle: "剪切", action: #selector(NSText.cut(_:)), keyEquivalent: "x")
        editMenu.addItem(withTitle: "复制", action: #selector(NSText.copy(_:)), keyEquivalent: "c")
        editMenu.addItem(withTitle: "粘贴", action: #selector(NSText.paste(_:)), keyEquivalent: "v")
        editMenu.addItem(withTitle: "全选", action: #selector(NSText.selectAll(_:)), keyEquivalent: "a")
        editItem.submenu = editMenu

        NSApp.mainMenu = mainMenu
    }
}

let defaultPort = ProcessInfo.processInfo.environment["BRIDGE_PORT"] ?? "8765"
let rawURL = ProcessInfo.processInfo.environment["GRAVITY_CONSOLE_URL"]
    ?? (CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "http://127.0.0.1:\(defaultPort)")
let url = URL(string: rawURL) ?? URL(string: "http://127.0.0.1:\(defaultPort)")!

let app = NSApplication.shared
app.setActivationPolicy(.regular)
let delegate = AppDelegate(targetURL: url)
app.delegate = delegate
app.run()
