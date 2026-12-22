"""Firebase HTTP v1 delivery shared by both desktop bridges."""
from __future__ import annotations

import base64
from collections import deque
import json
import logging
import os
from pathlib import Path
import queue
import re
import socket
import subprocess
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

TOKEN_URI = "https://oauth2.googleapis.com/token"
SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
PACKAGES = {"com.gravityremote.app", "com.gravityremote.app.md3"}
SENSITIVE = re.compile(
    r"(?i)password|passwd|secret|token|authorization|bearer\s|api[ _-]?key|private[ _-]?key|"
    r"密码|密钥|验证码|口令|sk-[\w-]{12,}|[A-Za-z0-9_+/=-]{32,}")


def _read(path):
    try:
        value = json.loads(path.read_text(encoding="utf-8-sig"))
        return value if isinstance(value, dict) else {}
    except (OSError, ValueError):
        return {}


def _client_config(raw):
    info = raw.get("project_info") or {}
    apps = {}
    key = ""
    for client in raw.get("client", []):
        ci = client.get("client_info") or {}
        package = ci.get("android_client_info", {}).get("package_name")
        if package in PACKAGES and ci.get("mobilesdk_app_id"):
            apps[package] = ci["mobilesdk_app_id"]
            for entry in client.get("api_key", []):
                key = key or entry.get("current_key")
    if key and apps and info.get("project_id") and info.get("project_number"):
        return dict(projectId=info["project_id"], projectNumber=str(info["project_number"]),
                    apiKey=key, appIds=apps)


def _b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=")


def _sign(key, data):
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import padding
    except ImportError:
        # Never put key material in argv. NamedTemporaryFile uses mode 0600.
        with tempfile.NamedTemporaryFile() as pem:
            pem.write(key)
            pem.flush()
            return subprocess.run(["openssl", "dgst", "-sha256", "-sign", pem.name],
                                  input=data, capture_output=True, check=True, timeout=10).stdout
    return serialization.load_pem_private_key(key, password=None).sign(
        data, padding.PKCS1v15(), hashes.SHA256())


def _post(url, body, headers):
    proxies = urllib.request.getproxies()
    proxy = (os.getenv("HTTPS_PROXY") or os.getenv("HTTP_PROXY") or proxies.get("https")
             or proxies.get("http") or proxies.get("all"))
    if not proxy and os.name == "nt":
        registry = urllib.request.getproxies_registry()
        proxy = registry.get("https") or registry.get("http")
    for route in ([{"https": proxy}, {}] if proxy else [{}]):
        opener = urllib.request.build_opener(urllib.request.ProxyHandler(route))
        try:
            request = urllib.request.Request(url, data=body, headers=headers)
            with opener.open(request, timeout=10) as response:
                return json.load(response)
        except urllib.error.HTTPError:
            raise
        except OSError:
            if not route:
                raise


class FcmPushManager:
    def __init__(self, data_dir: Path, preview=None):
        folder = data_dir / "fcm"
        explicit = os.getenv("BRIDGE_FCM_SERVICE_ACCOUNT")
        account = Path(explicit) if explicit else folder / "firebase-service-account.json"
        self.account = {}
        for path in [account] + ([] if explicit else sorted(folder.glob("*.json"))):
            candidate = _read(path)
            if candidate.get("type") == "service_account":
                self.account = candidate
                break
        self.project = self.account.get("project_id", "")
        try:
            self.client = _client_config(_read(Path(os.getenv("BRIDGE_FCM_GOOGLE_SERVICES")
                                                    or folder / "google-services.json")))
        except (TypeError, AttributeError):
            self.client = None
        if self.client and self.project and self.client["projectId"] != self.project:
            self.client = None
        self.configured = bool(self.project and self.account.get("client_email")
                               and self.account.get("private_key")
                               and self.account.get("token_uri", TOKEN_URI) == TOKEN_URI)
        self.path = data_dir / "fcm_devices.json"
        self.devices = _read(self.path)
        self.lock = threading.Lock()
        self.oauth_lock = threading.Lock()
        self._access = ""
        self._expires = 0
        self._previous = None
        self._recent = deque(maxlen=512)
        self._queue = queue.Queue(maxsize=256)
        self._preview = preview
        if self.configured and preview:
            threading.Thread(target=self._worker, daemon=True, name="FcmDelivery").start()

    def config(self):
        with self.lock:
            return dict(ok=True, fcmConfigured=self.configured, projectId=self.project,
                        clientConfig=self.client, registeredDevices=len(self.devices))

    def _save(self, devices):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        fp = tempfile.NamedTemporaryFile(dir=self.path.parent, delete=False)
        tmp = Path(fp.name)
        try:
            with fp:
                fp.write(json.dumps(devices).encode())
            tmp.replace(self.path)
            self.devices = devices
        finally:
            tmp.unlink(missing_ok=True)

    def register(self, data):
        token, package, device, name = (data.get(k, "") for k in
                                        ("token", "packageName", "deviceId", "deviceName"))
        enabled = data.get("enabled", True)
        if (not all(isinstance(v, str) and len(v) <= 4096 for v in (token, package, device, name))
                or not isinstance(enabled, bool) or not token.strip() or package not in PACKAGES):
            return {"ok": False, "message": "无效的设备信息"}
        with self.lock:
            devices = {k: v for k, v in self.devices.items() if k != token and not (
                device and v.get("deviceId") == device and v.get("packageName") == package)}
            if enabled:
                devices[token] = dict(packageName=package, deviceId=device, deviceName=name)
            if devices != self.devices:
                self._save(devices)
            return dict(ok=True, registeredDevices=len(devices))

    def access_token(self):
        with self.oauth_lock:
            if self._access and time.time() < self._expires - 120:
                return self._access
            now = int(time.time())
            claims = dict(iss=self.account["client_email"], scope=SCOPE, aud=TOKEN_URI,
                          iat=now, exp=now + 3600)
            data = _b64(b'{"alg":"RS256","typ":"JWT"}') + b"." + _b64(json.dumps(claims).encode())
            assertion = data + b"." + _b64(_sign(self.account["private_key"].encode(), data))
            body = urllib.parse.urlencode(dict(grant_type="urn:ietf:params:oauth:grant-type:jwt-bearer",
                                               assertion=assertion)).encode()
            result = _post(TOKEN_URI, body, {"Content-Type": "application/x-www-form-urlencoded"})
            self._access = result["access_token"]
            self._expires = now + int(result.get("expires_in", 3600))
            return self._access

    def _send(self, token, data):
        message = dict(token=token, data=data, android=dict(priority="HIGH", ttl="86400s"))
        url = f"https://fcm.googleapis.com/v1/projects/{self.project}/messages:send"
        for attempt in range(3):
            auth = self.access_token()
            try:
                _post(url, json.dumps({"message": message}, ensure_ascii=False).encode(),
                      {"Content-Type": "application/json", "Authorization": "Bearer " + auth})
                return True
            except urllib.error.HTTPError as exc:
                if exc.code == 404 or b"UNREGISTERED" in exc.read():
                    with self.lock:
                        if token in self.devices:
                            self._save({k: v for k, v in self.devices.items() if k != token})
                    return False
                if exc.code == 401 and not attempt:
                    with self.oauth_lock:
                        if auth == self._access:
                            self._expires = 0
                elif exc.code >= 500 and attempt < 2:
                    time.sleep(2 ** attempt)
                else:
                    raise
        return False

    def deliver(self, data, token=None):
        if not self.configured:
            return dict(ok=False, sent=0, message="未配置 FCM")
        with self.lock:
            targets = [token] if token else list(self.devices)
        sent = 0
        for target in targets:
            try:
                sent += int(self._send(target, dict(data, hostName=socket.gethostname())))
            except Exception as exc:
                logging.warning("FCM delivery failed (%s, %s)", type(exc).__name__,
                                getattr(exc, "code", "unknown"))
        return dict(ok=sent > 0, sent=sent, message=f"已发送至 {sent} 台设备" if sent else "推送未送达")

    def test(self, data):
        token = data.get("token")
        if token is not None and (not isinstance(token, str) or not token.strip() or len(token) > 4096):
            return dict(ok=False, sent=0, message="无效的令牌")
        return self.deliver(dict(type="task_test", conversationId="", eventKey=uuid.uuid4().hex,
                                 title="🔔 推送测试成功 · GravityRemote",
                                 body="FCM 远程唤醒与任务通知链路已接通。"), token)

    def observe(self, snapshots, conversations=None):
        # Only the Studio poll thread writes these maps. Never infer idle from absence.
        previous = self._previous
        self._previous = {}
        rows = dict(snapshots)
        # ListConversations can expose a running task before its trajectory exists.
        # Accept an explicit idle response for such a task, even if it never got a trajectory.
        for cid, conv in (conversations or {}).items():
            annotations = conv.get("annotations") or {}
            if annotations.get("archived"):
                rows.pop(cid, None)
            elif cid not in rows and previous and previous.get(cid) == "running":
                state = conv.get("state") or {}
                if state.get("runState") == "RUN_STATE_IDLE":
                    rows[cid] = dict(activityMode=state.get("activityMode") or "idle",
                                     needsDecision=state.get("needsDecision"),
                                     title=annotations.get("title"), updatedAt=state.get("updateTime"))
        for cid, row in rows.items():
            if row.get("archived"):
                continue
            mode = "waiting" if row.get("needsDecision") else row.get("activityMode")
            self._previous[cid] = mode
            if previous is None or not self.configured or not self.devices:
                continue
            old = previous.get(cid)
            if mode == "waiting" and old != "waiting":
                kind = "task_decision"
            elif old == "running" and mode == "idle":
                kind = "task_completed"
            else:
                continue
            epoch = row.get("updatedAt") or row.get("lastModifiedSec") or time.time_ns()
            key = f"{cid}:{kind}:{epoch}"
            if key not in self._recent:
                try:
                    self._queue.put_nowait((cid, kind, key, row))
                    self._recent.append(key)
                except queue.Full:
                    logging.warning("FCM delivery queue full")

    def _event(self, cid, kind, key, row):
        decision = kind == "task_decision"
        title = row.get("title") or "会话"
        if SENSITIVE.search(title):
            title = "会话"
        prefix = "💬 等待你的决策" if decision else "✅ 任务已完成"
        body = row.get("decisionSummary") if decision else self._preview(cid)
        reply = "" if decision or not body or SENSITIVE.search(body) else " ".join(body.split())[:160]
        if not body or SENSITIVE.search(body) or (decision and body == "等待你的决策"):
            body = "请打开会话查看并确认选项。" if decision else "任务已执行完成，点按查看结果。"
        data = dict(type=kind, conversationId=cid, eventKey=key,
                    title=f"{prefix} · {title[:80]}", body=" ".join(body.split())[:80])
        if not decision:
            data.update(taskTitle=title[:80], replyPreview=reply)
        return data

    def _worker(self):
        while True:
            event = self._queue.get()
            try:
                self.deliver(self._event(*event))
            except Exception as exc:
                logging.warning("FCM event failed (%s)", type(exc).__name__)
            finally:
                self._queue.task_done()
