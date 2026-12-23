"""Live, read-only Antigravity smoke test. Uses isolated bridge state."""
import http.client
import json
import os
from pathlib import Path
import socket
import struct
import subprocess
import sys
import tempfile
import time
import urllib.parse

from unittest.mock import patch

if __package__:
    from . import mdns, console_backend as console
else:
    import mdns
    import console_backend as console

ROOT = Path(__file__).resolve().parent.parent
PORT = int(os.getenv("BRIDGE_TEST_PORT", "18765"))
STATUS = "/local/api/status"


def request(path, headers=None, body=None, expected=200, host="127.0.0.1"):
    c = http.client.HTTPConnection(host, PORT, timeout=20)
    try:
        c.request("GET" if body is None else "POST", path, body, headers or {})
        resp = c.getresponse()
        data = resp.read()
        assert resp.status == expected, (path.split("?")[0], resp.status, expected)
        print(resp.status, path.split("?")[0], len(data))
        return json.loads(data) if resp.getheader("Content-Type", "").startswith("application/json") else data
    finally:
        c.close()


def discover(ip):
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.bind((ip, 0))
        sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(ip))
        sock.settimeout(2)
        query = struct.pack("!6H", 123, 0, 1, 0, 0, 0) + mdns.name(mdns.SERVICE) + struct.pack("!HH", 12, 1)
        for _ in range(3):
            sock.sendto(query, mdns.GROUP)
            try:
                data, _ = sock.recvfrom(9000)
                if (mdns.name(mdns.SERVICE) in data and ("lan="+ip).encode() in data
                        and struct.pack("!HHH", 0, 0, PORT) in data):
                    print("mDNS PTR/SRV/TXT OK")
                    return
            except TimeoutError:
                pass
        raise AssertionError("No mDNS reply")


def funnel_test():
    """No network or Tailscale configuration changes."""
    other = {"Handlers": {"/": {"Proxy": "http://127.0.0.1:9000"}}}
    ours = {"Handlers": {"/": {"Proxy": f"http://127.0.0.1:{PORT}"}}}
    config = {"Web": {"host:443": other}, "AllowFunnel": {"host:443": True}}
    commands = []

    def output(args, **kwargs):
        if args[1] == "status":
            return json.dumps({"BackendState": "Running", "Self": {"DNSName": "host."}})
        return json.dumps(config)

    def run(args, **kwargs):
        commands.append(args[1:])
        if "--bg" in args:
            config["Web"]["host:10000"] = ours
            config["AllowFunnel"]["host:10000"] = True
        return subprocess.CompletedProcess(args, 0, "", "")

    with (tempfile.TemporaryDirectory() as tmp,
          patch.object(console, "_find_tailscale_bin", return_value="tailscale.exe"),
          patch.object(console, "local_apps", return_value=(False, [])),
          patch.object(console.win, "listening_ports", return_value={8443: 123}),
          patch.object(subprocess, "check_output", side_effect=output),
          patch.object(subprocess, "run", side_effect=run)):
        url_file = Path(tmp) / "public_url"
        ok, payload = console.enable_tailscale_funnel(PORT, url_file)
        assert ok and payload["url"] == "https://host:10000"
        assert console.disable_tailscale_funnel(PORT, url_file)[0]
        assert commands == [["funnel", "--bg", "--https=10000", str(PORT)], ["funnel", "--https=10000", "off"]]
        config["Web"]["host:10000"] = other
        ok, payload = console.enable_tailscale_funnel(PORT, url_file)
        assert not ok and payload["error"] == "ports_full" and len(commands) == 2
    print("Simulated Funnel conflict and shutdown tests OK")


def smoke():
    with tempfile.TemporaryDirectory(prefix="WinBridge-") as folder:
        env = dict(os.environ, BRIDGE_DATA_DIR=folder, BRIDGE_PORT=str(PORT), BRIDGE_WORKSPACE=str(ROOT),
                   BRIDGE_DISABLE_TITLE_TRANSLATION="1", BRIDGE_HOST="0.0.0.0")
        for key in list(env):
            if key.startswith("ANTIGRAVITY_") or key in ("BRIDGE_TOKEN", "BRIDGE_PUBLIC_URL"):
                del env[key]
        proc = subprocess.Popen([sys.executable, "-u", "WinBridge/antigravity_bridge.py"], cwd=ROOT, env=env)
        try:
            for _ in range(80):
                assert proc.poll() is None
                try:
                    status = request(STATUS)
                    break
                except ConnectionRefusedError:
                    time.sleep(0.2)
            else:
                raise AssertionError("Startup timeout")
            ag, lan = status["antigravity"], status["lan"]
            print(ag, lan["ip"], "sleep", status["preventSleepActive"], "bridge", status["bridgeOnline"])
            assert ag["online"] and ag["version"] and ag["appInstalled"]
            assert status["bridgeOnline"] and status["preventSleepActive"]
            assert "<svg" in lan["qrSvg"] and lan["pairingCode"].startswith("gravityremote://pair?")
            for key in ("X-Forwarded-For", "Tailscale-User-Login", "Cf-Connecting-Ip", "Forwarded", "X-Forwarded-Proto"):
                request(STATUS, {key: "1.2.3.4"}, expected=403)
            request(STATUS, {"Host": "outside.example"}, expected=403)
            request(STATUS, {"Origin": "https://outside.example"}, "{}", 403)
            request(STATUS, expected=403, host=lan["ip"])
            assert b"<!DOCTYPE html>" in request("/")
            for route in ("/console", "/app.js", "/app.css", "/assets/logo.png"):
                assert request(route)
            request("/health", expected=401)
            auth = {"Authorization": "Bearer " + lan["token"]}
            assert request("/health", auth)["languageServerConnected"]
            request("/api/v1/push/config", expected=401)
            request("/api/v1/push/register", body="{}", expected=401)
            request("/api/v1/push/test", body="{}", expected=401)
            config = request("/api/v1/push/config", auth)
            assert config["registeredDevices"] == 0
            registration = dict(token="fixture", packageName="com.gravityremote.app.md3",
                                deviceId="test", deviceName="test", enabled=True)
            assert request("/api/v1/push/register", auth, json.dumps(registration))["registeredDevices"] == 1
            registration["enabled"] = False
            assert request("/api/v1/push/register", auth, json.dumps(registration))["registeredDevices"] == 0
            assert request("/api/v1/push/test", auth, "{}")["sent"] == 0
            assert request("/api/v1/studio", auth)["antigravityOnline"]
            overview = request("/api/v1/studio/overview", auth)
            print("Studio", overview.get("runningConversations"), "running, quota groups", len(overview.get("quotaGroups", [])))
            request("/api/v1/models", auth)
            request("/api/v1/files/preview?uri="+urllib.parse.quote((Path(folder)/"bridge_token").as_uri()), auth, expected=403)
            result = request("/product.v1.ConversationService/ListConversations", auth, '{"pageSize":100}')
            print("Live conversations", len(result.get("conversations", [])))
            assert "conversations" in result
            request("/api/v1/projects", auth)
            request("/api/v1/fs/browse?path="+urllib.parse.quote(ROOT.as_uri()), auth)
            request("/api/v1/files/preview?uri="+urllib.parse.quote((ROOT/"README.md").as_uri()+"#L1-L4"), auth)
            image = request("/api/v1/media?maxDim=96&uri="+urllib.parse.quote((ROOT/"WinBridge/web/assets/logo.png").as_uri()), auth)
            assert image[:2] == b"\xff\xd8"
            discover(lan["ip"])
            assert request(STATUS)["lan"]["bonjourActive"]
            assert request("/local/api/test-remote", body=json.dumps({"url":f"http://127.0.0.1:{PORT}"}))["ok"]
            request("/local/api/public-url", body='{"url":"https://example.org"}')
            assert request(STATUS)["remote"]["effectivePublicUrl"] == "https://example.org"
            request("/local/api/public-url", body="{}")
            assert request("/local/api/token/rotate", body="{}")["token"] != lan["token"]
            request("/health", auth, expected=401)
            request("/local/api/shutdown", {"X-GravityRemote-Tray": "1"}, "{}")
            assert proc.wait(timeout=10) == 0
            print("PASS: clean shutdown")
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait(timeout=10)


if __name__ == "__main__":
    funnel_test()
    smoke()
