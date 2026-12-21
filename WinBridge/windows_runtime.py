"""Windows integrations shared by the Python bridge and local console."""
from __future__ import annotations

import csv
import ctypes
from ctypes import wintypes
import http.client
import ipaddress
import json
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import urllib.request
import winreg

SYSTEM = Path(os.environ["SystemRoot"]) / "System32"
PS = [str(SYSTEM / "WindowsPowerShell/v1.0/powershell.exe"), "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass"]
HIDDEN = subprocess.CREATE_NO_WINDOW
PROGRAM_DIRS = [Path(os.environ["LOCALAPPDATA"]) / "Programs",
                Path(os.environ.get("ProgramW6432", os.environ["ProgramFiles"])),
                Path(os.environ.get("ProgramFiles(x86)", os.environ["ProgramFiles"]))]


def powershell(script, timeout=6, **env):
    return subprocess.check_output(
        [*PS, "-Command", "$ErrorActionPreference='Stop'; [Console]::OutputEncoding=[Text.UTF8Encoding]::new($false); " + script],
        creationflags=HIDDEN, stderr=subprocess.DEVNULL, encoding="utf-8",
        timeout=timeout, env={**os.environ, **env}).strip()


def save_token(path: Path, token: str):
    # Apply a user-only ACL while the temporary file is still empty.
    tmp = path.with_suffix("." + secrets.token_hex(12))
    tmp.touch(exist_ok=False)
    try:
        sid = powershell("[Security.Principal.WindowsIdentity]::GetCurrent().User.Value")
        subprocess.run([str(SYSTEM / "icacls.exe"), str(tmp), "/inheritance:r", "/grant:r", f"*{sid}:F"],
                       stdout=subprocess.DEVNULL, creationflags=HIDDEN, check=True, timeout=5)
        tmp.write_text(token, encoding="utf-8")
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)


def system_proxy():
    proxies = urllib.request.getproxies()
    return proxies.get("https") or proxies.get("http") or proxies.get("all")


def proxy_info():
    enabled = bool(system_proxy())
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Internet Settings") as key:
            for value in ("ProxyEnable", "AutoConfigURL"):
                try:
                    enabled |= bool(winreg.QueryValueEx(key, value)[0])
                except OSError:
                    pass
    except OSError:
        pass
    names = {"clash-verge": "Clash Verge", "clash": "Clash", "clash-win64": "Clash",
             "clash for windows": "Clash", "v2rayn": "v2rayN", "shadowrocket": "Shadowrocket"}
    apps = set()
    try:
        lines = subprocess.check_output([str(SYSTEM / "tasklist.exe"), "/fo", "csv", "/nh"],
                                        creationflags=HIDDEN, timeout=3).decode("mbcs", "ignore")
        for row in csv.reader(lines.splitlines()):
            if row and (name := row[0].lower().removesuffix(".exe")) in names:
                apps.add(names[name])
    except (OSError, subprocess.SubprocessError):
        pass
    return enabled, sorted(apps)


def listening_ports():
    out = subprocess.check_output([str(SYSTEM / "netstat.exe"), "-ano", "-p", "tcp"],
                                  creationflags=HIDDEN, timeout=4).decode("ascii", "ignore")
    ports = {}
    for line in out.splitlines():
        fields = line.split()
        if len(fields) == 5 and fields[2] == "0.0.0.0:0" and fields[4].isdigit():
            addr, port = fields[1].rsplit(":", 1)
            if addr in ("127.0.0.1", "0.0.0.0"):
                ports[int(port)] = int(fields[-1])
    return ports


def is_language_server(pid):
    # A POSIX signal-based liveness check would terminate the process on Windows.
    kernel = ctypes.windll.kernel32
    kernel.OpenProcess.restype = wintypes.HANDLE
    handle = kernel.OpenProcess(0x1000, False, pid)
    if not handle:
        return False
    try:
        buf = ctypes.create_unicode_buffer(32768)
        size = wintypes.DWORD(len(buf))
        if kernel.QueryFullProcessImageNameW(wintypes.HANDLE(handle), 0, buf, ctypes.byref(size)):
            return Path(buf.value).name.lower() in ("language_server.exe", "language_server_windows_x64.exe", "language_server_windows_arm64.exe")
        return False
    finally:
        kernel.CloseHandle(wintypes.HANDLE(handle))


def server_candidates(directory):
    try:
        ports = listening_ports()
        files = sorted(directory.glob("*.json"), key=lambda p: p.stat().st_mtime, reverse=True)
    except (OSError, subprocess.SubprocessError):
        return
    by_pid = {}
    attempted = set()
    for path in files:
        try:
            data = json.loads(path.read_text(encoding="utf-8-sig"))
            pid, port = int(data.get("pid") or 0), int(data.get("httpPort") or 0)
            csrf = str(data.get("csrfToken") or "").strip()
            version = str(data.get("lsVersion") or "")
            pid = pid or ports.get(port)
            if pid and csrf and pid in ports.values() and is_language_server(pid):
                by_pid[pid] = csrf, version
                if ports.get(port) == pid:
                    attempted.add((port, csrf))
                    yield "127.0.0.1", port, csrf, version
        except (ValueError, TypeError, OSError, AttributeError):
            continue

    # Older IDE builds publish command-line flags instead of hub files.
    try:
        raw = powershell("""$ls = Get-CimInstance Win32_Process -Filter "Name LIKE 'language_server%.exe'"
            @($ls | Select-Object ProcessId,CommandLine) | ConvertTo-Json -Compress""")
        rows = json.loads(raw or "[]")
    except (ValueError, OSError, subprocess.SubprocessError):
        return
    for row in rows if isinstance(rows, list) else [rows]:
        pid = row["ProcessId"]
        if not is_language_server(pid):
            continue
        args = dict(re.findall(r'--(csrf_token|http_server_port|http_port|extension_server_port|https_server_port|override_ide_version)(?:=|\s+)"?([^"\s]+)', row.get("CommandLine") or ""))
        token, version = by_pid.get(pid, ("", ""))
        token = args.get("csrf_token") or token
        if not token:
            continue
        preferred = [args.get(k) for k in ("http_server_port", "http_port", "extension_server_port")]
        for port in sorted(ports, key=lambda n: preferred.index(str(n)) if str(n) in preferred else 3):
            if ports[port] == pid and str(port) != args.get("https_server_port") and (port, token) not in attempted:
                yield "127.0.0.1", port, token, version or args.get("override_ide_version", "")


def probe_rpc(host, port, token):
    conn = http.client.HTTPConnection(host, port, timeout=1.5)
    try:
        conn.request("POST", "/product.v1.ConversationService/ListConversations", b'{"pageSize":1}',
                     {"Content-Type": "application/json", "Connect-Protocol-Version": "1",
                      "x-antigravity-csrf-token": token, "x-codeium-csrf-token": token})
        resp = conn.getresponse()
        return resp.status == 200 and isinstance(json.loads(resp.read()), dict)
    except (OSError, ValueError, http.client.HTTPException):
        return False
    finally:
        conn.close()


def network_addresses():
    candidates = []
    ts = None
    try:
        data = powershell("""
        $adapters = Get-CimInstance Win32_NetworkAdapterConfiguration -Filter 'IPEnabled=True'
        foreach ($a in $adapters) {
            foreach ($ip in $a.IPAddress) {
                if ($ip -notmatch ':') { "$ip|$([bool]$a.DefaultIPGateway)|$($a.IPConnectionMetric)|$($a.Description)" }
            }
        }""")
        rows = [line.split("|", 3) for line in data.splitlines()]
    except (OSError, subprocess.SubprocessError):
        rows = []
    if not rows:
        try:
            rows = [(s, "", "0", "") for s in socket.gethostbyname_ex(socket.gethostname())[2]]
        except OSError:
            return "127.0.0.1", None
    for addr, gateway, metric, description in rows:
        ip = ipaddress.IPv4Address(addr)
        if ip in ipaddress.ip_network("100.64.0.0/10"):
            if "tailscale" in description.lower():
                ts = addr
            continue
        if (ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_unspecified
                or ip in ipaddress.ip_network("198.18.0.0/15")
                or re.search("virtual|hyper-v|wsl|vmware|vpn|tailscale|tun|tap-|wireguard|loopback|clash|zerotier|docker|mihomo", description, re.I)):
            continue
        candidates.append((gateway != "True", not ip.is_private, int(metric or 0), addr))
    return (min(candidates)[-1] if candidates else "127.0.0.1"), ts


class SleepInhibitor:
    """Only the main server thread may set and clear its execution state."""

    def __init__(self):
        self.active = False

    def start(self):
        if os.getenv("BRIDGE_DISABLE_PREVENT_SLEEP", "").lower() not in ("1", "true", "yes"):
            self.active = bool(ctypes.windll.kernel32.SetThreadExecutionState(0x80000000 | 0x00000001))
        return self.active

    def is_active(self):
        return self.active

    def stop(self):
        if self.active:
            ctypes.windll.kernel32.SetThreadExecutionState(0x80000000)
            self.active = False


def thumbnail(source, dest, size, quality):
    powershell("""
        Add-Type -AssemblyName System.Drawing
        $src = [Drawing.Image]::FromFile($env:THUMB_SOURCE)
        $scale = [Math]::Min(1.0, [double]$env:THUMB_SIZE / [Math]::Max($src.Width,$src.Height))
        $bmp = [Drawing.Bitmap]::new([Math]::Max(1,[int]($src.Width*$scale)),[Math]::Max(1,[int]($src.Height*$scale)))
        $g = [Drawing.Graphics]::FromImage($bmp)
        $g.InterpolationMode = 'HighQualityBicubic'
        $g.DrawImage($src,0,0,$bmp.Width,$bmp.Height)
        $codec = [Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object MimeType -eq 'image/jpeg'
        $params = [Drawing.Imaging.EncoderParameters]::new(1)
        $params.Param[0] = [Drawing.Imaging.EncoderParameter]::new([Drawing.Imaging.Encoder]::Quality,[long]$env:THUMB_QUALITY)
        $bmp.Save($env:THUMB_DEST,$codec,$params)
    """, THUMB_SOURCE=str(source), THUMB_DEST=str(dest), THUMB_SIZE=str(size), THUMB_QUALITY=str(quality))
