using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;

internal sealed class GravityRemoteWinApp : ApplicationContext
{
    const string Title = "GravityRemote";
    static readonly string Root = AppDomain.CurrentDomain.BaseDirectory;
    static readonly string Log = Path.Combine(Environment.GetEnvironmentVariable("BRIDGE_DATA_DIR")
        ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".gravityremote"), "bridge.log");
    static string baseUrl;
    readonly NotifyIcon tray;
    readonly System.Windows.Forms.Timer timer = new System.Windows.Forms.Timer();
    bool busy, started, showRequested;
    readonly EventWaitHandle wake, stop;

    [STAThread]
    static int Main(string[] args)
    {
        var options = new List<string>(args);
        int pos = options.IndexOf("--port");
        string raw = pos >= 0 && pos + 1 < args.Length ? args[pos + 1] : Environment.GetEnvironmentVariable("BRIDGE_PORT");
        int port;
        if (!Int32.TryParse(raw ?? "8765", out port) || port < 1 || port > 65535) return 2;
        Environment.SetEnvironmentVariable("BRIDGE_PORT", port.ToString());
        baseUrl = "http://127.0.0.1:" + port;
        string id = @"Local\GravityRemoteWin-" + port;
        bool first;
        using (var mutex = new Mutex(true, id, out first))
        using (var wake = new EventWaitHandle(false, EventResetMode.AutoReset, id + "-open"))
        using (var stop = new EventWaitHandle(false, EventResetMode.AutoReset, id + "-stop"))
        {
            if (options.Contains("--stop"))
            {
                if (!first)
                {
                    stop.Set();
                    try { if (!mutex.WaitOne(30000)) return 1; }
                    catch (AbandonedMutexException) { }
                    mutex.ReleaseMutex();
                }
                else try { Shutdown(); } catch (Exception) { return 1; }
                return 0;
            }
            if (!first)
            {
                if (!options.Contains("--silent")) wake.Set();
                return 0;
            }
            Application.EnableVisualStyles();
            using (var app = new GravityRemoteWinApp(wake, stop, !options.Contains("--silent")))
                Application.Run(app);
            mutex.ReleaseMutex();
        }
        return 0;
    }

    GravityRemoteWinApp(EventWaitHandle wake, EventWaitHandle stop, bool show)
    {
        this.wake = wake;
        this.stop = stop;
        showRequested = show;
        var menu = new ContextMenuStrip();
        menu.Items.Add("打开连接控制台", null, (s,e) => Open());
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("复制一键配对码", null, (s,e) => Copy("pairingCode"));
        menu.Items.Add("复制局域网地址", null, (s,e) => Copy("url"));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("重启后台服务", null, (s,e) => Launch(true));
        menu.Items.Add("查看运行日志", null, (s,e) => {
            try { Process.Start("notepad.exe", "\"" + Log + "\""); }
            catch (Exception ex) { Notify(ex.Message); }
        });
        menu.Items.Add("仅退出托盘", null, (s,e) => ExitThread());
        menu.Items.Add("退出并停止后台服务", null, (s,e) => Quit());
        tray = new NotifyIcon { Text = Title, Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath),
                                ContextMenuStrip = menu, Visible = true };
        tray.DoubleClick += (s,e) => Open();
        timer.Interval = 200;
        timer.Tick += (s,e) => {
            if (!busy && stop.WaitOne(0)) { Quit(); return; }
            if (wake.WaitOne(0)) showRequested = true;
            if (!busy && (!started || showRequested)) Launch(false);
        };
        timer.Start();
    }

    void Notify(string message)
    {
        tray.ShowBalloonTip(4000, Title, message, ToolTipIcon.Info);
    }

    static Dictionary<string,object> Request(string path, bool post)
    {
        var req = (HttpWebRequest)WebRequest.Create(baseUrl + "/local/api/" + path);
        req.Proxy = null;
        req.AllowAutoRedirect = false;
        req.Timeout = 12000;
        req.ReadWriteTimeout = 12000;
        req.KeepAlive = false;
        if (post)
        {
            req.Method = "POST";
            req.Headers["X-GravityRemote-Tray"] = "1";
            req.ContentLength = 0;
        }
        using (var resp = req.GetResponse())
        using (var reader = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
            return new JavaScriptSerializer().Deserialize<Dictionary<string,object>>(reader.ReadToEnd());
    }

    static bool Ready()
    {
        try {
            var data = Request("status", false);
            return (string)data["appName"] == Title && (bool)data["bridgeOnline"];
        } catch (Exception) { return false; }
    }

    static void Shutdown()
    {
        if (!Ready()) return;
        Request("shutdown", true);
        for (int i = 0; i < 30; i++)
        {
            Thread.Sleep(250);
            if (!Ready()) return;
        }
        throw new Exception("后台服务未正常停止，请查看运行日志。");
    }

    static void Bootstrap()
    {
        // The script first checks readiness, then finds a validated interpreter if needed.
        var info = new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, @"WindowsPowerShell\v1.0\powershell.exe"),
            "-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File \"" +
            Path.Combine(Root, "start_bridge.ps1") + "\" -Background");
        info.WorkingDirectory = Root;
        info.UseShellExecute = false;
        info.CreateNoWindow = true;
        using (var p = Process.Start(info))
        {
            if (!p.WaitForExit(60000) || p.ExitCode != 0 || !Ready())
                throw new Exception("启动失败，请检查 Python 3.10+、端口和日志 " + Log);
        }
    }

    static void Browser()
    {
        string url = baseUrl + "/console";
        foreach (string suffix in new [] { @"Microsoft\Edge\Application\msedge.exe", @"Google\Chrome\Application\chrome.exe" })
        foreach (string env in new [] { "ProgramW6432", "ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA" })
        {
            string folder = Environment.GetEnvironmentVariable(env);
            if (String.IsNullOrEmpty(folder)) continue;
            string path = Path.Combine(folder, suffix);
            if (!File.Exists(path)) continue;
            try { Process.Start(path, "--app=" + url + " --window-size=1080,840"); return; }
            catch (System.ComponentModel.Win32Exception) { }
        }
        Process.Start(url);
    }

    void Open() { showRequested = true; }

    async void Launch(bool restart)
    {
        if (busy) return;
        bool checkExisting = started && !restart;
        started = busy = true;
        try {
            await Task.Run(() => {
                if (checkExisting && Ready()) return;
                if (restart) Shutdown();
                Bootstrap();
            });
            if (showRequested) Browser();
            if (restart) Notify("后台服务已重启");
        } catch (Exception ex) { Notify(ex.Message); }
        finally { busy = showRequested = false; }
    }

    async void Copy(string key)
    {
        try {
            var data = await Task.Run(() => Request("status", false));
            Clipboard.SetText((string)((Dictionary<string,object>)data["lan"])[key]);
            Notify(key == "url" ? "已复制局域网地址" : "已复制配对码，请妥善保管。");
        } catch (Exception ex) { Notify(ex.Message); }
    }

    async void Quit()
    {
        if (busy) { stop.Set(); return; }
        busy = true;
        try { await Task.Run((Action)Shutdown); ExitThread(); }
        catch (Exception ex) { busy = false; Notify(ex.Message); }
    }

    protected override void ExitThreadCore()
    {
        timer.Stop();
        tray.Visible = false;
        tray.Dispose();
        timer.Dispose();
        base.ExitThreadCore();
    }
}
