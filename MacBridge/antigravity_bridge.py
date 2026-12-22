#!/usr/bin/env python3
"""
GravityRemote Mac Companion Bridge
基于官方 Connect-RPC (ConversationService & LanguageServerService)
与官方本地接口，为 iOS / watchOS / Android 客户端提供极低延迟的 Studio 看台聚合、
真实配额/模型同步、Bonjour 自动发现与 SSE 流式转发。
"""

from __future__ import annotations

import asyncio
import atexit
import base64
import collections
import copy
import datetime
import difflib
import gzip
import hashlib
import hmac
import http.client
import ipaddress
import json
import mimetypes
import os
import queue
import re
import secrets
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

# Both launch scripts execute this file directly, outside a Python package.
if not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from fcm_push import FcmPushManager

HOST = os.environ.get("BRIDGE_HOST", "0.0.0.0")
PORT = int(os.environ.get("BRIDGE_PORT", "8765"))
ENV_LS_ADDRESS = os.environ.get("ANTIGRAVITY_LS_ADDRESS", "").strip()
ENV_LS_CSRF = os.environ.get("ANTIGRAVITY_CSRF_TOKEN", "").strip()
APP_DATA_DIR = Path(os.environ.get("ANTIGRAVITY_APP_DATA_DIR", str(Path.home() / ".gemini/antigravity")))
BRAIN_DIR = APP_DATA_DIR / "brain"
DAEMON_DIR = APP_DATA_DIR / "daemon"
PROJECTS_CONFIG_DIR = Path.home() / ".gemini/config/projects"
APP_STORAGE_CANDIDATES = (
    Path.home() / "Library/Application Support/Antigravity/app_storage.json",
    Path.home() / ".gemini/config/app_storage.json",
    APP_DATA_DIR / "app_storage.json",
)
GLOBAL_PROJECT_ID = "outside-of-project"
WORKSPACE_DIR = os.environ.get("BRIDGE_WORKSPACE", os.getcwd())
DATA_DIR = Path(os.environ.get("BRIDGE_DATA_DIR", str(Path.home() / ".gravityremote")))
DATA_DIR.mkdir(parents=True, exist_ok=True)
THUMB_CACHE_DIR = DATA_DIR / "thumb_cache"
STORE_FILE = DATA_DIR / "conversations.json"
STUDIO_CACHE_FILE = DATA_DIR / "studio_usage_cache.json"
TITLE_TRANSLATION_CACHE_FILE = DATA_DIR / "title_translations.json"
VIEWED_STATE_FILE = DATA_DIR / "viewed_state.json"
TOKEN_FILE = DATA_DIR / "bridge_token"
PUBLIC_URL_FILE = DATA_DIR / "public_url"
MAX_JSON_BODY_BYTES = 28 * 1024 * 1024
MAX_MEDIA_FILE_BYTES = 20 * 1024 * 1024
MAX_THUMB_CACHE_FILES = 200
MAX_THUMB_CACHE_BYTES = 50 * 1024 * 1024

_CONV_ID_RE = re.compile(r"^[A-Za-z0-9_-]{4,80}$")


def _is_valid_conv_id(conv_id: str) -> bool:
    return bool(conv_id and _CONV_ID_RE.fullmatch(conv_id.strip()))


def _safe_mtime(p: Path) -> float:
    try:
        return p.stat().st_mtime
    except OSError:
        return 0.0


def _safe_is_dir(p: Path) -> bool:
    try:
        return p.is_dir()
    except OSError:
        return False


def _safe_brain_subpath(conv_id: str, *parts: str) -> Path | None:
    if not _is_valid_conv_id(conv_id):
        return None
    try:
        brain_root = BRAIN_DIR.resolve()
        candidate = (brain_root / conv_id.strip()).joinpath(*parts).resolve()
        if not candidate.is_relative_to(brain_root):
            return None
        return candidate
    except Exception:
        return None


def _extract_conv_route_id(path: str, suffix: str) -> tuple[bool, str | None]:
    """匹配 /api/v1/conversations/<conv_id>/<suffix>，返回 (是否命中该路由形态, 合法 conv_id 或 None)。"""
    prefix = "/api/v1/conversations/"
    tail = f"/{suffix}"
    if not (path.startswith(prefix) and path.endswith(tail)):
        return False, None
    mid = path[len(prefix) : -len(tail)]
    decoded = urllib.parse.unquote(mid)
    if "/" in mid or "/" in decoded or "\\" in decoded or not _is_valid_conv_id(decoded):
        return True, None
    return True, decoded.strip()


def load_or_create_token() -> str:
    env_token = os.environ.get("BRIDGE_TOKEN", "").strip()
    if env_token:
        return env_token
    if TOKEN_FILE.exists():
        saved = TOKEN_FILE.read_text(encoding="utf-8").strip()
        if saved:
            return saved
    generated = secrets.token_urlsafe(24)
    TOKEN_FILE.write_text(generated, encoding="utf-8")
    os.chmod(TOKEN_FILE, 0o600)
    return generated


_TOKEN_LOCK = threading.Lock()
TOKEN = load_or_create_token()


def get_current_token() -> str:
    with _TOKEN_LOCK:
        return TOKEN


def rotate_bridge_token() -> str:
    global TOKEN
    new_tok = secrets.token_urlsafe(24)
    TOKEN_FILE.write_text(new_tok, encoding="utf-8")
    os.chmod(TOKEN_FILE, 0o600)
    with _TOKEN_LOCK:
        TOKEN = new_tok
    return new_tok


def _get_showcase_ids() -> set[str]:
    raw = os.environ.get("GRAVITY_SHOWCASE_IDS", "").strip()
    if not raw:
        return set()
    return {item.strip() for item in raw.split(",") if item.strip()}


try:
    import console_backend as CONSOLE_BACKEND  # type: ignore
except Exception:
    CONSOLE_BACKEND = None

try:
    from google.antigravity import Agent, CapabilitiesConfig, LocalAgentConfig  # type: ignore

    SDK_AVAILABLE = True
except Exception:
    SDK_AVAILABLE = False


def utc_now() -> datetime.datetime:
    return datetime.datetime.now(datetime.timezone.utc)


def utc_now_iso() -> str:
    return utc_now().isoformat().replace("+00:00", "Z")


def to_int(val: Any) -> int:
    if val is None or isinstance(val, bool):
        return 0
    if isinstance(val, int):
        return val
    if isinstance(val, float):
        return int(val) if val == val else 0
    if isinstance(val, str):
        s = val.strip()
        if not s:
            return 0
        try:
            return int(float(s))
        except Exception:
            return 0
    return 0


def to_float(val: Any) -> float | None:
    if val is None or isinstance(val, bool):
        return None
    try:
        f = float(val)
        return f if f == f else None
    except Exception:
        return None


def parse_iso_time(raw: Any) -> datetime.datetime | None:
    if not raw:
        return None
    if isinstance(raw, (int, float)):
        sec = float(raw)
        if sec > 1e11:
            sec /= 1000.0
        if sec <= 0:
            return None
        try:
            return datetime.datetime.fromtimestamp(sec, tz=datetime.timezone.utc)
        except Exception:
            return None
    if isinstance(raw, dict) and "seconds" in raw:
        sec = to_int(raw.get("seconds"))
        nanos = to_int(raw.get("nanos"))
        if sec > 0:
            return datetime.datetime.fromtimestamp(sec + nanos / 1e9, tz=datetime.timezone.utc)
        return None
    if isinstance(raw, str):
        try:
            cleaned = raw.strip().replace("Z", "+00:00")
            return datetime.datetime.fromisoformat(cleaned)
        except Exception:
            return None
    return None


def ts_to_ms(raw: Any) -> int:
    dt = parse_iso_time(raw)
    if dt:
        return int(dt.timestamp() * 1000)
    return 0


def ts_to_sec(raw: Any) -> int:
    ms = ts_to_ms(raw)
    return ms // 1000 if ms > 0 else 0


def local_day_key(ms: int) -> str:
    dt = datetime.datetime.fromtimestamp(ms / 1000.0, tz=datetime.timezone.utc).astimezone()
    return dt.date().isoformat()


def local_hour(ms: int) -> int:
    dt = datetime.datetime.fromtimestamp(ms / 1000.0, tz=datetime.timezone.utc).astimezone()
    return dt.hour


def format_home_hour_zh(hour: int) -> str:
    h = hour % 24
    h12 = h % 12 or 12
    period = "下午" if h >= 12 else "上午"
    return f"{period} {h12} 点"


def eq_id(a: str | None, b: str | None) -> bool:
    return bool(a and b and a.strip().lower() == b.strip().lower())


def fix_rec(cid: str, rec: dict[str, Any]) -> dict[str, Any]:
    """复刻 usage-core / home-studio-panel 的自引用毒化修复"""
    if not isinstance(rec, dict):
        return rec
    s = cid or rec.get("cascadeId") or ""
    sp = eq_id(rec.get("parentId"), s)
    sr = eq_id(rec.get("rootId"), s)
    sc = eq_id(rec.get("rootConversationId"), s)
    if not sp and not sr and not sc:
        return rec
    out = dict(rec)
    if sp:
        out["parentId"] = ""
    if sr:
        out.pop("rootId", None)
    if sc:
        out.pop("rootConversationId", None)
    if not out.get("parentId"):
        out["subagent"] = False
    return out


def normalize_workspace_label(raw_uri_or_path: str | None) -> str:
    s = str(raw_uri_or_path or "").strip()
    if not s:
        return ""
    if s.lower().startswith("file://"):
        s = s[7:]
    try:
        s = urllib.parse.unquote(s)
    except Exception:
        pass
    parts = [p for p in re.split(r"[\\/]+", s.rstrip("/\\")) if p]
    return parts[-1] if parts else ""


def extract_workspace_id(summary: dict[str, Any] | None) -> str:
    if not isinstance(summary, dict):
        return ""
    ws_direct = summary.get("workspace")
    if isinstance(ws_direct, str) and ws_direct.strip():
        return normalize_workspace_label(ws_direct)
    tm = summary.get("trajectoryMetadata") or {}
    ws_list = summary.get("workspaces") or tm.get("workspaces") or []
    first = ws_list[0] if isinstance(ws_list, list) and ws_list else None
    cand = ""
    if isinstance(first, dict):
        cand = (
            first.get("workspaceFolderAbsoluteUri")
            or first.get("gitRootAbsoluteUri")
            or first.get("uri")
            or first.get("path")
            or ""
        )
    elif isinstance(first, str):
        cand = first
    if not cand:
        cand = (
            summary.get("workspaceUri")
            or summary.get("workspacePath")
            or tm.get("workspaceUri")
            or ""
        )
    if not cand and isinstance(tm.get("workspaceUris"), list) and tm["workspaceUris"]:
        cand = tm["workspaceUris"][0]
    return normalize_workspace_label(str(cand))


def detect_model_camp(model_name: str) -> str:
    s = (model_name or "").lower()
    if any(k in s for k in ("gemini", "palm", "bard", "neon", "carbon", "argon", "hydrogen", "helium", "orchestrator", "flash")):
        return "gemini"
    if any(k in s for k in ("claude", "anthropic", "opus", "sonnet", "haiku")):
        return "claude"
    if any(k in s for k in ("gpt", "openai", "codex", "chatgpt")) or re.search(r"\bo[134](?:-|\b)", s):
        return "gpt"
    if "deepseek" in s:
        return "deepseek"
    return "other"


EFFORT_SUFFIX_RE = re.compile(r"\s*\((?:Low|Medium|High|XHigh|Extra(?:\s+High)?|Minimal|Off|Max)\)\s*$", re.I)


def strip_effort_paren(label: str) -> str:
    if not label:
        return ""
    if label.lower().startswith("orchestrator"):
        return label.strip()
    return EFFORT_SUFFIX_RE.sub("", label).strip()


HELIUM_ID = "gemini-4-helium"
HELIUM_TITLE = "Gemini 4 Helium"


def _helium_id(raw: str) -> str | None:
    # Desktop uses gemini-helium-<effort>, Android uses gemini-4-helium-<effort>.
    key = re.sub(r"[ _()-]+", "-", raw.strip().lower()).strip("-")
    match = re.fullmatch(r"(?:gemini-)?(?:4-)?helium(?:-(low|medium|high|xhigh|extra))?", key)
    if not match:
        return None
    effort = match.group(1)
    if effort == "extra":
        effort = "xhigh"
    return f"{HELIUM_ID}-{effort}" if effort else HELIUM_ID


def pretty_model_name(raw: str) -> str:
    if not raw:
        return "Gemini"
    if raw.startswith("MODEL_PLACEHOLDER_"):
        return raw
    low = raw.lower()
    if _helium_id(low):
        return HELIUM_TITLE
    if low == "gemini-pro-orchestrator-neon":
        return "Orchestrator (Neon)"
    if low == "gemini-pro-orchestrator":
        return "Orchestrator (Carbon)"
    if low == "gemini-pro-orchestrator-argon":
        return "Orchestrator (Argon)"
    m_orch = re.match(r"^(?:gemini-pro-)?orchestrator(?:-(neon|carbon|argon))?-(?:low|medium|high|xhigh)$", low)
    if m_orch:
        p = (m_orch.group(1) or "carbon").capitalize()
        return f"Orchestrator ({p})"
    if low == "gpt-oss-120b-medium" or "gpt_oss_120b" in low:
        return "GPT-OSS 120B"
    cleaned = re.sub(r"-(?:low|medium|high|xhigh|extra|max|minimal|off)$", "", low)
    if cleaned == "gemini-4-neon":
        return "Gemini 4 Neon"
    if cleaned == "gemini-4-carbon":
        return "Gemini 4 Carbon"
    if cleaned == "gemini-4-argon":
        return "Gemini 4 Argon"
    if cleaned == "gemini-4-hydrogen":
        return "Gemini 4 Hydrogen"
    if cleaned == "gemini-3.8-flash":
        return "Gemini 3.8 Flash"
    if cleaned.startswith("claude-opus-5-5"):
        return "Claude Opus 5.5"
    if cleaned.startswith("claude-sonnet-5-5"):
        return "Claude Sonnet 5.5"
    parts = raw.replace("_", "-").split("-")
    mapping = {
        "gemini": "Gemini",
        "neon": "Neon",
        "carbon": "Carbon",
        "argon": "Argon",
        "hydrogen": "Hydrogen",
        "helium": "Helium",
        "claude": "Claude",
        "opus": "Opus",
        "sonnet": "Sonnet",
        "pro": "Pro",
        "flash": "Flash",
        "lite": "Lite",
        "high": "High",
        "xhigh": "XHigh",
        "medium": "Medium",
        "low": "Low",
    }
    return " ".join(mapping.get(p.lower(), p.capitalize()) for p in parts if p)


def pretty_tool_category(name: str) -> str:
    n = (name or "").lower()
    if n in ("run_command", "manage_task"):
        return "终端命令"
    if n in ("write_file", "edit_file"):
        return "代码编写"
    if n in ("read_file", "grep_search", "find_by_name", "list_dir"):
        return "代码阅读"
    if n in ("search_web", "read_url_content"):
        return "联网检索"
    if n in ("invoke_subagent", "send_message"):
        return "子代理协作"
    if n in ("ask_question", "update_steps", "update_focus"):
        return "进度协同"
    return name or "工具调用"


# 复刻 usage-core.js 65 本名著表（按 token 升序）
HOME_BOOKS: list[tuple[int, str]] = [
    (7607, "《道德经》"),
    (7778, "《黄色壁纸》"),
    (27557, "《变形记》"),
    (34713, "《化身博士》"),
    (37248, "《爱丽丝漫游奇境》"),
    (39000, "《动物农场》"),
    (40306, "《圣诞颂歌》"),
    (42383, "《野性的呼唤》"),
    (42817, "《时间机器》"),
    (51004, "《绿野仙踪》"),
    (52163, "《黑暗之心》"),
    (53930, "《浮士德》"),
    (57484, "《螺丝在拧紧》"),
    (60707, "《伊索寓言》"),
    (63821, "《彼得·潘》"),
    (65763, "《了不起的盖茨比》"),
    (66670, "《君主论》"),
    (68163, "《隐形人》"),
    (73931, "《安徒生童话》"),
    (80168, "《世界大战》"),
    (89836, "《善恶的彼岸》"),
    (96418, "《白牙》"),
    (96973, "《沉思录》"),
    (97886, "《弗兰肯斯坦》"),
    (100000, "《哈利·波特与魔法石》"),
    (106339, "《道林·格雷的画像》"),
    (115000, "《活着》"),
    (123000, "《霍比特人》"),
    (132467, "《格林童话》"),
    (136278, "《一九八四》"),
    (138725, "《福尔摩斯冒险史》"),
    (138958, "《格列佛游记》"),
    (152659, "《瓦尔登湖》"),
    (153596, "《鲁滨逊漂流记》"),
    (154263, "《哈克贝利·费恩历险记》"),
    (157765, "《神曲》"),
    (159575, "《包法利夫人》"),
    (161488, "《查拉图斯特拉如是说》"),
    (171701, "《傲慢与偏见》"),
    (173150, "《奥德赛》"),
    (187333, "《双城记》"),
    (202000, "《三体》"),
    (213648, "《德古拉》"),
    (252176, "《远大前程》"),
    (256179, "《简·爱》"),
    (279539, "《理想国》"),
    (285009, "《罪与罚》"),
    (304696, "《利维坦》"),
    (306522, "《白鲸》"),
    (307000, "《三体Ⅱ·黑暗森林》"),
    (336000, "《三体Ⅲ·死神永生》"),
    (481659, "《安娜·卡列尼娜》"),
    (487590, "《卡拉马佐夫兄弟》"),
    (574243, "《堂吉诃德》"),
    (625000, "《魔戒》"),
    (638009, "《三国演义》"),
    (651128, "《基督山伯爵》"),
    (769001, "《战争与和平》"),
    (783200, "《西游记》"),
    (801791, "《悲惨世界》"),
    (903956, "《红楼梦》"),
    (958242, "《水浒传》"),
    (998000, "《平凡的世界》"),
    (1409000, "《哈利·波特》全集"),
    (1647000, "《追忆似水年华》"),
]


def compute_fun_book(total_tokens: int, seed_pick: float = 0.37) -> str | None:
    if total_tokens <= 0:
        return None
    idx = min(len(HOME_BOOKS) - 1, int(max(0.0, min(0.999999, seed_pick)) * len(HOME_BOOKS)))
    while idx >= 0 and total_tokens < HOME_BOOKS[idx][0]:
        idx -= 1
    if idx < 0:
        return None
    book_tokens, title = HOME_BOOKS[idx]
    count = max(1, round(total_tokens / book_tokens))
    return f"你的 Token 用量相当于 {count:,} 本{title}。"


# ---------------------------------------------------------------------------
# Language Server 动态发现与 HTTP/1.1 Keep-Alive 连接池
# ---------------------------------------------------------------------------


def _pid_alive(pid: int) -> bool:
    if pid <= 0:
        return False
    try:
        os.kill(pid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    except Exception:
        return False


def _tcp_probe(host: str, port: int, timeout: float = 0.5) -> bool:
    try:
        with socket.create_connection((host, port), timeout=timeout):
            return True
    except Exception:
        return False


class LanguageServerClient:
    """自动发现本机 Antigravity Language Server 并通过 Keep-Alive 连接池调用 Connect-RPC"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._thread_local = threading.local()
        self._host: str = ""
        self._port: int = 0
        self._csrf: str = ""
        self._version: str = "2.36.0"
        self._online: bool = False
        self._last_probe_at: float = -1e9

    def invalidate(self) -> None:
        with self._lock:
            self._last_probe_at = -1e9
            self._online = False

    def _close_thread_conn(self) -> None:
        conn = getattr(self._thread_local, "conn", None)
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass
            self._thread_local.conn = None
            self._thread_local.target = None

    def discover(self, force: bool = False) -> tuple[bool, str, int, str, str]:
        now = time.monotonic()
        with self._lock:
            ttl = 3.0 if self._online else 2.5
            if not force and (now - self._last_probe_at) < ttl:
                return self._online, self._host, self._port, self._csrf, self._version

        candidates: list[tuple[str, int, str, str]] = []

        # 1. 扫描 daemon/hub_*.json（按修改时间倒序，实时跟随 Antigravity 启停/重启）
        if DAEMON_DIR.exists():
            try:
                hub_files = sorted(DAEMON_DIR.glob("hub_*.json"), key=_safe_mtime, reverse=True)
            except OSError:
                hub_files = []
            for p in hub_files:
                try:
                    data = json.loads(p.read_text(encoding="utf-8"))
                    pid = to_int(data.get("pid"))
                    port = to_int(data.get("httpPort"))
                    csrf = str(data.get("csrfToken") or "").strip()
                    ver = str(data.get("lsVersion") or "2.36.0").strip()
                    if port > 0 and csrf and (pid == 0 or _pid_alive(pid)):
                        candidates.append(("127.0.0.1", port, csrf, ver))
                except Exception:
                    continue

        # 2. 环境变量回退
        if ENV_LS_ADDRESS and ENV_LS_CSRF:
            if ":" in ENV_LS_ADDRESS:
                h, p_str = ENV_LS_ADDRESS.rsplit(":", 1)
                port = to_int(p_str)
                if port > 0:
                    candidates.append((h or "127.0.0.1", port, ENV_LS_CSRF, "2.36.0"))

        found: tuple[str, int, str, str] | None = None
        for host, port, csrf, ver in candidates:
            if _tcp_probe(host, port, timeout=0.45):
                found = (host, port, csrf, ver)
                break

        with self._lock:
            self._last_probe_at = time.monotonic()
            if found:
                self._host, self._port, self._csrf, self._version = found
                self._online = True
            else:
                self._host, self._port, self._csrf = "", 0, ""
                self._online = False
            return self._online, self._host, self._port, self._csrf, self._version

    @property
    def is_online(self) -> bool:
        online, *_ = self.discover()
        return online

    @property
    def version(self) -> str:
        _, _, _, _, ver = self.discover()
        return ver

    def call_raw(
        self,
        service: str,
        method: str,
        raw_body: bytes,
        timeout: float = 8.0,
        retry_on_error: bool = True,
    ) -> tuple[int, bytes] | None:
        online, host, port, csrf, _ = self.discover()
        if not online:
            return None

        path = f"/{service}/{method}"
        headers = {
            "Content-Type": "application/json",
            "Connect-Protocol-Version": "1",
            "x-antigravity-csrf-token": csrf,
            "x-codeium-csrf-token": csrf,
            "Connection": "keep-alive",
        }

        for attempt in range(2):
            target = (host, port)
            conn = getattr(self._thread_local, "conn", None)
            conn_target = getattr(self._thread_local, "target", None)
            if conn is None or conn_target != target:
                self._close_thread_conn()
                conn = http.client.HTTPConnection(host, port, timeout=timeout)
                self._thread_local.conn = conn
                self._thread_local.target = target
            else:
                conn.timeout = timeout
                if conn.sock is not None:
                    try:
                        conn.sock.settimeout(timeout)
                    except Exception:
                        pass

            try:
                conn.request("POST", path, body=raw_body, headers=headers)
                resp = conn.getresponse()
                data = resp.read()
                if resp.status in (401, 403) and attempt == 0:
                    self._close_thread_conn()
                    online, host, port, csrf, _ = self.discover(force=True)
                    if not online:
                        return resp.status, data
                    headers["x-antigravity-csrf-token"] = csrf
                    headers["x-codeium-csrf-token"] = csrf
                    continue
                return resp.status, data
            except Exception:
                self._close_thread_conn()
                if retry_on_error and attempt == 0:
                    online, host, port, csrf, _ = self.discover(force=True)
                    if not online:
                        return None
                    headers["x-antigravity-csrf-token"] = csrf
                    headers["x-codeium-csrf-token"] = csrf
                    continue
                # 无论是否自动重试，连接异常后都立即失效发现缓存，避免 LS 重启换端口后写请求卡死等待 TTL
                self.invalidate()
                return None
        return None

    def call_json(
        self,
        service: str,
        method: str,
        payload: dict[str, Any] | None = None,
        timeout: float = 8.0,
        retry_on_error: bool = True,
    ) -> dict[str, Any] | None:
        body = json.dumps(payload or {}, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        res = self.call_raw(service, method, body, timeout=timeout, retry_on_error=retry_on_error)
        if not res or not (200 <= res[0] < 300):
            return None
        try:
            return json.loads(res[1].decode("utf-8"))
        except Exception:
            return None


LS_CLIENT = LanguageServerClient()
CONV_SVC = "product.v1.ConversationService"
LS_SVC = "exa.language_server_pb.LanguageServerService"


# ---------------------------------------------------------------------------
# 会话标题自动翻译与三端同步引擎
# - 独立后台翻译队列（自动感知 macOS 系统代理，Google GTX + Bing 双通道兜底）
# - 空闲态二次核对后安全写回官方 UpdateConversation，彻底解决电脑端要点才翻与双端不同步
# ---------------------------------------------------------------------------

_TITLE_CJK_RE = re.compile(r"[\u4e00-\u9fff]")
_TITLE_LATIN_WORD_RE = re.compile(r"[A-Za-z]{2,}")
_TITLE_LONG_LATIN_WORD_RE = re.compile(r"[A-Za-z]{3,}")
_TITLE_TIME_RE = re.compile(
    r"^(?:just\s+now|now|today|yesterday|tomorrow|last\s+(?:week|month|year)|this\s+(?:week|month|year)|"
    r"\d+\s*(?:s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|"
    r"mo|mos|month|months|y|yr|yrs|year|years)(?:\s+ago)?|\d{1,2}:\d{2}(?::\d{2})?(?:\s*[ap]m)?|"
    r"\d{4}[-/]\d{1,2}[-/]\d{1,2}(?:[ T]\d{1,2}:\d{2}(?::\d{2})?)?|"
    r"(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\s+\d{1,2}(?:,?\s+\d{4})?)$",
    re.I,
)
_TITLE_NUM_SYM_RE = re.compile(r"^[\d\s.,:%$€£¥#+\-/*=()[\]{}<>_|\\~`!?'\"@^&vV]+$")
_TITLE_PATH_OR_URL_RE = re.compile(
    r"^(?:(?:https?|file)://\S+|[A-Za-z]:[\\/]\S+|(?:~/|\.\.?/|/)\S+|"
    r"[A-Za-z0-9_.-]+\.[A-Za-z][A-Za-z0-9]{0,7}(?:#L\d+(?:-L?\d+)?|:\d+(?:-\d+)?)?)$",
    re.I,
)
_TITLE_SLUG_RE = re.compile(r"^[a-z0-9]+(?:[-_/][a-z0-9.]+)+$")
_TITLE_CODE_SPAN_RE = re.compile(r"`[^`\n]+`")
_TITLE_UA = (
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)


def is_translatable_title(raw_title: str) -> bool:
    norm = re.sub(r"\s+", " ", str(raw_title or "")).strip()
    if len(norm) < 2 or len(norm) > 220:
        return False
    if _TITLE_TIME_RE.match(norm) or _TITLE_NUM_SYM_RE.match(norm) or _TITLE_PATH_OR_URL_RE.match(norm):
        return False
    # 纯小写路径式 slug（不含空格）跳过，带空格或 Title-Case 英文标题照常翻译
    if " " not in norm and _TITLE_SLUG_RE.match(norm):
        return False
    cjk_count = len(_TITLE_CJK_RE.findall(norm))
    latin_words = _TITLE_LATIN_WORD_RE.findall(norm)
    # 已有明显中文标题（>= 2 汉字，或汉字数不少于英文词数）直接保留，不画蛇添足
    if cjk_count >= 2:
        return False
    if cjk_count >= 1 and len(latin_words) <= 2:
        return False
    if not _TITLE_LONG_LATIN_WORD_RE.search(norm):
        return False
    return True


def _detect_macos_system_proxy() -> str | None:
    for env_key in ("HTTPS_PROXY", "https_proxy", "HTTP_PROXY", "http_proxy", "ALL_PROXY", "all_proxy"):
        v = os.environ.get(env_key, "").strip()
        if v:
            return v if "://" in v else f"http://{v}"
    try:
        out = subprocess.check_output(["scutil", "--proxy"], stderr=subprocess.DEVNULL, text=True, timeout=2.0)
        he = re.search(r"HTTPSEnable\s*:\s*(\d+)", out)
        hp = re.search(r"HTTPSProxy\s*:\s*(\S+)", out)
        hport = re.search(r"HTTPSPort\s*:\s*(\d+)", out)
        if he and he.group(1) == "1" and hp and hport:
            return f"http://{hp.group(1)}:{hport.group(1)}"
        e2 = re.search(r"HTTPEnable\s*:\s*(\d+)", out)
        p2 = re.search(r"HTTPProxy\s*:\s*(\S+)", out)
        port2 = re.search(r"HTTPPort\s*:\s*(\d+)", out)
        if e2 and e2.group(1) == "1" and p2 and port2:
            return f"http://{p2.group(1)}:{port2.group(1)}"
    except Exception:
        pass
    return None


class TitleTranslationEngine:
    """
    负责会话英文标题的自动中文翻译，
    以及在空闲态安全写回 Antigravity 官方 annotations.title，实现三端统一中文标题。
    """

    def __init__(self, ls_client: LanguageServerClient) -> None:
        self._ls = ls_client
        self._lock = threading.Lock()
        self._translations: dict[str, str] = {}
        self._manual_titles: dict[str, str] = {}
        self._proxy_url: str | None = None
        self._proxy_checked_mono: float = 0.0
        self._route_cooldowns: dict[str, float] = {}
        self._bing_token: dict[str, Any] | None = None
        self._failed_until: dict[str, float] = {}
        self._written_back: dict[tuple[str, str], float] = {}
        self._queued_keys: set[tuple[str, str, bool]] = set()
        self._queue: queue.Queue[tuple[str, str, bool, bool, bool]] = queue.Queue(maxsize=256)
        self._on_title_written_cb: Any = None
        self._load_disk_cache()
        self._worker = threading.Thread(target=self._worker_loop, name="TitleTranslator", daemon=True)
        self._worker.start()

    def set_on_title_written(self, cb: Any) -> None:
        self._on_title_written_cb = cb

    def _load_disk_cache(self) -> None:
        if not TITLE_TRANSLATION_CACHE_FILE.is_file():
            return
        try:
            raw = json.loads(TITLE_TRANSLATION_CACHE_FILE.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                tr = raw.get("translations")
                if isinstance(tr, dict):
                    self._translations = {
                        str(k).strip(): str(v).strip()
                        for k, v in tr.items()
                        if isinstance(k, str) and isinstance(v, str) and k.strip() and v.strip()
                    }
                mt = raw.get("manual_titles")
                if isinstance(mt, dict):
                    self._manual_titles = {
                        str(k).strip(): str(v).strip()
                        for k, v in mt.items()
                        if isinstance(k, str) and isinstance(v, str) and k.strip() and v.strip()
                    }
        except Exception:
            pass

    def _save_disk_cache_locked(self) -> None:
        # 限制上限防止无限膨胀
        if len(self._translations) > 2000:
            keys = list(self._translations.keys())[-1500:]
            self._translations = {k: self._translations[k] for k in keys}
        if len(self._manual_titles) > 500:
            keys = list(self._manual_titles.keys())[-400:]
            self._manual_titles = {k: self._manual_titles[k] for k in keys}
        payload = {
            "version": 1,
            "translations": dict(self._translations),
            "manual_titles": dict(self._manual_titles),
        }
        try:
            tmp = TITLE_TRANSLATION_CACHE_FILE.with_suffix(".tmp")
            tmp.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            tmp.replace(TITLE_TRANSLATION_CACHE_FILE)
        except Exception:
            pass

    def _get_proxy_url(self) -> str | None:
        now = time.monotonic()
        with self._lock:
            if (now - self._proxy_checked_mono) < 30.0:
                return self._proxy_url
        detected = _detect_macos_system_proxy()
        with self._lock:
            self._proxy_url = detected
            self._proxy_checked_mono = now
        return detected

    def record_manual_title(self, conv_id: str, title: str) -> None:
        cid = str(conv_id or "").strip()
        norm = re.sub(r"\s+", " ", str(title or "")).strip()
        if not cid or not norm:
            return
        with self._lock:
            self._manual_titles[cid] = norm
            self._save_disk_cache_locked()

    def is_manual_title(self, conv_id: str, raw_title: str) -> bool:
        cid = str(conv_id or "").strip()
        norm = re.sub(r"\s+", " ", str(raw_title or "")).strip()
        if not cid or not norm:
            return False
        with self._lock:
            return self._manual_titles.get(cid) == norm

    def lookup_cached(self, raw_title: str) -> str | None:
        norm = re.sub(r"\s+", " ", str(raw_title or "")).strip()
        if not norm or not is_translatable_title(norm):
            return None
        with self._lock:
            cached = self._translations.get(norm)
            if cached and cached.lower() != norm.lower():
                return cached
        return None

    def resolve_and_schedule(
        self,
        conv_id: str,
        raw_title: str,
        *,
        is_idle: bool = True,
        is_archived: bool = False,
        from_summary: bool = False,
        allow_writeback: bool = True,
    ) -> str:
        norm = re.sub(r"\s+", " ", str(raw_title or "")).strip()
        if not norm:
            return raw_title
        if conv_id and self.is_manual_title(conv_id, norm):
            return norm
        if not is_translatable_title(norm):
            return norm

        cached = self.lookup_cached(norm)
        should_writeback = bool(allow_writeback and conv_id and is_idle and not is_archived)
        if cached:
            if should_writeback:
                self._enqueue(conv_id, norm, from_summary=from_summary, allow_writeback=True, cache_hit=True)
            return cached

        self._enqueue(conv_id, norm, from_summary=from_summary, allow_writeback=should_writeback, cache_hit=False)
        return norm

    def _enqueue(
        self,
        conv_id: str,
        norm_title: str,
        *,
        from_summary: bool,
        allow_writeback: bool,
        cache_hit: bool,
    ) -> None:
        now = time.monotonic()
        with self._lock:
            if not cache_hit and self._failed_until.get(norm_title, 0.0) > now:
                return
            if allow_writeback and conv_id:
                last_wb = self._written_back.get((conv_id, norm_title), 0.0)
                if last_wb > 0 and (now - last_wb) < 120.0:
                    if cache_hit:
                        return
            qkey = (conv_id, norm_title, allow_writeback)
            if qkey in self._queued_keys:
                return
            try:
                self._queue.put_nowait((conv_id, norm_title, from_summary, allow_writeback, cache_hit))
                self._queued_keys.add(qkey)
            except queue.Full:
                pass

    def watch_conversation_after_run(self, conv_id: str) -> None:
        """手机远程发送消息并结束运行后，自动在短延迟窗口复查原生英文标题并立即翻译写回。"""
        cid = str(conv_id or "").strip()
        if not cid:
            return

        def _watcher() -> None:
            for delay_sec in (0.9, 3.0, 7.5):
                time.sleep(delay_sec)
                if not self._ls.is_online:
                    continue
                conv = self._ls.call_json(CONV_SVC, "GetConversation", {"conversationId": cid}, timeout=4.0)
                if not isinstance(conv, dict):
                    continue
                ann = conv.get("annotations") or {}
                st = conv.get("state") or {}
                run_state = str(st.get("runState") or "RUN_STATE_IDLE")
                if run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING"):
                    continue
                if bool(ann.get("archived")):
                    return
                raw_t = str(ann.get("title") or "").strip()
                raw_s = str(st.get("summary") or "").strip()
                if raw_t:
                    if self.is_manual_title(cid, raw_t):
                        return
                    if not is_translatable_title(raw_t):
                        # 已经是中文标题（例如模型已按规则命名）
                        return
                    self._enqueue(cid, raw_t, from_summary=False, allow_writeback=True, cache_hit=False)
                    return
                if raw_s and is_translatable_title(raw_s):
                    self._enqueue(cid, raw_s, from_summary=True, allow_writeback=True, cache_hit=False)
                    return

        threading.Thread(target=_watcher, name=f"TitleWatch-{cid[:8]}", daemon=True).start()

    def _build_opener(self, proxy_url: str | None) -> urllib.request.OpenerDirector:
        if proxy_url:
            return urllib.request.build_opener(urllib.request.ProxyHandler({"https": proxy_url, "http": proxy_url}))
        return urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def _translate_via_google(self, text: str, proxy_url: str | None) -> str:
        has_cjk = bool(_TITLE_CJK_RE.search(text))
        sl = "auto" if has_cjk else "en"
        qs = urllib.parse.urlencode({"client": "gtx", "sl": sl, "tl": "zh-CN", "dt": "t", "q": text})
        url = f"https://translate.googleapis.com/translate_a/single?{qs}"
        opener = self._build_opener(proxy_url)
        req = urllib.request.Request(url, headers={"User-Agent": _TITLE_UA})
        with opener.open(req, timeout=7.5) as resp:
            if resp.status != 200:
                raise RuntimeError(f"GTX HTTP {resp.status}")
            payload = json.loads(resp.read(256 * 1024).decode("utf-8", errors="ignore"))
        segs = payload[0] if isinstance(payload, list) and payload and isinstance(payload[0], list) else []
        translated = "".join(seg[0] for seg in segs if isinstance(seg, list) and seg and isinstance(seg[0], str)).strip()
        if not translated:
            raise RuntimeError("empty GTX translation")
        return translated

    def _get_bing_token(self, opener: urllib.request.OpenerDirector, force: bool = False) -> dict[str, Any]:
        now = time.monotonic()
        with self._lock:
            if not force and self._bing_token and now < self._bing_token["expires_at"]:
                return self._bing_token
        req = urllib.request.Request("https://www.bing.com/translator", headers={"User-Agent": _TITLE_UA})
        with opener.open(req, timeout=7.5) as resp:
            html = resp.read(1024 * 1024).decode("utf-8", errors="ignore")
        m_ig = re.search(r'IG\s*:\s*"([^"]+)"', html)
        m_iid = re.search(r'data-iid="([^"]+)"', html)
        m_h = re.search(r'params_AbusePreventionHelper\s*=\s*\[(\d+)\s*,\s*"([^"]+)"\s*,\s*(\d+)\]', html)
        if not m_ig or not m_h:
            raise RuntimeError("Bing token parse failed")
        ttl_s = max(30.0, min(float(m_h.group(3)) / 1000.0, 3600.0))
        tok = {
            "ig": m_ig.group(1),
            "iid": m_iid.group(1) if m_iid else "translator.5023",
            "key": m_h.group(1),
            "token": m_h.group(2),
            "count": 0,
            "expires_at": now + max(10.0, ttl_s - 60.0),
        }
        with self._lock:
            self._bing_token = tok
        return tok

    def _translate_via_bing(self, text: str, proxy_url: str | None) -> str:
        opener = self._build_opener(proxy_url)
        for retried in (False, True):
            tok = self._get_bing_token(opener, force=retried)
            tok["count"] = int(tok.get("count", 0)) + 1
            qs = urllib.parse.urlencode({"isVertical": "1", "IG": tok["ig"], "IID": f"{tok['iid']}.{tok['count']}"})
            url = f"https://www.bing.com/ttranslatev3?{qs}"
            body = urllib.parse.urlencode(
                {
                    "fromLang": "auto-detect",
                    "text": text,
                    "to": "zh-Hans",
                    "token": tok["token"],
                    "key": tok["key"],
                }
            ).encode("utf-8")
            req = urllib.request.Request(
                url,
                data=body,
                headers={
                    "User-Agent": _TITLE_UA,
                    "Content-Type": "application/x-www-form-urlencoded",
                    "Accept": "application/json",
                    "Referer": "https://www.bing.com/translator",
                },
            )
            with opener.open(req, timeout=7.5) as resp:
                data = json.loads(resp.read(256 * 1024).decode("utf-8", errors="ignore"))
            if isinstance(data, list) and data:
                tr = (((data[0] or {}).get("translations") or [{}])[0] or {}).get("text")
                if isinstance(tr, str) and tr.strip():
                    return tr.strip()
            if not retried:
                with self._lock:
                    self._bing_token = None
                continue
            raise RuntimeError("empty Bing translation")
        raise RuntimeError("Bing translation failed")

    def _translate_text_zh(self, raw_title: str) -> str | None:
        spans: list[str] = []

        def _mask_span(m: re.Match[str]) -> str:
            idx = len(spans)
            spans.append(m.group(0))
            return f"__AGCODE_{idx}__"

        masked = _TITLE_CODE_SPAN_RE.sub(_mask_span, raw_title)
        proxy = self._get_proxy_url()
        routes: list[tuple[str, str, str | None]] = []
        if proxy:
            routes.append(("google:proxy", "google", proxy))
            routes.append(("bing:proxy", "bing", proxy))
        routes.append(("google:direct", "google", None))
        routes.append(("bing:direct", "bing", None))

        now = time.monotonic()
        for rid, engine, p_url in routes:
            with self._lock:
                if self._route_cooldowns.get(rid, 0.0) > now:
                    continue
            try:
                tr = (
                    self._translate_via_google(masked, p_url)
                    if engine == "google"
                    else self._translate_via_bing(masked, p_url)
                )
                if spans:
                    tr = re.sub(
                        r"__\s*AGCODE\s*_?\s*(\d+)\s*__",
                        lambda m: spans[int(m.group(1))] if int(m.group(1)) < len(spans) else m.group(0),
                        tr,
                        flags=re.I,
                    )
                tr = re.sub(r"\s+", " ", tr).strip()
                if tr and tr.lower() != raw_title.lower() and _TITLE_CJK_RE.search(tr):
                    with self._lock:
                        self._route_cooldowns.pop(rid, None)
                    return tr
            except Exception as exc:
                cd = 60.0 if isinstance(exc, urllib.error.HTTPError) and exc.code in (403, 429) else 20.0
                with self._lock:
                    self._route_cooldowns[rid] = time.monotonic() + cd
                continue
        return None

    def _try_writeback_to_ls(self, conv_id: str, raw_title: str, translated: str, from_summary: bool) -> None:
        if not conv_id or not translated or not self._ls.is_online:
            return
        if self.is_manual_title(conv_id, raw_title):
            return
        now = time.monotonic()
        with self._lock:
            last_wb = self._written_back.get((conv_id, raw_title), 0.0)
            if last_wb > 0 and (now - last_wb) < 120.0:
                return

        cur = self._ls.call_json(CONV_SVC, "GetConversation", {"conversationId": conv_id}, timeout=4.0)
        if not isinstance(cur, dict):
            return
        ann = cur.get("annotations") or {}
        st = cur.get("state") or {}
        if bool(ann.get("archived")):
            return
        run_state = str(st.get("runState") or "RUN_STATE_IDLE")
        if run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING"):
            return

        cur_title = re.sub(r"\s+", " ", str(ann.get("title") or "")).strip()
        cur_summary = re.sub(r"\s+", " ", str(st.get("summary") or "")).strip()

        # 二次并发核对：如果原生标题已变中文或已被改写，绝不覆盖
        if cur_title:
            if cur_title != raw_title or not is_translatable_title(cur_title):
                return
        else:
            if not from_summary or not cur_summary or not is_translatable_title(cur_summary):
                return

        res = self._ls.call_json(
            CONV_SVC,
            "UpdateConversation",
            {"conversationId": conv_id, "annotations": {"title": translated}},
            timeout=5.0,
            retry_on_error=False,
        )
        if isinstance(res, dict):
            with self._lock:
                self._written_back[(conv_id, raw_title)] = time.monotonic()
            cb = self._on_title_written_cb
            if callable(cb):
                try:
                    cb(conv_id)
                except Exception:
                    pass

    def _worker_loop(self) -> None:
        while True:
            try:
                conv_id, norm_title, from_summary, allow_writeback, _ = self._queue.get()
            except Exception:
                time.sleep(0.5)
                continue

            qkey = (conv_id, norm_title, allow_writeback)
            try:
                translated = self.lookup_cached(norm_title)
                if not translated:
                    translated = self._translate_text_zh(norm_title)
                    if translated:
                        with self._lock:
                            self._translations[norm_title] = translated
                            self._failed_until.pop(norm_title, None)
                            self._save_disk_cache_locked()
                        cb = self._on_title_written_cb
                        if callable(cb) and conv_id:
                            try:
                                cb(conv_id)
                            except Exception:
                                pass
                    else:
                        with self._lock:
                            self._failed_until[norm_title] = time.monotonic() + 90.0
                if translated and allow_writeback and conv_id:
                    self._try_writeback_to_ls(conv_id, norm_title, translated, from_summary=from_summary)
            except Exception:
                pass
            finally:
                with self._lock:
                    self._queued_keys.discard(qkey)
                time.sleep(0.12)


TITLE_TRANSLATOR = TitleTranslationEngine(LS_CLIENT)


# ---------------------------------------------------------------------------
# Studio 引擎：多维度统计、配额聚合、内存热快照与离线停刷
# ---------------------------------------------------------------------------


def clean_model_display(raw: str, model_map: dict[str, str]) -> str:
    if not raw:
        return "Gemini"
    s = str(raw).strip()
    mapped = model_map.get(s) or model_map.get(s.lower())
    if mapped:
        return HELIUM_TITLE if _helium_id(mapped) else mapped
    return pretty_model_name(s)


def quota_group_kind(g: dict[str, Any]) -> str:
    w = g.get("windows") or {}
    head_probe = " ".join(
        str(x or "")
        for x in (
            g.get("id"),
            g.get("groupId"),
            g.get("name"),
            g.get("label"),
            g.get("displayName"),
            (w.get("5h") or {}).get("id"),
            (w.get("weekly") or {}).get("id"),
        )
    ).lower()
    if re.search(r"argon|wtu", head_probe):
        return "gemini-argon"
    if re.search(r"claude|anthropic|gpt|openai", head_probe):
        return "claude"
    if re.search(r"gemini|google|helium", head_probe):
        return "gemini"
    desc_low = str(g.get("description") or "").lower()
    if re.search(r"claude|anthropic|gpt|openai", desc_low):
        return "claude"
    if re.search(r"gemini|google|helium", desc_low):
        return "gemini"
    if re.search(r"argon|wtu", desc_low):
        return "gemini-argon"
    return "other"


def quota_group_label(kind: str, fallback: str) -> str:
    if kind == "gemini-argon":
        return "Gemini (Argon)"
    if kind == "claude":
        return "Claude / GPT"
    if kind == "gemini":
        return "Gemini"
    return fallback or "模型配额"


def quota_forecast(bucket: dict[str, Any], window_key: str, now_ms: int) -> dict[str, Any] | None:
    if not isinstance(bucket, dict) or bucket.get("available") is False or bucket.get("disabled") is True:
        return None
    if bucket.get("expired") is True:
        rem = 1.0
    else:
        r = to_float(bucket.get("remaining"))
        if r is None:
            return None
        rem = max(0.0, min(1.0, r))

    span_ms = 604800000 if window_key == "weekly" else 18000000
    reset_ms = ts_to_ms(bucket.get("resetAt"))
    if reset_ms <= 0 or reset_ms <= now_ms:
        return {
            "window": window_key,
            "remaining": rem,
            "endRemaining": rem,
            "willExhaust": False,
            "exhaustInMs": None,
            "paceRatio": 0.0,
            "status": "ok" if rem < 1.0 else "idle",
            "resetInMs": 0,
        }

    left_ms = max(0, min(span_ms, reset_ms - now_ms))
    elapsed_ms = max(0, span_ms - left_ms)
    used = max(0.0, 1.0 - rem)
    min_smooth_ms = 7200000 if window_key == "weekly" else 900000

    if used < 0.005 or elapsed_ms < 180000:
        return {
            "window": window_key,
            "remaining": rem,
            "endRemaining": rem,
            "willExhaust": rem <= 0.005,
            "exhaustInMs": 0 if rem <= 0.005 else None,
            "paceRatio": 0.0,
            "status": "exhaust" if rem <= 0.005 else "idle",
            "resetInMs": left_ms,
        }

    burn_per_ms = used / max(elapsed_ms, min_smooth_ms)
    end_rem = max(0.0, min(rem, rem - burn_per_ms * left_ms))
    ideal_used = elapsed_ms / span_ms if span_ms > 0 else 0.0
    pace_ratio = used / ideal_used if ideal_used > 0.02 else used / 0.02
    time_to_zero = rem / burn_per_ms if burn_per_ms > 0 else float("inf")
    will_exhaust = rem <= 0.01 or (time_to_zero < left_ms * 0.95 and used >= 0.06)
    status = "exhaust" if will_exhaust else ("tight" if (pace_ratio > 1.18 and used >= 0.05) else ("idle" if used < 0.01 else "ok"))

    return {
        "window": window_key,
        "remaining": rem,
        "endRemaining": round(end_rem, 4),
        "willExhaust": will_exhaust,
        "exhaustInMs": max(0, int(round(time_to_zero))) if (will_exhaust and time_to_zero != float("inf")) else None,
        "paceRatio": round(pace_ratio, 2),
        "status": status,
        "resetInMs": left_ms,
    }


def format_short_eta_zh(ms: int | None) -> str:
    if ms is None or ms <= 0:
        return "即将刷新"
    total_sec = max(1, round(ms / 1000))
    d = total_sec // 86400
    h = (total_sec % 86400) // 3600
    m = (total_sec % 3600) // 60
    if d > 0:
        return f"{d}天{h}小时"
    if h > 0:
        return f"{h}小时{m}分"
    return f"{max(1, m)}分钟"


def normalize_quota_groups(raw_quota: dict[str, Any] | None, user_status: dict[str, Any] | None, now_ms: int) -> list[dict[str, Any]]:
    resp = (raw_quota or {}).get("response") or raw_quota or {}
    groups_raw = resp.get("groups") if isinstance(resp.get("groups"), list) else []

    # 兜底：若 RetrieveUserQuotaSummary 未返回，从 GetUserStatus.clientModelConfigs 构造
    if not groups_raw and isinstance(user_status, dict):
        configs = ((user_status.get("userStatus") or {}).get("cascadeModelConfigData") or {}).get("clientModelConfigs") or []
        fam_map: dict[str, dict[str, Any]] = {}
        for cfg in configs:
            qi = cfg.get("quotaInfo")
            if not isinstance(qi, dict):
                continue
            frac = to_float(qi.get("remainingFraction") if "remainingFraction" in qi else qi.get("remaining"))
            if frac is None or not (0.0 <= frac <= 1.0):
                continue
            lbl = str(cfg.get("label") or cfg.get("modelId") or "")
            mid = str(cfg.get("modelId") or "")
            hay = f"{lbl} {mid}".lower()
            if "argon" in hay or "wtu" in hay:
                fam, dname = "gemini-argon", "Gemini (Argon)"
            elif any(k in hay for k in ("claude", "anthropic", "gpt", "openai")):
                fam, dname = "claude", "Claude / GPT"
            elif any(k in hay for k in ("gemini", "google", "carbon", "hydrogen", "helium", "neon", "flash")):
                fam, dname = "gemini", "Gemini"
            else:
                fam, dname = "other", lbl or "Model Pool"
            win_raw = str(qi.get("window") or "")
            win_key = "weekly" if re.search(r"week|7d|7_days", win_raw, re.I) else "5h"
            bucket = {
                "bucketId": f"{fam}-{win_key}",
                "window": win_key,
                "remainingFraction": frac,
                "resetTime": qi.get("resetTime") or qi.get("resetAt"),
                "disabled": bool(qi.get("disabled")),
            }
            g_entry = fam_map.setdefault(fam, {"displayName": dname, "description": "", "buckets": {}})
            prev = g_entry["buckets"].get(win_key)
            if not prev or frac < prev["remainingFraction"]:
                g_entry["buckets"][win_key] = bucket
        groups_raw = [
            {"displayName": g["displayName"], "description": g["description"], "buckets": list(g["buckets"].values())}
            for g in fam_map.values()
        ]

    suffix_re = re.compile(r"[-_](5h|5hr|5[_-]?hours?|five[_-]?hours?|weekly|7[_-]?days?)$", re.I)
    out: list[dict[str, Any]] = []
    for idx, grp in enumerate(groups_raw):
        if not isinstance(grp, dict):
            continue
        buckets = grp.get("buckets") if isinstance(grp.get("buckets"), list) else []
        gid = ""
        win_map: dict[str, dict[str, Any]] = {}
        for b in buckets:
            if not isinstance(b, dict):
                continue
            bid = str(b.get("bucketId") or "")
            if not gid and bid:
                gid = suffix_re.sub("", bid)
            w_raw = str(b.get("window") or "").lower()
            if not w_raw:
                m = suffix_re.search(bid)
                w_raw = (m.group(1) if (m and m.lastindex) else (m.group(0).lstrip("-_") if m else "")).lower()
            wk = (
                "weekly"
                if ("week" in w_raw or "7d" in w_raw or "7_day" in w_raw or "7-day" in w_raw)
                else ("5h" if ("5h" in w_raw or "5_h" in w_raw or "5-h" in w_raw or "five" in w_raw) else "")
            )
            if not wk:
                continue
            rem = to_float(b.get("remainingFraction") if "remainingFraction" in b else b.get("remaining"))
            if rem is not None:
                rem = max(0.0, min(1.0, rem))
            reset_ms = ts_to_ms(b.get("resetTime") or b.get("resetAt"))
            reset_iso = (
                datetime.datetime.fromtimestamp(reset_ms / 1000.0, tz=datetime.timezone.utc).isoformat().replace("+00:00", "Z")
                if reset_ms > 0
                else None
            )
            expired = bool(reset_ms > 0 and reset_ms <= now_ms)
            win_obj = {
                "available": True,
                "id": bid or None,
                "remaining": 1.0 if expired else rem,
                "resetAt": reset_iso,
                "expired": expired,
                "disabled": bool(b.get("disabled")),
            }
            fc = quota_forecast(win_obj, wk, now_ms)
            if fc:
                win_obj["endRemaining"] = fc["endRemaining"]
                win_obj["willExhaust"] = fc["willExhaust"]
                win_obj["exhaustInMs"] = fc["exhaustInMs"]
                win_obj["paceRatio"] = fc["paceRatio"]
                win_obj["status"] = fc["status"]
            win_map[wk] = win_obj

        if not win_map:
            continue

        temp_g = {"id": gid or f"group-{idx}", "name": str(grp.get("displayName") or ""), "description": str(grp.get("description") or ""), "windows": win_map}
        kind = quota_group_kind(temp_g)
        label = quota_group_label(kind, str(grp.get("displayName") or f"配额池 {idx + 1}"))

        # 复刻 home-studio-panel.js 的卡片健康度徽章（取各有效窗口最小剩余率）
        rems = [w["remaining"] for w in win_map.values() if isinstance(w.get("remaining"), (int, float)) and not w.get("disabled")]
        min_rem = min(rems) if rems else None
        if min_rem is None:
            pace_status, pace_label = "idle", "—"
        elif min_rem <= 0.15:
            pace_status, pace_label = "low", "额度偏低"
        elif min_rem <= 0.35:
            pace_status, pace_label = "tight", "余量偏紧"
        else:
            pace_status, pace_label = "ok", "充裕"

        # 结合 quotaForecast 生成预测详情提示
        rank = {"exhaust": 3, "tight": 2, "ok": 1, "idle": 0}
        primary_fc = None
        for wk in ("5h", "weekly"):
            w_obj = win_map.get(wk)
            if not w_obj:
                continue
            fc = quota_forecast(w_obj, wk, now_ms)
            if fc and (primary_fc is None or rank.get(fc["status"], 0) > rank.get(primary_fc["status"], 0)):
                primary_fc = fc
        pace_detail = None
        if primary_fc:
            if primary_fc["willExhaust"] and primary_fc["exhaustInMs"] is not None:
                pace_detail = f"预计 {format_short_eta_zh(primary_fc['exhaustInMs'])}后耗尽"
            elif primary_fc["resetInMs"] > 0:
                eta = format_short_eta_zh(primary_fc["resetInMs"])
                end_pct = round((primary_fc["endRemaining"] or 0.0) * 100)
                pace_detail = f"{eta}后重置 · 预计结余 {end_pct}%"

        out.append(
            {
                "id": gid or kind,
                "kind": kind,
                "name": label,
                "description": str(grp.get("description") or ""),
                "paceStatus": pace_status,
                "paceLabel": pace_label,
                "paceDetail": pace_detail,
                "fiveHour": win_map.get("5h"),
                "weekly": win_map.get("weekly"),
            }
        )
    return out


_codex_lock = threading.Lock()
_codex_cache = None
_codex_expires = 0.0


def _codex_executable():
    if os.name == "nt" and os.getenv("LOCALAPPDATA"):
        root = Path(os.environ["LOCALAPPDATA"]) / "OpenAI/Codex/bin"
        latest = max(root.glob("*/codex.exe"), key=lambda p: p.stat().st_mtime, default=None)
        if latest:
            return str(latest)
    executable = shutil.which("codex")
    if not executable and os.name == "posix":
        executable = next((p for p in ("/opt/homebrew/bin/codex", "/usr/local/bin/codex")
                           if os.access(p, os.X_OK)), None)
    return executable


def _read_codex_limits(executable):
    deadline = time.monotonic() + 8
    proc = subprocess.Popen(
        [executable, "app-server"], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL, text=True, encoding="utf-8",
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    replies = queue.Queue()

    def exchange():
        def send(message):
            print(json.dumps(message), file=proc.stdin, flush=True)

        try:
            send({"id": 1, "method": "initialize", "params": {
                "clientInfo": {"name": "gravityremote", "version": "1.0"}}})
            for line in proc.stdout:
                message = json.loads(line)
                if message.get("id") == 1:
                    if "error" in message:
                        break
                    send({"method": "initialized", "params": {}})
                    send({"id": 2, "method": "account/rateLimits/read", "params": {}})
                elif message.get("id") == 2:
                    replies.put(message.get("result"))
                    return
        except (OSError, ValueError, AttributeError):
            pass
        finally:
            replies.put(None)

    worker = threading.Thread(target=exchange, daemon=True)
    try:
        worker.start()
        return replies.get(timeout=max(0, deadline - time.monotonic()))
    finally:
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=0.5)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()
        worker.join(timeout=0.5)
        proc.stdin.close()
        proc.stdout.close()


def _codex_group(result):
    limits = result.get("rateLimits") or (result.get("rateLimitsByLimitId") or {}).get("codex") or {}
    buckets = []
    for key, minutes, window in (("primary", 300, "5h"), ("secondary", 10080, "weekly")):
        item = limits.get(key) or {}
        if item.get("windowDurationMins") != minutes or item.get("usedPercent") is None:
            continue
        reset = item.get("resetsAt")
        buckets.append({
            "bucketId": "codex_cli-" + window, "window": window,
            "remainingFraction": 1 - float(item["usedPercent"]) / 100,
            "resetTime": datetime.datetime.fromtimestamp(reset, datetime.timezone.utc).isoformat() if reset else None,
        })
    if not buckets:
        return None
    plan = str(limits.get("planType") or "").capitalize()
    raw = {"displayName": "Codex CLI", "buckets": buckets,
           "description": f"Codex CLI · {plan} 订阅" if plan else "Codex CLI"}
    group = normalize_quota_groups({"groups": [raw]}, None, int(time.time() * 1000))[0]
    group.update(id="codex_cli", kind="codex_cli", name="Codex CLI")
    return group


def _fetch_codex_cli_quota_group(force: bool = False):
    global _codex_cache, _codex_expires
    with _codex_lock:
        if not force and time.monotonic() < _codex_expires:
            return _codex_cache
        try:
            executable = _codex_executable()
            result = _read_codex_limits(executable) if executable else None
            _codex_cache = _codex_group(result) if result else None
        except (OSError, ValueError, TypeError, AttributeError, OverflowError, subprocess.SubprocessError, queue.Empty):
            _codex_cache = None
        _codex_expires = time.monotonic() + 60
        return _codex_cache


DEFAULT_MODEL_CATALOG = {
    "defaultModelId": "gemini-4-neon-high",
    "groups": [
        {"id": "gemini-4-neon", "displayName": "Gemini 4 Neon", "supportedEfforts": ["low", "medium", "high", "xhigh"], "tag": "New", "description": "旗舰深度推理，支持极高思考强度"},
        {"id": "gemini-4-carbon", "displayName": "Gemini 4 Carbon", "supportedEfforts": ["low", "medium", "high"], "tag": "", "description": "长程复杂工程推理主力"},
        {"id": "gemini-4-hydrogen", "displayName": "Gemini 4 Hydrogen", "supportedEfforts": ["low", "medium", "high", "xhigh"], "tag": "", "description": "高吞吐疾速执行模型"},
        {"id": HELIUM_ID, "displayName": HELIUM_TITLE, "supportedEfforts": ["low", "medium", "high", "xhigh"], "tag": "", "description": "支持低至极高四档思考强度"},
        {"id": "claude-opus-5-5", "displayName": "Claude Opus 5.5", "supportedEfforts": ["low", "medium", "high"], "tag": "", "description": "深度复杂推演与长程编码"},
        {"id": "claude-sonnet-5-5", "displayName": "Claude Sonnet 5.5", "supportedEfforts": ["low", "medium", "high"], "tag": "", "description": "敏捷代码理解与日常开发"},
    ],
    "orchestratorPlanners": [
        {"id": "neon", "plannerName": "Gemini 4 Neon", "modelId": "gemini-pro-orchestrator-neon", "supportedEfforts": ["low", "medium", "high", "xhigh"], "description": "Neon 统筹规划，常规步骤自动分流至 1H 执行"},
        {"id": "carbon", "plannerName": "Gemini 4 Carbon", "modelId": "gemini-pro-orchestrator", "supportedEfforts": ["low", "medium", "high"], "description": "Carbon 统筹规划，常规步骤自动分流至 1H 执行"},
        {"id": "argon", "plannerName": "Gemini 4 Argon", "modelId": "gemini-pro-orchestrator-argon", "supportedEfforts": ["low", "medium", "high"], "description": "Argon 统筹规划，常规步骤自动分流至 1H 执行"},
    ],
}

_PLACEHOLDER_TO_MODEL_ID: dict[str, str] = {}


class ConversationViewedStore:
    """持久化移动端已查看时间戳，与桌面端 annotations.lastUserViewTime 取最大值实现多端未读同步消除。"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._viewed: dict[str, float] = {}
        self._load()

    def _load(self) -> None:
        if not VIEWED_STATE_FILE.is_file():
            return
        try:
            raw = json.loads(VIEWED_STATE_FILE.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                for k, v in raw.items():
                    if isinstance(k, str) and k.strip():
                        fv = to_float(v)
                        if fv and fv > 0:
                            self._viewed[k.strip()] = fv / 1000.0 if fv > 1e11 else fv
        except Exception:
            pass

    def _save_locked(self) -> None:
        if len(self._viewed) > 500:
            items = sorted(self._viewed.items(), key=lambda kv: kv[1], reverse=True)[:420]
            self._viewed = dict(items)
        try:
            tmp = VIEWED_STATE_FILE.with_suffix(".tmp")
            tmp.write_text(json.dumps(self._viewed, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            tmp.replace(VIEWED_STATE_FILE)
        except Exception:
            pass

    def get_viewed_ts(self, conv_id: str) -> float:
        with self._lock:
            return float(self._viewed.get(conv_id, 0.0))

    def mark_viewed(self, conv_id: str, viewed_ts: float | None = None, floor_ts: float = 0.0) -> float:
        now = time.time()
        target = viewed_ts if (viewed_ts is not None and viewed_ts > 0) else now
        if target > 1e11:
            target /= 1000.0
        target = max(target, floor_ts, now)
        with self._lock:
            prev = float(self._viewed.get(conv_id, 0.0))
            final_ts = max(prev, target)
            if final_ts > prev:
                self._viewed[conv_id] = final_ts
                self._save_locked()
            return final_ts


VIEWED_STORE = ConversationViewedStore()


class StudioEngine:
    """后台增量同步与内存热快照引擎，在线快刷、Antigravity 离线时零骚扰降频"""

    def __init__(self, ls_client: LanguageServerClient) -> None:
        self._ls = ls_client
        self._lock = threading.Lock()
        self._records: dict[str, dict[str, Any]] = {}
        self._transcript_sig: dict[str, tuple[int, int]] = {}
        self._model_map: dict[str, str] = {}
        self._model_id_to_alias: dict[str, dict[str, Any]] = {}
        self._model_catalog: dict[str, Any] = dict(DEFAULT_MODEL_CATALOG)
        self._quota_groups: list[dict[str, Any]] = []
        self._quota_updated_at: str | None = None
        self._last_quota_fetch_mono: float = -1e9
        self._last_quota_force_mono: float = -1e9
        self._last_user_status: dict[str, Any] | None = None
        self._running_items: list[dict[str, Any]] = []
        self._standby_items: list[dict[str, Any]] = []
        self._attention_items: list[dict[str, Any]] = []
        self._activity_by_id: dict[str, dict[str, Any]] = {}
        self._step_probe_cache: dict[str, dict[str, Any]] = {}
        self._seen_running_ids: set[str] = set()
        self._detected_workspace: str = normalize_workspace_label(WORKSPACE_DIR)
        self._antigravity_online: bool = False
        self._revision: int = 1
        self._dirty_cache: bool = False
        self._book_seed: float = 0.37

        self._load_disk_caches()
        self._thread = threading.Thread(target=self._run_loop, name="StudioEngine", daemon=True)
        self._thread.start()

    def bump_revision(self) -> None:
        with self._lock:
            self._revision += 1

    def invalidate_activity(self, conv_id: str) -> None:
        with self._lock:
            self._step_probe_cache.pop(conv_id, None)
            self._activity_by_id.pop(conv_id, None)
            self._revision += 1

    def get_activity_snapshot(self, conv_id: str) -> dict[str, Any] | None:
        if not conv_id:
            return None
        with self._lock:
            info = self._activity_by_id.get(conv_id)
            return dict(info) if info else None

    def mark_conversation_viewed(self, conv_id: str, viewed_ts: float | None = None) -> tuple[float, int]:
        if not conv_id:
            return 0.0, 0
        with self._lock:
            cur = self._activity_by_id.get(conv_id)
            floor_ts = float(cur.get("lastModifiedSec") or 0.0) + 2.0 if cur else 0.0
        final_ts = VIEWED_STORE.mark_viewed(conv_id, viewed_ts=viewed_ts, floor_ts=floor_ts)
        with self._lock:
            cur = self._activity_by_id.get(conv_id)
            changed = False
            if cur is not None:
                if cur.get("hasUnread"):
                    cur["hasUnread"] = False
                    changed = True
                if not cur.get("needsDecision") and cur.get("attentionKind") == "unread":
                    cur["attentionKind"] = None
                    cur["attentionLabel"] = cur.get("standbySummary") if cur.get("activityMode") == "standby" else None
                    changed = True
                cur["mobileViewedSec"] = final_ts
            if changed:
                self._attention_items = [
                    it for it in self._attention_items
                    if not (it.get("id") == conv_id and it.get("attentionKind") == "unread")
                ]
                self._revision += 1
            return final_ts, len(self._attention_items)

    @staticmethod
    def _inspect_steps_activity(steps: list[dict[str, Any]]) -> dict[str, Any]:
        """从轨迹步骤中精确识别待决策(waiting)与后台待命任务(standby)。"""
        needs_decision = False
        decision_summary = ""
        bg_titles: list[str] = []
        last_user_idx = -1
        for idx, st in enumerate(steps):
            if isinstance(st, dict) and st.get("type") == "CORTEX_STEP_TYPE_USER_INPUT":
                last_user_idx = idx

        for idx, st in enumerate(steps):
            if not isinstance(st, dict):
                continue
            stype = str(st.get("type") or "")
            sstatus = str(st.get("status") or "")
            meta = st.get("metadata") or {}
            tc = meta.get("toolCall") if isinstance(meta, dict) else {}
            tname = str((tc or {}).get("name") or "").strip().lower()
            td = st.get("taskDetails") if isinstance(st.get("taskDetails"), dict) else None

            # 1. 待用户决策 / 审批确认 / 交互提问
            if sstatus == "CORTEX_STEP_STATUS_WAITING":
                needs_decision = True
                if not decision_summary:
                    if stype == "CORTEX_STEP_TYPE_ASK_QUESTION" or tname == "ask_question":
                        decision_summary = "等待你回答确认"
                    else:
                        decision_summary = "等待你的操作确认"
                continue

            if (stype == "CORTEX_STEP_TYPE_ASK_QUESTION" or tname == "ask_question") and sstatus in (
                "CORTEX_STEP_STATUS_RUNNING",
                "CORTEX_STEP_STATUS_PENDING",
                "CORTEX_STEP_STATUS_GENERATING",
            ):
                needs_decision = True
                if not decision_summary:
                    decision_summary = "模型正向你提问"
                continue

            # Artifact 请求用户点 Proceed 反馈（本轮用户最后输入之后且状态已完成/等待）
            if idx > last_user_idx and tname in ("write_file", "edit_file") and isinstance(tc, dict):
                raw_args = str(tc.get("argumentsJson") or "")
                if '"RequestFeedback":true' in raw_args.replace(" ", ""):
                    # 仅当后面没有新的用户输入时视为仍待决策
                    if idx == len(steps) - 1 or all(
                        isinstance(steps[j], dict) and steps[j].get("type") != "CORTEX_STEP_TYPE_USER_INPUT"
                        for j in range(idx + 1, len(steps))
                    ):
                        # 检查最后是否有更新的 PLANNER_RESPONSE 说明正在等你确认
                        if idx >= max(0, len(steps) - 4):
                            needs_decision = True
                            if not decision_summary:
                                decision_summary = "方案待你确认"

            # 2. 后台挂起待命任务（明确移入后台 movedToBackgroundAt 或 schedule 定时器；前台同步命令不误计）
            if sstatus == "CORTEX_STEP_STATUS_RUNNING":
                is_bg = bool(
                    (td and td.get("movedToBackgroundAt"))
                    or tname == "schedule"
                )
                if is_bg:
                    title = ""
                    if td:
                        title = str(td.get("title") or td.get("description") or "").strip()
                    if not title:
                        if tname == "schedule":
                            title = "定时唤醒待命中"
                        elif tname == "invoke_subagent":
                            title = "后台子代理运行中"
                        elif tname == "browser":
                            title = "浏览器任务运行中"
                        else:
                            title = "后台命令运行中"
                    bg_titles.append(title[:36])

        standby_summary = ""
        if bg_titles:
            if len(bg_titles) == 1:
                standby_summary = f"待命 · {bg_titles[0]}"
            else:
                standby_summary = f"待命 · {len(bg_titles)} 项后台任务"

        return {
            "needsDecision": needs_decision,
            "decisionSummary": decision_summary,
            "backgroundTaskCount": len(bg_titles),
            "standbySummary": standby_summary,
        }

    def _load_disk_caches(self) -> None:
        # 1. 优先加载本地 Studio 缓存
        if STUDIO_CACHE_FILE.exists():
            try:
                raw = json.loads(STUDIO_CACHE_FILE.read_text(encoding="utf-8"))
                recs = raw.get("records") if isinstance(raw, dict) else None
                if isinstance(recs, dict):
                    for cid, r in recs.items():
                        if isinstance(r, dict) and r.get("days"):
                            self._records[cid] = fix_rec(cid, r)
            except Exception:
                pass

        # 2. 首次冷启动如果仍为空，扫一次本地 transcript 兜底
        if not self._records:
            self._scan_local_transcripts_into_records(set())

    def _save_disk_cache(self) -> None:
        try:
            with self._lock:
                # 限制上限 1200 条
                items = list(self._records.items())
                if len(items) > 1200:
                    items.sort(key=lambda kv: to_int(kv[1].get("lastModifiedSec")), reverse=True)
                    items = items[:1200]
                payload = {"v": 2, "savedAt": utc_now_iso(), "records": dict(items)}
                self._dirty_cache = False
            tmp = STUDIO_CACHE_FILE.with_suffix(".tmp")
            tmp.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            tmp.replace(STUDIO_CACHE_FILE)
        except Exception:
            pass

    def _update_model_catalog_from_user_status(self, user_status: dict[str, Any]) -> None:
        cmcd = ((user_status.get("userStatus") or {}).get("cascadeModelConfigData")) or {}
        configs = cmcd.get("clientModelConfigs") or []
        grouped = cmcd.get("groupedModels") or {}

        model_map: dict[str, str] = {}
        model_id_to_alias: dict[str, dict[str, Any]] = {}
        placeholder_to_mid: dict[str, str] = {}
        tag_by_base: dict[str, tuple[str, str]] = {}
        planners: list[dict[str, Any]] = []

        for c in configs:
            if not isinstance(c, dict):
                continue
            lbl = str(c.get("label") or "").strip()
            mid = str(c.get("modelId") or "").strip()
            moa = c.get("modelOrAlias") if isinstance(c.get("modelOrAlias"), dict) else {}
            placeholder = str(moa.get("model") or "").strip()
            desktop_id = mid
            helium = _helium_id(mid)
            if helium:
                mid = helium
            clean_lbl = HELIUM_TITLE if helium else strip_effort_paren(lbl)
            if placeholder and clean_lbl:
                model_map[placeholder] = clean_lbl
            if placeholder and mid:
                placeholder_to_mid[placeholder] = mid
            if mid and clean_lbl:
                model_map[mid] = clean_lbl
            if helium:
                model_map[desktop_id] = HELIUM_TITLE
                if c.get("disabled"):
                    continue
            if mid and moa:
                model_id_to_alias[mid] = dict(moa)
                model_id_to_alias[mid.lower()] = dict(moa)

            base_mid = re.sub(r"-(?:low|medium|high|xhigh|extra|max|minimal|off)$", "", mid)
            if base_mid and base_mid not in tag_by_base:
                tag_by_base[base_mid] = (str(c.get("tagTitle") or ""), str(c.get("tagDescription") or ""))

            if "orchestrator" in mid.lower() or lbl.lower().startswith("orchestrator"):
                pid = "neon" if "neon" in mid.lower() or "neon" in lbl.lower() else ("argon" if "argon" in mid.lower() or "argon" in lbl.lower() else "carbon")
                pname = f"Gemini 4 {pid.capitalize()}"
                efforts = ["low", "medium", "high", "xhigh"] if pid == "neon" else ["low", "medium", "high"]
                planners.append(
                    {
                        "id": pid,
                        "plannerName": pname,
                        "modelId": mid,
                        "supportedEfforts": efforts,
                        "description": str(c.get("tagDescription") or f"{pname} 规划主核 · 协同 1H 极速执行"),
                    }
                )

        group_order: dict[str, int] = {}
        for c in configs:
            if not isinstance(c, dict) or c.get("disabled"):
                continue
            mid = str(c.get("modelId") or "").strip()
            base_mid = re.sub(r"-(?:low|medium|high|xhigh|extra|max|minimal|off)$", "", mid)
            base_mid = _helium_id(base_mid) or base_mid
            if base_mid and base_mid not in group_order:
                group_order[base_mid] = len(group_order)

        groups_out: list[dict[str, Any]] = []
        for gid, ginfo in grouped.items():
            if not isinstance(ginfo, dict):
                continue
            efforts = [str(lv.get("thinkingSuffix") or "").lower() for lv in (ginfo.get("supportedThinkingLevels") or []) if lv.get("thinkingSuffix")]
            gid = _helium_id(gid) or gid
            tag_title, tag_desc = tag_by_base.get(gid, ("", ""))
            groups_out.append(
                {
                    "id": gid,
                    "displayName": HELIUM_TITLE if gid == HELIUM_ID else str(ginfo.get("displayName") or pretty_model_name(gid)),
                    "supportedEfforts": efforts or ["low", "medium", "high"],
                    "tag": tag_title,
                    "description": tag_desc,
                }
            )
        # Some LS versions only expose individual clientModelConfigs.
        if HELIUM_ID in group_order and not any(g["id"] == HELIUM_ID for g in groups_out):
            groups_out.append(dict(next(g for g in DEFAULT_MODEL_CATALOG["groups"] if g["id"] == HELIUM_ID)))
        for group in groups_out:
            if group["id"] == HELIUM_ID:
                group["supportedEfforts"] = [
                    e for e in ("low", "medium", "high", "xhigh") if f"{HELIUM_ID}-{e}" in model_id_to_alias
                ]
        groups_out.sort(key=lambda g: (group_order.get(g["id"], 999), g["id"]))

        def_model = str(((cmcd.get("defaultOverrideModelConfig") or {}).get("modelOrAlias") or {}).get("model") or "")
        def_id = "gemini-4-neon-high"
        for c in configs:
            if (c.get("modelOrAlias") or {}).get("model") == def_model and c.get("modelId"):
                def_id = _helium_id(str(c["modelId"])) or str(c["modelId"])
                break

        global _PLACEHOLDER_TO_MODEL_ID
        if placeholder_to_mid:
            _PLACEHOLDER_TO_MODEL_ID = dict(placeholder_to_mid)

        with self._lock:
            if model_map:
                self._model_map = model_map
            if configs:
                self._model_id_to_alias = model_id_to_alias
            if groups_out:
                self._model_catalog = {
                    "defaultModelId": def_id,
                    "groups": groups_out,
                    "orchestratorPlanners": planners or DEFAULT_MODEL_CATALOG["orchestratorPlanners"],
                }

    def _read_step_timestamps(self, cid: str) -> dict[int, int]:
        logs_dir = _safe_brain_subpath(cid, ".system_generated", "logs")
        if logs_dir is None:
            return {}
        path = logs_dir / "transcript.jsonl"
        if not path.exists():
            return {}
        out: dict[int, int] = {}
        try:
            for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
                if not line.strip():
                    continue
                obj = json.loads(line)
                sidx = obj.get("step_index")
                ms = ts_to_ms(obj.get("created_at"))
                if isinstance(sidx, int) and ms > 0:
                    out[sidx] = ms
        except Exception:
            pass
        return out

    def _analyze_gm_delta(
        self,
        cid: str,
        gm_items: list[dict[str, Any]],
        meta_info: dict[str, Any],
        prev_rec: dict[str, Any] | None,
        gm_offset: int,
    ) -> dict[str, Any] | None:
        step_time = self._read_step_timestamps(cid)
        created_ms = to_int(meta_info.get("createdSec")) * 1000
        last_mod_ms = to_int(meta_info.get("lastModifiedSec")) * 1000
        fallback_ms = last_mod_ms or created_ms or int(time.time() * 1000)
        total_step_span = max(1, to_int(meta_info.get("stepCount")))

        days: dict[str, Any] = {}
        if prev_rec and gm_offset > 0 and isinstance(prev_rec.get("days"), dict):
            days = json.loads(json.dumps(prev_rec["days"]))
        calls = to_int(prev_rec.get("calls")) if (prev_rec and gm_offset > 0) else 0

        with self._lock:
            model_map = dict(self._model_map)

        for gm in gm_items:
            if not isinstance(gm, dict):
                continue
            chat = gm.get("chatModel") or (gm.get("metadata") or {}).get("value") or {}
            if not isinstance(chat, dict):
                continue
            u = chat.get("usage")
            if not u:
                retries = chat.get("retryInfos") or []
                if isinstance(retries, list) and retries:
                    u = (retries[-1] or {}).get("usage")
            if not u:
                u = gm.get("usage")
            if not isinstance(u, dict):
                continue

            in_tok = to_int(u.get("inputTokens"))
            cache_read = to_int(u.get("cacheReadTokens"))
            cache_write = to_int(u.get("cacheWriteTokens"))
            out_tok = to_int(u.get("outputTokens"))
            total = in_tok + cache_read + cache_write + out_tok
            if total <= 0 and not in_tok and not out_tok:
                continue

            calls += 1
            s_indices = gm.get("stepIndices") if isinstance(gm.get("stepIndices"), list) else []
            ts_ms = 0
            for idx in s_indices:
                if isinstance(idx, int) and idx in step_time:
                    ts_ms = step_time[idx]
                    break
            if not ts_ms:
                chat_ms = ts_to_ms((chat.get("chatStartMetadata") or {}).get("createdAt"))
                if chat_ms > 0:
                    ts_ms = chat_ms
                elif created_ms > 0 and last_mod_ms > created_ms and s_indices:
                    ratio = min(1.0, max(0.0, to_int(s_indices[0]) / total_step_span))
                    ts_ms = round(created_ms + ratio * (last_mod_ms - created_ms))
                else:
                    ts_ms = fallback_ms

            dk = local_day_key(ts_ms)
            hr = local_hour(ts_ms)
            raw_model = str(chat.get("modelDisplayName") or chat.get("responseModel") or u.get("model") or chat.get("model") or "")
            model_name = clean_model_display(raw_model, model_map)

            day = days.setdefault(dk, {"calls": 0, "input": 0, "output": 0, "cacheRead": 0, "cacheWrite": 0, "total": 0, "hours": [0] * 24, "models": {}})
            mod = day["models"].setdefault(model_name, {"input": 0, "output": 0, "cacheRead": 0, "cacheWrite": 0, "total": 0, "calls": 0})
            for bucket in (day, mod):
                bucket["calls"] += 1
                bucket["input"] += in_tok
                bucket["output"] += out_tok
                bucket["cacheRead"] += cache_read
                bucket["cacheWrite"] += cache_write
                bucket["total"] += total
            day["hours"][hr] = to_int(day["hours"][hr]) + 1

        if calls == 0 and not days:
            return None

        return {
            "cascadeId": cid,
            "stepCount": to_int(meta_info.get("stepCount")),
            "lastModifiedSec": to_int(meta_info.get("lastModifiedSec")),
            "gmCount": gm_offset + len(gm_items),
            "subagent": bool(meta_info.get("subagent")),
            "workspace": str(meta_info.get("workspace") or ""),
            "parentId": str(meta_info.get("parentId") or ""),
            "archived": bool(meta_info.get("archived")),
            "calls": calls,
            "days": days,
        }

    def _scan_local_transcripts_into_records(self, skip_ids: set[str]) -> bool:
        if not BRAIN_DIR.exists():
            return False
        changed = False
        brain_root = BRAIN_DIR.resolve()
        with self._lock:
            model_map = dict(self._model_map)

        try:
            brain_entries = list(BRAIN_DIR.iterdir())
        except OSError:
            return False
        for d in brain_entries:
            if not _safe_is_dir(d):
                continue
            cid = d.name
            if not _is_valid_conv_id(cid) or cid in skip_ids:
                continue
            try:
                if not d.resolve().is_relative_to(brain_root):
                    continue
            except OSError:
                continue
            log_file = d / ".system_generated" / "logs" / "transcript.jsonl"
            if not log_file.exists():
                continue
            try:
                st = log_file.stat()
                sig = (int(st.st_mtime), int(st.st_size))
                with self._lock:
                    if self._transcript_sig.get(cid) == sig and cid in self._records:
                        continue
                    self._transcript_sig[cid] = sig
                lines = log_file.read_text(encoding="utf-8", errors="ignore").splitlines()
            except Exception:
                continue

            days: dict[str, Any] = {}
            calls = 0
            last_sec = int(st.st_mtime)
            for line in lines:
                if not line.strip():
                    continue
                try:
                    obj = json.loads(line)
                except Exception:
                    continue
                if obj.get("type") != "PLANNER_RESPONSE":
                    continue
                in_tok = to_int(obj.get("input_tokens"))
                cache_read = to_int(obj.get("cache_read_tokens"))
                cache_write = to_int(obj.get("cache_write_tokens"))
                out_tok = to_int(obj.get("output_tokens"))
                total = in_tok + cache_read + cache_write + out_tok
                if total <= 0:
                    continue
                calls += 1
                ms = ts_to_ms(obj.get("created_at")) or int(st.st_mtime * 1000)
                last_sec = max(last_sec, ms // 1000)
                dk = local_day_key(ms)
                hr = local_hour(ms)
                m_name = clean_model_display(str(obj.get("model") or ""), model_map)
                day = days.setdefault(dk, {"calls": 0, "input": 0, "output": 0, "cacheRead": 0, "cacheWrite": 0, "total": 0, "hours": [0] * 24, "models": {}})
                mod = day["models"].setdefault(m_name, {"input": 0, "output": 0, "cacheRead": 0, "cacheWrite": 0, "total": 0, "calls": 0})
                for b in (day, mod):
                    b["calls"] += 1
                    b["input"] += in_tok
                    b["output"] += out_tok
                    b["cacheRead"] += cache_read
                    b["cacheWrite"] += cache_write
                    b["total"] += total
                day["hours"][hr] += 1

            if calls > 0:
                with self._lock:
                    cur = self._records.get(cid)
                    if not cur or calls > to_int(cur.get("calls")):
                        self._records[cid] = {
                            "cascadeId": cid,
                            "stepCount": to_int(cur.get("stepCount")) if cur else calls,
                            "lastModifiedSec": last_sec,
                            "gmCount": to_int(cur.get("gmCount")) if cur else calls,
                            "subagent": bool(cur.get("subagent")) if cur else False,
                            "workspace": str((cur or {}).get("workspace") or ""),
                            "parentId": str((cur or {}).get("parentId") or ""),
                            "archived": bool((cur or {}).get("archived")),
                            "calls": calls,
                            "days": days,
                        }
                        changed = True
        return changed

    def refresh_quotas_and_models(self, force_refresh: bool = False) -> list[dict[str, Any]]:
        groups = self._desktop_quotas(force_refresh) if self._ls.is_online else []
        codex = _fetch_codex_cli_quota_group(force_refresh)
        with self._lock:
            if not groups:
                groups = [g for g in self._quota_groups if g["id"] != "codex_cli"]
            if codex:
                groups.append(codex)
            if groups != self._quota_groups or force_refresh:
                self._revision += 1
            self._quota_groups = groups
            self._quota_updated_at = utc_now_iso()
            self._last_quota_fetch_mono = time.monotonic()
            return list(groups)

    def _desktop_quotas(self, force_refresh: bool):
        now_mono = time.monotonic()
        # QuotaForceRefreshGuard：强制刷新至少间隔 60s，防止宿主风控
        allow_force = False
        with self._lock:
            if force_refresh and (self._last_quota_force_mono <= 0.0 or (now_mono - self._last_quota_force_mono) >= 60.0):
                allow_force = True
                self._last_quota_force_mono = now_mono

        us = self._ls.call_json(LS_SVC, "GetUserStatus", {}, timeout=5.0)
        if us:
            with self._lock:
                self._last_user_status = us
            self._update_model_catalog_from_user_status(us)

        req_body = {"forceRefresh": True} if allow_force else {}
        rq = self._ls.call_json(LS_SVC, "RetrieveUserQuotaSummary", req_body, timeout=6.0)
        now_ms = int(time.time() * 1000)
        with self._lock:
            last_user_status = self._last_user_status
        return normalize_quota_groups(rq, last_user_status, now_ms)

    def _sync_once(self) -> None:
        online = self._ls.is_online
        with self._lock:
            was_online = self._antigravity_online
            self._antigravity_online = online
            if was_online != online:
                self._revision += 1

        if not online:
            if time.monotonic() - self._last_quota_fetch_mono >= 60:
                self.refresh_quotas_and_models()
            return

        now_mono = time.monotonic()
        with self._lock:
            has_model_map = bool(self._model_map)
            last_quota_mono = self._last_quota_fetch_mono
        if not has_model_map or (now_mono - last_quota_mono) >= 45.0:
            self.refresh_quotas_and_models(force_refresh=False)

        trajs_resp = self._ls.call_json(LS_SVC, "GetAllCascadeTrajectories", {"excludeSubtrajectories": False}, timeout=6.0)
        conv_list: list[dict[str, Any]] = []
        page_token = ""
        conv_resp_ok = False
        for _ in range(5):
            req_body: dict[str, Any] = {"pageSize": 100, "includeArchived": True}
            if page_token:
                req_body["pageToken"] = page_token
            page_resp = self._ls.call_json(CONV_SVC, "ListConversations", req_body, timeout=5.0)
            if not page_resp:
                break
            conv_resp_ok = True
            batch = page_resp.get("conversations") or []
            if isinstance(batch, list):
                conv_list.extend(batch)
            next_tok = str(page_resp.get("nextPageToken") or "").strip()
            if not next_tok or next_tok == page_token:
                break
            page_token = next_tok
        if not trajs_resp and not conv_resp_ok:
            return

        sums_raw = (trajs_resp or {}).get("trajectorySummaries") or {}
        conv_by_id: dict[str, dict[str, Any]] = {str(c.get("id")): c for c in conv_list if isinstance(c, dict) and c.get("id")}

        running_items: list[dict[str, Any]] = []
        standby_items: list[dict[str, Any]] = []
        attention_items: list[dict[str, Any]] = []
        activity_by_id: dict[str, dict[str, Any]] = {}
        present_ids: set[str] = set()
        meta_by_id: dict[str, dict[str, Any]] = {}
        now_mono = time.monotonic()
        now_epoch = time.time()

        def probe_activity(cid_p: str, step_cnt: int, last_mod_s: float, status_s: str, is_run_flag: bool) -> dict[str, Any]:
            sig = (step_cnt, int(last_mod_s), status_s)
            cached_probe = self._step_probe_cache.get(cid_p)
            if cached_probe is not None:
                same_sig = cached_probe.get("sig") == sig
                prev_res = cached_probe.get("result") or {}
                need_periodic_recheck = bool(
                    is_run_flag
                    or prev_res.get("backgroundTaskCount", 0) > 0
                    or prev_res.get("needsDecision")
                )
                age = now_mono - float(cached_probe.get("checkedAt") or 0.0)
                if same_sig and (not need_periodic_recheck or age < 5.5):
                    return prev_res
            steps_res = self._ls.call_json(
                LS_SVC,
                "GetCascadeTrajectorySteps",
                {
                    "cascadeId": cid_p,
                    "stepOffset": 0,
                    "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                },
                timeout=4.0,
            )
            if steps_res is not None and isinstance(steps_res.get("steps"), list):
                inspected = self._inspect_steps_activity(steps_res["steps"])
                self._step_probe_cache[cid_p] = {
                    "sig": sig,
                    "checkedAt": now_mono,
                    "result": inspected,
                }
                return inspected
            return (cached_probe.get("result") if cached_probe else None) or {
                "needsDecision": False,
                "decisionSummary": "",
                "backgroundTaskCount": 0,
                "standbySummary": "",
            }

        for cid, sum_obj in sums_raw.items():
            if not isinstance(sum_obj, dict):
                continue
            present_ids.add(cid)
            tm = sum_obj.get("trajectoryMetadata") or {}
            raw_pid = str(sum_obj.get("parentConversationId") or tm.get("parentConversationId") or sum_obj.get("parentId") or "").strip()
            parent_id = raw_pid if (raw_pid and not eq_id(raw_pid, cid)) else ""
            raw_rid = str(sum_obj.get("rootConversationId") or tm.get("rootConversationId") or "").strip()
            root_id = raw_rid if (raw_rid and not eq_id(raw_rid, cid)) else ""
            is_sub = bool(parent_id or root_id or to_int(tm.get("nestingDepth")) > 0 or (sum_obj.get("subagent") is True and not eq_id(raw_pid, cid)))
            ws = extract_workspace_id(sum_obj)
            conv_entry = conv_by_id.get(cid) or {}
            ann = conv_entry.get("annotations") or {}
            sum_ann = sum_obj.get("annotations") if isinstance(sum_obj.get("annotations"), dict) else {}
            st_obj = conv_entry.get("state") or {}
            archived = bool(ann.get("archived") or sum_ann.get("archived"))
            raw_ann_title = str(ann.get("title") or sum_ann.get("title") or "").strip()
            raw_sum_title = str(sum_obj.get("summary") or st_obj.get("summary") or "").strip()
            sum_status_str = str(sum_obj.get("status") or "")
            conv_run_str = str(st_obj.get("runState") or "")
            status_str = f"{sum_status_str}|{conv_run_str}"
            # 双检 status 与 runState，不再因一方为 IDLE 短路漏判
            is_running_conv = any(
                k in s.upper()
                for s in (sum_status_str, conv_run_str)
                for k in ("RUNNING", "CANCELLING")
            )
            if is_running_conv and not is_sub:
                self._seen_running_ids.add(cid)

            base_title = raw_ann_title or raw_sum_title or "未命名会话"
            title = TITLE_TRANSLATOR.resolve_and_schedule(
                cid,
                base_title,
                is_idle=not is_running_conv,
                is_archived=archived,
                from_summary=not bool(raw_ann_title),
                allow_writeback=not archived and not is_sub,
            )

            last_mod_raw = sum_obj.get("lastModifiedTime") or st_obj.get("updateTime")
            last_mod_sec = float(ts_to_ms(last_mod_raw)) / 1000.0
            last_user_in_sec = float(ts_to_ms(sum_obj.get("lastUserInputTime"))) / 1000.0
            raw_desktop_view = sum_ann.get("lastUserViewTime") or ann.get("lastUserViewTime")
            desktop_view_sec = float(ts_to_ms(raw_desktop_view)) / 1000.0 if raw_desktop_view else 0.0
            mobile_view_sec = VIEWED_STORE.get_viewed_ts(cid)
            effective_view_sec = max(desktop_view_sec, mobile_view_sec)
            step_cnt = to_int(sum_obj.get("stepCount"))

            if not is_sub and not archived:
                # 仅对活跃或近 7 天内更新过的非归档主会话探测步骤级待决策与后台待命任务
                should_probe = is_running_conv or (last_mod_sec > 0 and (now_epoch - last_mod_sec) < 7 * 86400)
                step_act = (
                    probe_activity(cid, step_cnt, last_mod_sec, status_str, is_running_conv)
                    if should_probe
                    else {"needsDecision": False, "decisionSummary": "", "backgroundTaskCount": 0, "standbySummary": ""}
                )
                needs_decision = bool(step_act.get("needsDecision")) or ("WAITING" in status_str.upper())
                decision_summary = str(step_act.get("decisionSummary") or ("等待你的决策" if needs_decision else ""))
                bg_count = to_int(step_act.get("backgroundTaskCount"))
                standby_summary = str(step_act.get("standbySummary") or "")

                if needs_decision:
                    activity_mode = "waiting"
                elif is_running_conv:
                    activity_mode = "running"
                elif bg_count > 0:
                    activity_mode = "standby"
                else:
                    activity_mode = "idle"

                # 未查看新回复判定：对齐桌面端原生 lastUserViewTime 与移动端已查看时间戳
                has_assistant_activity = last_mod_sec > 0 and (
                    last_user_in_sec <= 0 or last_mod_sec > last_user_in_sec + 0.5
                )
                has_unread = False
                if activity_mode != "running" and has_assistant_activity:
                    if effective_view_sec > 0:
                        has_unread = last_mod_sec > (effective_view_sec + 1.5)
                    elif cid in self._seen_running_ids or (now_epoch - last_mod_sec) < 86400:
                        has_unread = True

                attention_kind: str | None = None
                attention_label: str | None = None
                if needs_decision:
                    attention_kind = "decision"
                    attention_label = decision_summary or "等待你的决策"
                elif has_unread:
                    attention_kind = "unread"
                    attention_label = "新汇报待查看" if activity_mode == "idle" else (standby_summary or "有新进展待查看")
                elif activity_mode == "standby":
                    attention_label = standby_summary or "后台待命中"

                snap: dict[str, Any] = {
                    "id": cid,
                    "title": title,
                    "activityMode": activity_mode,
                    "hasUnread": has_unread,
                    "needsDecision": needs_decision,
                    "attentionKind": attention_kind,
                    "attentionLabel": attention_label,
                    "backgroundTaskCount": bg_count,
                    "standbySummary": standby_summary or None,
                    "decisionSummary": decision_summary or None,
                    "lastUserViewTime": str(raw_desktop_view) if raw_desktop_view else None,
                    "lastModifiedSec": last_mod_sec,
                    "mobileViewedSec": mobile_view_sec,
                    "updatedAt": str(last_mod_raw) if last_mod_raw else None,
                }
                activity_by_id[cid] = snap

                if is_running_conv:
                    running_items.append({"id": cid, "title": title, "activityMode": activity_mode})
                elif activity_mode == "standby":
                    standby_items.append(
                        {
                            "id": cid,
                            "title": title,
                            "activityMode": "standby",
                            "backgroundTaskCount": bg_count,
                            "summary": standby_summary or "后台任务待命中",
                            "updatedAt": str(last_mod_raw) if last_mod_raw else None,
                        }
                    )

                if attention_kind is not None:
                    attention_items.append(
                        {
                            "id": cid,
                            "title": title,
                            "attentionKind": attention_kind,
                            "activityMode": activity_mode,
                            "label": attention_label or ("等待你的决策" if attention_kind == "decision" else "有新回复未查看"),
                            "backgroundTaskCount": bg_count,
                            "updatedAt": str(last_mod_raw) if last_mod_raw else None,
                            "_sortTs": last_mod_sec,
                        }
                    )

            meta_by_id[cid] = {
                "stepCount": step_cnt,
                "lastModifiedSec": ts_to_sec(sum_obj.get("lastModifiedTime")),
                "createdSec": ts_to_sec(sum_obj.get("createdTime")),
                "subagent": is_sub,
                "parentId": parent_id,
                "workspace": ws,
                "archived": archived,
            }

        # 补充仅在 ListConversations 中出现的运行中会话
        seen_run_ids = {r["id"] for r in running_items}
        for cid, c in conv_by_id.items():
            st_obj = c.get("state") or {}
            ann = c.get("annotations") or {}
            archived_c = bool(ann.get("archived"))
            raw_t_c = str(ann.get("title") or "").strip()
            raw_s_c = str(st_obj.get("summary") or "").strip()
            is_run_c = st_obj.get("runState") in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING")
            resolved_t_c = TITLE_TRANSLATOR.resolve_and_schedule(
                cid,
                raw_t_c or raw_s_c or "运行中会话",
                is_idle=not is_run_c,
                is_archived=archived_c,
                from_summary=not bool(raw_t_c),
                allow_writeback=not archived_c,
            )
            if cid not in seen_run_ids and is_run_c and not archived_c:
                running_items.append({"id": cid, "title": resolved_t_c, "activityMode": "running"})
                self._seen_running_ids.add(cid)
                if cid not in activity_by_id:
                    activity_by_id[cid] = {
                        "id": cid,
                        "title": resolved_t_c,
                        "activityMode": "running",
                        "hasUnread": False,
                        "needsDecision": False,
                        "attentionKind": None,
                        "attentionLabel": None,
                        "backgroundTaskCount": 0,
                        "standbySummary": None,
                        "decisionSummary": None,
                        "lastUserViewTime": None,
                        "lastModifiedSec": float(ts_to_ms(st_obj.get("updateTime"))) / 1000.0,
                        "mobileViewedSec": VIEWED_STORE.get_viewed_ts(cid),
                        "updatedAt": st_obj.get("updateTime"),
                    }

        # 主次排序：待决策优先 -> 未查看新汇报 -> 最新更新时间倒序
        attention_items.sort(
            key=lambda it: (0 if it.get("attentionKind") == "decision" else 1, -float(it.get("_sortTs") or 0.0))
        )
        for it in attention_items:
            it.pop("_sortTs", None)
        standby_items.sort(key=lambda it: str(it.get("updatedAt") or ""), reverse=True)
        # 清理已消失会话的探针缓存
        for old_probe_id in list(self._step_probe_cache.keys()):
            if old_probe_id not in present_ids:
                self._step_probe_cache.pop(old_probe_id, None)

        # 检测需要增量拉取 generatorMetadata 的会话，并立刻同步工作区/父子/归档等元字段与运行态
        stale: list[tuple[str, dict[str, Any], dict[str, Any] | None, int]] = []
        data_changed = False
        immediate_changed = False
        with self._lock:
            for cid, meta in meta_by_id.items():
                cur = self._records.get(cid)
                if cur is None:
                    stale.append((cid, meta, None, 0))
                else:
                    patched = False
                    for fk in ("archived", "subagent", "workspace", "parentId"):
                        if fk == "workspace" and not meta["workspace"]:
                            continue
                        if fk == "parentId" and not meta["parentId"]:
                            continue
                        if cur.get(fk) != meta[fk]:
                            cur[fk] = meta[fk]
                            patched = True
                    if patched:
                        immediate_changed = True
                        data_changed = True

                    need_gm = (
                        meta["stepCount"] != to_int(cur.get("stepCount"))
                        or meta["lastModifiedSec"] > to_int(cur.get("lastModifiedSec"))
                    )
                    if need_gm:
                        gm_off = to_int(cur.get("gmCount"))
                        stale.append((cid, meta, dict(cur), gm_off))

            # 仅当 GetAllCascadeTrajectories 本轮真实返回数据时，才把不在在线摘要中的历史本地记录标为归档
            if trajs_resp is not None:
                for old_cid, old_rec in list(self._records.items()):
                    if old_cid not in present_ids and old_rec.get("days"):
                        if not old_rec.get("archived"):
                            old_rec["archived"] = True
                            immediate_changed = True
                            data_changed = True

            if (
                running_items != self._running_items
                or standby_items != self._standby_items
                or attention_items != self._attention_items
                or activity_by_id != self._activity_by_id
            ):
                self._running_items = running_items
                self._standby_items = standby_items
                self._attention_items = attention_items
                self._activity_by_id = activity_by_id
                immediate_changed = True
                data_changed = True

            if immediate_changed:
                self._revision += 1
                self._dirty_cache = True

        if trajs_resp is not None:
            PUSH.observe(activity_by_id, conv_by_id)

        # 按最近更新优先增量拉取（单轮最多拉取 8 个避免阻塞，剩余下轮快速补齐）
        stale.sort(key=lambda it: it[1]["lastModifiedSec"], reverse=True)
        batch_changed = False
        for cid, meta, prev_rec, gm_off in stale[:8]:
            all_gm: list[dict[str, Any]] = []
            offset = gm_off
            while True:
                gm_resp = self._ls.call_json(
                    LS_SVC,
                    "GetCascadeTrajectoryGeneratorMetadata",
                    {"cascadeId": cid, "generatorMetadataOffset": offset, "includeMessages": False},
                    timeout=5.0,
                )
                if not gm_resp:
                    break
                items = gm_resp.get("generatorMetadata") or gm_resp.get("generatorMetadatas") or []
                if not items:
                    break
                all_gm.extend(items)
                offset += len(items)
                total_gm = gm_resp.get("numTotalGeneratorMetadata")
                if total_gm is None or offset >= to_int(total_gm):
                    break

            if all_gm:
                new_rec = self._analyze_gm_delta(cid, all_gm, meta, prev_rec, gm_off)
                if new_rec:
                    with self._lock:
                        self._records[cid] = new_rec
                    batch_changed = True
            elif prev_rec is not None:
                with self._lock:
                    cur = self._records.get(cid)
                    if cur:
                        cur["stepCount"] = meta["stepCount"]
                        cur["lastModifiedSec"] = meta["lastModifiedSec"]
                        cur["archived"] = meta["archived"]
                        if meta["workspace"]:
                            cur["workspace"] = meta["workspace"]
                        if meta["parentId"]:
                            cur["parentId"] = meta["parentId"]
                        cur["subagent"] = meta["subagent"]
                        batch_changed = True
            else:
                # 0-GM 空会话同样写入占位记录，防止反复占据 stale[:8] 配额饿死其他会话统计
                with self._lock:
                    self._records[cid] = {
                        "cascadeId": cid,
                        "stepCount": meta["stepCount"],
                        "lastModifiedSec": meta["lastModifiedSec"],
                        "createdSec": meta["createdSec"],
                        "gmCount": 0,
                        "subagent": meta["subagent"],
                        "parentId": meta["parentId"],
                        "workspace": meta["workspace"],
                        "archived": meta["archived"],
                        "days": {},
                        "models": {},
                    }
                batch_changed = True

        if batch_changed:
            with self._lock:
                self._revision += 1
                self._dirty_cache = True

        with self._lock:
            should_save = self._dirty_cache
        if should_save:
            self._save_disk_cache()

    def _run_loop(self) -> None:
        while True:
            try:
                self._sync_once()
            except Exception:
                pass
            # 在线态每 2.5s 增量追踪；Antigravity 不在线时降频到 8s 仅做轻量 pid/port 探活
            interval = 2.5 if self.is_antigravity_online() else 8.0
            time.sleep(interval)

    def is_antigravity_online(self) -> bool:
        with self._lock:
            return self._antigravity_online

    def get_model_map_copy(self) -> dict[str, str]:
        with self._lock:
            return dict(self._model_map)

    def get_tokens_by_workspace_label(self) -> dict[str, int]:
        """按工作区目录名统计所有会话历史总 Token，供项目卡片聚合展示"""
        with self._lock:
            records = list(self._records.values())
        by_id: dict[str, dict[str, Any]] = {r["cascadeId"]: r for r in records if r.get("cascadeId")}
        totals: dict[str, int] = {}
        for rec in records:
            days_map = rec.get("days")
            if not isinstance(days_map, dict):
                continue
            ws = ""
            c: dict[str, Any] | None = rec
            for _ in range(5):
                if not c:
                    break
                val = str(c.get("workspace") or "").strip()
                if val:
                    ws = val
                    break
                pid = c.get("parentId")
                if not pid or eq_id(pid, c.get("cascadeId")):
                    break
                c = by_id.get(pid)
            rec_tok = sum(to_int(d.get("total")) for d in days_map.values() if isinstance(d, dict))
            if rec_tok > 0:
                totals[ws] = totals.get(ws, 0) + rec_tok
        return totals

    def get_health_flags(self) -> dict[str, Any]:
        online = self._ls.is_online
        with self._lock:
            waiting_cnt = sum(1 for it in self._attention_items if it.get("attentionKind") == "decision")
            unread_cnt = sum(1 for it in self._attention_items if it.get("attentionKind") == "unread")
            return {
                "antigravityOnline": online,
                "studioRevision": self._revision,
                "runningConversations": len(self._running_items),
                "standbyConversations": len(self._standby_items),
                "waitingDecisionCount": waiting_cnt,
                "unreadConversations": unread_cnt,
                "attentionCount": len(self._attention_items),
            }

    def get_model_catalog(self) -> dict[str, Any]:
        with self._lock:
            need_fetch = self._last_user_status is None
        if self._ls.is_online and need_fetch:
            self.refresh_quotas_and_models(force_refresh=False)
        with self._lock:
            return dict(self._model_catalog)

    def get_quota_groups(self) -> list[dict[str, Any]]:
        with self._lock:
            return list(self._quota_groups)

    def resolve_model_or_alias(self, model_id: str | None) -> dict[str, Any] | None:
        raw = str(model_id or "").strip()
        if not raw:
            return None
        if raw.startswith("MODEL_PLACEHOLDER_") or raw.startswith("MODEL_"):
            return {"model": raw}

        raw = _helium_id(raw) or raw
        if raw == HELIUM_ID:
            raw += "-high"
        with self._lock:
            cached = self._model_id_to_alias.get(raw) or self._model_id_to_alias.get(raw.lower())
        if cached:
            return dict(cached)

        if self._ls.is_online:
            self.refresh_quotas_and_models(force_refresh=False)
            with self._lock:
                cached = self._model_id_to_alias.get(raw) or self._model_id_to_alias.get(raw.lower())
            if cached:
                return dict(cached)
        return None

    def resolve_planner_config(self, model_id: str | None) -> tuple[dict[str, Any] | None, dict[str, Any] | None]:
        """解析模型标识为 Language Server plannerConfig；双模型支持按规划核 + 推理强度下发"""
        raw = str(model_id or "").strip()
        if not raw:
            return None, None

        m_orch = re.match(
            r"^(?:gemini-pro-)?orchestrator(?:-(neon|carbon|argon))?-(low|medium|high|xhigh)$",
            raw,
            re.IGNORECASE,
        )
        if m_orch:
            planner = (m_orch.group(1) or "carbon").lower()
            eff = m_orch.group(2).lower()
            if planner in ("carbon", "argon") and eff == "xhigh":
                eff = "high"

            plan_alias = self.resolve_model_or_alias(f"gemini-4-{planner}-{eff}")
            exec_alias = self.resolve_model_or_alias(f"gemini-4-hydrogen-{eff}")
            legacy_id = {
                "neon": "gemini-pro-orchestrator-neon",
                "argon": "gemini-pro-orchestrator-argon",
            }.get(planner, "gemini-pro-orchestrator")
            fallback_alias = self.resolve_model_or_alias(legacy_id)
            fallback_cfg = {"requestedModel": fallback_alias} if fallback_alias else None

            if plan_alias and exec_alias and plan_alias.get("model") and exec_alias.get("model"):
                primary_cfg: dict[str, Any] = {
                    "requestedModel": plan_alias,
                    "planModel": plan_alias["model"],
                    "planExecuteConfig": {
                        "executionModel": exec_alias["model"],
                    },
                }
                return primary_cfg, fallback_cfg

            if fallback_cfg:
                return fallback_cfg, None
            return None, None

        alias_obj = self.resolve_model_or_alias(raw)
        if alias_obj:
            return {"requestedModel": alias_obj}, None
        return None, None

    def build_overview(
        self,
        range_id: str = "all",
        workspace_filter: str = "all",
        include_archived: bool = True,
        client_rev: int | None = None,
        lite: bool = False,
    ) -> dict[str, Any] | None:
        online = self._ls.is_online
        with self._lock:
            rev = self._revision
            if client_rev is not None and client_rev == rev:
                return None
            records = list(self._records.values())
            running_items = list(self._running_items)
            standby_items = list(self._standby_items)
            attention_items = list(self._attention_items)
            showcase_ids = _get_showcase_ids()
            if showcase_ids:
                running_items = [it for it in running_items if str(it.get("id") or "") in showcase_ids]
                standby_items = [it for it in standby_items if str(it.get("id") or "") in showcase_ids]
                attention_items = [it for it in attention_items if str(it.get("id") or "") in showcase_ids]
            quota_groups = list(self._quota_groups)
            quota_updated = self._quota_updated_at
            detected_ws = self._detected_workspace

        if range_id not in ("all", "30d", "7d"):
            range_id = "all"
        if not workspace_filter:
            workspace_filter = "all"

        local_now = datetime.datetime.now().astimezone()
        today_date = local_now.date()
        range_days = {"all": 0, "30d": 30, "7d": 7}[range_id]
        start_key = (today_date - datetime.timedelta(days=range_days - 1)).isoformat() if range_days > 0 else None

        def in_range(dk: str) -> bool:
            return start_key is None or dk >= start_key

        by_id: dict[str, dict[str, Any]] = {r["cascadeId"]: r for r in records if r.get("cascadeId")}

        def walk_rec(rec: dict[str, Any], field: str) -> Any:
            c: dict[str, Any] | None = rec
            for _ in range(5):
                if not c:
                    break
                val = c.get(field)
                if val:
                    return val
                pid = c.get("parentId")
                if not pid or eq_id(pid, c.get("cascadeId")):
                    break
                c = by_id.get(pid)
            return None

        total_tokens = 0
        main_tokens = 0
        subagent_tokens = 0
        total_calls = 0
        total_input = 0
        total_cache_read = 0
        weekly_input = 0
        weekly_output = 0
        weekly_cache = 0
        last_24h_tokens = 0
        has_arch = False

        session_set: set[str] = set()
        act_set: set[str] = set()
        arch_set: set[str] = set()
        sub_session_set: set[str] = set()
        active_days_set: set[str] = set()
        hour_counts = [0] * 24

        model_totals: dict[str, dict[str, Any]] = {}
        all_day_totals: dict[str, int] = {}
        all_day_models: dict[str, dict[str, int]] = {}
        all_day_turns: dict[str, int] = {}
        ws_map: dict[str, dict[str, Any]] = {}

        week_7d_start = (today_date - datetime.timedelta(days=6)).isoformat()
        yesterday_key = (today_date - datetime.timedelta(days=1)).isoformat()
        today_key = today_date.isoformat()

        for idx, rec in enumerate(records):
            days_map = rec.get("days")
            if not isinstance(days_map, dict):
                continue
            rid = str(rec.get("cascadeId") or idx)
            is_sub = bool(rec.get("subagent") and not eq_id(rec.get("parentId"), rid))
            is_arch = bool(walk_rec(rec, "archived"))
            if not is_sub and is_arch:
                has_arch = True
            ws_id = str(walk_rec(rec, "workspace") or "")
            match_ws = workspace_filter == "all" or ws_id == workspace_filter

            if not is_sub and is_arch and match_ws:
                if any(in_range(dk) and (to_int(d.get("total")) > 0 or to_int(d.get("calls")) > 0) for dk, d in days_map.items() if isinstance(d, dict)):
                    arch_set.add(rid)

            if not include_archived and is_arch:
                continue

            ws_entry = ws_map.setdefault(ws_id, {"id": ws_id, "tokens": 0, "sessions": set()}) if ws_id else None
            counted_in_range = False

            for dk, day in days_map.items():
                if not isinstance(day, dict):
                    continue
                d_total = to_int(day.get("total"))
                d_calls = to_int(day.get("calls"))
                d_in = to_int(day.get("input"))
                d_out = to_int(day.get("output"))
                d_cr = to_int(day.get("cacheRead"))
                d_cw = to_int(day.get("cacheWrite"))
                ok_range = in_range(dk)

                if ws_entry is not None and ok_range:
                    ws_entry["tokens"] += d_total
                    if not is_sub and (d_total > 0 or d_calls > 0):
                        ws_entry["sessions"].add(rid)

                if not match_ws:
                    continue

                all_day_totals[dk] = all_day_totals.get(dk, 0) + d_total
                all_day_turns[dk] = all_day_turns.get(dk, 0) + d_calls
                if isinstance(day.get("models"), dict):
                    dm = all_day_models.setdefault(dk, {})
                    for mk, mv in day["models"].items():
                        if isinstance(mv, dict):
                            dm[mk] = dm.get(mk, 0) + to_int(mv.get("total"))

                if dk >= week_7d_start:
                    weekly_input += d_in
                    weekly_output += d_out
                    weekly_cache += d_cr
                if dk in (today_key, yesterday_key):
                    last_24h_tokens += d_in + d_out

                if not ok_range:
                    continue

                if d_total > 0 or d_calls > 0:
                    active_days_set.add(dk)
                    if is_sub:
                        sub_session_set.add(rid)
                    elif not counted_in_range:
                        session_set.add(rid)
                        if not is_arch:
                            act_set.add(rid)
                        counted_in_range = True

                total_tokens += d_total
                if is_sub:
                    subagent_tokens += d_total
                else:
                    main_tokens += d_total
                total_calls += d_calls
                total_input += d_in + d_cr + d_cw
                total_cache_read += d_cr

                hrs = day.get("hours")
                if isinstance(hrs, list):
                    for h in range(min(24, len(hrs))):
                        hour_counts[h] += to_int(hrs[h])

                if isinstance(day.get("models"), dict):
                    for m_id, m_data in day["models"].items():
                        if not isinstance(m_data, dict):
                            continue
                        me = model_totals.setdefault(
                            m_id,
                            {
                                "id": m_id,
                                "input": 0,
                                "output": 0,
                                "cacheRead": 0,
                                "cacheWrite": 0,
                                "tokens": 0,
                                "subagentTokens": 0,
                                "calls": 0,
                                "sessionsSet": set(),
                            },
                        )
                        m_tok = to_int(m_data.get("total"))
                        me["input"] += to_int(m_data.get("input"))
                        me["output"] += to_int(m_data.get("output"))
                        me["cacheRead"] += to_int(m_data.get("cacheRead"))
                        me["cacheWrite"] += to_int(m_data.get("cacheWrite"))
                        me["calls"] += to_int(m_data.get("calls"))
                        me["tokens"] += m_tok
                        if is_sub:
                            me["subagentTokens"] += m_tok
                        else:
                            me["sessionsSet"].add(rid)

        best_hour = max(range(24), key=lambda h: hour_counts[h]) if sum(hour_counts) > 0 else None
        peak_hour = format_home_hour_zh(best_hour) if best_hour is not None else None

        models_out: list[dict[str, Any]] = []
        total_all_model_tok = max(1, sum(m["tokens"] for m in model_totals.values()))
        for m in model_totals.values():
            m_inp = m["input"] + m["cacheRead"] + m["cacheWrite"]
            models_out.append(
                {
                    "id": m["id"],
                    "tokens": m["tokens"],
                    "input": m["input"],
                    "output": m["output"],
                    "cacheRead": m["cacheRead"],
                    "cacheWrite": m["cacheWrite"],
                    "subagentTokens": m["subagentTokens"],
                    "calls": m["calls"],
                    "sessions": len(m["sessionsSet"]),
                    "cacheHitRate": round(m["cacheRead"] / m_inp, 4) if m_inp > 0 else None,
                    "share": round(m["tokens"] / total_all_model_tok, 4),
                    "camp": detect_model_camp(m["id"]),
                }
            )
        models_out.sort(key=lambda x: (-x["tokens"], -x["calls"], x["id"]))

        workspaces_out: list[dict[str, Any]] = []
        heat_cells: list[dict[str, Any]] = []
        heat_peak = 0
        model_days_out: list[dict[str, Any]] = []
        daily_trend: list[dict[str, Any]] = []
        top_models: list[dict[str, Any]] = []
        active_days_last_7 = 0

        if lite:
            for offset in range(6, -1, -1):
                dk = (today_date - datetime.timedelta(days=offset)).isoformat()
                if all_day_turns.get(dk, 0) > 0:
                    active_days_last_7 += 1
        else:
            pm = globals().get("PROJECTS_MANAGER")
            for w in ws_map.values():
                if not (w["tokens"] > 0 or w["sessions"]):
                    continue
                item: dict[str, Any] = {
                    "id": w["id"],
                    "tokens": w["tokens"],
                    "sessions": len(w["sessions"]),
                    "isCurrent": bool(detected_ws and w["id"] == detected_ws),
                }
                if pm is not None:
                    matched = pm.match_workspace_label(w["id"])
                    if matched:
                        item["projectId"] = matched.get("id")
                        if matched.get("primaryPath"):
                            item["primaryPath"] = matched["primaryPath"]
                workspaces_out.append(item)
            workspaces_out.sort(key=lambda x: (-x["tokens"], x["id"]))

            # 26 周热力图（182~188 格，起始对齐回周日，与 usage-core.js homeHeatGrid 完全一致）
            start_heat = today_date - datetime.timedelta(days=26 * 7 - 1)
            # Python weekday(): Mon=0..Sun=6 -> JS getDay() Sun=0..Sat=6 is (weekday() + 1) % 7
            js_day = (start_heat.weekday() + 1) % 7
            start_heat = start_heat - datetime.timedelta(days=js_day)
            cursor = start_heat
            while cursor <= today_date:
                dk = cursor.isoformat()
                tok = all_day_totals.get(dk, 0)
                if tok > heat_peak:
                    heat_peak = tok
                heat_cells.append({"date": dk, "tokens": tok, "level": 0})
                cursor += datetime.timedelta(days=1)
            if heat_peak > 0:
                for cell in heat_cells:
                    if cell["tokens"] > 0:
                        lv = -(-cell["tokens"] * 5 // heat_peak)  # ceil(tokens / peak * 5)
                        cell["level"] = max(1, min(5, lv))

            # 近 30d / 7d 每日分模型趋势
            chart_span = 7 if range_id == "7d" else 30
            chart_start = (today_date - datetime.timedelta(days=chart_span - 1)).isoformat()
            for dk in sorted(k for k in all_day_models.keys() if k >= chart_start):
                parts = dk.split("-")
                lbl = f"{int(parts[1])}/{int(parts[2])}" if len(parts) == 3 else dk
                mods = all_day_models[dk]
                model_days_out.append(
                    {
                        "date": dk,
                        "label": lbl,
                        "totalTokens": sum(mods.values()),
                        "models": mods,
                    }
                )

            # 兼容保留近 7 日 dailyTrend & topModels
            for offset in range(6, -1, -1):
                d = today_date - datetime.timedelta(days=offset)
                dk = d.isoformat()
                turns_d = all_day_turns.get(dk, 0)
                if turns_d > 0:
                    active_days_last_7 += 1
                daily_trend.append(
                    {
                        "dateKey": dk,
                        "label": f"{d.month}/{d.day}",
                        "billableTokens": all_day_totals.get(dk, 0),
                        "totalTokens": all_day_totals.get(dk, 0),
                        "turns": turns_d,
                    }
                )

            total_call_denom = max(1, sum(m["calls"] for m in models_out))
            top_models = [
                {"name": m["id"], "count": m["calls"], "share": round(m["calls"] / total_call_denom, 3)}
                for m in models_out[:5]
            ]

        cache_rate_pct = round((total_cache_read / total_input) * 100.0, 1) if total_input > 0 else 0.0
        days_until_monday = (7 - today_date.weekday()) % 7 or 7
        sess_cnt = max(1, len(session_set))
        favorite_model = models_out[0]["id"] if models_out else None
        avg_out_per_conv = int(sum(m["output"] for m in models_out) / sess_cnt)

        return {
            "revision": rev,
            "generatedAt": utc_now_iso(),
            "hostname": socket.gethostname().removesuffix(".local"),
            "antigravityOnline": online,
            "range": range_id,
            "workspace": workspace_filter,
            "includeArchived": include_archived,
            "detectedWorkspace": detected_ws,
            "runningConversations": len(running_items),
            "runningItems": running_items,
            "standbyConversations": len(standby_items),
            "standbyItems": standby_items,
            "attentionCount": len(attention_items),
            "waitingDecisionCount": sum(1 for it in attention_items if it.get("attentionKind") == "decision"),
            "unreadConversations": sum(1 for it in attention_items if it.get("attentionKind") == "unread"),
            "attentionItems": attention_items,
            "totalConversations": len(session_set),
            # Studio 6 KPI
            "sessions": len(session_set),
            "activeSessions": len(act_set),
            "archivedSessions": len(arch_set),
            "hasArchived": has_arch,
            "subagentSessions": len(sub_session_set),
            "calls": total_calls,
            "totalTokens": total_tokens,
            "mainTokens": main_tokens,
            "subagentTokens": subagent_tokens,
            "totalInput": total_input,
            "cacheReadTokens": total_cache_read,
            "cacheHitRate": cache_rate_pct,
            "activeDays": len(active_days_set),
            "peakHour": peak_hour,
            "favoriteModel": favorite_model,
            # 热力图 & 趣味比喻 & 模型图表 & 工作区 & 真实配额池
            "heatCells": heat_cells,
            "heatPeak": heat_peak,
            "funBook": None if lite else compute_fun_book(total_tokens, self._book_seed),
            "models": [] if lite else models_out,
            "modelDays": model_days_out,
            "workspaces": workspaces_out,
            "quotaGroups": quota_groups,
            "quotaUpdatedAt": quota_updated,
            # 兼容旧字段
            "weeklyBillableTokens": weekly_input + weekly_output,
            "weeklyInputTokens": weekly_input,
            "weeklyOutputTokens": weekly_output,
            "weeklyCacheReadTokens": weekly_cache,
            "daysUntilWeeklyReset": days_until_monday,
            "avgTokensPerConversation": int(total_tokens / sess_cnt),
            "avgOutputPerConversation": avg_out_per_conv,
            "avgTokensPerTurn": int(total_tokens / max(1, total_calls)),
            "avgTurnsPerConversation": round(total_calls / sess_cnt, 1),
            "last24hTokens": last_24h_tokens,
            "peakHourRange": peak_hour or "暂无记录",
            "activeDaysLast7": active_days_last_7,
            "dailyTrend": daily_trend,
            "topModels": top_models,
            "topTools": [],
            "conversationRates": [],
        }


# ---------------------------------------------------------------------------
# 对话历史与本地兜底存储
# ---------------------------------------------------------------------------

USER_REQUEST_RE = re.compile(r"<USER_REQUEST>\s*(.*?)\s*</USER_REQUEST>", re.DOTALL)


def extract_user_text(raw: str) -> str | None:
    if not raw:
        return None
    m = USER_REQUEST_RE.search(raw)
    if m:
        return m.group(1).strip()
    if "<SYSTEM_MESSAGE>" in raw and "<USER_REQUEST>" not in raw:
        return None
    cleaned = raw.strip()
    return cleaned if cleaned else None


def read_transcript_messages(conv_id: str, model_map: dict[str, str] | None = None) -> list[dict[str, Any]]:
    logs_dir = _safe_brain_subpath(conv_id, ".system_generated", "logs")
    if logs_dir is None:
        return []
    full_path = logs_dir / "transcript_full.jsonl"
    compact_path = logs_dir / "transcript.jsonl"
    path = full_path if full_path.exists() else compact_path
    if not path.exists():
        return []

    try:
        lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
    except Exception:
        return []

    parsed_entries: list[tuple[int, dict[str, Any], float | None]] = []
    first_known_ts: float | None = None
    for idx, line in enumerate(lines):
        if not line.strip():
            continue
        try:
            obj = json.loads(line)
        except Exception:
            continue
        if not isinstance(obj, dict):
            continue
        dt = parse_iso_time(obj.get("created_at") or obj.get("createdAt") or obj.get("timestamp"))
        row_ts = dt.timestamp() if dt is not None else None
        if row_ts is not None and first_known_ts is None:
            first_known_ts = row_ts
        parsed_entries.append((idx, obj, row_ts))

    messages: list[dict[str, Any]] = []
    pending_thinking: list[str] = []
    pending_tools: list[dict[str, Any]] = []
    pending_model: str | None = None
    pending_created: float | None = None
    last_known_ts: float | None = first_known_ts
    fallback_now: float | None = None
    mmap = model_map or {}

    def resolve_fallback_ts() -> float:
        nonlocal fallback_now
        if last_known_ts is not None:
            return last_known_ts
        if fallback_now is None:
            fallback_now = time.time()
        return fallback_now

    def flush_pending(content_text: str, model_raw: str | None, created_ts: float | None) -> None:
        nonlocal pending_thinking, pending_tools, pending_model, pending_created
        thinking_joined = "\n\n".join(t for t in pending_thinking if t.strip())
        if not content_text.strip() and not thinking_joined and not pending_tools:
            pending_created = None
            return
        eff_ts = pending_created if pending_created is not None else (created_ts if created_ts is not None else resolve_fallback_ts())
        messages.append(
            {
                "id": f"msg-{conv_id}-{len(messages)}",
                "role": "assistant",
                "content": content_text.strip(),
                "thinking": thinking_joined,
                "isThinkingActive": False,
                "isStreaming": False,
                "toolCalls": pending_tools,
                "approvals": [],
                "artifacts": [],
                "createdAt": eff_ts,
                "modelLabel": clean_model_display(model_raw or pending_model or "", mmap),
            }
        )
        pending_thinking = []
        pending_tools = []
        pending_model = None
        pending_created = None

    for idx, obj, row_ts in parsed_entries:
        step_type = obj.get("type", "")
        if row_ts is not None:
            ts = row_ts
            last_known_ts = ts
        else:
            ts = resolve_fallback_ts()

        if step_type == "USER_INPUT":
            user_text = extract_user_text(obj.get("content") or "")
            if not user_text:
                continue
            if pending_thinking or pending_tools:
                flush_pending("", pending_model, pending_created)
            messages.append(
                {
                    "id": f"user-{conv_id}-{idx}",
                    "role": "user",
                    "content": user_text,
                    "thinking": "",
                    "isThinkingActive": False,
                    "isStreaming": False,
                    "toolCalls": [],
                    "approvals": [],
                    "artifacts": [],
                    "createdAt": ts,
                }
            )
        elif step_type == "PLANNER_RESPONSE":
            thinking = (obj.get("thinking") or "").strip()
            content = (obj.get("content") or "").strip()
            model_raw = obj.get("model") or pending_model
            pending_model = model_raw
            if pending_created is None:
                pending_created = ts

            if thinking:
                pending_thinking.append(thinking)

            for t_idx, call in enumerate(obj.get("tool_calls") or []):
                tname = call.get("name") or "工具"
                if tname in ("update_focus", "update_steps"):
                    continue
                args = call.get("args")
                args_str = json.dumps(args, ensure_ascii=False, indent=2) if isinstance(args, (dict, list)) else str(args or "")
                summary = pretty_tool_category(tname)
                if isinstance(args, dict):
                    if args.get("toolSummary"):
                        summary = str(args["toolSummary"])
                    elif args.get("Path"):
                        summary = f"{pretty_tool_category(tname)} · {os.path.basename(str(args['Path']))}"
                pending_tools.append(
                    {
                        "id": f"tool-{conv_id}-{idx}-{t_idx}",
                        "name": tname,
                        "summary": summary,
                        "arguments": args_str[:600],
                        "output": None,
                        "status": "completed",
                        "startedAt": ts,
                        "finishedAt": ts + 0.5,
                    }
                )

            if content:
                flush_pending(content, model_raw, ts)

    if pending_thinking or pending_tools:
        flush_pending("", pending_model, pending_created)

    return messages


def parse_thinking_duration_sec(raw: Any) -> float | None:
    if isinstance(raw, (int, float)):
        v = float(raw)
        return round(v, 2) if v > 0 else None
    if isinstance(raw, str):
        s = raw.strip().lower()
        if s.endswith("s"):
            s = s[:-1].strip()
        try:
            v = float(s)
            return round(v, 2) if v > 0 else None
        except Exception:
            return None
    return None


NON_TOOL_STEP_TYPES = {
    "CORTEX_STEP_TYPE_USER_INPUT",
    "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
    "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
    "CORTEX_STEP_TYPE_CHECKPOINT",
    "CORTEX_STEP_TYPE_EPHEMERAL_MESSAGE",
    "CORTEX_STEP_TYPE_TASK_BOUNDARY",
    "CORTEX_STEP_TYPE_NOTIFY_USER",
    "CORTEX_STEP_TYPE_SUGGESTED_RESPONSES",
    "CORTEX_STEP_TYPE_ERROR_MESSAGE",
    "CORTEX_STEP_TYPE_UNSPECIFIED",
}


def _extract_error_message_from_step(step: dict[str, Any]) -> str:
    """从 CORTEX_STEP_TYPE_ERROR_MESSAGE 步骤中安全提取可读错误文案。"""
    if not isinstance(step, dict):
        return ""
    candidates: list[Any] = []
    em = step.get("errorMessage")
    if isinstance(em, dict):
        inner = em.get("error")
        if isinstance(inner, dict):
            candidates.extend(
                [
                    inner.get("userErrorMessage"),
                    inner.get("shortError"),
                    inner.get("message"),
                    inner.get("details"),
                ]
            )
        elif isinstance(inner, str):
            candidates.append(inner)
        candidates.extend(
            [
                em.get("userErrorMessage"),
                em.get("shortError"),
                em.get("message"),
                em.get("text"),
                em.get("errorMessage"),
            ]
        )
    elif isinstance(em, str):
        candidates.append(em)

    top_err = step.get("error")
    if isinstance(top_err, dict):
        candidates.extend(
            [
                top_err.get("userErrorMessage"),
                top_err.get("shortError"),
                top_err.get("message"),
            ]
        )
    elif isinstance(top_err, str):
        candidates.append(top_err)

    for c in candidates:
        if isinstance(c, str):
            s = c.strip()
            if s:
                return s
    return ""

ACTIVE_STEP_STATUSES = {
    "CORTEX_STEP_STATUS_RUNNING",
    "CORTEX_STEP_STATUS_GENERATING",
    "CORTEX_STEP_STATUS_PENDING",
    "CORTEX_STEP_STATUS_QUEUED",
    "CORTEX_STEP_STATUS_WAITING",
}

TERMINAL_STEP_STATUSES = {
    "CORTEX_STEP_STATUS_DONE",
    "CORTEX_STEP_STATUS_ERROR",
    "CORTEX_STEP_STATUS_CANCELED",
    "CORTEX_STEP_STATUS_HALTED",
    "CORTEX_STEP_STATUS_INTERRUPTED",
    "CORTEX_STEP_STATUS_INVALID",
    "CORTEX_STEP_STATUS_CLEARED",
}

_EXT_TO_LANG = {
    ".swift": "swift",
    ".py": "python",
    ".js": "javascript",
    ".mjs": "javascript",
    ".cjs": "javascript",
    ".jsx": "jsx",
    ".ts": "typescript",
    ".tsx": "tsx",
    ".json": "json",
    ".md": "markdown",
    ".markdown": "markdown",
    ".html": "html",
    ".htm": "html",
    ".css": "css",
    ".scss": "css",
    ".sh": "bash",
    ".zsh": "bash",
    ".bash": "bash",
    ".yml": "yaml",
    ".yaml": "yaml",
    ".toml": "toml",
    ".xml": "xml",
    ".plist": "xml",
    ".sql": "sql",
    ".go": "go",
    ".rs": "rust",
    ".kt": "kotlin",
    ".kts": "kotlin",
    ".java": "java",
    ".c": "c",
    ".h": "c",
    ".cpp": "cpp",
    ".cc": "cpp",
    ".hpp": "cpp",
    ".m": "objc",
    ".mm": "objc",
    ".rb": "ruby",
    ".php": "php",
    ".txt": "text",
    ".log": "text",
    ".diff": "diff",
    ".patch": "diff",
}

_SENSITIVE_PATH_PARTS = {
    ".ssh",
    ".gnupg",
    ".aws",
    ".kube",
    "Keychains",
    "Cookies",
    ".gravityremote",
    ".netrc",
    ".git-credentials",
    ".npmrc",
    ".pypirc",
}

_SENSITIVE_FILE_NAMES = {
    "id_rsa",
    "id_ed25519",
    "id_ecdsa",
    "id_dsa",
    "bridge_token",
    ".env",
    ".env.local",
    ".env.production",
    ".env.secret",
    "credentials.json",
    "secrets.json",
}

def _encode_etag_token(raw: str) -> str:
    """将任意 UTF-8 字符串编码为纯 ASCII ETag 安全片段，避免 http.server latin-1 崩溃。"""
    return urllib.parse.quote(str(raw or ""), safe="-._~")


def _uri_to_local_path(raw: str) -> tuple[str, int | None, int | None]:
    """解析 file:///path#L10-L20 或本地路径，兼容单次与双重 URL 编码中文路径。"""
    s = (raw or "").strip()
    if not s:
        return "", None, None
    start_line: int | None = None
    end_line: int | None = None
    fragment = ""
    if s.startswith("file://"):
        parsed = urllib.parse.urlparse(s)
        fragment = parsed.fragment or ""
        path_str = urllib.parse.unquote(parsed.path or "")
    else:
        if "#" in s:
            s, fragment = s.split("#", 1)
        path_str = urllib.parse.unquote(s)

    # 兼容被二次 URL 编码的中文/空格路径（例如 %25E4%25B8%25AA -> %E4%B8%AA -> 个人）
    if path_str and "%" in path_str:
        try:
            exists_once = os.path.exists(path_str)
        except OSError:
            exists_once = False
        if not exists_once:
            decoded_twice = urllib.parse.unquote(path_str)
            if decoded_twice != path_str:
                try:
                    if os.path.exists(decoded_twice) or "%25" in s or re.search(r"%[0-9A-Fa-f]{2}", path_str):
                        path_str = decoded_twice
                except OSError:
                    path_str = decoded_twice

    if fragment:
        m = re.match(r"^[Ll](\d+)(?:-[Ll]?(\d+))?$", fragment.strip())
        if m:
            start_line = int(m.group(1))
            end_line = int(m.group(2)) if m.group(2) else start_line
    return path_str, start_line, end_line


def _local_path_to_file_uri(path_str: str) -> str:
    s = (path_str or "").strip()
    if not s:
        return ""
    if s.startswith("file://"):
        decoded, _, _ = _uri_to_local_path(s)
        if decoded:
            s = decoded
        else:
            return s
    return "file://" + urllib.parse.quote(s, safe="/:@!$&'()*+,;=-._~")


def _detect_language_from_path(path_str: str) -> str:
    low_name = os.path.basename(path_str).lower()
    if low_name == "dockerfile":
        return "bash"
    if low_name in ("makefile", "podfile", "gemfile"):
        return "ruby" if low_name != "makefile" else "bash"
    _, ext = os.path.splitext(low_name)
    return _EXT_TO_LANG.get(ext, "")


def _relative_display_path(path_str: str) -> str:
    if not path_str:
        return ""
    home = str(Path.home())
    candidates = [WORKSPACE_DIR, str(BRAIN_DIR), home]
    for base in candidates:
        if not base:
            continue
        base_norm = base.rstrip("/") + "/"
        if path_str.startswith(base_norm):
            rel = path_str[len(base_norm):]
            if base == home:
                return "~/" + rel
            return rel
    return path_str


def _has_sensitive_component(resolved: Path) -> bool:
    for part in resolved.parts:
        if part in _SENSITIVE_PATH_PARTS:
            return True
    if resolved.name.lower() in _SENSITIVE_FILE_NAMES:
        return True
    return False


def _is_safe_browse_dir(target: Path) -> bool:
    try:
        resolved = target.expanduser().resolve()
    except Exception:
        return False
    if _has_sensitive_component(resolved):
        return False
    home = Path.home().resolve()
    try:
        resolved.relative_to(home)
        return True
    except ValueError:
        return False


def _is_safe_preview_path(target: Path, media_only: bool = False) -> bool:
    try:
        resolved = target.expanduser().resolve()
    except Exception:
        return False
    if not resolved.exists() or not resolved.is_file():
        return False
    if _has_sensitive_component(resolved):
        return False
    if media_only:
        allowed_roots = [
            BRAIN_DIR.resolve(),
            (Path.home() / "Desktop").resolve(),
            (Path.home() / "Downloads").resolve(),
            Path(WORKSPACE_DIR).resolve(),
        ]
        pm = globals().get("PROJECTS_MANAGER")
        if pm is not None:
            for p_root in pm.get_registered_folder_paths():
                if p_root not in allowed_roots:
                    allowed_roots.append(p_root)
    else:
        allowed_roots = [Path.home().resolve(), Path(WORKSPACE_DIR).resolve(), APP_DATA_DIR.resolve()]
    for root in allowed_roots:
        try:
            resolved.relative_to(root)
            return True
        except ValueError:
            continue
    return False


def _build_unified_diff_hunks(
    original: str,
    modified: str,
    context_lines: int = 3,
    max_lines: int = 1400,
) -> tuple[list[dict[str, Any]], bool]:
    orig_lines = original.splitlines()
    mod_lines = modified.splitlines()
    sm = difflib.SequenceMatcher(None, orig_lines, mod_lines, autojunk=False)
    hunks: list[dict[str, Any]] = []
    emitted = 0
    truncated = False

    for group in sm.get_grouped_opcodes(context_lines):
        first, last = group[0], group[-1]
        old_start = first[1] + 1
        old_count = last[2] - first[1]
        new_start = first[3] + 1
        new_count = last[4] - first[3]
        header = f"@@ -{old_start},{old_count} +{new_start},{new_count} @@"
        hunk_lines: list[dict[str, Any]] = []
        for tag, i1, i2, j1, j2 in group:
            if tag == "equal":
                for idx in range(i1, i2):
                    if emitted >= max_lines:
                        truncated = True
                        break
                    hunk_lines.append({
                        "type": "context",
                        "oldLine": idx + 1,
                        "newLine": j1 + (idx - i1) + 1,
                        "text": orig_lines[idx],
                    })
                    emitted += 1
            elif tag in ("replace", "delete"):
                for idx in range(i1, i2):
                    if emitted >= max_lines:
                        truncated = True
                        break
                    hunk_lines.append({
                        "type": "delete",
                        "oldLine": idx + 1,
                        "newLine": None,
                        "text": orig_lines[idx],
                    })
                    emitted += 1
            if tag in ("replace", "insert"):
                for idx in range(j1, j2):
                    if emitted >= max_lines:
                        truncated = True
                        break
                    hunk_lines.append({
                        "type": "add",
                        "oldLine": None,
                        "newLine": idx + 1,
                        "text": mod_lines[idx],
                    })
                    emitted += 1
            if truncated:
                break
        if hunk_lines:
            hunks.append({
                "header": header,
                "oldStart": old_start,
                "newStart": new_start,
                "lines": hunk_lines,
            })
        if truncated:
            break
    return hunks, truncated


def _build_hunks_from_ls_unified_lines(
    raw_lines: list[dict[str, Any]],
    start_line: int = 1,
    context_lines: int = 3,
    max_lines: int = 1400,
) -> tuple[list[dict[str, Any]], int, int, bool]:
    """将 LS GetCodeActionDiff 的 unifiedDiff.lines 折叠未变更上下文为结构化 hunks。"""
    annotated: list[dict[str, Any]] = []
    old_ln = max(1, start_line)
    new_ln = max(1, start_line)
    additions = 0
    deletions = 0
    changed_indices: list[int] = []

    for idx, item in enumerate(raw_lines):
        if not isinstance(item, dict):
            continue
        ltype = str(item.get("type") or "")
        text = str(item.get("text") or "")
        if "INSERT" in ltype or "ADD" in ltype:
            annotated.append({"type": "add", "oldLine": None, "newLine": new_ln, "text": text})
            new_ln += 1
            additions += 1
            changed_indices.append(len(annotated) - 1)
        elif "DELETE" in ltype or "REMOVE" in ltype:
            annotated.append({"type": "delete", "oldLine": old_ln, "newLine": None, "text": text})
            old_ln += 1
            deletions += 1
            changed_indices.append(len(annotated) - 1)
        else:
            annotated.append({"type": "context", "oldLine": old_ln, "newLine": new_ln, "text": text})
            old_ln += 1
            new_ln += 1

    if not annotated:
        return [], additions, deletions, False

    if not changed_indices:
        slice_lines = annotated[: min(len(annotated), max_lines)]
        return ([{"header": f"@@ -{start_line},{len(slice_lines)} +{start_line},{len(slice_lines)} @@", "oldStart": start_line, "newStart": start_line, "lines": slice_lines}], additions, deletions, len(annotated) > max_lines)

    # 合并 [c - context, c + context] 区间
    ranges: list[list[int]] = []
    n = len(annotated)
    for c in changed_indices:
        lo = max(0, c - context_lines)
        hi = min(n - 1, c + context_lines)
        if ranges and lo <= ranges[-1][1] + 1:
            ranges[-1][1] = max(ranges[-1][1], hi)
        else:
            ranges.append([lo, hi])

    hunks: list[dict[str, Any]] = []
    emitted = 0
    truncated = False
    for lo, hi in ranges:
        seg = annotated[lo : hi + 1]
        if emitted + len(seg) > max_lines:
            seg = seg[: max(0, max_lines - emitted)]
            truncated = True
        if not seg:
            break
        old_nums = [x["oldLine"] for x in seg if x["oldLine"] is not None]
        new_nums = [x["newLine"] for x in seg if x["newLine"] is not None]
        o_start = old_nums[0] if old_nums else start_line
        n_start = new_nums[0] if new_nums else start_line
        header = f"@@ -{o_start},{len(old_nums)} +{n_start},{len(new_nums)} @@"
        hunks.append({
            "header": header,
            "oldStart": o_start,
            "newStart": n_start,
            "lines": seg,
        })
        emitted += len(seg)
        if truncated:
            break

    return hunks, additions, deletions, truncated


def _parse_plan_markdown_steps(md: str) -> list[dict[str, str]]:
    items: list[dict[str, str]] = []
    if not md:
        return items
    for line in md.splitlines():
        s = line.strip()
        m = re.match(r"^[-*]\s+\[([xX>\-\s!/])\]\s+(.+)$", s)
        if not m:
            continue
        mark = m.group(1)
        title = m.group(2).strip()
        if mark in ("x", "X"):
            st = "done"
        elif mark in (">", "/"):
            st = "in_progress"
        elif mark == "-":
            st = "skipped"
        elif mark == "!":
            st = "failed"
        else:
            st = "pending"
        items.append({"title": title, "status": st})
    return items


def _extract_user_media_from_step(step: dict[str, Any]) -> list[dict[str, Any]]:
    ui = step.get("userInput") or {}
    raw_media = ui.get("media") or []
    out: list[dict[str, Any]] = []
    if not isinstance(raw_media, list):
        return out
    for idx, m in enumerate(raw_media):
        if not isinstance(m, dict):
            continue
        uri_raw = str(m.get("uri") or "").strip()
        mime = str(m.get("mimeType") or "image/jpeg").strip()
        desc = str(m.get("description") or "").strip()
        if not uri_raw:
            continue
        norm_uri = _local_path_to_file_uri(uri_raw)
        out.append({
            "id": f"media-{idx}-{os.path.basename(uri_raw)}",
            "uri": norm_uri,
            "mimeType": mime,
            "description": desc or os.path.basename(uri_raw),
        })
    return out


def _extract_code_action_uri_and_verb(ca: dict[str, Any]) -> tuple[str, str]:
    spec = ca.get("actionSpec") or {}
    cmd = spec.get("command") or {}
    create_file = spec.get("createFile") or {}
    delete_file = spec.get("deleteFile") or {}
    edit_res = (ca.get("actionResult") or {}).get("edit") or {}

    if create_file:
        uri = str((create_file.get("path") or {}).get("absoluteUri") or create_file.get("absoluteUri") or edit_res.get("absoluteUri") or "")
        return uri, "create"
    if delete_file:
        uri = str((delete_file.get("path") or {}).get("absoluteUri") or delete_file.get("absoluteUri") or "")
        return uri, "delete"
    uri = str((cmd.get("file") or {}).get("absoluteUri") or edit_res.get("absoluteUri") or "")
    verb = "edit" if cmd.get("isEdit") else ("edit" if uri and not create_file else "create")
    return uri, verb


def _extract_artifact_from_code_action(
    step: dict[str, Any],
    sidx: int,
    conv_id: str,
    fallback_ts: float,
) -> dict[str, Any] | None:
    ca = step.get("codeAction") or {}
    if not ca.get("isArtifactFile"):
        return None
    am = ca.get("artifactMetadata") or {}
    user_facing = am.get("userFacing")
    if user_facing is False:
        return None
    uri, _ = _extract_code_action_uri_and_verb(ca)
    path_str, _, _ = _uri_to_local_path(uri)
    file_name = os.path.basename(path_str) if path_str else f"artifact-{sidx}.md"
    title = str(am.get("title") or "").strip()
    if not title:
        stem = os.path.splitext(file_name)[0].replace("_", " ").replace("-", " ").strip()
        title = stem or file_name
    summary = str(am.get("summary") or ca.get("description") or "").strip()
    request_feedback = bool(am.get("requestFeedback"))
    meta = step.get("metadata") or {}
    dt = parse_iso_time(am.get("updatedAt") or meta.get("completedAt") or meta.get("createdAt"))
    updated_ts = dt.timestamp() if dt else fallback_ts

    kind = "markdown"
    low_fn = file_name.lower()
    if "plan" in low_fn:
        kind = "plan"
    elif "walkthrough" in low_fn or "audit" in low_fn or "report" in low_fn:
        kind = "report"
    elif "task" in low_fn:
        kind = "plan"

    content = ""
    if path_str:
        p = Path(path_str)
        if _is_safe_preview_path(p):
            try:
                with p.open("rb") as f:
                    raw_bytes = f.read(120_000)
                content = raw_bytes.decode("utf-8", errors="replace")
            except Exception:
                content = ""

    return {
        "id": f"art-{conv_id}-{file_name}",
        "title": title,
        "kind": kind,
        "content": content,
        "summary": summary,
        "fileUri": _local_path_to_file_uri(path_str) if path_str else uri,
        "userFacing": True,
        "requestFeedback": request_feedback,
        "updatedAt": updated_ts,
    }


def _extract_generic_step_info(
    step: dict[str, Any],
    sidx: int,
    conv_id: str,
    fallback_ts: float = 0.0,
) -> tuple[dict[str, Any] | None, list[dict[str, str]] | None, str | None]:
    """解析 CORTEX_STEP_TYPE_GENERIC，返回 (tool_item_or_None, plan_steps_or_None, focus_text_or_None)。"""
    g = step.get("generic") or {}
    res = g.get("result") or {}
    ri = res.get("stepRenderInfo") or {}
    if not isinstance(ri, dict) or not ri:
        return None, None, None

    if ri.get("hidden"):
        md = str(ri.get("markdown") or "")
        plan_steps = _parse_plan_markdown_steps(md) if md else []
        if plan_steps:
            return None, plan_steps, None
        title = str(ri.get("title") or "").strip()
        if title and not title.lower().endswith("steps in progress"):
            return None, None, title
        return None, None, None

    sstatus = str(step.get("status") or "")
    tool_status = map_step_status_to_tool_status(sstatus)
    meta = step.get("metadata") or {}
    dt_start = parse_iso_time(meta.get("createdAt") or meta.get("startedAt"))
    dt_end = parse_iso_time(meta.get("completedAt"))
    started_ts = dt_start.timestamp() if dt_start else fallback_ts
    finished_ts = dt_end.timestamp() if dt_end else (started_ts + 0.3 if tool_status in ("completed", "failed", "rejected") else None)

    prefix = str(ri.get("titlePrefix") or "").strip()
    title_raw = str(ri.get("title") or "").strip()
    agg_key = str(ri.get("aggregationKey") or "").strip().lower()
    icon = str(ri.get("icon") or "").strip().lower()
    parts = ri.get("titleParts") or []

    part_texts: list[str] = []
    file_uri = ""
    start_line: int | None = None
    end_line: int | None = None
    for part in parts:
        if not isinstance(part, dict):
            continue
        if part.get("text"):
            part_texts.append(str(part["text"]))
        for fk in ("fileUri", "uri", "absoluteUri", "path"):
            if part.get(fk) and not file_uri:
                p_str, sl, el = _uri_to_local_path(str(part[fk]))
                if p_str:
                    file_uri = _local_path_to_file_uri(p_str)
                    start_line, end_line = sl, el
                    part_texts.append(os.path.basename(p_str))

    joined_parts = " ".join(p for p in part_texts if p).strip()
    display_summary = joined_parts or title_raw or prefix or "工具操作"
    if prefix and joined_parts and not joined_parts.lower().startswith(prefix.lower()):
        verb = prefix
    else:
        verb = prefix or ""

    args_str = ""
    output_str: str | None = None
    exit_code: int | None = None
    cwd: str | None = None

    cblocks = ri.get("contentBlocks") or []
    for blk in cblocks:
        if not isinstance(blk, dict):
            continue
        term = blk.get("terminal")
        if isinstance(term, dict):
            if term.get("command") and not args_str:
                args_str = str(term["command"])[:1200]
            if term.get("output"):
                output_str = str(term["output"])[:3000]
            if term.get("exitCode") is not None:
                try:
                    exit_code = int(term["exitCode"])
                except Exception:
                    pass
            if term.get("cwd"):
                cwd = str(term["cwd"])
        elif blk.get("markdown") and not output_str:
            output_str = str(blk["markdown"])[:3000]
        elif blk.get("text") and not output_str:
            output_str = str(blk["text"])[:3000]

    # 回退读取完整输出文件前 3KB（如 generic run_command）
    if not output_str and res.get("fullOutputUri"):
        out_p, _, _ = _uri_to_local_path(str(res["fullOutputUri"]))
        if out_p and _is_safe_preview_path(Path(out_p)):
            try:
                with Path(out_p).open("rb") as f:
                    raw_out = f.read(4000).decode("utf-8", errors="replace").strip()
                if raw_out:
                    output_str = raw_out
            except Exception:
                pass

    category = "other"
    tname = str(g.get("toolName") or "").strip() or "generic"
    if agg_key in ("terminal", "command") or icon == "terminal":
        category = "terminal"
        tname = "run_command"
    elif agg_key in ("edit", "write", "code") or icon in ("edit", "code"):
        category = "edit"
        tname = "edit_file"
    elif agg_key in ("explore", "read", "search", "files") or icon in ("search", "file", "folder"):
        category = "explore"
        tname = "read_file" if file_uri else "grep_search"
    elif agg_key == "subagent" or "subagent" in icon:
        category = "subagent"
        tname = "invoke_subagent"

    item: dict[str, Any] = {
        "id": f"step-{conv_id}-{sidx}",
        "stepIndex": sidx,
        "name": tname,
        "category": category,
        "verb": verb,
        "summary": display_summary,
        "arguments": args_str or (urllib.parse.unquote(file_uri) if file_uri else ""),
        "output": output_str,
        "status": tool_status,
        "startedAt": started_ts,
        "finishedAt": finished_ts,
    }
    if file_uri:
        item["fileUri"] = file_uri
    if start_line is not None:
        item["startLine"] = start_line
    if end_line is not None:
        item["endLine"] = end_line
    if exit_code is not None:
        item["exitCode"] = exit_code
    if cwd:
        item["cwd"] = cwd
    return item, None, None


def map_step_status_to_tool_status(step_status: str) -> str:
    if step_status == "CORTEX_STEP_STATUS_DONE":
        return "completed"
    if step_status in ("CORTEX_STEP_STATUS_ERROR", "CORTEX_STEP_STATUS_INVALID"):
        return "failed"
    if step_status in ("CORTEX_STEP_STATUS_CANCELED", "CORTEX_STEP_STATUS_HALTED", "CORTEX_STEP_STATUS_INTERRUPTED"):
        return "rejected"
    if step_status == "CORTEX_STEP_STATUS_WAITING":
        return "awaitingApproval"
    return "running"


def _extract_step_user_text(step: dict[str, Any]) -> str | None:
    ui = step.get("userInput") or {}
    raw = ui.get("userResponse")
    if not raw:
        items = ui.get("items") or []
        parts = [str(it.get("text") or "") for it in items if isinstance(it, dict) and it.get("text")]
        raw = "\n".join(parts)
    return extract_user_text(str(raw or ""))


def _question_snapshot(step: dict[str, Any], index: int) -> dict[str, Any]:
    source = (step.get("metadata") or {}).get("sourceTrajectoryStepInfo") or {}
    status = map_step_status_to_tool_status(step.get("status", ""))
    state = ("waiting" if status in ("running", "awaitingApproval") else
             "answered" if status == "completed" else "cancelled")
    entries = (step.get("askQuestion") or {}).get("questions") or []
    questions = [
        {"question": entry.get("question", ""), "options": entry.get("options", []),
         "isMultiSelect": bool(entry.get("isMultiSelect"))}
        for entry in entries
    ]
    result = {"stepIndex": index, "status": state, "questions": questions}
    if source.get("trajectoryId"):
        result["trajectoryId"] = source["trajectoryId"]
    if state == "answered":
        result["answers"] = [
            {"selectedOptionIds": entry.get("selectedOptionIds", []),
             "writeInResponse": entry.get("writeInResponse", ""), "skipped": bool(entry.get("skipped"))}
            for entry in entries
        ]
    return result


def _question_interaction(snapshot: dict[str, Any], data: dict[str, Any]) -> dict[str, Any]:
    if type(data.get("cancelled", False)) is not bool:
        raise ValueError("取消标记必须为布尔值")
    if data.get("cancelled"):
        return {"cancelled": True}
    answers = data.get("answers")
    questions = snapshot["questions"]
    if not questions or not isinstance(answers, list) or len(answers) != len(questions):
        raise ValueError("请按题目顺序回答或标记跳过")
    responses = []
    for question, answer in zip(questions, answers):
        if not isinstance(answer, dict):
            raise ValueError("回答格式错误")
        ids = answer.get("selectedOptionIds", [])
        text = answer.get("writeInResponse", "")
        skipped = answer.get("skipped", False)
        allowed = {option["id"] for option in question["options"]}
        if (not isinstance(ids, list) or any(not isinstance(i, str) or i not in allowed for i in ids)
                or len(set(ids)) != len(ids) or not isinstance(text, str) or type(skipped) is not bool):
            raise ValueError("选项或自填内容无效")
        text = text.strip()
        count = len(ids) + bool(text)
        if skipped == bool(count) or (not question["isMultiSelect"] and count > 1):
            raise ValueError("请检查单选题和跳过的题目")
        # AskQuestionInteraction.responses uses the same entry type as the original questions.
        responses.append({**question, "selectedOptionIds": ids, "writeInResponse": text, "skipped": skipped})
    return {"responses": responses}


def _submit_question(conv_id: str, data: dict[str, Any]) -> tuple[dict[str, Any], HTTPStatus]:
    index = data.get("stepIndex")
    if type(index) is not int or not 0 <= index <= 0xffffffff:
        return {"error": "无效的提问步骤"}, HTTPStatus.BAD_REQUEST
    if not LS_CLIENT.is_online:
        return {"error": "Antigravity 未连接"}, HTTPStatus.SERVICE_UNAVAILABLE
    # Always resolve identity and choices from the live step, never from client-supplied labels.
    tail = LS_CLIENT.call_json(LS_SVC, "GetCascadeTrajectorySteps", {
        "cascadeId": conv_id, "stepOffset": index,
        "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
    }, timeout=6.0)
    if tail is None:
        return {"error": "无法读取提问状态"}, HTTPStatus.BAD_GATEWAY
    step = (tail.get("steps") or [{}])[0]
    if step.get("type") != "CORTEX_STEP_TYPE_ASK_QUESTION" or step.get("status") not in ACTIVE_STEP_STATUSES:
        return {"error": "提问已结束或不存在，请刷新会话"}, HTTPStatus.CONFLICT
    snapshot = _question_snapshot(step, index)
    source = (step.get("metadata") or {}).get("sourceTrajectoryStepInfo") or {}
    trajectory = snapshot.get("trajectoryId")
    if not trajectory:
        summaries = LS_CLIENT.call_json(LS_SVC, "GetAllCascadeTrajectories",
                                        {"excludeSubtrajectories": False}, timeout=5.0)
        trajectory = ((summaries or {}).get("trajectorySummaries", {}).get(conv_id) or {}).get("trajectoryId")
    if (not trajectory or (data.get("trajectoryId") and data["trajectoryId"] != trajectory)
            or source.get("cascadeId", conv_id) != conv_id or source.get("stepIndex", index) != index):
        return {"error": "提问轨迹已变化，请刷新会话"}, HTTPStatus.CONFLICT
    try:
        question = _question_interaction(snapshot, data)
    except ValueError as exc:
        return {"error": str(exc)}, HTTPStatus.BAD_REQUEST
    response = LS_CLIENT.call_json(LS_SVC, "HandleCascadeUserInteraction", {
        "cascadeId": conv_id,
        "interaction": {"trajectoryId": trajectory, "stepIndex": index, "askQuestion": question},
    }, timeout=10.0, retry_on_error=False)
    HISTORY_CACHE.invalidate(conv_id)
    STUDIO.invalidate_activity(conv_id)
    if response is None:
        return {"error": "桌面端未确认回答，请刷新后重试"}, HTTPStatus.BAD_GATEWAY
    return {"ok": True, "stepIndex": index}, HTTPStatus.OK


def _extract_tool_info_from_step(
    step: dict[str, Any],
    sidx: int,
    conv_id: str,
    fallback_ts: float = 0.0,
) -> dict[str, Any] | None:
    stype = str(step.get("type") or "")
    if not stype or stype in NON_TOOL_STEP_TYPES:
        return None
    if stype == "CORTEX_STEP_TYPE_GENERIC":
        item, _, _ = _extract_generic_step_info(step, sidx, conv_id, fallback_ts=fallback_ts)
        return item

    sstatus = str(step.get("status") or "")
    tool_status = map_step_status_to_tool_status(sstatus)
    meta = step.get("metadata") or {}
    dt_start = parse_iso_time(meta.get("createdAt") or meta.get("startedAt"))
    dt_end = parse_iso_time(meta.get("completedAt"))
    started_ts = dt_start.timestamp() if dt_start else fallback_ts
    finished_ts = dt_end.timestamp() if dt_end else (started_ts + 0.3 if tool_status in ("completed", "failed", "rejected") else None)

    short_type = stype.replace("CORTEX_STEP_TYPE_", "").lower()
    tname = short_type
    category = "other"
    verb = ""
    summary = pretty_tool_category(short_type)
    args_str = ""
    output_str: str | None = None
    file_uri = ""
    start_line: int | None = None
    end_line: int | None = None
    diff_add: int | None = None
    diff_del: int | None = None
    exit_code: int | None = None
    cwd: str | None = None
    result_count: int | None = None
    subagent_cid: str | None = None
    is_artifact = False

    if stype == "CORTEX_STEP_TYPE_RUN_COMMAND":
        rc = step.get("runCommand") or {}
        tname = "run_command"
        category = "terminal"
        verb = "运行命令" if tool_status == "running" else "已运行命令"
        cmd = str(rc.get("commandLine") or rc.get("proposedCommandLine") or "").strip()
        summary = cmd.splitlines()[0][:80] if cmd else "终端命令"
        args_str = cmd[:1200]
        if rc.get("cwd"):
            cwd = str(rc.get("cwd"))
        if rc.get("exitCode") is not None:
            try:
                exit_code = int(rc.get("exitCode"))
            except Exception:
                pass
        comb = rc.get("combinedOutput") or {}
        if isinstance(comb, dict) and comb.get("full"):
            output_str = str(comb.get("full"))[:3000]
        elif rc.get("output"):
            output_str = str(rc.get("output"))[:3000]
    elif stype == "CORTEX_STEP_TYPE_CODE_ACTION":
        ca = step.get("codeAction") or {}
        f_uri, action_verb = _extract_code_action_uri_and_verb(ca)
        p_str, sl, el = _uri_to_local_path(f_uri)
        file_uri = _local_path_to_file_uri(p_str) if p_str else f_uri
        start_line, end_line = sl, el
        fname = os.path.basename(p_str) if p_str else ""
        is_artifact = bool(ca.get("isArtifactFile"))
        category = "edit"
        if action_verb == "create":
            tname = "write_file"
            verb = "正在创建" if tool_status == "running" else "已创建"
        elif action_verb == "delete":
            tname = "delete_file"
            verb = "正在删除" if tool_status == "running" else "已删除"
        else:
            tname = "edit_file"
            verb = "正在编辑" if tool_status == "running" else "已编辑"
        summary = fname or ("产物文档" if is_artifact else "代码文件")
        args_str = p_str[:600] if p_str else f_uri[:600]
        ds = ca.get("diffStats") or {}
        if isinstance(ds, dict) and not is_artifact:
            if ds.get("additions") is not None:
                diff_add = to_int(ds.get("additions"))
            if ds.get("deletions") is not None:
                diff_del = to_int(ds.get("deletions"))
    elif stype == "CORTEX_STEP_TYPE_VIEW_FILE":
        vf = step.get("viewFile") or {}
        f_uri = str(vf.get("absolutePathUri") or vf.get("absoluteUri") or "")
        p_str, sl, el = _uri_to_local_path(f_uri)
        file_uri = _local_path_to_file_uri(p_str) if p_str else f_uri
        start_line = to_int(vf.get("startLine")) or sl
        end_line = to_int(vf.get("endLine")) or el
        if start_line == 0:
            start_line = None
        if end_line == 0:
            end_line = None
        fname = os.path.basename(p_str) if p_str else ""
        tname = "read_file"
        category = "explore"
        verb = "正在阅读" if tool_status == "running" else "已阅读"
        summary = fname or "文件"
        args_str = p_str[:600] if p_str else f_uri[:600]
    elif stype == "CORTEX_STEP_TYPE_GREP_SEARCH":
        gs = step.get("grepSearch") or {}
        tname = "grep_search"
        category = "explore"
        verb = "正在检索" if tool_status == "running" else "已检索"
        q = str(gs.get("query") or gs.get("searchQuery") or "").strip()
        summary = f"「{q[:40]}」" if q else "代码检索"
        args_str = json.dumps(gs, ensure_ascii=False)[:800] if gs else ""
        if gs.get("totalResults") is not None:
            result_count = to_int(gs.get("totalResults"))
        elif isinstance(gs.get("results"), list):
            result_count = len(gs["results"])
    elif stype == "CORTEX_STEP_TYPE_FIND":
        fd = step.get("find") or step.get("findByName") or {}
        tname = "find_by_name"
        category = "explore"
        verb = "正在查找" if tool_status == "running" else "已查找"
        pat = str(fd.get("pattern") or fd.get("searchDirectory") or "").strip()
        summary = os.path.basename(pat) if pat.startswith("/") else (pat[:40] or "文件检索")
        args_str = json.dumps(fd, ensure_ascii=False)[:800] if fd else ""
        if fd.get("totalResults") is not None:
            result_count = to_int(fd.get("totalResults"))
        elif isinstance(fd.get("results"), list):
            result_count = len(fd["results"])
    elif stype == "CORTEX_STEP_TYPE_LIST_DIRECTORY":
        ld = step.get("listDirectory") or {}
        tname = "list_dir"
        category = "explore"
        verb = "正在浏览" if tool_status == "running" else "已浏览"
        d_uri = str(ld.get("directoryPathUri") or ld.get("directoryUri") or "")
        p_str, _, _ = _uri_to_local_path(d_uri)
        summary = os.path.basename(p_str.rstrip("/")) if p_str else "目录"
        args_str = p_str[:600] if p_str else json.dumps(ld, ensure_ascii=False)[:600]
        if isinstance(ld.get("results"), list):
            result_count = len(ld["results"])
    elif stype == "CORTEX_STEP_TYPE_SEARCH_WEB":
        sw = step.get("searchWeb") or {}
        tname = "search_web"
        category = "explore"
        verb = "正在搜索" if tool_status == "running" else "已搜索"
        q = str(sw.get("query") or "").strip()
        summary = q[:50] if q else "联网检索"
        args_str = q[:600]
    elif stype == "CORTEX_STEP_TYPE_INVOKE_SUBAGENT":
        sub = step.get("invokeSubagent") or {}
        tname = "invoke_subagent"
        category = "subagent"
        verb = "正在运行子代理" if tool_status == "running" else "已委派子代理"
        role = str(sub.get("role") or sub.get("typeName") or "Subagent").strip()
        summary = role
        subagent_cid = str(sub.get("conversationId") or sub.get("cascadeId") or "").strip() or None
        args_str = str(sub.get("prompt") or "")[:800]
    elif stype == "CORTEX_STEP_TYPE_ASK_QUESTION":
        aq = step.get("askQuestion") or {}
        tname = "ask_question"
        category = "other"
        snapshot = _question_snapshot(step, sidx)
        verb = {"waiting": "等待你回答", "answered": "已回答问题", "cancelled": "已取消提问"}[snapshot["status"]]
        summary = "交互提问"
        args_str = json.dumps(aq, ensure_ascii=False)[:800] if aq else ""
    else:
        for k, v in step.items():
            if k not in ("type", "status", "metadata", "taskDetails") and isinstance(v, dict):
                args_str = json.dumps(v, ensure_ascii=False)[:600]
                break

    item: dict[str, Any] = {
        "id": f"step-{conv_id}-{sidx}",
        "stepIndex": sidx,
        "name": tname,
        "category": category,
        "verb": verb,
        "summary": summary,
        "arguments": args_str,
        "output": output_str,
        "status": tool_status,
        "startedAt": started_ts,
        "finishedAt": finished_ts,
        "isArtifact": is_artifact,
    }
    if file_uri:
        item["fileUri"] = file_uri
    if start_line is not None:
        item["startLine"] = start_line
    if end_line is not None:
        item["endLine"] = end_line
    if diff_add is not None:
        item["diffAdditions"] = diff_add
    if diff_del is not None:
        item["diffDeletions"] = diff_del
    if exit_code is not None:
        item["exitCode"] = exit_code
    if cwd:
        item["cwd"] = cwd
    if result_count is not None:
        item["resultCount"] = result_count
    if stype == "CORTEX_STEP_TYPE_ASK_QUESTION":
        item["askQuestion"] = snapshot
    if subagent_cid:
        item["subagentConversationId"] = subagent_cid
    return item


def _extract_requested_model_str(obj: Any) -> str:
    if isinstance(obj, str):
        return obj.strip()
    if isinstance(obj, dict):
        for k in ("model", "alias", "modelId"):
            v = obj.get(k)
            if v is not None and str(v).strip():
                return str(v).strip()
        choice = obj.get("choice")
        if isinstance(choice, dict):
            v = choice.get("value")
            if v is not None and str(v).strip():
                return str(v).strip()
    return ""


def _normalize_raw_model_to_app_id(
    raw: str,
    model_map: dict[str, str] | None = None,
) -> tuple[str | None, str | None, str | None]:
    if not raw:
        return None, None, None
    mmap = model_map or {}
    mapped = str(mmap.get(raw) or raw).strip()
    resolved_mid = str(_PLACEHOLDER_TO_MODEL_ID.get(raw) or "").strip()
    low_raw = raw.lower()
    low_mapped = mapped.lower()
    low_mid = resolved_mid.lower()
    combined = f"{low_raw} {low_mapped} {low_mid}".strip()

    eff: str | None = None
    if re.search(r"(?:^|[\s_\-(])(?:xhigh|extra)(?:$|[\s_\-)])", combined):
        eff = "xhigh"
    elif re.search(r"(?:^|[\s_\-(])high(?:$|[\s_\-)])", combined):
        eff = "high"
    elif re.search(r"(?:^|[\s_\-(])medium(?:$|[\s_\-)])", combined):
        eff = "medium"
    elif re.search(r"(?:^|[\s_\-(])low(?:$|[\s_\-)])", combined):
        eff = "low"

    if "orchestrator" in combined:
        if "argon" in combined:
            planner = "argon"
        elif "carbon" in combined or low_raw == "gemini-pro-orchestrator" or low_mapped == "gemini-pro-orchestrator" or low_mid == "gemini-pro-orchestrator":
            planner = "carbon"
        else:
            planner = "neon"
        if planner in ("carbon", "argon") and eff == "xhigh":
            eff = "high"
        return "orchestrator", eff or "high", planner

    if "neon" in combined:
        return "gemini-4-neon", eff or "high", None
    if "carbon" in combined:
        return "gemini-4-carbon", eff or "high", None
    if "argon" in combined:
        return "gemini-4-argon", eff or "high", None
    if "helium" in combined:
        return HELIUM_ID, eff or "high", None
    if "hydrogen" in combined:
        return "gemini-4-hydrogen", eff or "high", None
    if "flash" in combined or "3.8" in combined:
        return "gemini-3.8-flash", eff or "medium", None
    if "opus" in combined:
        return "claude-opus-5-5", eff or "high", None
    if "sonnet" in combined:
        return "claude-sonnet-5-5", eff or "high", None
    if "gpt" in combined or "openai" in combined:
        return "gpt-oss-120b", "medium", None
    return None, None, None


def detect_conversation_active_model(
    steps: list[dict[str, Any]],
    model_map: dict[str, str] | None = None,
) -> dict[str, Any]:
    mmap = model_map or {}
    latest_req_raw = ""
    latest_gen_raw = ""
    latest_planner_gen_raw = ""
    latest_exec_raw = ""
    plan_tool_seen = False
    plan_model_raw = ""
    has_plan_execute_cfg = False
    seen_planners: list[str] = []
    saw_hydrogen = False

    for step in steps:
        if not isinstance(step, dict):
            continue
        meta = step.get("metadata") or {}
        req_str = _extract_requested_model_str(meta.get("requestedModel"))
        ui = step.get("userInput") or {}
        if isinstance(ui, dict):
            cc_pc = ((ui.get("cascadeConfig") or {}).get("plannerConfig") or {})
            uc_pc = ((ui.get("userConfig") or {}).get("plannerConfig") or {})
            if not req_str:
                req_str = (
                    _extract_requested_model_str(cc_pc.get("requestedModel"))
                    or _extract_requested_model_str(uc_pc.get("requestedModel"))
                    or _extract_requested_model_str(ui.get("requestedModel"))
                )
            for pc_item in (cc_pc, uc_pc):
                if isinstance(pc_item, dict):
                    pm_str = _extract_requested_model_str(pc_item.get("planModel"))
                    pe_cfg = pc_item.get("planExecuteConfig")
                    if isinstance(pe_cfg, dict) and pe_cfg.get("executionModel"):
                        has_plan_execute_cfg = True
                        latest_exec_raw = _extract_requested_model_str(pe_cfg.get("executionModel")) or latest_exec_raw
                    if pm_str:
                        plan_model_raw = pm_str

        if req_str:
            latest_req_raw = req_str

        gen_raw = str(meta.get("generatorModel") or "").strip()
        if gen_raw:
            latest_gen_raw = gen_raw
            mid_g, _, _ = _normalize_raw_model_to_app_id(gen_raw, mmap)
            if mid_g == "gemini-4-hydrogen":
                saw_hydrogen = True
                latest_exec_raw = gen_raw
            elif mid_g in ("gemini-4-neon", "gemini-4-carbon", "gemini-4-argon"):
                pname = mid_g.split("-")[-1]
                seen_planners.append(pname)
                latest_planner_gen_raw = gen_raw

        if step.get("type") == "CORTEX_STEP_TYPE_PLANNER_RESPONSE":
            pr = step.get("plannerResponse") or {}
            for call in (pr.get("toolCalls") or []):
                if not isinstance(call, dict):
                    continue
                tname = str(call.get("name") or "")
                if tname in ("exit_plan_mode", "enter_plan_mode"):
                    plan_tool_seen = True
                    if gen_raw:
                        plan_model_raw = gen_raw

    req_mid, req_eff, req_planner = _normalize_raw_model_to_app_id(latest_req_raw, mmap)
    mixed_orch = saw_hydrogen and bool(seen_planners)
    # Earlier planner/executor steps must not override a later standalone Helium turn.
    active_mid = req_mid or _normalize_raw_model_to_app_id(latest_gen_raw, mmap)[0]
    if active_mid != HELIUM_ID and (req_mid == "orchestrator" or plan_tool_seen or mixed_orch or has_plan_execute_cfg):
        planner = req_planner
        detected_eff: str | None = req_eff if req_mid == "orchestrator" else None

        if plan_model_raw:
            p_mid, p_eff, p_plan = _normalize_raw_model_to_app_id(plan_model_raw, mmap)
            if not planner:
                if p_plan:
                    planner = p_plan
                elif p_mid in ("gemini-4-neon", "gemini-4-carbon", "gemini-4-argon"):
                    planner = p_mid.split("-")[-1]
            if not detected_eff and p_eff:
                detected_eff = p_eff

        if not detected_eff and latest_planner_gen_raw:
            _, pg_eff, _ = _normalize_raw_model_to_app_id(latest_planner_gen_raw, mmap)
            if pg_eff:
                detected_eff = pg_eff

        if not detected_eff and latest_exec_raw:
            _, ex_eff, _ = _normalize_raw_model_to_app_id(latest_exec_raw, mmap)
            if ex_eff:
                detected_eff = ex_eff

        if not planner and seen_planners:
            planner = seen_planners[-1]
        if not planner and req_mid in ("gemini-4-neon", "gemini-4-carbon", "gemini-4-argon"):
            planner = req_mid.split("-")[-1]
            if not detected_eff and req_eff:
                detected_eff = req_eff
        if not planner:
            planner = "neon"

        final_eff = detected_eff or "high"
        if planner in ("carbon", "argon") and final_eff == "xhigh":
            final_eff = "high"

        return {
            "activeModel": "orchestrator",
            "activeEffort": final_eff,
            "orchestratorPlanner": planner,
            "activeModelLabel": f"Orchestrator ({planner.capitalize()})",
            "isOrchestrator": True,
        }

    chosen_raw = latest_req_raw or latest_gen_raw
    if chosen_raw:
        mid, eff, _ = _normalize_raw_model_to_app_id(chosen_raw, mmap)
        if mid:
            return {
                "activeModel": mid,
                "activeEffort": eff,
                "orchestratorPlanner": None,
                "activeModelLabel": clean_model_display(chosen_raw, mmap),
                "isOrchestrator": False,
            }
    return {}


def _orchestrator_step_label(model_raw: str | None, mmap: dict[str, str]) -> str:
    if not model_raw:
        return "编排器"
    mid, _, planner = _normalize_raw_model_to_app_id(model_raw, mmap)
    if mid == HELIUM_ID:
        return HELIUM_TITLE
    if mid == "gemini-4-hydrogen":
        return "编排器 · 1H"
    if mid == "gemini-4-neon" or planner == "neon":
        return "编排器 · Neon"
    if mid == "gemini-4-carbon" or planner == "carbon":
        return "编排器 · Carbon"
    if mid == "gemini-4-argon" or planner == "argon":
        return "编排器 · Argon"
    return "编排器"


def _compute_worked_duration_ms(exec_spans: list[tuple[str, float, float]], fallback_thinking_sec: float) -> int | None:
    """按电脑版 Antigravity (Zwc) 算法：按连续相同 executionId 分段求和有效运行毫秒数。"""
    total_sec = 0.0
    if exec_spans:
        cur_eid, cur_start, cur_end = exec_spans[0]
        for eid, st, en in exec_spans[1:]:
            if eid and eid == cur_eid:
                if st > 0 and (cur_start <= 0 or st < cur_start):
                    cur_start = st
                if en > cur_end:
                    cur_end = en
            else:
                if cur_start > 0 and cur_end >= cur_start:
                    total_sec += (cur_end - cur_start)
                cur_eid, cur_start, cur_end = eid, st, en
        if cur_start > 0 and cur_end >= cur_start:
            total_sec += (cur_end - cur_start)
    if total_sec <= 0.0 and fallback_thinking_sec > 0.0:
        total_sec = fallback_thinking_sec
    if total_sec <= 0.0:
        return None
    return max(100, int(round(total_sec * 1000.0)))


def _fetch_turn_diff_summary(
    conv_id: str,
    step_index: int,
    artifact_uris: set[str],
) -> dict[str, Any] | None:
    if not LS_CLIENT.is_online:
        return None
    td = LS_CLIENT.call_json(
        LS_SVC,
        "GetTurnDiff",
        {
            "conversationId": conv_id,
            "stepIndex": step_index,
            "statsOnly": True,
        },
        timeout=3.0,
    )
    if not isinstance(td, dict):
        return None
    raw_map = td.get("fileDiffs") or {}
    if not isinstance(raw_map, dict) or not raw_map:
        return None

    files: list[dict[str, Any]] = []
    total_add = 0
    total_del = 0
    for uri, info in raw_map.items():
        if not isinstance(info, dict):
            continue
        if info.get("isArtifactFile"):
            continue
        p_str, _, _ = _uri_to_local_path(str(uri))
        norm_uri = _local_path_to_file_uri(p_str) if p_str else str(uri)
        if norm_uri in artifact_uris or str(uri) in artifact_uris:
            continue
        # 过滤 .gemini/antigravity/brain 下的 artifact / scratch
        if p_str and str(BRAIN_DIR) in p_str:
            continue
        adds = to_int(info.get("additions"))
        dels = to_int(info.get("deletions"))
        total_add += adds
        total_del += dels
        files.append({
            "uri": str(uri),
            "fileName": os.path.basename(p_str) if p_str else str(uri),
            "relativePath": _relative_display_path(p_str),
            "additions": adds,
            "deletions": dels,
        })

    if not files:
        return None
    files.sort(key=lambda x: x["relativePath"].lower())
    return {
        "turnStartIndex": to_int(td.get("turnStartIndex")),
        "turnEndIndex": step_index,
        "totalAdditions": total_add,
        "totalDeletions": total_del,
        "files": files,
    }


def _match_inline_tool_category(name: str) -> str:
    low = (name or "").lower()
    if low in ("run_command", "command_status", "send_command_input"):
        return "terminal"
    if low in ("edit_file", "write_file", "replace_file_content", "multi_replace_file_content", "write_to_file"):
        return "edit"
    if low in ("read_file", "view_file", "grep_search", "find_by_name", "list_dir", "search_web"):
        return "explore"
    if low == "invoke_subagent":
        return "subagent"
    return "other"


def parse_trajectory_steps_to_messages(
    conv_id: str,
    steps: list[dict[str, Any]],
    model_map: dict[str, str] | None = None,
    is_running: bool = False,
    model_info: dict[str, Any] | None = None,
    fetch_turn_diffs: bool = False,
) -> list[dict[str, Any]]:
    messages: list[dict[str, Any]] = []
    mmap = model_map or {}
    resolved_info = model_info if model_info is not None else detect_conversation_active_model(steps, mmap)
    is_orchestrator = bool(resolved_info.get("isOrchestrator"))

    # 当前 Turn 累加状态（一条 USER_INPUT 之后直到下一条 USER_INPUT 或 CHECKPOINT 为完整一轮）
    turn_segments: list[dict[str, Any]] = []
    turn_texts: list[str] = []
    turn_thinking: list[str] = []
    turn_thinking_sec: float = 0.0
    turn_tools: list[dict[str, Any]] = []
    turn_artifacts: dict[str, dict[str, Any]] = {}
    turn_artifact_uris: set[str] = set()
    turn_plan_steps: list[dict[str, str]] = []
    turn_focus_text: str | None = None
    turn_error_message: str | None = None
    turn_exec_spans: list[tuple[str, float, float]] = []
    turn_model: str | None = None
    turn_started_ts: float | None = None
    turn_completed_ts: float | None = None
    turn_start_idx: int | None = None
    turn_end_idx: int | None = None
    turn_has_code_edits: bool = False
    # 记录刚由 PLANNER_RESPONSE.toolCalls 写入的未升级占位槽 (tool_idx_in_turn_tools, seg_idx_in_turn_segments, name)
    pending_inline_slots: list[tuple[int, int, str]] = []

    last_known_ts: float = 0.0
    last_emitted_ts_epoch: float = 0.0
    diff_candidate_msg_indices: list[tuple[int, int, set[str]]] = []

    def _attach_seg_meta(seg: dict[str, Any], sidx: int, seg_start: float, seg_end: float) -> dict[str, Any]:
        seg["stepIndex"] = sidx
        if seg_start > 0:
            seg["createdAt"] = seg_start
        if seg_end > 0:
            seg["completedAt"] = max(seg_end, seg_start) if seg_start > 0 else seg_end
        return seg

    def reset_turn() -> None:
        nonlocal turn_segments, turn_texts, turn_thinking, turn_thinking_sec, turn_tools
        nonlocal turn_artifacts, turn_artifact_uris, turn_plan_steps, turn_focus_text, turn_error_message
        nonlocal turn_exec_spans, turn_model, turn_started_ts, turn_completed_ts, turn_start_idx, turn_end_idx
        nonlocal turn_has_code_edits, pending_inline_slots
        turn_segments = []
        turn_texts = []
        turn_thinking = []
        turn_thinking_sec = 0.0
        turn_tools = []
        turn_artifacts = {}
        turn_artifact_uris = set()
        turn_plan_steps = []
        turn_focus_text = None
        turn_error_message = None
        turn_exec_spans = []
        turn_model = None
        turn_started_ts = None
        turn_completed_ts = None
        turn_start_idx = None
        turn_end_idx = None
        turn_has_code_edits = False
        pending_inline_slots = []

    def flush_turn(streaming: bool = False, thinking_active: bool = False, is_final_turn: bool = False) -> None:
        nonlocal last_emitted_ts_epoch
        thinking_joined = "\n\n".join(t for t in turn_thinking if t.strip())
        content_joined = "\n\n".join(t for t in turn_texts if t.strip())
        arts_list = list(turn_artifacts.values())
        if (
            not content_joined
            and not thinking_joined
            and not turn_tools
            and not arts_list
            and not turn_plan_steps
            and not turn_error_message
            and not turn_segments
            and not streaming
        ):
            reset_turn()
            return

        raw_m = turn_model or ""
        lbl = _orchestrator_step_label(raw_m, mmap) if is_orchestrator else clean_model_display(raw_m, mmap)
        worked_ms = _compute_worked_duration_ms(turn_exec_spans, turn_thinking_sec)

        raw_created = (
            turn_started_ts
            if (turn_started_ts is not None and turn_started_ts > 0)
            else (turn_completed_ts if (turn_completed_ts is not None and turn_completed_ts > 0) else last_known_ts)
        )
        effective_created = raw_created
        if last_emitted_ts_epoch > 0 and effective_created < last_emitted_ts_epoch:
            effective_created = last_emitted_ts_epoch
        if messages:
            prev_ts = float(messages[-1].get("createdAt") or 0.0)
            if prev_ts > 0 and effective_created < prev_ts:
                effective_created = prev_ts

        effective_completed: float | None = None
        if turn_completed_ts is not None and turn_completed_ts > 0:
            effective_completed = max(turn_completed_ts, effective_created)

        msg_id = f"msg-{conv_id}-s{turn_start_idx}" if turn_start_idx is not None else f"msg-{conv_id}-{len(messages)}"
        msg_obj: dict[str, Any] = {
            "id": msg_id,
            "role": "assistant",
            "content": content_joined,
            "thinking": thinking_joined,
            "isThinkingActive": thinking_active,
            "isStreaming": streaming,
            "toolCalls": turn_tools,
            "approvals": [],
            "artifacts": arts_list,
            "createdAt": effective_created,
            "modelLabel": lbl,
            "timelineSegments": turn_segments,
        }
        if effective_completed is not None:
            msg_obj["completedAt"] = effective_completed
        if turn_error_message:
            msg_obj["errorMessage"] = turn_error_message
        if turn_thinking_sec > 0:
            msg_obj["thinkingDurationSeconds"] = round(turn_thinking_sec, 2)
        if thinking_active and effective_created > 0:
            msg_obj["thinkingStartedAt"] = effective_created
        if worked_ms is not None:
            msg_obj["workedDurationMs"] = worked_ms
        if turn_start_idx is not None:
            msg_obj["turnStartStepIndex"] = turn_start_idx
        if turn_end_idx is not None:
            msg_obj["turnEndStepIndex"] = turn_end_idx
        if turn_plan_steps:
            msg_obj["planSteps"] = turn_plan_steps
        if turn_focus_text and streaming:
            msg_obj["focusText"] = turn_focus_text

        msg_idx = len(messages)
        messages.append(msg_obj)
        if effective_created > last_emitted_ts_epoch:
            last_emitted_ts_epoch = effective_created
        if effective_completed is not None and effective_completed > last_emitted_ts_epoch:
            last_emitted_ts_epoch = effective_completed
        if fetch_turn_diffs and turn_has_code_edits and turn_end_idx is not None and not (streaming and is_final_turn):
            diff_candidate_msg_indices.append((msg_idx, turn_end_idx, set(turn_artifact_uris)))

        reset_turn()

    def record_step_span(step: dict[str, Any], sidx: int, ts_start: float, ts_end: float | None = None) -> None:
        nonlocal turn_start_idx, turn_end_idx, turn_started_ts, turn_completed_ts
        if turn_start_idx is None:
            turn_start_idx = sidx
        turn_end_idx = sidx
        meta = step.get("metadata") or {}
        eid = str(meta.get("executionId") or "")
        if ts_end is None:
            td = step.get("taskDetails") or {}
            dt_end = parse_iso_time(td.get("movedToBackgroundAt") or meta.get("completedAt") or meta.get("createdAt"))
            ts_end = dt_end.timestamp() if dt_end else ts_start
        if ts_start > 0:
            turn_exec_spans.append((eid, ts_start, max(ts_start, ts_end)))
            if turn_started_ts is None or ts_start < turn_started_ts:
                turn_started_ts = ts_start
        step_end_ts = ts_end if ts_end > 0 else ts_start
        if step_end_ts > 0:
            if turn_completed_ts is None or step_end_ts > turn_completed_ts:
                turn_completed_ts = step_end_ts

    def upsert_real_tool(tool_item: dict[str, Any], sidx: int, seg_start: float, seg_end: float) -> None:
        """优先就地升级紧邻 PLANNER_RESPONSE 的 inline 工具槽，避免同一工具渲染两次或丢详情。"""
        matched_pos: int | None = None
        t_name = str(tool_item.get("name") or "").lower()
        t_cat = str(tool_item.get("category") or "other")
        for pos, (_, _, slot_name) in enumerate(pending_inline_slots):
            s_low = slot_name.lower()
            if s_low == t_name or _match_inline_tool_category(s_low) == t_cat:
                matched_pos = pos
                break
        eff_start = seg_start if seg_start > 0 else float(tool_item.get("startedAt") or 0.0)
        eff_end = seg_end if seg_end > 0 else float(tool_item.get("finishedAt") or 0.0)
        if matched_pos is not None:
            tool_idx, seg_idx, _ = pending_inline_slots.pop(matched_pos)
            # 保留占位槽原 id 不错乱，同时写入完整字段
            upgraded = dict(tool_item)
            turn_tools[tool_idx] = upgraded
            turn_segments[seg_idx] = _attach_seg_meta(
                {
                    "id": f"seg-tool-{conv_id}-{sidx}",
                    "kind": "tool",
                    "tool": upgraded,
                },
                sidx,
                eff_start,
                eff_end,
            )
        else:
            turn_tools.append(tool_item)
            turn_segments.append(
                _attach_seg_meta(
                    {
                        "id": f"seg-tool-{conv_id}-{sidx}",
                        "kind": "tool",
                        "tool": tool_item,
                    },
                    sidx,
                    eff_start,
                    eff_end,
                )
            )

    for idx, step in enumerate(steps):
        if not isinstance(step, dict):
            continue
        stype = str(step.get("type") or "")
        sstatus = str(step.get("status") or "")
        meta = step.get("metadata") or {}
        td = step.get("taskDetails") or {}
        dt_created = parse_iso_time(meta.get("createdAt") or meta.get("startedAt"))
        dt_completed = parse_iso_time(td.get("movedToBackgroundAt") or meta.get("completedAt"))

        raw_created_ts = dt_created.timestamp() if dt_created is not None else 0.0
        raw_completed_ts = dt_completed.timestamp() if dt_completed is not None else 0.0

        ts_start = raw_created_ts if raw_created_ts > 0 else (raw_completed_ts if raw_completed_ts > 0 else last_known_ts)
        ts_end = raw_completed_ts if raw_completed_ts > 0 else ts_start
        if ts_start > 0 and ts_end > 0 and ts_end < ts_start:
            ts_end = ts_start

        if ts_start > last_known_ts:
            last_known_ts = ts_start
        if ts_end > last_known_ts:
            last_known_ts = ts_end

        if stype == "CORTEX_STEP_TYPE_USER_INPUT":
            user_text = _extract_step_user_text(step)
            user_media = _extract_user_media_from_step(step)
            if not user_text and not user_media:
                continue
            flush_turn(streaming=False, thinking_active=False)

            effective_user_ts = raw_created_ts if raw_created_ts > 0 else (raw_completed_ts if raw_completed_ts > 0 else last_known_ts)
            if last_emitted_ts_epoch > 0 and effective_user_ts < last_emitted_ts_epoch:
                if raw_completed_ts >= last_emitted_ts_epoch:
                    effective_user_ts = raw_completed_ts
                else:
                    effective_user_ts = last_emitted_ts_epoch

            if effective_user_ts > last_emitted_ts_epoch:
                last_emitted_ts_epoch = effective_user_ts
            if effective_user_ts > last_known_ts:
                last_known_ts = effective_user_ts

            u_msg: dict[str, Any] = {
                "id": f"user-{conv_id}-{idx}",
                "role": "user",
                "content": user_text or "",
                "thinking": "",
                "isThinkingActive": False,
                "isStreaming": False,
                "toolCalls": [],
                "approvals": [],
                "artifacts": [],
                "createdAt": effective_user_ts,
            }
            ui_obj = step.get("userInput") if isinstance(step.get("userInput"), dict) else {}
            cmid = str(ui_obj.get("clientMessageId") or "").strip()
            if cmid:
                u_msg["clientMessageId"] = cmid
            if raw_created_ts > 0 and abs(effective_user_ts - raw_created_ts) > 1e-6:
                u_msg["queuedAt"] = raw_created_ts
            if user_media:
                u_msg["media"] = user_media
            messages.append(u_msg)
            continue

        if stype == "CORTEX_STEP_TYPE_CHECKPOINT":
            flush_turn(streaming=False, thinking_active=False)
            cp_ts = ts_start
            if last_emitted_ts_epoch > 0 and cp_ts < last_emitted_ts_epoch:
                cp_ts = last_emitted_ts_epoch
            if cp_ts > last_emitted_ts_epoch:
                last_emitted_ts_epoch = cp_ts
            if ts_end > last_emitted_ts_epoch:
                last_emitted_ts_epoch = ts_end
            is_active_cp = sstatus in ACTIVE_STEP_STATUSES
            usage = meta.get("modelUsage") or {}
            before_tok = to_int(usage.get("inputTokens")) + to_int(usage.get("cacheReadTokens"))
            after_tok = to_int(usage.get("responseOutputTokens") or usage.get("outputTokens"))
            cp_msg: dict[str, Any] = {
                "id": f"checkpoint-{conv_id}-{idx}",
                "role": "system",
                "content": "正在压缩上下文…" if is_active_cp else "上下文已压缩",
                "systemKind": "compaction",
                "thinking": "",
                "isThinkingActive": False,
                "isStreaming": is_active_cp,
                "toolCalls": [],
                "approvals": [],
                "artifacts": [],
                "createdAt": cp_ts,
            }
            if before_tok > 0:
                cp_msg["compactionBeforeTokens"] = before_tok
            if after_tok > 0:
                cp_msg["compactionAfterTokens"] = after_tok
            messages.append(cp_msg)
            continue

        if stype == "CORTEX_STEP_TYPE_NOTIFY_USER":
            nu = step.get("notifyUser") if isinstance(step.get("notifyUser"), dict) else {}
            nu_text = str(nu.get("message") or nu.get("Message") or nu.get("text") or "").strip()
            if nu_text and (not turn_texts or turn_texts[-1] != nu_text):
                record_step_span(step, idx, ts_start, ts_end)
                turn_texts.append(nu_text)
                turn_segments.append(
                    _attach_seg_meta(
                        {
                            "id": f"seg-notify-{conv_id}-{idx}",
                            "kind": "text",
                            "text": nu_text,
                        },
                        idx,
                        ts_start,
                        ts_end,
                    )
                )
            continue

        if stype == "CORTEX_STEP_TYPE_ERROR_MESSAGE":
            err_text = _extract_error_message_from_step(step)
            if err_text:
                record_step_span(step, idx, ts_start, ts_end)
                err_seg = _attach_seg_meta(
                    {
                        "id": f"seg-err-{idx}",
                        "kind": "error",
                        "text": err_text,
                    },
                    idx,
                    ts_start,
                    ts_end,
                )
                turn_segments.append(err_seg)
                turn_error_message = err_text
            continue

        if stype == "CORTEX_STEP_TYPE_PLANNER_RESPONSE":
            record_step_span(step, idx, ts_start, ts_end)
            pr = step.get("plannerResponse") or {}
            thinking = (pr.get("thinking") or "").strip()
            dur = parse_thinking_duration_sec(pr.get("thinkingDuration"))
            content = (pr.get("modifiedResponse") or pr.get("response") or "").strip()
            model_raw = meta.get("generatorModel") or turn_model
            turn_model = model_raw
            is_step_active = is_running and (idx == len(steps) - 1) and (sstatus in ACTIVE_STEP_STATUSES)

            # 新的 PLANNER_RESPONSE 出现时，旧的未匹配 inline 槽已经结束生命周期
            pending_inline_slots = []

            if thinking:
                turn_thinking.append(thinking)
                if dur:
                    turn_thinking_sec += dur
                t_seg: dict[str, Any] = _attach_seg_meta(
                    {
                        "id": f"seg-think-{conv_id}-{idx}",
                        "kind": "thinking",
                        "text": thinking,
                        "isActive": is_step_active and not content and not (pr.get("toolCalls") or []),
                    },
                    idx,
                    ts_start,
                    ts_end,
                )
                if dur is not None:
                    t_seg["durationSeconds"] = dur
                turn_segments.append(t_seg)

            if content:
                turn_texts.append(content)
                turn_segments.append(
                    _attach_seg_meta(
                        {
                            "id": f"seg-text-{conv_id}-{idx}",
                            "kind": "text",
                            "text": content,
                        },
                        idx,
                        ts_start,
                        ts_end,
                    )
                )

            inline_calls = pr.get("toolCalls") or []
            for t_idx, call in enumerate(inline_calls):
                if not isinstance(call, dict):
                    continue
                tname = str(call.get("name") or "工具")
                if tname in ("update_focus", "update_steps", "exit_plan_mode", "enter_plan_mode", "notify_user"):
                    continue
                raw_args = call.get("argumentsJson") or call.get("args") or ""
                if isinstance(raw_args, (dict, list)):
                    args_str = json.dumps(raw_args, ensure_ascii=False, indent=2)
                else:
                    args_str = str(raw_args)
                cat = _match_inline_tool_category(tname)
                slot_tool: dict[str, Any] = {
                    "id": str(call.get("id") or f"tool-{conv_id}-{idx}-{t_idx}"),
                    "stepIndex": idx,
                    "name": tname,
                    "category": cat,
                    "verb": "",
                    "summary": pretty_tool_category(tname),
                    "arguments": args_str[:600],
                    "output": None,
                    "status": "running" if is_step_active else "completed",
                    "startedAt": ts_start,
                    "finishedAt": None if is_step_active else ts_start + 0.3,
                }
                tool_idx = len(turn_tools)
                seg_idx = len(turn_segments)
                turn_tools.append(slot_tool)
                turn_segments.append(
                    _attach_seg_meta(
                        {
                            "id": f"seg-itool-{conv_id}-{idx}-{t_idx}",
                            "kind": "tool",
                            "tool": slot_tool,
                        },
                        idx,
                        ts_start,
                        ts_end,
                    )
                )
                pending_inline_slots.append((tool_idx, seg_idx, tname))
            continue

        if stype == "CORTEX_STEP_TYPE_GENERIC":
            record_step_span(step, idx, ts_start, ts_end)
            g_tool, g_plan, g_focus = _extract_generic_step_info(step, idx, conv_id, fallback_ts=ts_start or last_known_ts)
            if g_plan:
                turn_plan_steps = g_plan
                # 在时间线里只保留一份最新 plan 块
                existing_plan_idx = next((i for i, s in enumerate(turn_segments) if s.get("kind") == "plan"), None)
                plan_seg = _attach_seg_meta(
                    {"id": f"seg-plan-{conv_id}", "kind": "plan", "planSteps": g_plan},
                    idx,
                    ts_start,
                    ts_end,
                )
                if existing_plan_idx is not None:
                    turn_segments[existing_plan_idx] = plan_seg
                else:
                    turn_segments.append(plan_seg)
            if g_focus:
                turn_focus_text = g_focus
            if g_tool is not None:
                upsert_real_tool(g_tool, idx, ts_start, ts_end)
            continue

        if stype == "CORTEX_STEP_TYPE_CODE_ACTION":
            record_step_span(step, idx, ts_start, ts_end)
            ca = step.get("codeAction") or {}
            if ca.get("isArtifactFile"):
                art = _extract_artifact_from_code_action(step, idx, conv_id, fallback_ts=ts_start or last_known_ts)
                if art is not None:
                    key = art.get("fileUri") or art["id"]
                    turn_artifacts[key] = art
                    if art.get("fileUri"):
                        turn_artifact_uris.add(art["fileUri"])
            else:
                turn_has_code_edits = True
            tool_item = _extract_tool_info_from_step(step, idx, conv_id, fallback_ts=ts_start or last_known_ts)
            if tool_item is not None:
                upsert_real_tool(tool_item, idx, ts_start, ts_end)
            continue

        if stype not in NON_TOOL_STEP_TYPES:
            record_step_span(step, idx, ts_start, ts_end)
            tool_item = _extract_tool_info_from_step(step, idx, conv_id, fallback_ts=ts_start or last_known_ts)
            if tool_item is not None:
                upsert_real_tool(tool_item, idx, ts_start, ts_end)

    # 收尾最后一轮
    last_step_status = str((steps[-1] if steps else {}).get("status") or "")
    has_pending = bool(
        turn_segments
        or turn_texts
        or turn_thinking
        or turn_tools
        or turn_artifacts
        or turn_plan_steps
        or turn_error_message
    )
    if has_pending:
        still_thinking = is_running and last_step_status in ACTIVE_STEP_STATUSES and not turn_texts
        flush_turn(streaming=is_running, thinking_active=still_thinking, is_final_turn=True)
    elif is_running and messages and messages[-1].get("role") == "user":
        last_user_ts = float(messages[-1].get("createdAt") or last_known_ts or time.time())
        turn_started_ts = last_user_ts
        flush_turn(streaming=True, thinking_active=True, is_final_turn=True)

    # 为最近至多 6 个含代码修改的已完成 Turn 批量补齐 TurnDiff 汇总（命中 TrajectoryHistoryCache 时 0ms）
    if fetch_turn_diffs and diff_candidate_msg_indices and LS_CLIENT.is_online:
        for msg_idx, end_sidx, art_uris in diff_candidate_msg_indices[-6:]:
            td_summary = _fetch_turn_diff_summary(conv_id, end_sidx, art_uris)
            if td_summary is not None:
                messages[msg_idx]["turnDiff"] = td_summary

    return messages


def _truncate_text_chars(text: str, max_chars: int) -> str:
    if len(text) <= max_chars:
        return text
    if max_chars <= 1:
        return text[:max_chars]
    return text[: max_chars - 1] + "…"


def _apply_watch_message_profile(msgs: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """手表端省流裁剪：移除重复 timelineSegments / turnDiff，截断 thinking 与工具输出，省略 artifact 全文（保留元信息）。"""
    out: list[dict[str, Any]] = []
    for msg in msgs:
        if not isinstance(msg, dict):
            continue
        item = dict(msg)
        item["timelineSegments"] = []
        item.pop("turnDiff", None)

        thinking = item.get("thinking")
        if isinstance(thinking, str) and len(thinking) > 1200:
            item["thinking"] = _truncate_text_chars(thinking, 1200)

        raw_tools = item.get("toolCalls")
        if isinstance(raw_tools, list) and raw_tools:
            trimmed_tools: list[dict[str, Any]] = []
            for t in raw_tools:
                if not isinstance(t, dict):
                    continue
                tc = dict(t)
                for out_k in ("output", "toolOutput"):
                    val = tc.get(out_k)
                    if isinstance(val, str) and len(val) > 400:
                        tc[out_k] = _truncate_text_chars(val, 400)
                trimmed_tools.append(tc)
            item["toolCalls"] = trimmed_tools

        raw_arts = item.get("artifacts")
        if isinstance(raw_arts, list) and raw_arts:
            trimmed_arts: list[dict[str, Any]] = []
            for a in raw_arts:
                if not isinstance(a, dict):
                    continue
                ac = dict(a)
                ac["content"] = ""
                if "artifactContent" in ac:
                    ac["artifactContent"] = ""
                trimmed_arts.append(ac)
            item["artifacts"] = trimmed_arts

        out.append(item)
    return out


class TrajectoryHistoryCache:
    """会话轨迹步缓存：命中同一 updateTime+IDLE 时零开销复用，变化时仅增量拉取新步"""

    def __init__(self, max_entries: int = 24) -> None:
        self._lock = threading.Lock()
        self._max_entries = max_entries
        self._cache: dict[str, dict[str, Any]] = {}

    @staticmethod
    def _is_non_terminal_step(step: dict[str, Any]) -> bool:
        if not isinstance(step, dict):
            return False
        status = str(step.get("status") or "").strip()
        if not status or status == "CORTEX_STEP_STATUS_UNSPECIFIED":
            return False
        if status in ACTIVE_STEP_STATUSES:
            return True
        if status in TERMINAL_STEP_STATUSES:
            return False
        up = status.upper()
        return any(k in up for k in ("RUNNING", "PENDING", "WAITING", "QUEUED", "GENERATING", "IN_PROGRESS"))

    @classmethod
    def _compute_incremental_offset(cls, cached_steps: list[dict[str, Any]]) -> int:
        if not cached_steps:
            return 0
        default_overlap = max(0, len(cached_steps) - 1)
        first_active_idx: int | None = None
        for idx, step in enumerate(cached_steps):
            if cls._is_non_terminal_step(step):
                first_active_idx = idx
                break
        if first_active_idx is None:
            return default_overlap
        return min(default_overlap, first_active_idx)

    def invalidate(self, conv_id: str) -> None:
        with self._lock:
            self._cache.pop(conv_id, None)

    def get_steps_snapshot(self, conv_id: str, max_age_sec: float = 1.5) -> list[dict[str, Any]]:
        """轻量获取会话轨迹步快照（用于遥测压缩检测，避免重复全量拉取）"""
        now = time.monotonic()
        with self._lock:
            entry = self._cache.get(conv_id)
            if entry is not None and (now - float(entry.get("access") or 0.0)) < max_age_sec:
                steps_cached = entry.get("steps")
                if isinstance(steps_cached, list):
                    return list(steps_cached)
            cached_steps = list((entry or {}).get("steps") or [])

        if not LS_CLIENT.is_online:
            return cached_steps

        if cached_steps:
            overlap = self._compute_incremental_offset(cached_steps)
            resp = LS_CLIENT.call_json(
                LS_SVC,
                "GetCascadeTrajectorySteps",
                {
                    "cascadeId": conv_id,
                    "stepOffset": overlap,
                    "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                },
                timeout=4.0,
            )
            if resp is not None and isinstance(resp.get("steps"), list):
                delta = resp["steps"]
                if delta:
                    return cached_steps[:overlap] + delta

        resp_full = LS_CLIENT.call_json(
            LS_SVC,
            "GetCascadeTrajectorySteps",
            {
                "cascadeId": conv_id,
                "stepOffset": 0,
                "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
            },
            timeout=5.0,
        )
        if resp_full is not None and isinstance(resp_full.get("steps"), list):
            return resp_full["steps"]
        return cached_steps

    def get_messages(
        self,
        conv_id: str,
        run_state: str,
        update_time: str,
        model_map: dict[str, str],
        fetch_turn_diffs: bool = True,
    ) -> list[dict[str, Any]] | None:
        msgs, _ = self.get_messages_and_model(
            conv_id,
            run_state,
            update_time,
            model_map,
            fetch_turn_diffs=fetch_turn_diffs,
        )
        return msgs

    def get_messages_and_model(
        self,
        conv_id: str,
        run_state: str,
        update_time: str,
        model_map: dict[str, str],
        fetch_turn_diffs: bool = True,
    ) -> tuple[list[dict[str, Any]] | None, dict[str, Any]]:
        now = time.monotonic()
        with self._lock:
            entry = self._cache.get(conv_id)
            if entry is not None:
                entry["access"] = now
                cached_steps = list(entry.get("steps") or [])
                has_active_step = any(self._is_non_terminal_step(s) for s in cached_steps)
                has_turn_diffs = bool(entry.get("has_turn_diffs"))
                if (
                    run_state == "RUN_STATE_IDLE"
                    and entry.get("run_state") == "RUN_STATE_IDLE"
                    and update_time
                    and entry.get("update_time") == update_time
                    and not has_active_step
                    and (not fetch_turn_diffs or has_turn_diffs)
                ):
                    return list(entry["messages"]), dict(entry.get("model_info") or {})
            else:
                cached_steps = []

        steps: list[dict[str, Any]] | None = None
        if cached_steps:
            # 回退到缓存中首个非终态步骤与倒数第 1 步的较小索引，避免并行工具步永久卡在 RUNNING
            overlap = self._compute_incremental_offset(cached_steps)
            resp = LS_CLIENT.call_json(
                LS_SVC,
                "GetCascadeTrajectorySteps",
                {
                    "cascadeId": conv_id,
                    "stepOffset": overlap,
                    "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                },
                timeout=6.0,
            )
            if resp is not None and isinstance(resp.get("steps"), list):
                delta = resp["steps"]
                if delta:
                    steps = cached_steps[:overlap] + delta
                elif len(cached_steps) > 0:
                    # 如果 stepOffset 越界返回空，说明轨迹被缩短或重置，回退全量拉取
                    steps = None

        if steps is None:
            resp = LS_CLIENT.call_json(
                LS_SVC,
                "GetCascadeTrajectorySteps",
                {
                    "cascadeId": conv_id,
                    "stepOffset": 0,
                    "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                },
                timeout=8.0,
            )
            if resp is not None and isinstance(resp.get("steps"), list):
                steps = resp["steps"]

        if steps is None:
            return None, {}

        # 如果轨迹为空但可能未加载到内存，尝试 LoadTrajectory 一次
        if not steps:
            LS_CLIENT.call_json(LS_SVC, "LoadTrajectory", {"cascadeId": conv_id}, timeout=5.0)
            resp2 = LS_CLIENT.call_json(
                LS_SVC,
                "GetCascadeTrajectorySteps",
                {
                    "cascadeId": conv_id,
                    "stepOffset": 0,
                    "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                },
                timeout=8.0,
            )
            if resp2 is not None and isinstance(resp2.get("steps"), list):
                steps = resp2["steps"]

        is_running = run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING")
        model_info = detect_conversation_active_model(steps, model_map=model_map)
        msgs = parse_trajectory_steps_to_messages(
            conv_id,
            steps,
            model_map=model_map,
            is_running=is_running,
            model_info=model_info,
            fetch_turn_diffs=fetch_turn_diffs,
        )

        with self._lock:
            existing_entry = self._cache.get(conv_id)
            # 防止 Watch 轻量请求 (fetch_turn_diffs=False) 覆写手机已算好的完整 turnDiff 缓存
            keep_existing_full = (
                not fetch_turn_diffs
                and existing_entry is not None
                and bool(existing_entry.get("has_turn_diffs"))
                and existing_entry.get("run_state") == run_state
                and existing_entry.get("update_time") == update_time
                and len(existing_entry.get("steps") or []) == len(steps)
            )
            if not keep_existing_full:
                self._cache[conv_id] = {
                    "steps": steps,
                    "messages": msgs,
                    "model_info": model_info,
                    "run_state": run_state,
                    "update_time": update_time,
                    "has_turn_diffs": fetch_turn_diffs,
                    "access": time.monotonic(),
                }
                if len(self._cache) > self._max_entries:
                    oldest_cid = min(self._cache.keys(), key=lambda k: self._cache[k]["access"])
                    self._cache.pop(oldest_cid, None)

        return list(msgs), dict(model_info)


class LocalStore:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._data: dict[str, Any] = {"conversations": {}, "messages": {}}
        if STORE_FILE.exists():
            try:
                self._data = json.loads(STORE_FILE.read_text(encoding="utf-8"))
            except Exception:
                pass

    def _save(self) -> None:
        tmp = STORE_FILE.with_suffix(".tmp")
        tmp.write_text(json.dumps(self._data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        tmp.replace(STORE_FILE)

    def list_conversations(self, include_archived: bool = False) -> list[dict[str, Any]]:
        with self._lock:
            items = list(self._data["conversations"].values())
            if not include_archived:
                items = [c for c in items if not (c.get("annotations") or {}).get("archived")]
            items.sort(key=lambda c: (c.get("state") or {}).get("updateTime", ""), reverse=True)
            return copy.deepcopy(items)

    def get_conversation(self, conv_id: str) -> dict[str, Any] | None:
        with self._lock:
            conv = self._data["conversations"].get(conv_id)
            return copy.deepcopy(conv) if conv is not None else None

    def create_conversation(self, req: dict[str, Any]) -> dict[str, Any]:
        with self._lock:
            cid = str(uuid.uuid4())
            now = utc_now_iso()
            conv = {
                "id": cid,
                "metadata": {
                    "createTime": now,
                    "projectId": req.get("projectId") or GLOBAL_PROJECT_ID,
                    "tags": req.get("tags") or [],
                },
                "annotations": {
                    "title": req.get("title") or "",
                    "archived": False,
                    "pinned": False,
                    "starred": False,
                },
                "state": {
                    "summary": req.get("title") or "新会话",
                    "runState": "RUN_STATE_IDLE",
                    "updateTime": now,
                },
            }
            self._data["conversations"][cid] = conv
            self._data["messages"].setdefault(cid, [])
            self._save()
            return copy.deepcopy(conv)

    def update_conversation(self, conv_id: str, patch: dict[str, Any]) -> dict[str, Any] | None:
        with self._lock:
            conv = self._data["conversations"].get(conv_id)
            if not conv:
                return None
            ann = conv.setdefault("annotations", {})
            for key in ("title", "archived", "pinned", "starred", "tags", "conversationGroupId"):
                if key in patch and patch[key] is not None:
                    ann[key] = patch[key]
            conv.setdefault("state", {})["updateTime"] = utc_now_iso()
            self._save()
            return copy.deepcopy(conv)

    def delete_conversation(self, conv_id: str) -> None:
        with self._lock:
            self._data["conversations"].pop(conv_id, None)
            self._data["messages"].pop(conv_id, None)
            self._save()

    def get_messages(self, conv_id: str, model_map: dict[str, str] | None = None) -> list[dict[str, Any]]:
        transcript_msgs = read_transcript_messages(conv_id, model_map=model_map)
        if transcript_msgs:
            return transcript_msgs
        with self._lock:
            return copy.deepcopy(self._data["messages"].get(conv_id, []))

    def append_message(self, conv_id: str, message: dict[str, Any]) -> None:
        with self._lock:
            self._data["messages"].setdefault(conv_id, []).append(message)
            conv = self._data["conversations"].get(conv_id)
            if conv:
                conv.setdefault("state", {})["updateTime"] = utc_now_iso()
            self._save()


PREVIEW_HTML_COMMENT_RE = re.compile(r"<!--.*?-->", re.DOTALL)
PREVIEW_CODE_BLOCK_RE = re.compile(r"```[\s\S]*?```")
PREVIEW_MD_LINK_RE = re.compile(r"\[([^\]]+)\]\([^)]+\)")
PREVIEW_SLASH_PREFIX_RE = re.compile(r"^/(?:goal|boost|plan|teamwork|grill-me|browser|schedule|learn)\s+", re.IGNORECASE)


def clean_preview_text(raw: str, max_len: int = 120) -> str:
    """将 Markdown/指令原文清洗为适合会话列表第二行展示的干净单行预览。"""
    if not raw:
        return ""
    s = PREVIEW_HTML_COMMENT_RE.sub("", raw)
    s = PREVIEW_CODE_BLOCK_RE.sub(" [代码] ", s)
    s = PREVIEW_MD_LINK_RE.sub(r"\1", s)
    lines: list[str] = []
    for line in s.splitlines():
        t = line.strip()
        if not t or re.fullmatch(r"[-*_]{3,}", t):
            continue
        t = re.sub(r"^(?:#{1,6}\s+|>\s+|[-*+•]\s+|\d+[.)]\s+)", "", t)
        t = t.replace("**", "").replace("__", "").replace("~~", "").replace("`", "")
        t = t.strip()
        if t:
            lines.append(t)
    joined = " ".join(lines)
    joined = re.sub(r"\s+", " ", joined).strip()
    if len(joined) > max_len:
        return joined[: max_len - 1].rstrip() + "…"
    return joined


def _read_tail_lines(path: Path, max_bytes: int) -> list[str]:
    size = path.stat().st_size
    if size <= 0:
        return []
    with path.open("rb") as fp:
        if size > max_bytes:
            fp.seek(size - max_bytes)
            chunk = fp.read(max_bytes)
            # 丢弃可能被截断的第一行残片
            nl = chunk.find(b"\n")
            if nl != -1:
                chunk = chunk[nl + 1 :]
        else:
            chunk = fp.read()
    return chunk.decode("utf-8", errors="ignore").splitlines()


def _extract_latest_preview_from_lines(lines: list[str], assistant_only: bool = False) -> str | None:
    for line in reversed(lines):
        if not line.strip():
            continue
        try:
            obj = json.loads(line)
        except Exception:
            continue
        step_type = obj.get("type", "")
        if step_type == "PLANNER_RESPONSE":
            content = (obj.get("content") or "").strip()
            if not content:
                continue
            cleaned = clean_preview_text(content)
            if cleaned:
                return cleaned
        elif step_type == "USER_INPUT":
            if assistant_only:
                return None
            user_text = extract_user_text(obj.get("content") or "")
            if not user_text:
                continue
            trimmed = user_text.strip()
            # 跳过纯内部控制命令（如单独的 /compact），继续向前回溯真实内容
            if re.fullmatch(r"/[a-zA-Z0-9_-]+", trimmed):
                continue
            trimmed = PREVIEW_SLASH_PREFIX_RE.sub("", trimmed).strip()
            cleaned = clean_preview_text(trimmed)
            if cleaned:
                return f"我：{cleaned}"
    return None


class ConversationPreviewCache:
    """按文件 (mtime_ns, size) 缓存每条会话的最新消息预览，仅逆向读取日志尾部，毫秒级响应。"""

    def __init__(self, max_entries: int = 256) -> None:
        self._lock = threading.Lock()
        self._max_entries = max_entries
        self._cache: dict[str, tuple[tuple[int, int, str], str]] = {}

    def get_latest_preview(self, conv_id: str) -> str | None:
        if not conv_id:
            return None
        logs_dir = _safe_brain_subpath(conv_id, ".system_generated", "logs")
        if logs_dir is None:
            return None
        compact_path = logs_dir / "transcript.jsonl"
        full_path = logs_dir / "transcript_full.jsonl"
        path = compact_path if compact_path.exists() else full_path
        if not path.exists():
            return None
        try:
            st = path.stat()
            sig = (int(st.st_mtime_ns), int(st.st_size), path.name)
        except OSError:
            return None

        with self._lock:
            cached = self._cache.get(conv_id)
            if cached is not None and cached[0] == sig:
                return cached[1] or None

        preview: str | None = None
        try:
            for window in (64 * 1024, 256 * 1024, 1024 * 1024):
                lines = _read_tail_lines(path, window)
                preview = _extract_latest_preview_from_lines(lines)
                if preview or st.st_size <= window:
                    break
            if preview is None and st.st_size > 1024 * 1024:
                lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
                preview = _extract_latest_preview_from_lines(lines)
        except Exception:
            preview = None

        with self._lock:
            self._cache[conv_id] = (sig, preview or "")
            if len(self._cache) > self._max_entries:
                oldest = next(iter(self._cache))
                self._cache.pop(oldest, None)
        return preview


PREVIEW_CACHE = ConversationPreviewCache()


def enrich_conversation_preview(conv: dict[str, Any]) -> None:
    """将单条会话的 state.summary 升级为最新一条有效消息预览，同时守护无标题会话的 displayTitle。"""
    if not isinstance(conv, dict):
        return
    cid = str(conv.get("id") or "").strip()
    ann = conv.get("annotations")
    if not isinstance(ann, dict):
        ann = {}
        conv["annotations"] = ann
    state = conv.get("state")
    if not isinstance(state, dict):
        state = {}
        conv["state"] = state

    orig_title = str(ann.get("title") or "").strip()
    orig_summary = str(state.get("summary") or "").strip()
    run_state = str(state.get("runState") or "RUN_STATE_IDLE")
    is_idle = run_state not in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING")
    is_archived = bool(ann.get("archived"))

    # 若原会话尚未命名，保留原首条摘要作为兜底标题，避免被最新消息覆盖标题
    from_summary = False
    if not orig_title and orig_summary:
        fallback_title = clean_preview_text(PREVIEW_SLASH_PREFIX_RE.sub("", orig_summary), max_len=36)
        if fallback_title:
            ann["title"] = fallback_title
            orig_title = fallback_title
            from_summary = True

    # 统一走标题翻译与三端同步（命中缓存直接返回，未命中则异步翻译并空闲态写回）
    if orig_title:
        translated_title = TITLE_TRANSLATOR.resolve_and_schedule(
            cid,
            orig_title,
            is_idle=is_idle,
            is_archived=is_archived,
            from_summary=from_summary,
            allow_writeback=not is_archived,
        )
        if translated_title and translated_title != orig_title:
            ann["title"] = translated_title

    latest = PREVIEW_CACHE.get_latest_preview(cid) if cid else None
    if latest:
        state["summary"] = latest
    elif orig_summary:
        cleaned_orig = clean_preview_text(PREVIEW_SLASH_PREFIX_RE.sub("", orig_summary))
        if cleaned_orig:
            state["summary"] = cleaned_orig

    # 注入四态活动模式（运行中 / 待命 / 待决策 / 就绪）与桌面+手机统一未查看提醒字段
    act = STUDIO.get_activity_snapshot(cid) if cid else None
    if act:
        state["activityMode"] = act.get("activityMode") or ("running" if not is_idle else "idle")
        state["hasUnread"] = bool(act.get("hasUnread"))
        state["needsDecision"] = bool(act.get("needsDecision"))
        if act.get("updatedAt"):
            state["taskEventEpoch"] = str(act["updatedAt"])
        if act.get("attentionKind"):
            state["attentionKind"] = act["attentionKind"]
        if act.get("attentionLabel"):
            state["attentionLabel"] = act["attentionLabel"]
        bg_cnt = to_int(act.get("backgroundTaskCount"))
        if bg_cnt > 0:
            state["backgroundTaskCount"] = bg_cnt
        if act.get("lastUserViewTime"):
            state["lastUserViewTime"] = act["lastUserViewTime"]
    else:
        state.setdefault("activityMode", "running" if not is_idle else "idle")
        state.setdefault("hasUnread", False)
        state.setdefault("needsDecision", False)


def enrich_single_conversation_bytes(resp_bytes: bytes) -> bytes:
    """拦截 GetConversation 响应，同步注入最新翻译标题与消息预览。"""
    try:
        payload = json.loads(resp_bytes.decode("utf-8"))
        if isinstance(payload, dict):
            target = payload.get("conversation") if isinstance(payload.get("conversation"), dict) else payload
            if isinstance(target, dict) and target.get("id"):
                enrich_conversation_preview(target)
                return json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    except Exception:
        pass
    return resp_bytes


def enrich_conversation_list_bytes(resp_bytes: bytes) -> bytes:
    """拦截 ListConversations 响应，为所有会话注入最新翻译标题与消息预览。"""
    try:
        payload = json.loads(resp_bytes.decode("utf-8"))
        convs = payload.get("conversations")
        if isinstance(convs, list):
            showcase_ids = _get_showcase_ids()
            if showcase_ids:
                convs = [c for c in convs if isinstance(c, dict) and str(c.get("id") or "") in showcase_ids]
                payload["conversations"] = convs
                payload["nextPageToken"] = ""
            for c in convs:
                enrich_conversation_preview(c)
            return json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    except Exception:
        pass
    return resp_bytes


def _push_preview(cid: str) -> str | None:
    folder = _safe_brain_subpath(cid, ".system_generated", "logs")
    if folder:
        for name in ("transcript.jsonl", "transcript_full.jsonl"):
            try:
                lines = _read_tail_lines(folder / name, 256 * 1024)
                return _extract_latest_preview_from_lines(lines, assistant_only=True)
            except OSError:
                continue
    return None


STORE = LocalStore()
PUSH = FcmPushManager(DATA_DIR, _push_preview)
STUDIO = StudioEngine(LS_CLIENT)
HISTORY_CACHE = TrajectoryHistoryCache()


def _on_translated_title_updated(conv_id: str) -> None:
    if conv_id:
        HISTORY_CACHE.invalidate(conv_id)
    STUDIO.bump_revision()


TITLE_TRANSLATOR.set_on_title_written(_on_translated_title_updated)
_CANCEL_LOCK = threading.Lock()
CANCEL_EVENTS: dict[str, threading.Event] = {}


_BROWSE_SKIP_DIRS = {
    ".git",
    ".DS_Store",
    "node_modules",
    "DerivedData.noindex",
    "DerivedData",
    "__pycache__",
    ".gradle",
    ".idea",
    ".build",
}


class ProjectManager:
    """接管 Antigravity 原生项目（Project）列表、CRUD、对话聚合统计与安全远程目录浏览。"""

    def __init__(self, ls_client: LanguageServerClient, studio: StudioEngine, store: LocalStore) -> None:
        self._ls = ls_client
        self._studio = studio
        self._store = store
        self._lock = threading.Lock()
        self._cache_mono: float = 0.0
        self._cached_projects_all: list[dict[str, Any]] = []
        self._cached_by_id: dict[str, dict[str, Any]] = {}
        self._cached_by_label: dict[str, dict[str, Any]] = {}
        self._cached_default_dir: str = str((Path.home() / "Documents").resolve())
        self._cached_last_selected_id: str | None = None
        self._bg_refreshing: bool = False

    def invalidate(self) -> None:
        with self._lock:
            self._cache_mono = 0.0

    @staticmethod
    def _display_path(path_str: str) -> str:
        if not path_str:
            return ""
        home = str(Path.home().resolve())
        if path_str == home:
            return "~"
        if path_str.startswith(home + "/"):
            return "~/" + path_str[len(home) + 1 :]
        return path_str

    @staticmethod
    def _read_git_info(folder: Path) -> tuple[bool, str | None]:
        """O(1) 直接读取 .git/HEAD 获取当前分支，不启动任何子进程。"""
        try:
            git_entry = folder / ".git"
            if not git_entry.exists():
                return False, None
            head_file: Path | None = None
            if git_entry.is_dir():
                head_file = git_entry / "HEAD"
            elif git_entry.is_file():
                # 兼容 git worktree / submodule
                raw_ptr = git_entry.read_text(encoding="utf-8", errors="ignore").strip()
                if raw_ptr.lower().startswith("gitdir:"):
                    gd = raw_ptr[7:].strip()
                    gd_path = Path(gd) if os.path.isabs(gd) else (folder / gd).resolve()
                    head_file = gd_path / "HEAD"
            if head_file is None or not head_file.is_file():
                return True, None
            head_text = head_file.read_text(encoding="utf-8", errors="ignore").strip()
            if head_text.startswith("ref:"):
                ref = head_text[4:].strip()
                prefix = "refs/heads/"
                return True, ref[len(prefix) :] if ref.startswith(prefix) else ref
            if head_text:
                return True, head_text[:7]
            return True, None
        except Exception:
            return False, None

    @staticmethod
    def _read_app_storage() -> dict[str, Any]:
        for cand in APP_STORAGE_CANDIDATES:
            try:
                if cand.is_file():
                    raw = json.loads(cand.read_text(encoding="utf-8"))
                    if isinstance(raw, dict):
                        return raw
            except Exception:
                continue
        return {}

    def _fetch_raw_projects(self) -> list[dict[str, Any]]:
        raw_projects: list[dict[str, Any]] = []
        if self._ls.is_online:
            list_res = self._ls.call_json(LS_SVC, "ListProjects", {}, timeout=4.0)
            pids = (list_res or {}).get("projectIds") or []
            if isinstance(pids, list) and pids:
                read_res = self._ls.call_json(LS_SVC, "ReadProjects", {"ids": pids}, timeout=4.0)
                projs = (read_res or {}).get("projects") or []
                if isinstance(projs, list):
                    raw_projects = [p for p in projs if isinstance(p, dict) and p.get("id")]

        if not raw_projects and PROJECTS_CONFIG_DIR.is_dir():
            for fp in sorted(PROJECTS_CONFIG_DIR.glob("*.json")):
                try:
                    obj = json.loads(fp.read_text(encoding="utf-8"))
                    if isinstance(obj, dict) and obj.get("id"):
                        raw_projects.append(obj)
                except Exception:
                    continue

        if not any(str(p.get("id") or "") == GLOBAL_PROJECT_ID for p in raw_projects):
            raw_projects.append({
                "id": GLOBAL_PROJECT_ID,
                "name": "Outside of Project",
                "projectResources": {"resources": []},
                "isWorkspaceOnly": False,
            })
        return raw_projects

    def _fetch_all_conversations(self) -> list[dict[str, Any]]:
        if self._ls.is_online:
            all_convs: list[dict[str, Any]] = []
            page_token = ""
            for _ in range(5):
                req: dict[str, Any] = {"pageSize": 100, "includeArchived": True}
                if page_token:
                    req["pageToken"] = page_token
                resp = self._ls.call_json(CONV_SVC, "ListConversations", req, timeout=4.0)
                if not resp:
                    break
                batch = resp.get("conversations") or []
                if isinstance(batch, list):
                    all_convs.extend(c for c in batch if isinstance(c, dict))
                next_tok = str(resp.get("nextPageToken") or "").strip()
                if not next_tok or next_tok == page_token:
                    break
                page_token = next_tok
            if all_convs:
                return all_convs
        return self._store.list_conversations(include_archived=True)

    def _refresh_cache_if_needed(self, force: bool = False) -> None:
        now = time.monotonic()
        with self._lock:
            if not force and self._cached_projects_all and (now - self._cache_mono) < 3.0:
                return

        raw_projects = self._fetch_raw_projects()
        convs = self._fetch_all_conversations()
        app_storage = self._read_app_storage()
        tokens_by_ws = self._studio.get_tokens_by_workspace_label()

        # 解析默认项目目录
        default_dir = str((Path.home() / "Documents").resolve())
        if self._ls.is_online:
            def_res = self._ls.call_json(LS_SVC, "GetDefaultProjectDir", {}, timeout=2.5)
            raw_def_uri = str((def_res or {}).get("defaultProjectDirUri") or "").strip()
            if raw_def_uri:
                dec, _, _ = _uri_to_local_path(raw_def_uri)
                if dec:
                    default_dir = dec

        last_selected = app_storage.get("new-convo-last-selected-project")
        if not isinstance(last_selected, str) or not last_selected.strip():
            last_selected = None
        projects_order_raw = app_storage.get("projectsOrder")
        order_index: dict[str, int] = {}
        if isinstance(projects_order_raw, list):
            for idx, pid in enumerate(projects_order_raw):
                if isinstance(pid, str):
                    order_index[pid] = idx

        # 聚合会话统计（按 projectId）
        conv_stats: dict[str, dict[str, Any]] = {}
        for c in convs:
            meta = c.get("metadata") or {}
            ann = c.get("annotations") or {}
            st = c.get("state") or {}
            pid = str(meta.get("projectId") or "").strip() or GLOBAL_PROJECT_ID
            bucket = conv_stats.setdefault(pid, {"total": 0, "active": 0, "running": 0, "lastActiveAt": ""})
            bucket["total"] += 1
            if not ann.get("archived"):
                bucket["active"] += 1
            rs = str(st.get("runState") or "")
            if rs in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING"):
                bucket["running"] += 1
            ut = str(st.get("updateTime") or meta.get("createTime") or "")
            if ut and ut > bucket["lastActiveAt"]:
                bucket["lastActiveAt"] = ut

        parsed_all: list[dict[str, Any]] = []
        by_id: dict[str, dict[str, Any]] = {}
        by_label: dict[str, dict[str, Any]] = {}

        for raw in raw_projects:
            pid = str(raw.get("id") or "").strip()
            if not pid:
                continue
            is_global = pid == GLOBAL_PROJECT_ID
            sidecar_obj = raw.get("sidecar") if isinstance(raw.get("sidecar"), dict) else None
            sidecar_id = str(sidecar_obj.get("sidecarId") or "").strip() if sidecar_obj else None
            is_sidecar = bool(sidecar_id)
            archived = bool(raw.get("archived"))

            raw_name = str(raw.get("name") or "").strip()
            display_name = "全局工作区" if is_global else (raw_name or pid)

            resources = ((raw.get("projectResources") or {}).get("resources")) or []
            folders: list[dict[str, Any]] = []
            for res in resources:
                if not isinstance(res, dict):
                    continue
                f_uri_raw = str(res.get("folderUri") or res.get("uri") or "").strip()
                if not f_uri_raw:
                    continue
                p_str, _, _ = _uri_to_local_path(f_uri_raw)
                if not p_str:
                    continue
                fp = Path(p_str)
                exists = fp.exists() and fp.is_dir()
                is_git, git_branch = self._read_git_info(fp) if exists else (False, None)
                folders.append({
                    "uri": _local_path_to_file_uri(p_str),
                    "path": p_str,
                    "displayPath": self._display_path(p_str),
                    "exists": exists,
                    "isGitRepo": is_git,
                    "gitBranch": git_branch,
                })

            primary_path = folders[0]["path"] if folders else None
            ws_label = normalize_workspace_label(primary_path) if primary_path else ("" if is_global else raw_name)
            st_bucket = conv_stats.get(pid) or {"total": 0, "active": 0, "running": 0, "lastActiveAt": ""}

            # 聚合该项目关联文件夹的 Token 用量
            proj_tokens = 0
            if is_global:
                proj_tokens = tokens_by_ws.get("", 0)
            else:
                seen_ws_labels: set[str] = set()
                for f in folders:
                    lbl = normalize_workspace_label(f["path"])
                    if lbl and lbl not in seen_ws_labels:
                        seen_ws_labels.add(lbl)
                        proj_tokens += tokens_by_ws.get(lbl, 0)
                if not seen_ws_labels and ws_label:
                    proj_tokens = tokens_by_ws.get(ws_label, 0)

            summary = {
                "id": pid,
                "name": display_name,
                "isGlobal": is_global,
                "isSidecar": is_sidecar,
                "sidecarId": sidecar_id,
                "archived": archived,
                "folders": folders,
                "primaryPath": primary_path,
                "workspaceLabel": ws_label or None,
                "conversationCount": st_bucket["total"],
                "activeConversationCount": st_bucket["active"],
                "runningConversationCount": st_bucket["running"],
                "totalTokens": proj_tokens,
                "lastActiveAt": st_bucket["lastActiveAt"] or None,
            }
            parsed_all.append(summary)
            by_id[pid] = summary
            if ws_label and not is_sidecar:
                by_label[ws_label] = summary
                by_label[ws_label.lower()] = summary
            if raw_name and not is_global and not is_sidecar:
                by_label[raw_name.lower()] = summary

        def _sort_key(item: dict[str, Any]) -> tuple[Any, ...]:
            if item["isGlobal"]:
                return (0, 0, "", item["name"])
            if item["isSidecar"]:
                return (3, 0, "", item["name"].lower())
            if item["archived"]:
                return (2, 0, "", item["name"].lower())
            ord_idx = order_index.get(item["id"], 9999)
            return (1, ord_idx, -(item["runningConversationCount"]), -(item["conversationCount"]), item["name"].lower())

        parsed_all.sort(key=_sort_key)

        with self._lock:
            self._cached_projects_all = parsed_all
            self._cached_by_id = by_id
            self._cached_by_label = by_label
            self._cached_default_dir = default_dir
            self._cached_last_selected_id = last_selected
            self._cache_mono = time.monotonic()

    def list_projects(self, include_sidecars: bool = False, include_archived: bool = True, force: bool = False) -> dict[str, Any]:
        self._refresh_cache_if_needed(force=force)
        with self._lock:
            items = list(self._cached_projects_all)
            default_dir = self._cached_default_dir
            last_selected = self._cached_last_selected_id
        showcase_projects = {
            s.strip().lower()
            for s in os.environ.get("GRAVITY_SHOWCASE_PROJECTS", "").split(",")
            if s.strip()
        }
        filtered = []
        for p in items:
            if not include_sidecars and p["isSidecar"]:
                continue
            if not include_archived and p["archived"] and not p["isGlobal"]:
                continue
            if showcase_projects and not p.get("isGlobal") and str(p.get("name") or "").strip().lower() not in showcase_projects:
                continue
            filtered.append(p)
        return {
            "defaultProjectDir": default_dir,
            "lastSelectedProjectId": last_selected,
            "projects": filtered,
        }

    def get_project_by_id(self, project_id: str | None) -> dict[str, Any] | None:
        if not project_id:
            return None
        self._refresh_cache_if_needed()
        with self._lock:
            return self._cached_by_id.get(project_id)

    def match_workspace_label(self, label: str | None) -> dict[str, Any] | None:
        if not label:
            return None
        with self._lock:
            hit = self._cached_by_label.get(label) or self._cached_by_label.get(label.lower())
        if hit is not None:
            return hit
        self._refresh_cache_if_needed()
        with self._lock:
            return self._cached_by_label.get(label) or self._cached_by_label.get(label.lower())

    def resolve_project_id(self, raw_id_or_name: str | None) -> str | None:
        """将客户端传入的 projectId、项目名或路径智能归一化为真实 Antigravity Project UUID。"""
        s = str(raw_id_or_name or "").strip()
        if not s or s == GLOBAL_PROJECT_ID or s == "全局工作区":
            return None
        self._refresh_cache_if_needed()
        with self._lock:
            if s in self._cached_by_id:
                return s
            low = s.lower()
            hit = self._cached_by_label.get(s) or self._cached_by_label.get(low)
            if hit:
                return hit["id"]
            # 按路径末级名匹配
            norm = normalize_workspace_label(s)
            if norm:
                hit2 = self._cached_by_label.get(norm) or self._cached_by_label.get(norm.lower())
                if hit2:
                    return hit2["id"]
        return s

    def get_registered_folder_paths(self) -> list[Path]:
        with self._lock:
            items = list(self._cached_projects_all)
        paths: list[Path] = []
        for p in items:
            for f in p.get("folders") or []:
                ps = f.get("path")
                if ps:
                    try:
                        paths.append(Path(ps).resolve())
                    except Exception:
                        pass
        return paths

    def _trigger_async_refresh(self) -> None:
        with self._lock:
            if self._bg_refreshing:
                return
            self._bg_refreshing = True

        def _bg() -> None:
            try:
                self._refresh_cache_if_needed(force=False)
            except Exception:
                pass
            finally:
                with self._lock:
                    self._bg_refreshing = False

        threading.Thread(target=_bg, name="ProjectsRefresh", daemon=True).start()

    def get_health_project_names(self) -> list[str]:
        """仅读取内存态项目快照，绝不在 /health 请求线程中同步执行耗时 LS RPC；缓存过期时在后台异步刷新。"""
        now = time.monotonic()
        need_refresh = False
        with self._lock:
            cached = list(self._cached_projects_all)
            if not cached or self._cache_mono <= 0.0 or (now - self._cache_mono) >= 3.0:
                need_refresh = True
        if need_refresh:
            self._trigger_async_refresh()
        names = [p["name"] for p in cached if not p.get("isGlobal") and not p.get("isSidecar")]
        if names:
            return names
        return [os.path.basename(WORKSPACE_DIR)]

    def create_project(self, name: str, folder_paths: list[str], create_directory: bool = False) -> tuple[bool, dict[str, Any]]:
        clean_name = name.strip()
        if not clean_name:
            return False, {"error": "项目名称不能为空"}
        if not folder_paths:
            return False, {"error": "请至少选择一个项目目录"}

        normalized_uris: list[dict[str, str]] = []
        for raw_p in folder_paths:
            p_str, _, _ = _uri_to_local_path(str(raw_p))
            if not p_str:
                return False, {"error": "存在无效的项目目录路径"}
            target = Path(p_str).expanduser()
            if not _is_safe_browse_dir(target):
                return False, {"error": f"目录不在允许的用户主目录范围内：{p_str}"}
            if not target.exists():
                if create_directory:
                    try:
                        target.mkdir(parents=True, exist_ok=True)
                    except Exception as exc:
                        return False, {"error": f"创建目录失败：{exc}"}
                else:
                    return False, {"error": f"目录不存在：{p_str}"}
            elif not target.is_dir():
                return False, {"error": f"目标路径不是文件夹：{p_str}"}
            normalized_uris.append({"folderUri": _local_path_to_file_uri(str(target.resolve()))})

        if not self._ls.is_online:
            return False, {"error": "Antigravity 桌面端当前未在线，暂无法创建项目"}

        new_id = str(uuid.uuid4())
        project_payload = {
            "id": new_id,
            "name": clean_name,
            "projectResources": {"resources": normalized_uris},
            "isWorkspaceOnly": False,
        }
        res = self._ls.call_json(
            LS_SVC,
            "CreateProject",
            {"project": project_payload, "backend": "BACKEND_TYPE_LOCAL"},
            timeout=6.0,
            retry_on_error=False,
        )
        if res is None:
            return False, {"error": "调用 Antigravity 创建项目失败"}

        self.invalidate()
        self._refresh_cache_if_needed(force=True)
        created = self.get_project_by_id(new_id)
        return True, created or {
            "id": new_id,
            "name": clean_name,
            "isGlobal": False,
            "isSidecar": False,
            "archived": False,
            "folders": [],
            "conversationCount": 0,
            "activeConversationCount": 0,
            "runningConversationCount": 0,
            "totalTokens": 0,
        }

    def update_project(
        self,
        project_id: str,
        name: str | None = None,
        folder_paths: list[str] | None = None,
        archived: bool | None = None,
    ) -> tuple[bool, dict[str, Any]]:
        pid = project_id.strip()
        if not pid or pid == GLOBAL_PROJECT_ID:
            return False, {"error": "全局工作区不可编辑"}
        if not self._ls.is_online:
            return False, {"error": "Antigravity 桌面端当前未在线，暂无法更新项目"}

        read_res = self._ls.call_json(LS_SVC, "ReadProjects", {"ids": [pid]}, timeout=4.0)
        projs = (read_res or {}).get("projects") or []
        orig = next((p for p in projs if isinstance(p, dict) and p.get("id") == pid), None)
        if not orig:
            return False, {"error": "未找到目标项目"}

        updated = dict(orig)
        did_rename = False
        if name is not None:
            clean_name = name.strip()
            if not clean_name:
                return False, {"error": "项目名称不能为空"}
            if clean_name != updated.get("name"):
                updated["name"] = clean_name
                did_rename = True

        if folder_paths is not None:
            normalized_uris: list[dict[str, str]] = []
            for raw_p in folder_paths:
                p_str, _, _ = _uri_to_local_path(str(raw_p))
                if not p_str:
                    return False, {"error": "存在无效的项目目录路径"}
                target = Path(p_str).expanduser()
                if not _is_safe_browse_dir(target) or not target.exists() or not target.is_dir():
                    return False, {"error": f"目录不可用或不存在：{p_str}"}
                normalized_uris.append({"folderUri": _local_path_to_file_uri(str(target.resolve()))})
            if not normalized_uris:
                return False, {"error": "项目至少需要保留一个有效目录"}
            updated["projectResources"] = {"resources": normalized_uris}

        if archived is not None:
            updated["archived"] = bool(archived)

        res = self._ls.call_json(
            LS_SVC,
            "UpdateProject",
            {"project": updated, "rename": did_rename},
            timeout=6.0,
            retry_on_error=False,
        )
        if res is None:
            return False, {"error": "更新项目配置失败"}

        self.invalidate()
        self._refresh_cache_if_needed(force=True)
        item = self.get_project_by_id(pid)
        return True, item or {"id": pid, "name": updated.get("name", pid)}

    def delete_project(self, project_id: str) -> tuple[bool, dict[str, Any]]:
        pid = project_id.strip()
        if not pid or pid == GLOBAL_PROJECT_ID:
            return False, {"error": "全局工作区不可删除"}
        existing = self.get_project_by_id(pid)
        if existing and existing.get("isSidecar"):
            return False, {"error": "系统托管项目不可删除"}
        if not self._ls.is_online:
            return False, {"error": "Antigravity 桌面端当前未在线，暂无法删除项目"}

        res = self._ls.call_json(
            LS_SVC,
            "DeleteProject",
            {"id": pid},
            timeout=6.0,
            retry_on_error=False,
        )
        if res is None:
            return False, {"error": "删除项目失败"}

        self.invalidate()
        return True, {"deleted": True, "id": pid}

    def browse_directory(
        self,
        raw_path: str | None = None,
        dirs_only: bool = False,
        show_hidden: bool = False,
    ) -> tuple[bool, dict[str, Any]]:
        home = Path.home().resolve()
        quick_candidates = [
            ("文稿", home / "Documents"),
            ("桌面", home / "Desktop"),
            ("主目录", home),
        ]
        quick_roots = [
            {"label": label, "path": str(p.resolve()), "displayPath": self._display_path(str(p.resolve()))}
            for label, p in quick_candidates
            if _safe_is_dir(p) and _is_safe_browse_dir(p)
        ]

        if raw_path and raw_path.strip():
            dec, _, _ = _uri_to_local_path(raw_path.strip())
            target = Path(dec or raw_path.strip()).expanduser()
        else:
            default_cand = next((p for _, p in quick_candidates if _safe_is_dir(p)), home)
            target = default_cand

        if not _is_safe_browse_dir(target):
            return False, {"error": "目录超出安全访问范围"}
        try:
            resolved = target.resolve()
        except Exception as exc:
            return False, {"error": f"无法解析路径：{exc}"}
        if not _safe_is_dir(resolved):
            return False, {"error": "目标目录不存在"}

        parent_path: str | None = None
        if resolved != home and _is_safe_browse_dir(resolved.parent):
            parent_path = str(resolved.parent)

        is_git, git_branch = self._read_git_info(resolved)
        entries: list[dict[str, Any]] = []
        truncated = False
        try:
            raw_children = list(resolved.iterdir())
        except PermissionError:
            return False, {"error": "无权读取该目录"}
        except Exception as exc:
            return False, {"error": f"读取目录失败：{exc}"}

        raw_children.sort(key=lambda p: (not _safe_is_dir(p), p.name.lower()))
        for child in raw_children:
            name = child.name
            if not show_hidden and name.startswith("."):
                continue
            if name in _BROWSE_SKIP_DIRS or name in _SENSITIVE_PATH_PARTS:
                continue
            try:
                is_dir = child.is_dir()
                if dirs_only and not is_dir:
                    continue
                if not is_dir and name.lower() in _SENSITIVE_FILE_NAMES:
                    continue
                st = child.stat()
                child_path = str(child.resolve())
                entries.append({
                    "name": name,
                    "path": child_path,
                    "uri": _local_path_to_file_uri(child_path),
                    "isDir": is_dir,
                    "sizeBytes": 0 if is_dir else int(st.st_size),
                    "modifiedAt": datetime.datetime.fromtimestamp(st.st_mtime, tz=datetime.timezone.utc).isoformat().replace("+00:00", "Z"),
                    "language": "" if is_dir else _detect_language_from_path(child_path),
                })
                if len(entries) >= 400:
                    truncated = True
                    break
            except OSError:
                continue

        return True, {
            "currentPath": str(resolved),
            "displayPath": self._display_path(str(resolved)),
            "parentPath": parent_path,
            "isGitRepo": is_git,
            "gitBranch": git_branch,
            "truncated": truncated,
            "quickRoots": quick_roots,
            "entries": entries,
        }

    def create_directory(self, parent_path: str, name: str) -> tuple[bool, dict[str, Any]]:
        clean_name = name.strip()
        if not clean_name or clean_name in (".", "..") or any(ch in clean_name for ch in ("/", "\\", "\x00")):
            return False, {"error": "文件夹名称不合法"}
        dec_parent, _, _ = _uri_to_local_path(parent_path.strip())
        parent = Path(dec_parent or parent_path.strip()).expanduser()
        if not _is_safe_browse_dir(parent) or not parent.exists() or not parent.is_dir():
            return False, {"error": "父目录不可用或超出安全范围"}
        target = parent.resolve() / clean_name
        if not _is_safe_browse_dir(target):
            return False, {"error": "目标目录超出安全范围"}
        if target.exists():
            if target.is_dir():
                return True, {
                    "name": target.name,
                    "path": str(target.resolve()),
                    "uri": _local_path_to_file_uri(str(target.resolve())),
                    "displayPath": self._display_path(str(target.resolve())),
                    "alreadyExisted": True,
                }
            return False, {"error": "同名文件已存在"}
        try:
            target.mkdir(parents=False, exist_ok=False)
        except Exception as exc:
            return False, {"error": f"创建文件夹失败：{exc}"}
        resolved = target.resolve()
        return True, {
            "name": resolved.name,
            "path": str(resolved),
            "uri": _local_path_to_file_uri(str(resolved)),
            "displayPath": self._display_path(str(resolved)),
            "alreadyExisted": False,
        }


PROJECTS_MANAGER = ProjectManager(LS_CLIENT, STUDIO, STORE)


def _attachments_digest(attachments: list[dict[str, Any]] | None) -> str:
    if not attachments:
        return ""
    norm: list[Any] = []
    for a in attachments:
        if isinstance(a, dict):
            norm.append(
                {
                    "id": str(a.get("id") or ""),
                    "path": str(a.get("path") or ""),
                    "uri": str(a.get("uri") or ""),
                    "fileName": str(a.get("fileName") or ""),
                    "mimeType": str(a.get("mimeType") or ""),
                    "sizeBytes": to_int(a.get("sizeBytes")),
                }
            )
        else:
            norm.append(str(a))
    raw = json.dumps(norm, sort_keys=True, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    return hashlib.sha1(raw).hexdigest()


def _apply_stream_lite_filter(payload: dict[str, Any]) -> dict[str, Any]:
    """手表端 lite=true 流式事件裁剪：省略 artifactContent 全文、截断 toolOutput 至 400 字（不修改共享对象）。"""
    ev = dict(payload)
    if ev.get("type") == "artifact_update" or "artifactContent" in ev:
        ev["artifactContent"] = ""
    tool_out = ev.get("toolOutput")
    if isinstance(tool_out, str) and len(tool_out) > 400:
        ev["toolOutput"] = _truncate_text_chars(tool_out, 400)
    return ev


class ConversationRunSession:
    """单次向已有会话发起的实时运行会话，支持断线重连基于 seq 续传与并发去重"""

    MAX_EVENTS = 2000

    def __init__(
        self,
        conv_id: str,
        prompt: str,
        model: str,
        permission_preset: str,
        client_message_id: str | None = None,
        attach_only: bool = False,
        attachments: list[dict[str, Any]] | None = None,
        max_events: int = MAX_EVENTS,
    ) -> None:
        self.run_id: str = str(uuid.uuid4())
        self.conv_id: str = conv_id
        self.prompt: str = prompt
        self.model: str = model
        self.permission_preset: str = permission_preset
        self.client_message_id: str | None = client_message_id
        self.attach_only: bool = attach_only
        self.attachments: list[dict[str, Any]] = list(attachments or [])
        self.attachments_digest: str = _attachments_digest(self.attachments)
        self.max_events: int = max(32, int(max_events))
        self.started_mono: float = time.monotonic()
        self.finished_mono: float | None = None
        self.done: bool = False
        self.next_seq: int = 0
        self.events: list[tuple[int, dict[str, Any]]] = []
        self.cond = threading.Condition()
        self.cancel_event = threading.Event()

    def _trim_events_locked(self) -> None:
        excess = len(self.events) - self.max_events
        if excess <= 0:
            return
        # 优先移除最早的纯增量事件，保留工具、产物、状态与终结等关键元事件
        dropped = 0
        kept: list[tuple[int, dict[str, Any]]] = []
        for entry in self.events:
            if dropped < excess and entry[1].get("type") in ("text_delta", "thought_delta"):
                dropped += 1
                continue
            kept.append(entry)
        if len(kept) > self.max_events:
            kept = kept[-self.max_events :]
        self.events = kept

    def emit(self, payload: dict[str, Any]) -> int:
        with self.cond:
            self.next_seq += 1
            seq = self.next_seq
            item = dict(payload)
            item["seq"] = seq
            item["runId"] = self.run_id
            self.events.append((seq, item))
            if len(self.events) > self.max_events:
                self._trim_events_locked()
            self.cond.notify_all()
            return seq

    def mark_done(self) -> None:
        with self.cond:
            if not self.done:
                self.done = True
                self.finished_mono = time.monotonic()
                self.cond.notify_all()

    def cancel(self) -> None:
        self.cancel_event.set()
        with self.cond:
            self.cond.notify_all()

    def iter_events(
        self,
        after_seq: int = 0,
        ping_interval: float = 8.0,
        coalesce_ms: int = 0,
    ) -> Any:
        last_sent_seq = max(0, after_seq)
        coalesce_sec = max(0.0, float(coalesce_ms) / 1000.0) if coalesce_ms and coalesce_ms > 0 else 0.0
        ping_sec = max(1.0, float(ping_interval))

        if coalesce_sec <= 0.0:
            while True:
                batch: list[tuple[int, dict[str, Any]]] = []
                is_done = False
                with self.cond:
                    for seq, ev in self.events:
                        if seq > last_sent_seq:
                            batch.append((seq, ev))
                    if batch:
                        last_sent_seq = batch[-1][0]
                    is_done = self.done
                    if not batch and not is_done:
                        self.cond.wait(timeout=ping_sec)
                        for seq, ev in self.events:
                            if seq > last_sent_seq:
                                batch.append((seq, ev))
                        if batch:
                            last_sent_seq = batch[-1][0]
                        is_done = self.done

                if batch:
                    for item in batch:
                        yield item
                elif not is_done:
                    yield None

                if is_done:
                    with self.cond:
                        has_more = bool(self.events and self.events[-1][0] > last_sent_seq)
                    if not has_more:
                        break
            return

        # 开启 coalesceMs 合并模式：窗口期内合并连续相同 stepIndex 的 text_delta 或 thought_delta
        pending: tuple[int, dict[str, Any]] | None = None
        pending_deadline = 0.0
        last_activity = time.monotonic()

        def _is_coalesceable(ev: dict[str, Any]) -> bool:
            return ev.get("type") in ("text_delta", "thought_delta") and isinstance(ev.get("delta"), str)

        while True:
            batch = []
            is_done = False
            with self.cond:
                for seq, ev in self.events:
                    if seq > last_sent_seq:
                        batch.append((seq, ev))
                if batch:
                    last_sent_seq = batch[-1][0]
                is_done = self.done
                if not batch and not is_done:
                    now_m = time.monotonic()
                    if pending is not None:
                        wait_timeout = max(0.005, pending_deadline - now_m)
                    else:
                        wait_timeout = max(0.05, ping_sec - (now_m - last_activity))
                    self.cond.wait(timeout=wait_timeout)
                    for seq, ev in self.events:
                        if seq > last_sent_seq:
                            batch.append((seq, ev))
                    if batch:
                        last_sent_seq = batch[-1][0]
                    is_done = self.done

            now_m = time.monotonic()
            if batch:
                for seq, ev in batch:
                    if _is_coalesceable(ev):
                        ev_type = ev.get("type")
                        ev_sidx = ev.get("stepIndex")
                        if pending is not None:
                            _, p_ev = pending
                            if p_ev.get("type") == ev_type and p_ev.get("stepIndex") == ev_sidx:
                                p_ev["delta"] = str(p_ev.get("delta") or "") + str(ev.get("delta") or "")
                                p_ev["seq"] = seq
                                pending = (seq, p_ev)
                            else:
                                yield pending
                                last_activity = time.monotonic()
                                pending = (seq, dict(ev))
                                pending_deadline = last_activity + coalesce_sec
                        else:
                            pending = (seq, dict(ev))
                            pending_deadline = time.monotonic() + coalesce_sec
                    else:
                        if pending is not None:
                            yield pending
                            pending = None
                            last_activity = time.monotonic()
                        yield (seq, ev)
                        last_activity = time.monotonic()

                if pending is not None and time.monotonic() >= pending_deadline:
                    yield pending
                    pending = None
                    last_activity = time.monotonic()
            else:
                if pending is not None and now_m >= pending_deadline:
                    yield pending
                    pending = None
                    last_activity = now_m
                elif pending is None and not is_done and (now_m - last_activity) >= ping_sec:
                    yield None
                    last_activity = now_m

            if is_done:
                with self.cond:
                    has_more = bool(self.events and self.events[-1][0] > last_sent_seq)
                if not has_more:
                    if pending is not None:
                        yield pending
                        pending = None
                    break


def _build_user_input_items(prompt: str) -> list[dict[str, Any]]:
    """构造 Language Server userInput items：自动将 /compact 转为桌面端同款 SLASH_COMMAND_TYPE_SYSTEM"""
    stripped = prompt.strip()
    m = re.match(r"^/compact(?:\s+(.*))?$", stripped, re.I | re.S)
    if m:
        rest = (m.group(1) or "").strip()
        return [
            {
                "item": {
                    "slashCommand": {
                        "info": {
                            "name": "compact",
                            "type": "SLASH_COMMAND_TYPE_SYSTEM",
                            "icon": "collapse_all",
                        }
                    }
                }
            },
            {"text": f" {rest}" if rest else " "},
        ]
    return [{"text": prompt}]


def _prepare_ls_media_and_items(
    prompt: str,
    attachments: list[dict[str, Any]] | None = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """根据用户文本与已上传附件构造 Language Server 原生 items 和 media 数组。"""
    media_list: list[dict[str, Any]] = []
    file_notes: list[str] = []

    for att in (attachments or []):
        if not isinstance(att, dict):
            continue
        raw_uri = str(att.get("path") or att.get("uri") or "").strip()
        p_str, _, _ = _uri_to_local_path(raw_uri)
        if not p_str:
            continue
        p = Path(p_str)
        if not _is_safe_preview_path(p):
            continue
        fname = str(att.get("fileName") or p.name)
        mime = str(att.get("mimeType") or "").strip()
        if not mime:
            mime = mimetypes.guess_type(str(p))[0] or "application/octet-stream"
        low_mime = mime.lower()

        if low_mime.startswith("image/") or low_mime == "application/pdf":
            try:
                if p.stat().st_size <= 18 * 1024 * 1024:
                    raw_bytes = p.read_bytes()
                    media_list.append({
                        "mimeType": mime,
                        "inlineData": base64.b64encode(raw_bytes).decode("ascii"),
                        "uri": str(p.resolve()),
                        "description": fname,
                    })
                    continue
            except Exception:
                pass

        # 其余代码/文本/办公文档以本地路径清晰附带，模型可直接 read_file 完整读取
        file_notes.append(f"- {fname}: `{str(p.resolve())}`")

    effective_prompt = prompt.strip()
    if file_notes:
        attachment_block = "【手机端上传的文件】\n" + "\n".join(file_notes)
        effective_prompt = f"{effective_prompt}\n\n{attachment_block}" if effective_prompt else attachment_block

    if not effective_prompt and media_list:
        effective_prompt = "请查看我上传的图片/文件。"

    items = _build_user_input_items(effective_prompt)
    return items, media_list


class StreamRunManager:
    """管理同一会话的幂等发消息、断线续传、运行中插队注入与 Language Server SendUserCascadeMessage 驱动"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._active_by_conv: dict[str, ConversationRunSession] = {}
        self._recent_by_conv: dict[str, ConversationRunSession] = {}
        self._by_client_msg_id: dict[str, ConversationRunSession] = {}
        self._queued_cmid_seen: dict[str, float] = {}

    def _prune_locked(self, now: float) -> None:
        ttl = 600.0
        for cid in [k for k, s in self._recent_by_conv.items() if s.finished_mono is not None and (now - s.finished_mono) > ttl]:
            self._recent_by_conv.pop(cid, None)
        for mid in [k for k, s in self._by_client_msg_id.items() if s.finished_mono is not None and (now - s.finished_mono) > ttl]:
            self._by_client_msg_id.pop(mid, None)
        for mid in [k for k, ts in self._queued_cmid_seen.items() if (now - ts) > ttl]:
            self._queued_cmid_seen.pop(mid, None)

    def _send_ls_user_message(
        self,
        conv_id: str,
        prompt: str,
        model: str,
        client_message_id: str | None = None,
        delivery_strategy: str | None = None,
        attachments: list[dict[str, Any]] | None = None,
    ) -> tuple[bool, str]:
        primary_cfg, fallback_cfg = STUDIO.resolve_planner_config(model)
        cfg_candidates: list[dict[str, Any]] = []
        if primary_cfg:
            cfg_candidates.append(primary_cfg)
            if "planExecuteConfig" in primary_cfg and "planModel" in primary_cfg:
                cfg_candidates.append({k: v for k, v in primary_cfg.items() if k != "planModel"})
            if fallback_cfg:
                cfg_candidates.append(fallback_cfg)
        elif "helium" in model.lower():
            return False, "桌面端未提供所选 Helium 思考强度，请刷新模型列表"
        else:
            cfg_candidates.append({})

        strategy_candidates: list[str | None] = [delivery_strategy, None] if delivery_strategy else [None]
        items, media_list = _prepare_ls_media_and_items(prompt, attachments)
        last_res: tuple[int, bytes] | None = None

        for strat in strategy_candidates:
            for idx_cfg, pcfg in enumerate(cfg_candidates):
                send_payload: dict[str, Any] = {
                    "cascadeId": conv_id,
                    "items": items,
                }
                if media_list:
                    send_payload["media"] = media_list
                if client_message_id:
                    send_payload["clientMessageId"] = client_message_id
                if strat:
                    send_payload["deliveryStrategy"] = strat
                if pcfg:
                    send_payload["cascadeConfig"] = {"plannerConfig": pcfg}
                raw_body = json.dumps(send_payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
                res = LS_CLIENT.call_raw(LS_SVC, "SendUserCascadeMessage", raw_body, timeout=30.0, retry_on_error=False)
                last_res = res
                if res and (200 <= res[0] < 300):
                    return True, ""
                if not res or res[0] >= 500:
                    detail = res[1].decode("utf-8", "ignore")[:200] if (res and res[1]) else ""
                    code = res[0] if res else "无响应"
                    return False, f"向原会话发送消息失败 ({code}){(': ' + detail) if detail else ''}"
                if idx_cfg == len(cfg_candidates) - 1:
                    break

        detail = last_res[1].decode("utf-8", "ignore")[:200] if (last_res and last_res[1]) else ""
        code = last_res[0] if last_res else "无响应"
        return False, f"向原会话发送消息失败 ({code}){(': ' + detail) if detail else ''}"

    def enqueue_message(
        self,
        conv_id: str,
        prompt: str,
        model: str,
        permission_preset: str,
        client_message_id: str | None = None,
        attachments: list[dict[str, Any]] | None = None,
    ) -> tuple[bool, dict[str, Any]]:
        """运行中插队注入消息（不暂停、不取消当前对话，采用 MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION）"""
        now = time.monotonic()
        clean_cmid = client_message_id.strip() if isinstance(client_message_id, str) and client_message_id.strip() else str(uuid.uuid4())

        with self._lock:
            self._prune_locked(now)
            if clean_cmid in self._queued_cmid_seen:
                return True, {
                    "status": "queued",
                    "conversationId": conv_id,
                    "clientMessageId": clean_cmid,
                    "deduplicated": True,
                }
            active_session = self._active_by_conv.get(conv_id)

        if not self._verify_conversation_exists(conv_id):
            return False, {"error": "目标会话不存在或已被删除"}

        ok, err_msg = self._send_ls_user_message(
            conv_id=conv_id,
            prompt=prompt,
            model=model,
            client_message_id=clean_cmid,
            delivery_strategy="MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION",
            attachments=attachments,
        )
        if not ok:
            return False, {"error": err_msg}

        with self._lock:
            self._queued_cmid_seen[clean_cmid] = time.monotonic()
            active_session = self._active_by_conv.get(conv_id)
            if active_session is None or active_session.done:
                # 若原任务在电脑端运行，本地尚无流会话，自动附着追踪以便手机端实时续流
                attach_session = ConversationRunSession(
                    conv_id=conv_id,
                    prompt=prompt,
                    model=model,
                    permission_preset=permission_preset,
                    client_message_id=clean_cmid,
                    attach_only=True,
                )
                self._active_by_conv[conv_id] = attach_session
                self._by_client_msg_id[clean_cmid] = attach_session
                threading.Thread(
                    target=self._drive_ls_run,
                    args=(attach_session,),
                    name=f"LSRun-{conv_id[:8]}",
                    daemon=True,
                ).start()
                active_session = attach_session

        if active_session is not None and not active_session.done:
            active_session.emit(
                {
                    "type": "queued_ack",
                    "clientMessageId": clean_cmid,
                    "text": prompt,
                }
            )

        HISTORY_CACHE.invalidate(conv_id)
        return True, {
            "status": "queued",
            "conversationId": conv_id,
            "clientMessageId": clean_cmid,
            "hasActiveStream": True,
        }

    def acquire_or_start(
        self,
        conv_id: str,
        prompt: str,
        model: str,
        permission_preset: str,
        client_message_id: str | None = None,
        last_event_id: int | None = None,
        resume_only: bool = False,
        attachments: list[dict[str, Any]] | None = None,
    ) -> tuple[ConversationRunSession, int]:
        now = time.monotonic()
        clean_cmid = client_message_id.strip() if isinstance(client_message_id, str) and client_message_id.strip() else None

        with self._lock:
            self._prune_locked(now)

            # 1. 断线续传路径（含旧版 iOS App 带 Last-Event-ID 的自动重连）：绝不重发用户消息
            if last_event_id is not None or resume_only:
                after_seq = max(0, last_event_id or 0)
                existing: ConversationRunSession | None = None
                if clean_cmid and clean_cmid in self._by_client_msg_id:
                    existing = self._by_client_msg_id[clean_cmid]
                elif conv_id in self._active_by_conv:
                    existing = self._active_by_conv[conv_id]
                elif conv_id in self._recent_by_conv:
                    existing = self._recent_by_conv[conv_id]

                if existing is not None:
                    return existing, after_seq
            else:
                att_digest = _attachments_digest(attachments)
                # 2. 幂等去重路径
                if clean_cmid:
                    # 有非空 clientMessageId 时严格按 clientMessageId 幂等去重
                    if clean_cmid in self._by_client_msg_id:
                        return self._by_client_msg_id[clean_cmid], 0
                else:
                    # 无 clientMessageId 时，仅当活跃/recent 仍在运行中且 prompt 与 attachments 摘要均一致时才去重
                    active = self._active_by_conv.get(conv_id)
                    if (
                        active is not None
                        and not active.done
                        and active.prompt == prompt
                        and active.attachments_digest == att_digest
                    ):
                        return active, 0

                    recent = self._recent_by_conv.get(conv_id)
                    if (
                        recent is not None
                        and not recent.done
                        and recent.prompt == prompt
                        and recent.attachments_digest == att_digest
                        and (now - recent.started_mono) < 15.0
                    ):
                        return recent, 0

                # 3. 发起新的单次执行：替换前先取消旧活跃 session 防止孤儿线程
                prev_active = self._active_by_conv.get(conv_id)
                if prev_active is not None and not prev_active.done:
                    prev_active.cancel()

                session = ConversationRunSession(
                    conv_id=conv_id,
                    prompt=prompt,
                    model=model,
                    permission_preset=permission_preset,
                    client_message_id=clean_cmid,
                    attach_only=False,
                    attachments=attachments,
                )
                self._active_by_conv[conv_id] = session
                if clean_cmid:
                    self._by_client_msg_id[clean_cmid] = session

                threading.Thread(
                    target=self._drive_ls_run,
                    args=(session,),
                    name=f"LSRun-{conv_id[:8]}",
                    daemon=True,
                ).start()
                return session, 0

        # 释放锁后再执行网络 RPC 检查，避免阻塞并发流/插队/取消操作
        st_res = LS_CLIENT.call_json(CONV_SVC, "GetConversation", {"conversationId": conv_id}, timeout=4.0)
        run_state = ((st_res or {}).get("state") or {}).get("runState") or "RUN_STATE_IDLE"
        if run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING"):
            with self._lock:
                # 二次检查，防止等待期间已有其它连接创建活跃会话
                existing2 = self._active_by_conv.get(conv_id)
                if existing2 is not None and not existing2.done:
                    return existing2, max(0, last_event_id or 0)
                session = ConversationRunSession(
                    conv_id=conv_id,
                    prompt=prompt,
                    model=model,
                    permission_preset=permission_preset,
                    client_message_id=clean_cmid,
                    attach_only=True,
                )
                self._active_by_conv[conv_id] = session
                if clean_cmid:
                    self._by_client_msg_id[clean_cmid] = session
                threading.Thread(
                    target=self._drive_ls_run,
                    args=(session,),
                    name=f"LSRun-{conv_id[:8]}",
                    daemon=True,
                ).start()
                return session, 0

        empty = ConversationRunSession(
            conv_id=conv_id,
            prompt=prompt,
            model=model,
            permission_preset=permission_preset,
            client_message_id=clean_cmid,
            attach_only=True,
        )
        empty.emit({"type": "done"})
        empty.mark_done()
        return empty, 0

    def cancel(self, conv_id: str) -> bool:
        with self._lock:
            session = self._active_by_conv.get(conv_id)
        if session is not None:
            session.cancel()
        if LS_CLIENT.is_online:
            res = LS_CLIENT.call_json(
                LS_SVC,
                "CancelCascadeInvocation",
                {"cascadeId": conv_id},
                timeout=5.0,
                retry_on_error=False,
            )
            return res is not None
        return session is not None

    def _finish_session(self, session: ConversationRunSession) -> None:
        session.mark_done()
        HISTORY_CACHE.invalidate(session.conv_id)
        TELEMETRY_ENGINE.invalidate(session.conv_id)
        with self._lock:
            cur = self._active_by_conv.get(session.conv_id)
            if cur is session:
                self._active_by_conv.pop(session.conv_id, None)
                self._recent_by_conv[session.conv_id] = session
            elif cur is None:
                self._recent_by_conv[session.conv_id] = session

    def _verify_conversation_exists(self, conv_id: str) -> bool:
        conv_info = LS_CLIENT.call_json(CONV_SVC, "GetConversation", {"conversationId": conv_id}, timeout=5.0)
        if isinstance(conv_info, dict) and conv_info.get("id"):
            return True
        trajs = LS_CLIENT.call_json(LS_SVC, "GetAllCascadeTrajectories", {"excludeSubtrajectories": False}, timeout=5.0)
        sums = (trajs or {}).get("trajectorySummaries") or {}
        return conv_id in sums

    def _fetch_baseline_steps(self, conv_id: str, attach_only: bool) -> int:
        resp = LS_CLIENT.call_json(
            LS_SVC,
            "GetCascadeTrajectorySteps",
            {
                "cascadeId": conv_id,
                "stepOffset": 0,
                "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
            },
            timeout=8.0,
        )
        steps = (resp or {}).get("steps")
        if isinstance(steps, list):
            if not steps:
                trajs = LS_CLIENT.call_json(LS_SVC, "GetAllCascadeTrajectories", {"excludeSubtrajectories": False}, timeout=5.0)
                summary = ((trajs or {}).get("trajectorySummaries") or {}).get(conv_id) or {}
                expected_cnt = to_int(summary.get("stepCount"))
                if expected_cnt > 0:
                    LS_CLIENT.call_json(LS_SVC, "LoadTrajectory", {"cascadeId": conv_id}, timeout=6.0)
                    resp2 = LS_CLIENT.call_json(
                        LS_SVC,
                        "GetCascadeTrajectorySteps",
                        {
                            "cascadeId": conv_id,
                            "stepOffset": 0,
                            "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                        },
                        timeout=8.0,
                    )
                    steps2 = (resp2 or {}).get("steps")
                    if isinstance(steps2, list):
                        steps = steps2
                    else:
                        return expected_cnt

            if attach_only and steps:
                for idx in range(len(steps) - 1, -1, -1):
                    if steps[idx].get("type") == "CORTEX_STEP_TYPE_USER_INPUT":
                        return idx
                return max(0, len(steps) - 1)
            return len(steps)

        trajs = LS_CLIENT.call_json(LS_SVC, "GetAllCascadeTrajectories", {"excludeSubtrajectories": False}, timeout=5.0)
        summary = ((trajs or {}).get("trajectorySummaries") or {}).get(conv_id) or {}
        return to_int(summary.get("stepCount"))

    def _drive_ls_run(self, session: ConversationRunSession) -> None:
        conv_id = session.conv_id
        sent_thinking_len: dict[int, int] = {}
        sent_response_text: dict[int, str] = {}
        turn_response_order: list[int] = []
        thinking_closed: set[int] = set()
        last_question_index = -1
        last_question: dict[str, Any] | None = None
        step_tool_state: dict[str, str] = {}
        seen_artifacts: dict[str, tuple[Any, ...]] = {}
        last_plan_sidx = last_focus_sidx = -1
        last_plan_sig = last_focus_text = ""
        last_user_sidx = -1
        seen_checkpoints: dict[int, str] = {}
        has_emitted_text = False
        last_text_sidx: int | None = None

        def _tool_event_extras(tool_info: dict[str, Any]) -> dict[str, Any]:
            ex: dict[str, Any] = {
                "stepIndex": tool_info.get("stepIndex"),
                "toolCategory": tool_info.get("category"),
                "toolVerb": tool_info.get("verb"),
                "isArtifact": bool(tool_info.get("isArtifact")),
            }
            for src_k, dst_k in (
                ("fileUri", "fileUri"),
                ("startLine", "startLine"),
                ("endLine", "endLine"),
                ("diffAdditions", "diffAdditions"),
                ("diffDeletions", "diffDeletions"),
                ("exitCode", "exitCode"),
                ("cwd", "cwd"),
                ("resultCount", "resultCount"),
                ("subagentConversationId", "subagentConversationId"),
            ):
                if tool_info.get(src_k) is not None:
                    ex[dst_k] = tool_info[src_k]
            return ex

        def process_tail_steps(tail_steps: list[dict[str, Any]], base_offset: int) -> tuple[bool, bool]:
            nonlocal last_question_index, last_question
            nonlocal has_emitted_text, last_text_sidx, last_user_sidx, last_plan_sig, last_focus_text
            saw_any = bool(tail_steps)
            any_active = False
            pending_plan: tuple[int, list[dict[str, str]]] | None = None
            pending_focus: tuple[int, str] | None = None
            pending_artifacts: dict[str, tuple[int, dict[str, Any]]] = {}

            def flush_updates() -> None:
                nonlocal pending_plan, pending_focus
                nonlocal last_plan_sidx, last_plan_sig, last_focus_sidx, last_focus_text
                # 每次轮询都会重扫整个尾部。仅发送本回合最新快照，内容相同也推进索引。
                events: list[dict[str, Any]] = []
                if pending_plan is not None:
                    index, steps = pending_plan
                    if index >= last_plan_sidx:
                        last_plan_sidx = index
                        sig = json.dumps(steps, ensure_ascii=False, sort_keys=True)
                        if sig != last_plan_sig:
                            last_plan_sig = sig
                            events.append({"type": "plan_update", "stepIndex": index, "planSteps": steps})
                    pending_plan = None
                if pending_focus is not None:
                    index, text = pending_focus
                    if index >= last_focus_sidx:
                        last_focus_sidx = index
                        if text != last_focus_text:
                            last_focus_text = text
                            events.append({"type": "focus_update", "stepIndex": index, "text": text})
                    pending_focus = None
                for key, (index, item) in pending_artifacts.items():
                    prev = seen_artifacts.get(key)
                    if prev is not None and index < prev[0]:
                        continue
                    signature = (
                        index, item["updatedAt"], item["title"], item["kind"], item["summary"],
                        item["requestFeedback"], hashlib.sha256(item["content"].encode("utf-8")).digest(),
                    )
                    if signature == prev:
                        continue
                    seen_artifacts[key] = signature
                    events.append({
                        "type": "artifact_update",
                        "stepIndex": index,
                        "artifactId": item["id"],
                        "artifactTitle": item["title"],
                        "artifactKind": item["kind"],
                        "artifactContent": item["content"],
                        "artifactSummary": item["summary"],
                        "fileUri": item["fileUri"],
                        "requestFeedback": item["requestFeedback"],
                    })
                pending_artifacts.clear()
                for event in sorted(events, key=lambda e: e["stepIndex"]):
                    session.emit(event)

            for idx, step in enumerate(tail_steps):
                if not isinstance(step, dict):
                    continue
                sidx = base_offset + idx
                stype = str(step.get("type") or "")
                sstatus = str(step.get("status") or "")
                if sstatus in ACTIVE_STEP_STATUSES:
                    any_active = True

                if stype == "CORTEX_STEP_TYPE_USER_INPUT":
                    if last_user_sidx < 0:
                        last_user_sidx = sidx
                        continue
                    if sidx > last_user_sidx:
                        flush_updates()
                        last_user_sidx = sidx
                        last_plan_sig = last_focus_text = ""
                        seen_artifacts.clear()
                        user_text = _extract_step_user_text(step) or ""
                        ui = step.get("userInput") or {}
                        meta = step.get("metadata") or {}
                        for prev_sidx in list(sent_thinking_len.keys()):
                            if prev_sidx not in thinking_closed:
                                session.emit({"type": "thought_done", "stepIndex": prev_sidx})
                                thinking_closed.add(prev_sidx)
                        if user_text:
                            session.emit(
                                {
                                    "type": "user_message",
                                    "stepIndex": sidx,
                                    "text": user_text,
                                    "clientMessageId": ui.get("clientMessageId"),
                                    "isInterrupting": bool(meta.get("isInterruptingStep")),
                                }
                            )
                            has_emitted_text = False
                            last_text_sidx = None
                            turn_response_order.clear()
                            session.emit({"type": "working"})
                    continue

                if stype == "CORTEX_STEP_TYPE_CHECKPOINT":
                    cp_state = "running" if sstatus in ACTIVE_STEP_STATUSES else "done"
                    if seen_checkpoints.get(sidx) != cp_state:
                        seen_checkpoints[sidx] = cp_state
                        meta = step.get("metadata") or {}
                        usage = meta.get("modelUsage") or {}
                        before_tok = to_int(usage.get("inputTokens")) + to_int(usage.get("cacheReadTokens"))
                        after_tok = to_int(usage.get("responseOutputTokens") or usage.get("outputTokens"))
                        ev: dict[str, Any] = {
                            "type": "compaction",
                            "toolStatus": cp_state,
                            "text": "正在压缩上下文…" if cp_state == "running" else "上下文已压缩",
                        }
                        if before_tok > 0:
                            ev["compactionBeforeTokens"] = before_tok
                        if after_tok > 0:
                            ev["compactionAfterTokens"] = after_tok
                        session.emit(ev)
                        if cp_state == "done":
                            TELEMETRY_ENGINE.invalidate(conv_id)
                            HISTORY_CACHE.invalidate(conv_id)
                    continue

                if stype == "CORTEX_STEP_TYPE_PLANNER_RESPONSE":
                    pr = step.get("plannerResponse") or {}
                    thinking = pr.get("thinking") or ""
                    prev_t = sent_thinking_len.get(sidx, 0)
                    if len(thinking) > prev_t:
                        session.emit({"type": "thought_delta", "stepIndex": sidx, "delta": thinking[prev_t:]})
                        sent_thinking_len[sidx] = len(thinking)

                    inline_calls = pr.get("toolCalls") or []
                    resp_text = pr.get("modifiedResponse") or pr.get("response") or ""
                    if (
                        sidx in sent_thinking_len
                        and sidx not in thinking_closed
                        and (
                            sstatus in TERMINAL_STEP_STATUSES
                            or bool(resp_text)
                            or bool(inline_calls)
                            or (idx + 1 < len(tail_steps))
                        )
                    ):
                        td_ev: dict[str, Any] = {"type": "thought_done", "stepIndex": sidx}
                        dur = parse_thinking_duration_sec(pr.get("thinkingDuration"))
                        if dur is not None:
                            td_ev["durationSeconds"] = dur
                        session.emit(td_ev)
                        thinking_closed.add(sidx)

                    prev_text = sent_response_text.get(sidx, "")
                    if resp_text and resp_text != prev_text:
                        if not prev_text:
                            delta = resp_text
                            if has_emitted_text and last_text_sidx != sidx:
                                delta = "\n\n" + delta
                            session.emit({"type": "text_delta", "stepIndex": sidx, "delta": delta})
                            sent_response_text[sidx] = resp_text
                            if sidx not in turn_response_order:
                                turn_response_order.append(sidx)
                            has_emitted_text = True
                            last_text_sidx = sidx
                        elif resp_text.startswith(prev_text):
                            delta = resp_text[len(prev_text) :]
                            if delta:
                                session.emit({"type": "text_delta", "stepIndex": sidx, "delta": delta})
                            sent_response_text[sidx] = resp_text
                            has_emitted_text = True
                            last_text_sidx = sidx
                        else:
                            # response -> modifiedResponse 改写了前文（如重写文件链接或缩短），发送安全 text_replace
                            sent_response_text[sidx] = resp_text
                            if sidx not in turn_response_order:
                                turn_response_order.append(sidx)
                            full_turn_text = "\n\n".join(
                                sent_response_text[k] for k in turn_response_order if sent_response_text.get(k)
                            )
                            session.emit(
                                {
                                    "type": "text_replace",
                                    "stepIndex": sidx,
                                    "text": resp_text,
                                    "fullText": full_turn_text,
                                    "previousLength": len(prev_text),
                                }
                            )
                            has_emitted_text = True
                            last_text_sidx = sidx
                    continue

                if stype == "CORTEX_STEP_TYPE_GENERIC":
                    g_tool, g_plan, g_focus = _extract_generic_step_info(step, sidx, conv_id)
                    # 已结束回合的快照不能落到当前助手消息上。
                    if sidx > last_user_sidx:
                        if g_plan:
                            pending_plan = (sidx, g_plan)
                        if g_focus:
                            pending_focus = (sidx, g_focus)
                    if g_tool is None:
                        continue
                    tool_info = g_tool
                elif stype not in NON_TOOL_STEP_TYPES:
                    if stype == "CORTEX_STEP_TYPE_CODE_ACTION" and sidx > last_user_sidx:
                        art = _extract_artifact_from_code_action(step, sidx, conv_id, fallback_ts=0.0)
                        if art is not None:
                            akey = art.get("fileUri") or art["id"]
                            pending_artifacts[akey] = (sidx, art)
                    tool_info = _extract_tool_info_from_step(step, sidx, conv_id)
                    if tool_info is None:
                        continue
                else:
                    continue

                tid = tool_info["id"]
                tstatus = tool_info["status"]
                extras = _tool_event_extras(tool_info)
                question = tool_info.get("askQuestion")
                if question is not None:
                    # A question is a single snapshot, including at first sight when already waiting.
                    if sidx <= last_user_sidx or sidx < last_question_index or not question["questions"]:
                        continue
                    first = sidx > last_question_index
                    if not first and (last_question == question or last_question["status"] != "waiting"):
                        continue
                    last_question_index, last_question = sidx, question
                    session.emit({
                        **extras, "type": "tool_call_start" if first else "tool_call_result",
                        "toolId": tid, "toolName": tool_info["name"], "toolSummary": tool_info["summary"],
                        "toolStatus": tstatus, "askQuestion": question,
                    })
                    continue
                if tid not in step_tool_state:
                    start_ev: dict[str, Any] = {
                        "type": "tool_call_start",
                        "toolId": tid,
                        "toolName": tool_info["name"],
                        "toolSummary": tool_info["summary"],
                        "toolArgs": tool_info["arguments"][:1200],
                    }
                    start_ev.update(extras)
                    session.emit(start_ev)
                    step_tool_state[tid] = "running"
                if tstatus in ("completed", "failed", "rejected", "awaitingApproval") and step_tool_state.get(tid) != tstatus:
                    res_ev: dict[str, Any] = {
                        "type": "tool_call_result",
                        "toolId": tid,
                        "toolName": tool_info["name"],
                        "toolSummary": tool_info["summary"],
                        "toolArgs": tool_info["arguments"][:1200],
                        "toolStatus": tstatus,
                    }
                    res_ev.update(extras)
                    if tool_info.get("output"):
                        res_ev["toolOutput"] = str(tool_info["output"])[:3000]
                    session.emit(res_ev)
                    step_tool_state[tid] = tstatus

            flush_updates()
            return saw_any, any_active

        try:
            if not self._verify_conversation_exists(conv_id):
                session.emit({"type": "error", "error": "目标会话不存在或已被删除"})
                session.emit({"type": "done"})
                return

            baseline_step_count = self._fetch_baseline_steps(conv_id, session.attach_only)

            if not session.attach_only:
                ok, err_msg = self._send_ls_user_message(
                    conv_id=conv_id,
                    prompt=session.prompt,
                    model=session.model,
                    client_message_id=session.client_message_id,
                    attachments=session.attachments,
                )
                if not ok:
                    session.emit({"type": "error", "error": err_msg})
                    session.emit({"type": "done"})
                    return

            # 消息一经送达立即下发 working 事件，确保手机端与桌面端同步即时进入工作态
            session.emit({"type": "working"})

            start_wait = time.monotonic()
            deadline = start_wait + 1800.0
            idle_ticks = 0
            saw_new_step = False
            saw_running = False

            while time.monotonic() < deadline and not session.cancel_event.is_set():
                steps_resp = LS_CLIENT.call_json(
                    LS_SVC,
                    "GetCascadeTrajectorySteps",
                    {
                        "cascadeId": conv_id,
                        "stepOffset": baseline_step_count,
                        "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                    },
                    timeout=6.0,
                )
                tail_steps = (steps_resp or {}).get("steps") or []
                saw_any, any_step_active = process_tail_steps(tail_steps, baseline_step_count)
                if saw_any:
                    saw_new_step = True

                st_res = LS_CLIENT.call_json(CONV_SVC, "GetConversation", {"conversationId": conv_id}, timeout=4.0)
                run_state = ((st_res or {}).get("state") or {}).get("runState") or "RUN_STATE_IDLE"

                if run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING") or any_step_active:
                    saw_running = True
                    idle_ticks = 0
                else:
                    if saw_new_step or saw_running:
                        idle_ticks += 1
                        # 放宽至 4 tick (~0.72s)，防止工具切换或排队消息衔接间隙误判提前结束
                        if idle_ticks >= 4:
                            break
                    elif (time.monotonic() - start_wait) >= 25.0:
                        session.emit({"type": "error", "error": "等待语言服务开始执行超时"})
                        break

                time.sleep(0.18)

            # 结束前最后再拉取一次尾部步，防止遗漏最后几字
            if not session.cancel_event.is_set():
                final_resp = LS_CLIENT.call_json(
                    LS_SVC,
                    "GetCascadeTrajectorySteps",
                    {
                        "cascadeId": conv_id,
                        "stepOffset": baseline_step_count,
                        "trajectoryVerbosity": "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI",
                    },
                    timeout=6.0,
                )
                final_tail = (final_resp or {}).get("steps") or []
                process_tail_steps(final_tail, baseline_step_count)

            for sidx in list(sent_thinking_len.keys()):
                if sidx not in thinking_closed:
                    session.emit({"type": "thought_done", "stepIndex": sidx})
                    thinking_closed.add(sidx)

            for tid, st in list(step_tool_state.items()):
                if st == "running":
                    session.emit(
                        {
                            "type": "tool_call_result",
                            "toolId": tid,
                            "toolStatus": "rejected" if session.cancel_event.is_set() else "completed",
                        }
                    )
                    step_tool_state[tid] = "completed"

            # 先失效缓存再 emit done，消除客户端收到 done 后立刻拉历史被旧缓存覆盖的竞态
            HISTORY_CACHE.invalidate(conv_id)
            TELEMETRY_ENGINE.invalidate(conv_id)
            session.emit({"type": "done"})
        except Exception as exc:
            session.emit({"type": "error", "error": str(exc)})
            session.emit({"type": "done"})
        finally:
            self._finish_session(session)
            TITLE_TRANSLATOR.watch_conversation_after_run(conv_id)


RUN_MANAGER = StreamRunManager()


_NET_IP_CACHE_LOCK = threading.Lock()
_NET_IP_CACHE: dict[str, Any] = {
    "lan_ts": -1e9,
    "lan_ip": None,
    "ts_ts": -1e9,
    "ts_ip": None,
    "ts_valid": False,
}
_NET_IP_CACHE_TTL = 20.0


def get_lan_ip(force: bool = False) -> str:
    now = time.monotonic()
    with _NET_IP_CACHE_LOCK:
        if not force and _NET_IP_CACHE["lan_ip"] is not None and (now - _NET_IP_CACHE["lan_ts"]) < _NET_IP_CACHE_TTL:
            return str(_NET_IP_CACHE["lan_ip"])

    detected = "127.0.0.1"
    found = False
    for iface in ("en0", "en1"):
        try:
            out = subprocess.check_output(
                ["ipconfig", "getifaddr", iface],
                stderr=subprocess.DEVNULL,
                text=True,
                timeout=1.5,
            ).strip()
            if out and not out.startswith("198.18.") and not out.startswith("169.254."):
                detected = out
                found = True
                break
        except Exception:
            pass
    if not found:
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                s.settimeout(1.5)
                s.connect(("8.8.8.8", 80))
                ip = s.getsockname()[0]
                if ip and not ip.startswith("198.18.") and not ip.startswith("169.254."):
                    detected = ip
            finally:
                s.close()
        except Exception:
            pass

    with _NET_IP_CACHE_LOCK:
        _NET_IP_CACHE["lan_ts"] = time.monotonic()
        _NET_IP_CACHE["lan_ip"] = detected
    return detected


def get_tailscale_ip(force: bool = False) -> str | None:
    """扫描本机网络接口中属于 Tailscale CGNAT (100.64.0.0/10) 的隧道 IP（带 20 秒缓存与 1.5s 超时）"""
    now = time.monotonic()
    with _NET_IP_CACHE_LOCK:
        if not force and _NET_IP_CACHE["ts_valid"] and (now - _NET_IP_CACHE["ts_ts"]) < _NET_IP_CACHE_TTL:
            return _NET_IP_CACHE["ts_ip"]

    detected: str | None = None
    try:
        out = subprocess.check_output(["ifconfig"], stderr=subprocess.DEVNULL, text=True, timeout=1.5)
        cgnat = ipaddress.ip_network("100.64.0.0/10")
        for m in re.finditer(r"\binet\s+(\d+\.\d+\.\d+\.\d+)\b", out):
            ip_str = m.group(1)
            try:
                addr = ipaddress.ip_address(ip_str)
                if addr in cgnat:
                    detected = ip_str
                    break
            except Exception:
                continue
    except Exception:
        detected = None

    with _NET_IP_CACHE_LOCK:
        _NET_IP_CACHE["ts_ts"] = time.monotonic()
        _NET_IP_CACHE["ts_ip"] = detected
        _NET_IP_CACHE["ts_valid"] = True
    return detected


_THUMB_CACHE_LOCK = threading.Lock()
_SIPS_IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".webp", ".heic", ".heif", ".gif", ".bmp", ".tif", ".tiff"}


def _prune_thumb_cache(cache_dir: Path = THUMB_CACHE_DIR) -> None:
    """限制缩略图缓存目录的文件数与总体积上限（按 mtime 淘汰最旧文件）。"""
    with _THUMB_CACHE_LOCK:
        if not cache_dir.is_dir():
            return
        try:
            files = [p for p in cache_dir.iterdir() if p.is_file() and not p.name.startswith(".tmp_")]
        except OSError:
            return
        entries: list[tuple[float, int, Path]] = []
        total_bytes = 0
        for p in files:
            try:
                st = p.stat()
                entries.append((st.st_mtime, int(st.st_size), p))
                total_bytes += int(st.st_size)
            except OSError:
                continue
        if len(entries) <= MAX_THUMB_CACHE_FILES and total_bytes <= MAX_THUMB_CACHE_BYTES:
            return
        entries.sort(key=lambda x: x[0])
        remaining = len(entries)
        for _, sz, p in entries:
            if remaining <= MAX_THUMB_CACHE_FILES and total_bytes <= MAX_THUMB_CACHE_BYTES:
                break
            try:
                p.unlink()
                remaining -= 1
                total_bytes = max(0, total_bytes - sz)
            except OSError:
                continue


def _get_or_create_media_thumbnail(
    resolved_path: Path,
    st: os.stat_result,
    max_dim: int,
    quality: int,
    cache_dir: Path | None = None,
) -> bytes | None:
    """使用 macOS 原生 /usr/bin/sips 按比例生成 JPEG 缩略图并按内容指纹持久化缓存；失败时返回 None 降级原图。"""
    sips_bin = "/usr/bin/sips"
    if not (os.path.exists(sips_bin) and os.access(sips_bin, os.X_OK)):
        return None
    target_dir = cache_dir or THUMB_CACHE_DIR
    path_hash = hashlib.sha1(str(resolved_path).encode("utf-8")).hexdigest()[:20]
    cache_name = f"{path_hash}_{int(st.st_mtime_ns)}_{int(st.st_size)}_{max_dim}_{quality}.jpg"
    cache_path = target_dir / cache_name

    if cache_path.is_file():
        try:
            data = cache_path.read_bytes()
            if data:
                try:
                    os.utime(cache_path, None)
                except OSError:
                    pass
                return data
        except OSError:
            pass

    tmp_out: Path | None = None
    try:
        target_dir.mkdir(parents=True, exist_ok=True)
        tmp_out = target_dir / f".tmp_{os.getpid()}_{threading.get_ident()}_{secrets.token_hex(4)}.jpg"
        proc = subprocess.run(
            [
                sips_bin,
                "-s",
                "format",
                "jpeg",
                "-s",
                "formatOptions",
                str(quality),
                "-Z",
                str(max_dim),
                str(resolved_path),
                "--out",
                str(tmp_out),
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=5.0,
            check=False,
        )
        if proc.returncode != 0 or not tmp_out.is_file():
            return None
        tmp_st = tmp_out.stat()
        if tmp_st.st_size <= 0:
            return None
        thumb_bytes = tmp_out.read_bytes()
        if not thumb_bytes:
            return None
        with _THUMB_CACHE_LOCK:
            tmp_out.replace(cache_path)
            tmp_out = None
        _prune_thumb_cache(target_dir)
        return thumb_bytes
    except Exception:
        return None
    finally:
        if tmp_out is not None:
            try:
                tmp_out.unlink()
            except OSError:
                pass


_FUNNEL_CACHE_LOCK = threading.Lock()
_FUNNEL_CACHE: dict[str, Any] = {"ts": 0.0, "port": None, "url": None}


def _find_tailscale_bin() -> str | None:
    app_bin = "/Applications/Tailscale.app/Contents/MacOS/Tailscale"
    if os.path.exists(app_bin) and os.access(app_bin, os.X_OK):
        return app_bin
    return shutil.which("tailscale")


def invalidate_funnel_cache() -> None:
    with _FUNNEL_CACHE_LOCK:
        _FUNNEL_CACHE["ts"] = 0.0
        _FUNNEL_CACHE["port"] = None
        _FUNNEL_CACHE["url"] = None


def get_tailscale_funnel_url(port: int = PORT) -> str | None:
    """探测本机指向当前 Bridge 端口的 Tailscale Funnel 公网 HTTPS 地址（带环境变量、持久化文件与 60 秒内存缓存）"""
    env_public = os.environ.get("BRIDGE_PUBLIC_URL", "").strip().rstrip("/")
    if env_public:
        return env_public

    if PUBLIC_URL_FILE.exists():
        try:
            saved_url = PUBLIC_URL_FILE.read_text(encoding="utf-8").strip().rstrip("/")
            if saved_url:
                return saved_url
        except Exception:
            pass

    now = time.monotonic()
    with _FUNNEL_CACHE_LOCK:
        if _FUNNEL_CACHE["port"] == port and (now - _FUNNEL_CACHE["ts"]) < 60.0:
            return _FUNNEL_CACHE["url"]

    ts_bin = _find_tailscale_bin()
    found_url: str | None = None
    if ts_bin:
        try:
            raw = subprocess.check_output(
                [ts_bin, "funnel", "status", "--json"],
                stderr=subprocess.DEVNULL,
                text=True,
                timeout=3.0,
            )
            data = json.loads(raw or "{}")
            allow_map = data.get("AllowFunnel") or {}
            web_map = data.get("Web") or {}
            target_suffixes = (f"127.0.0.1:{port}", f"localhost:{port}", f"0.0.0.0:{port}")
            for host_port, cfg in web_map.items():
                if not allow_map.get(host_port):
                    continue
                handlers = (cfg or {}).get("Handlers") or {}
                matched = False
                for h_cfg in handlers.values():
                    proxy = str((h_cfg or {}).get("Proxy") or "").strip().rstrip("/")
                    if any(proxy.endswith(sfx) for sfx in target_suffixes):
                        matched = True
                        break
                if matched:
                    if host_port.endswith(":443"):
                        found_url = f"https://{host_port[:-4]}"
                    else:
                        found_url = f"https://{host_port}"
                    break
        except Exception:
            found_url = None

    if found_url:
        try:
            PUBLIC_URL_FILE.write_text(found_url, encoding="utf-8")
        except Exception:
            pass

    with _FUNNEL_CACHE_LOCK:
        _FUNNEL_CACHE["ts"] = now
        _FUNNEL_CACHE["port"] = port
        _FUNNEL_CACHE["url"] = found_url
    return found_url


def parse_duration_sec(val: Any) -> float | None:
    if val is None or isinstance(val, bool):
        return None
    if isinstance(val, (int, float)):
        v = float(val)
        return v if v >= 0 and v == v else None
    if isinstance(val, str):
        s = val.strip().lower()
        if s.endswith("s"):
            s = s[:-1].strip()
        try:
            v = float(s)
            return v if v >= 0 and v == v else None
        except Exception:
            return None
    if isinstance(val, dict):
        whole = to_int(val.get("seconds"))
        nanos = to_int(val.get("nanos"))
        if whole >= 0 and nanos >= 0:
            return whole + nanos / 1e9
    return None


BREAKDOWN_LABEL_ZH = {
    "System Prompt": "系统提示词",
    "Subagents": "子代理",
    "Skills": "技能",
    "Plugins": "插件",
    "Rules": "规则",
    "Tools": "工具定义",
    "Chat Messages": "对话消息",
}


class ConversationTelemetryEngine:
    """单会话上下文窗口、缓存命中与速率遥测引擎"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._cache: dict[str, tuple[float, dict[str, Any]]] = {}

    def invalidate(self, conv_id: str) -> None:
        with self._lock:
            self._cache.pop(conv_id, None)

    def get_telemetry(self, conv_id: str, model_map: dict[str, str] | None = None) -> dict[str, Any]:
        now = time.monotonic()
        with self._lock:
            hit = self._cache.get(conv_id)
            if hit is not None and (now - hit[0]) < 1.2:
                return hit[1]

        all_gm: list[dict[str, Any]] = []
        offset = 0
        if LS_CLIENT.is_online:
            while True:
                resp = LS_CLIENT.call_json(
                    LS_SVC,
                    "GetCascadeTrajectoryGeneratorMetadata",
                    {"cascadeId": conv_id, "generatorMetadataOffset": offset, "includeMessages": False},
                    timeout=6.0,
                )
                if not resp:
                    break
                items = resp.get("generatorMetadata") or resp.get("generatorMetadatas") or []
                if not items:
                    break
                all_gm.extend(items)
                offset += len(items)
                total_gm = resp.get("numTotalGeneratorMetadata")
                if total_gm is None or offset >= to_int(total_gm):
                    break

        mmap = model_map or {}
        uncached_input = 0
        cache_read = 0
        cache_write = 0
        output_tokens = 0
        thinking_output = 0
        response_output = 0

        streaming_seconds = 0.0
        sampled_tokens = 0
        peak_tps: float | None = None
        latest_tps: float | None = None
        recent_tps: list[float] = []

        ttft_sum = 0.0
        ttft_count = 0
        latest_ttft: float | None = None

        latest_cw: dict[str, Any] | None = None
        max_gm_step_idx = -1
        latest_fixed_overhead = 0
        latest_fixed_groups: list[dict[str, Any]] = []
        latest_model_label = ""
        requests_count = 0
        seen_planners: list[str] = []
        saw_hydrogen = False
        saw_orchestrator = False

        for gm in all_gm:
            if not isinstance(gm, dict):
                continue
            chat = gm.get("chatModel") or {}
            if not isinstance(chat, dict):
                continue
            csm = chat.get("chatStartMetadata") or {}
            cw = csm.get("contextWindowMetadata") if isinstance(csm, dict) else None
            if isinstance(cw, dict) and cw.get("estimatedTokensUsed") is not None:
                latest_cw = cw
                s_indices = gm.get("stepIndices")
                if isinstance(s_indices, list) and s_indices:
                    for si in s_indices:
                        iv = to_int(si)
                        if iv > max_gm_step_idx:
                            max_gm_step_idx = iv
                raw_groups = ((cw.get("tokenBreakdown") or {}).get("groups")) or []
                if isinstance(raw_groups, list) and raw_groups:
                    fixed_sum = 0
                    fixed_list: list[dict[str, Any]] = []
                    for g in raw_groups:
                        if not isinstance(g, dict):
                            continue
                        gname = str(g.get("name") or "")
                        gtok = to_int(g.get("numTokens"))
                        if gname != "Chat Messages" and gtok > 0:
                            fixed_sum += gtok
                            fixed_list.append({"name": gname, "tokens": gtok})
                    if fixed_sum > 0:
                        latest_fixed_overhead = fixed_sum
                        latest_fixed_groups = fixed_list

            raw_model = str(chat.get("modelDisplayName") or chat.get("responseModel") or (chat.get("usage") or {}).get("model") or chat.get("model") or "").strip()
            if raw_model:
                latest_model_label = clean_model_display(raw_model, mmap)
                mid_g, _, plan_g = _normalize_raw_model_to_app_id(raw_model, mmap)
                if mid_g == "orchestrator":
                    saw_orchestrator = True
                    if plan_g:
                        seen_planners.append(plan_g)
                elif mid_g == "gemini-4-hydrogen":
                    saw_hydrogen = True
                elif mid_g in ("gemini-4-neon", "gemini-4-carbon", "gemini-4-argon"):
                    seen_planners.append(mid_g.split("-")[-1])

            usage = chat.get("usage")
            if not isinstance(usage, dict):
                retries = chat.get("retryInfos") or []
                if isinstance(retries, list) and retries:
                    usage = (retries[-1] or {}).get("usage")
            if not isinstance(usage, dict):
                continue

            requests_count += 1
            in_tok = to_int(usage.get("inputTokens"))
            cr_tok = to_int(usage.get("cacheReadTokens"))
            cw_tok = to_int(usage.get("cacheWriteTokens"))
            out_tok = to_int(usage.get("outputTokens"))
            think_tok = to_int(usage.get("thinkingOutputTokens"))
            resp_tok = to_int(usage.get("responseOutputTokens")) if "responseOutputTokens" in usage else max(0, out_tok - think_tok)

            uncached_input += in_tok
            cache_read += cr_tok
            cache_write += cw_tok
            output_tokens += out_tok
            thinking_output += think_tok
            response_output += resp_tok

            dur = parse_duration_sec(chat.get("streamingDuration"))
            ttft = parse_duration_sec(chat.get("timeToFirstToken"))
            if dur is not None and dur >= 0.05 and resp_tok > 0:
                tps = resp_tok / dur
                if 0.1 <= tps <= 2000.0:
                    streaming_seconds += dur
                    sampled_tokens += resp_tok
                    latest_tps = round(tps, 1)
                    if peak_tps is None or tps > peak_tps:
                        peak_tps = tps
                    recent_tps.append(round(tps, 1))
                    if len(recent_tps) > 12:
                        recent_tps.pop(0)
            if ttft is not None and ttft > 0:
                ttft_sum += ttft
                ttft_count += 1
                latest_ttft = round(ttft, 2)

        total_input = uncached_input + cache_read + cache_write
        hit_rate = round(cache_read / total_input, 4) if total_input > 0 else None

        # 检查轨迹中的上下文压缩节点（CORTEX_STEP_TYPE_CHECKPOINT），避免压缩刚完成尚未发新消息时仍返回旧的 100% 占用
        compaction_count = 0
        is_compacting = False
        last_compacted_at: str | None = None
        last_cp_step_idx = -1
        last_cp_after_tokens = 0
        if LS_CLIENT.is_online:
            steps_snap = HISTORY_CACHE.get_steps_snapshot(conv_id, max_age_sec=1.2)
            for s_idx, step in enumerate(steps_snap):
                if not isinstance(step, dict):
                    continue
                if step.get("type") != "CORTEX_STEP_TYPE_CHECKPOINT":
                    continue
                st = str(step.get("status") or "")
                meta = step.get("metadata") or {}
                if st in ACTIVE_STEP_STATUSES:
                    is_compacting = True
                    continue
                compaction_count += 1
                last_cp_step_idx = s_idx
                last_compacted_at = str(meta.get("completedAt") or meta.get("createdAt") or "") or last_compacted_at
                mu = meta.get("modelUsage") or {}
                out_tok_cp = to_int(mu.get("responseOutputTokens") or mu.get("outputTokens"))
                if out_tok_cp > 0:
                    last_cp_after_tokens = out_tok_cp

        context_out: dict[str, Any] | None = None
        if isinstance(latest_cw, dict) or compaction_count > 0 or is_compacting:
            max_tok = to_int((latest_cw or {}).get("maxContextTokens"))
            if max_tok <= 0:
                max_tok = 512000

            post_compaction_pending = last_cp_step_idx > max_gm_step_idx and compaction_count > 0
            if post_compaction_pending:
                # 压缩已完成但尚未产生新一轮 generatorMetadata，用摘要 token + 系统固定开销精确反映压缩后的最新占用
                summary_tok = last_cp_after_tokens if last_cp_after_tokens > 0 else 6000
                overhead_tok = latest_fixed_overhead if latest_fixed_overhead > 0 else 22000
                used_tok = min(max_tok, summary_tok + overhead_tok)
                rem_tok = max(0, max_tok - used_tok)
                frac = round(min(1.0, used_tok / max_tok), 4) if max_tok > 0 else 0.0
                denom = max(1, used_tok)
                breakdown = [
                    {
                        "name": "Compacted Summary",
                        "label": "已压缩上下文摘要",
                        "tokens": summary_tok,
                        "share": round(summary_tok / denom, 4),
                    }
                ]
                if latest_fixed_groups:
                    for g in latest_fixed_groups:
                        g_name = g["name"]
                        g_tok = g["tokens"]
                        breakdown.append(
                            {
                                "name": g_name,
                                "label": BREAKDOWN_LABEL_ZH.get(g_name, g_name),
                                "tokens": g_tok,
                                "share": round(g_tok / denom, 4),
                            }
                        )
                else:
                    breakdown.append(
                        {
                            "name": "System Prompt",
                            "label": "系统与工具基础",
                            "tokens": overhead_tok,
                            "share": round(overhead_tok / denom, 4),
                        }
                    )
                breakdown.sort(key=lambda x: -x["tokens"])
            else:
                used_tok = to_int((latest_cw or {}).get("estimatedTokensUsed"))
                rem_tok = max(0, max_tok - used_tok)
                frac = round(min(1.0, used_tok / max_tok), 4) if max_tok > 0 else 0.0
                groups_raw = (((latest_cw or {}).get("tokenBreakdown") or {}).get("groups")) or []
                denom = max(1, used_tok)
                breakdown = []
                for g in groups_raw:
                    if not isinstance(g, dict):
                        continue
                    g_name = str(g.get("name") or "")
                    g_tok = to_int(g.get("numTokens"))
                    if g_tok <= 0:
                        continue
                    breakdown.append(
                        {
                            "name": g_name,
                            "label": BREAKDOWN_LABEL_ZH.get(g_name, g_name),
                            "tokens": g_tok,
                            "share": round(g_tok / denom, 4),
                        }
                    )
                breakdown.sort(key=lambda x: -x["tokens"])

            context_out = {
                "usedTokens": used_tok,
                "maxTokens": max_tok,
                "remainingTokens": rem_tok,
                "usedFraction": frac,
                "breakdown": breakdown,
                "compacted": compaction_count > 0,
                "compactionCount": compaction_count,
                "lastCompactedAt": last_compacted_at,
                "isCompacting": is_compacting,
                "estimatedAfterCompaction": post_compaction_pending,
            }

        if latest_model_label != HELIUM_TITLE and (saw_orchestrator or (saw_hydrogen and seen_planners)):
            planner = seen_planners[-1] if seen_planners else "neon"
            resolved_model_label = f"Orchestrator ({planner.capitalize()})"
        else:
            resolved_model_label = latest_model_label or "Gemini"

        payload = {
            "conversationId": conv_id,
            "modelLabel": resolved_model_label,
            "requests": requests_count,
            "context": context_out,
            "cache": {
                "totalInputTokens": total_input,
                "uncachedInputTokens": uncached_input,
                "cacheReadTokens": cache_read,
                "cacheWriteTokens": cache_write,
                "outputTokens": output_tokens,
                "thinkingOutputTokens": thinking_output,
                "responseOutputTokens": response_output,
                "hitRate": hit_rate,
            },
            "throughput": {
                "avgTps": round(sampled_tokens / streaming_seconds, 1) if streaming_seconds > 0 else None,
                "latestTps": latest_tps,
                "peakTps": round(peak_tps, 1) if peak_tps is not None else None,
                "recentTps": recent_tps,
                "avgTtftSeconds": round(ttft_sum / ttft_count, 2) if ttft_count > 0 else None,
                "latestTtftSeconds": latest_ttft,
                "streamingSeconds": round(streaming_seconds, 1),
            },
        }

        with self._lock:
            self._cache[conv_id] = (time.monotonic(), payload)
            if len(self._cache) > 32:
                oldest = min(self._cache.keys(), key=lambda k: self._cache[k][0])
                self._cache.pop(oldest, None)
        return payload


TELEMETRY_ENGINE = ConversationTelemetryEngine()


class BridgeHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self) -> None:
        super().setup()
        try:
            self.connection.settimeout(45.0)
            self.connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            self.connection.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
        except Exception:
            pass

    def handle_one_request(self) -> None:
        try:
            super().handle_one_request()
        except (TimeoutError, socket.timeout, BrokenPipeError, ConnectionResetError):
            self.close_connection = True

    def log_message(self, format: str, *args: Any) -> None:
        sys.stdout.write(f"[{time.strftime('%H:%M:%S')}] {self.address_string()} - {format % args}\n")
        sys.stdout.flush()

    def log_error(self, format: str, *args: Any) -> None:
        msg = format % args if args else str(format)
        # HTTP/1.1 Keep-Alive 空闲回收超时属正常行为，静默跳过避免日志刷屏
        if "Request timed out" in msg:
            return
        sys.stderr.write(f"[{time.strftime('%H:%M:%S')}] {self.address_string()} - {msg}\n")
        sys.stderr.flush()

    def _authorized(self) -> bool:
        auth = self.headers.get("Authorization", "")
        csrf = self.headers.get("x-antigravity-csrf-token", "")
        cur_tok = get_current_token()
        if hmac.compare_digest(auth, f"Bearer {cur_tok}") or hmac.compare_digest(csrf, cur_tok):
            return True
        self._send_json({"error": "unauthorized"}, HTTPStatus.UNAUTHORIZED)
        return False

    def _read_json(self) -> tuple[dict[str, Any], bytes, bool]:
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            self._body_consumed = True
            return {}, b"{}", False
        if length > MAX_JSON_BODY_BYTES:
            self.close_connection = True
            return {}, b"", True
        if length <= 0:
            self._body_consumed = True
            return {}, b"{}", False
        raw = self.rfile.read(length)
        self._body_consumed = True
        try:
            parsed = json.loads(raw.decode("utf-8"))
            return (parsed if isinstance(parsed, dict) else {}), raw, False
        except Exception:
            return {}, raw, False

    def _send_payload_too_large(self) -> None:
        self.close_connection = True
        self._send_json(
            {"error": "payload_too_large", "maxBytes": MAX_JSON_BODY_BYTES},
            HTTPStatus.REQUEST_ENTITY_TOO_LARGE,
            extra_headers={"Connection": "close"},
        )

    def _safe_write(self, data: bytes) -> bool:
        try:
            self.wfile.write(data)
            self.wfile.flush()
            return True
        except (BrokenPipeError, ConnectionResetError, TimeoutError, OSError):
            return False

    def _send_raw_json(
        self,
        payload: bytes,
        status: int = HTTPStatus.OK,
        extra_headers: dict[str, str] | None = None,
    ) -> None:
        body = payload
        use_gzip = False
        if len(payload) >= 1024 and status not in (HTTPStatus.NO_CONTENT, HTTPStatus.NOT_MODIFIED):
            accept_enc = self.headers.get("Accept-Encoding", "").lower()
            if "gzip" in accept_enc:
                compressed = gzip.compress(payload, compresslevel=5)
                if len(compressed) < len(payload):
                    body = compressed
                    use_gzip = True
        try:
            force_close = False
            if getattr(self, "command", "") == "POST" and not getattr(self, "_body_consumed", False):
                try:
                    if int(self.headers.get("Content-Length", "0") or 0) > 0:
                        self.close_connection = True
                        force_close = True
                except ValueError:
                    self.close_connection = True
                    force_close = True
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Accel-Buffering", "no")
            if use_gzip:
                self.send_header("Content-Encoding", "gzip")
                self.send_header("Vary", "Accept-Encoding")
            has_conn_hdr = bool(extra_headers and any(k.lower() == "connection" for k in extra_headers))
            if force_close and not has_conn_hdr:
                self.send_header("Connection", "close")
            if extra_headers:
                for k, v in extra_headers.items():
                    self.send_header(k, v)
            self.end_headers()
            self.wfile.write(body)
            self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, TimeoutError, OSError):
            pass

    def _send_json(self, obj: Any, status: int = HTTPStatus.OK, extra_headers: dict[str, str] | None = None) -> None:
        payload = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        self._send_raw_json(payload, status=status, extra_headers=extra_headers)

    def _etag_matches(self, etag: str) -> bool:
        raw_inm = self.headers.get("If-None-Match", "").strip()
        if not raw_inm:
            return False
        target = etag.removeprefix("W/").strip()
        for part in raw_inm.split(","):
            token = part.strip().removeprefix("W/").strip()
            if token == "*" or token == target:
                return True
        return False

    def _send_not_modified(self, etag: str) -> None:
        try:
            self.send_response(HTTPStatus.NOT_MODIFIED)
            self.send_header("ETag", etag)
            self.send_header("Content-Length", "0")
            self.end_headers()
        except (BrokenPipeError, ConnectionResetError, TimeoutError, OSError):
            pass

    def do_OPTIONS(self) -> None:
        try:
            self.send_response(HTTPStatus.NO_CONTENT)
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
            self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type, Connect-Protocol-Version, x-antigravity-csrf-token, Last-Event-ID, If-None-Match")
            self.send_header("Content-Length", "0")
            self.end_headers()
        except (BrokenPipeError, ConnectionResetError, TimeoutError, OSError):
            pass

    def do_GET(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        qs = urllib.parse.parse_qs(parsed.query)

        if CONSOLE_BACKEND is not None and CONSOLE_BACKEND.handle_console_get(
            self,
            path,
            qs,
            port=PORT,
            token_getter=get_current_token,
            lan_ip_getter=get_lan_ip,
            studio=STUDIO,
            ls_client=LS_CLIENT,
            sleep_inhibitor=SLEEP_INHIBITOR,
            public_url_file=PUBLIC_URL_FILE,
        ):
            return

        if not self._authorized():
            return

        if path == "/api/v1/push/config":
            self._send_json(PUSH.config())
            return

        if path == "/api/v1/update/check":
            force = (qs.get("force") or ["0"])[0] in ("1", "true", "True")
            if CONSOLE_BACKEND is not None:
                self._send_json(CONSOLE_BACKEND.check_github_update(force=force))
            else:
                self._send_json({"status": "error", "hasUpdate": False, "message": "更新模块未加载"})
            return

        if path == "/health":
            flags = STUDIO.get_health_flags()
            lan_ip = get_lan_ip()
            ts_ip = get_tailscale_ip()
            funnel_url = get_tailscale_funnel_url(PORT)
            SLEEP_INHIBITOR.ensure_active()
            self._send_json(
                {
                    "status": "ok",
                    "hostname": socket.gethostname().removesuffix(".local"),
                    "version": LS_CLIENT.version,
                    "languageServerConnected": flags["antigravityOnline"],
                    "antigravityOnline": flags["antigravityOnline"],
                    "studioRevision": flags["studioRevision"],
                    "runningConversations": flags["runningConversations"],
                    "standbyConversations": flags["standbyConversations"],
                    "waitingDecisionCount": flags["waitingDecisionCount"],
                    "unreadConversations": flags["unreadConversations"],
                    "attentionCount": flags["attentionCount"],
                    "sdkAvailable": SDK_AVAILABLE,
                    "preventSleepActive": SLEEP_INHIBITOR.is_active(),
                    "lanURL": f"http://{lan_ip}:{PORT}" if lan_ip and lan_ip != "127.0.0.1" else None,
                    "tailscaleURL": funnel_url or (f"http://{ts_ip}:{PORT}" if ts_ip else None),
                    "projects": PROJECTS_MANAGER.get_health_project_names(),
                }
            )
            return

        if path == "/api/v1/models":
            self._send_json(STUDIO.get_model_catalog())
            return

        if path == "/api/v1/projects":
            inc_sidecars = (qs.get("includeSidecars") or ["0"])[0] in ("1", "true", "True")
            inc_arch = (qs.get("includeArchived") or ["1"])[0] not in ("0", "false", "False")
            force = (qs.get("force") or ["0"])[0] in ("1", "true", "True")
            self._send_json(PROJECTS_MANAGER.list_projects(include_sidecars=inc_sidecars, include_archived=inc_arch, force=force))
            return

        if path == "/api/v1/fs/browse":
            raw_dir = (qs.get("path") or [None])[0]
            dirs_only = (qs.get("dirsOnly") or ["0"])[0] in ("1", "true", "True")
            show_hidden = (qs.get("showHidden") or ["0"])[0] in ("1", "true", "True")
            ok, payload = PROJECTS_MANAGER.browse_directory(raw_dir, dirs_only=dirs_only, show_hidden=show_hidden)
            self._send_json(payload, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        if path == "/api/v1/studio/overview":
            if (qs.get("force") or ["0"])[0] == "1":
                STUDIO.refresh_quotas_and_models(force_refresh=True)
            range_id = (qs.get("range") or ["all"])[0]
            workspace = (qs.get("workspace") or ["all"])[0]
            inc_arch_raw = (qs.get("includeArchived") or ["1"])[0]
            inc_arch = inc_arch_raw not in ("0", "false", "False")
            lite = (qs.get("lite") or ["0"])[0] in ("1", "true", "True")
            ws_etag_token = _encode_etag_token(workspace)

            client_rev: int | None = None
            inm = (self.headers.get("If-None-Match") or "").strip().removeprefix("W/").strip('"')
            if inm.startswith("rev-"):
                parts = inm.split("|")
                ws_match = len(parts) >= 4 and (
                    parts[2] == ws_etag_token or parts[2] == workspace or urllib.parse.unquote(parts[2]) == workspace
                )
                lite_match = (len(parts) == 5 and parts[4] in ("lite", "1")) if lite else (len(parts) == 4)
                if (
                    lite_match
                    and ws_match
                    and parts[1] == range_id
                    and parts[3] == str(int(inc_arch))
                ):
                    try:
                        client_rev = int(parts[0][4:])
                    except Exception:
                        pass
            if client_rev is None and not inm:
                rev_param = (qs.get("rev") or [None])[0]
                if rev_param is not None:
                    try:
                        client_rev = int(rev_param)
                    except Exception:
                        client_rev = None

            overview = STUDIO.build_overview(
                range_id=range_id,
                workspace_filter=workspace,
                include_archived=inc_arch,
                client_rev=client_rev,
                lite=lite,
            )
            lite_suffix = "|lite" if lite else ""
            if overview is None:
                etag = f'"rev-{client_rev}|{range_id}|{ws_etag_token}|{int(inc_arch)}{lite_suffix}"'
                self._send_not_modified(etag)
                return

            etag = f'"rev-{overview["revision"]}|{range_id}|{ws_etag_token}|{int(inc_arch)}{lite_suffix}"'
            self._send_json(overview, extra_headers={"ETag": etag})
            return

        matched_msgs, conv_id_msgs = _extract_conv_route_id(path, "messages")
        if matched_msgs:
            if not conv_id_msgs:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = conv_id_msgs
            profile = (qs.get("profile") or [""])[0].strip().lower()
            is_watch_profile = profile == "watch"
            tail_raw = (qs.get("tail") or [None])[0]
            tail_count: int | None = None
            if tail_raw is not None and str(tail_raw).strip():
                parsed_tail = to_int(tail_raw)
                if parsed_tail > 0:
                    tail_count = parsed_tail

            run_state = "RUN_STATE_IDLE"
            update_time = ""
            conv_title: str | None = None
            conv_project_id: str | None = None
            st_res = LS_CLIENT.call_json(CONV_SVC, "GetConversation", {"conversationId": conv_id}, timeout=4.0)
            if st_res:
                state_obj = st_res.get("state") or {}
                ann_obj = st_res.get("annotations") or {}
                meta_obj = st_res.get("metadata") or {}
                run_state = state_obj.get("runState") or "RUN_STATE_IDLE"
                update_time = str(state_obj.get("updateTime") or "")
                raw_t = str(ann_obj.get("title") or "").strip()
                raw_s = str(state_obj.get("summary") or "").strip()
                is_archived_m = bool(ann_obj.get("archived"))
                is_idle_m = run_state not in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING")
                if raw_t:
                    conv_title = TITLE_TRANSLATOR.resolve_and_schedule(
                        conv_id,
                        raw_t,
                        is_idle=is_idle_m,
                        is_archived=is_archived_m,
                        from_summary=False,
                        allow_writeback=not is_archived_m,
                    )
                elif raw_s:
                    fallback_t = clean_preview_text(PREVIEW_SLASH_PREFIX_RE.sub("", raw_s), max_len=36)
                    if fallback_t:
                        conv_title = TITLE_TRANSLATOR.resolve_and_schedule(
                            conv_id,
                            fallback_t,
                            is_idle=is_idle_m,
                            is_archived=is_archived_m,
                            from_summary=True,
                            allow_writeback=not is_archived_m,
                        )
                raw_pid = str(meta_obj.get("projectId") or "").strip()
                if raw_pid:
                    conv_project_id = raw_pid
            mmap = STUDIO.get_model_map_copy()
            if not mmap and LS_CLIENT.is_online:
                STUDIO.refresh_quotas_and_models(force_refresh=False)
                mmap = STUDIO.get_model_map_copy()

            msgs: list[dict[str, Any]] | None = None
            model_info: dict[str, Any] = {}
            if LS_CLIENT.is_online:
                msgs, model_info = HISTORY_CACHE.get_messages_and_model(
                    conv_id,
                    run_state,
                    update_time,
                    model_map=mmap,
                    fetch_turn_diffs=not is_watch_profile,
                )
            if msgs is None:
                msgs = STORE.get_messages(conv_id, model_map=mmap)

            total_messages = len(msgs)
            has_more = False
            if tail_count is not None and total_messages > tail_count:
                msgs = msgs[-tail_count:]
                has_more = True
            if is_watch_profile:
                msgs = _apply_watch_message_profile(msgs)

            resp_body: dict[str, Any] = {
                "conversationId": conv_id,
                "messages": msgs,
                "runState": run_state,
                "totalMessages": total_messages,
                "hasMore": has_more,
            }
            act_snap = STUDIO.get_activity_snapshot(conv_id)
            if act_snap:
                resp_body["activityMode"] = act_snap.get("activityMode") or ("running" if run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING") else "idle")
                resp_body["hasUnread"] = bool(act_snap.get("hasUnread"))
                resp_body["needsDecision"] = bool(act_snap.get("needsDecision"))
                if act_snap.get("attentionKind"):
                    resp_body["attentionKind"] = act_snap["attentionKind"]
                if act_snap.get("attentionLabel"):
                    resp_body["attentionLabel"] = act_snap["attentionLabel"]
                if to_int(act_snap.get("backgroundTaskCount")) > 0:
                    resp_body["backgroundTaskCount"] = to_int(act_snap.get("backgroundTaskCount"))
                if act_snap.get("standbySummary"):
                    resp_body["standbySummary"] = act_snap["standbySummary"]
            else:
                resp_body["activityMode"] = "running" if run_state in ("RUN_STATE_RUNNING", "RUN_STATE_CANCELLING") else "idle"
            if conv_title:
                resp_body["title"] = conv_title
            if conv_project_id:
                resp_body["projectId"] = conv_project_id
                proj_obj = PROJECTS_MANAGER.get_project_by_id(conv_project_id)
                if proj_obj:
                    resp_body["projectName"] = proj_obj["name"]
                    ws_paths = [f["path"] for f in (proj_obj.get("folders") or []) if f.get("path")]
                    if ws_paths:
                        resp_body["workspacePaths"] = ws_paths
            if model_info:
                resp_body.update(model_info)
            payload = json.dumps(resp_body, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
            etag_hasher = hashlib.sha1()
            etag_hasher.update(f"profile={profile}|tail={tail_count or 0}|".encode("utf-8"))
            etag_hasher.update(payload)
            etag = f'"msg-{etag_hasher.hexdigest()[:16]}"'
            if self._etag_matches(etag):
                self._send_not_modified(etag)
                return
            self._send_raw_json(payload, extra_headers={"ETag": etag})
            return

        matched_tel, conv_id_tel = _extract_conv_route_id(path, "telemetry")
        if matched_tel:
            if not conv_id_tel:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = conv_id_tel
            mmap = STUDIO.get_model_map_copy()
            if not mmap and LS_CLIENT.is_online:
                STUDIO.refresh_quotas_and_models(force_refresh=False)
                mmap = STUDIO.get_model_map_copy()
            self._send_json(TELEMETRY_ENGINE.get_telemetry(conv_id, model_map=mmap))
            return

        if path == "/api/v1/files/preview":
            raw_uri = (qs.get("uri") or qs.get("path") or [""])[0]
            path_str, frag_start, frag_end = _uri_to_local_path(raw_uri)
            if not path_str:
                self._send_json({"error": "missing_uri"}, HTTPStatus.BAD_REQUEST)
                return
            p = Path(path_str)
            if not _is_safe_preview_path(p):
                self._send_json({"error": "file_not_accessible"}, HTTPStatus.FORBIDDEN)
                return
            sl_param = (qs.get("startLine") or [None])[0]
            el_param = (qs.get("endLine") or [None])[0]
            start_line = to_int(sl_param) if sl_param else frag_start
            end_line = to_int(el_param) if el_param else frag_end
            if start_line == 0:
                start_line = None
            if end_line == 0:
                end_line = None
            try:
                if not p.exists() or not p.is_file():
                    self._send_json({"error": "file_not_found"}, HTTPStatus.NOT_FOUND)
                    return
                st = p.stat()
                max_bytes = 260_000
                with p.open("rb") as f:
                    raw_bytes = f.read(max_bytes + 1)
                truncated = len(raw_bytes) > max_bytes
                if truncated:
                    raw_bytes = raw_bytes[:max_bytes]
                is_binary = b"\x00" in raw_bytes[:4096]
                text_content = "" if is_binary else raw_bytes.decode("utf-8", errors="replace")
                total_lines = len(text_content.splitlines()) if text_content else 0
                resolved_p = p.resolve()
                self._send_json({
                    "uri": _local_path_to_file_uri(str(resolved_p)),
                    "path": str(resolved_p),
                    "fileName": p.name,
                    "relativePath": _relative_display_path(str(resolved_p)),
                    "language": _detect_language_from_path(str(p)),
                    "content": text_content,
                    "totalLines": total_lines,
                    "truncated": truncated,
                    "isBinary": is_binary,
                    "sizeBytes": int(st.st_size),
                    "startLine": start_line,
                    "endLine": end_line,
                })
            except FileNotFoundError:
                self._send_json({"error": "file_not_found"}, HTTPStatus.NOT_FOUND)
            except PermissionError:
                self._send_json({"error": "file_not_accessible"}, HTTPStatus.FORBIDDEN)
            except Exception as exc:
                self._send_json({"error": str(exc)}, HTTPStatus.INTERNAL_SERVER_ERROR)
            return

        if path == "/api/v1/media":
            raw_uri = (qs.get("uri") or qs.get("path") or [""])[0]
            path_str, _, _ = _uri_to_local_path(raw_uri)
            if not path_str:
                self._send_json({"error": "missing_uri"}, HTTPStatus.BAD_REQUEST)
                return
            p = Path(path_str)
            if not _is_safe_preview_path(p, media_only=True):
                self._send_json({"error": "media_not_accessible"}, HTTPStatus.FORBIDDEN)
                return
            try:
                if not p.exists() or not p.is_file():
                    self._send_json({"error": "media_not_found"}, HTTPStatus.NOT_FOUND)
                    return
                st = p.stat()
                if st.st_size > MAX_MEDIA_FILE_BYTES:
                    self._send_json({"error": "media_too_large"}, HTTPStatus.REQUEST_ENTITY_TOO_LARGE)
                    return

                raw_max_dim = (qs.get("maxDim") or [None])[0]
                max_dim: int | None = None
                if raw_max_dim is not None and str(raw_max_dim).strip():
                    parsed_dim = to_int(raw_max_dim)
                    if parsed_dim > 0:
                        max_dim = max(64, min(1024, parsed_dim))

                raw_quality = (qs.get("quality") or [None])[0]
                quality = 75
                if raw_quality is not None and str(raw_quality).strip():
                    parsed_q = to_int(raw_quality)
                    if parsed_q > 0:
                        quality = max(40, min(95, parsed_q))

                mime, _ = mimetypes.guess_type(str(p))
                resolved_p = p.resolve()
                is_raster_img = (
                    resolved_p.suffix.lower() in _SIPS_IMAGE_EXTS
                    or (bool(mime) and mime.lower().startswith("image/") and mime.lower() != "image/svg+xml")
                )

                data: bytes | None = None
                out_mime = mime or "application/octet-stream"
                if max_dim is not None and is_raster_img:
                    thumb = _get_or_create_media_thumbnail(resolved_p, st, max_dim=max_dim, quality=quality)
                    if thumb:
                        data = thumb
                        out_mime = "image/jpeg"

                if data is None:
                    data = resolved_p.read_bytes()

                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", out_mime)
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Cache-Control", "private, max-age=3600")
                self.end_headers()
                self.wfile.write(data)
                self.wfile.flush()
            except FileNotFoundError:
                self._send_json({"error": "media_not_found"}, HTTPStatus.NOT_FOUND)
            except (BrokenPipeError, ConnectionResetError, TimeoutError, OSError):
                pass
            return

        m_turn_diff = re.match(r"^/api/v1/conversations/(.+)/turns/(\d+)/diff$", path)
        if m_turn_diff:
            raw_cid = m_turn_diff.group(1)
            dec_cid = urllib.parse.unquote(raw_cid)
            if "/" in raw_cid or "/" in dec_cid or "\\" in dec_cid or not _is_valid_conv_id(dec_cid):
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = dec_cid.strip()
            step_idx = int(m_turn_diff.group(2))
            file_uri = (qs.get("uri") or [""])[0].strip()
            if not LS_CLIENT.is_online:
                self._send_json({"error": "antigravity_offline"}, HTTPStatus.SERVICE_UNAVAILABLE)
                return
            if not file_uri:
                summary = _fetch_turn_diff_summary(conv_id, step_idx, set())
                self._send_json(summary or {"turnStartIndex": step_idx, "turnEndIndex": step_idx, "totalAdditions": 0, "totalDeletions": 0, "files": []})
                return
            p_decoded, _, _ = _uri_to_local_path(file_uri)
            raw_ls_uri = f"file://{p_decoded}" if p_decoded else file_uri
            quoted_uri = _local_path_to_file_uri(p_decoded) if p_decoded else file_uri
            candidate_uris = []
            for cu in (quoted_uri, raw_ls_uri, file_uri):
                if cu and cu not in candidate_uris:
                    candidate_uris.append(cu)
            td = LS_CLIENT.call_json(
                LS_SVC,
                "GetTurnDiff",
                {"conversationId": conv_id, "stepIndex": step_idx, "fileUris": candidate_uris},
                timeout=6.0,
            )
            fmap = (td or {}).get("fileDiffs") or {}
            fd = None
            matched_uri = raw_ls_uri
            for cu in candidate_uris:
                if cu in fmap and isinstance(fmap[cu], dict):
                    fd = fmap[cu]
                    matched_uri = cu
                    break
            if fd is None and fmap and p_decoded:
                # 路径级归一化比对，彻底解决单重/双重编码中文路径失配
                target_norm = os.path.normpath(p_decoded)
                for fk, fv in fmap.items():
                    if not isinstance(fv, dict):
                        continue
                    fk_path, _, _ = _uri_to_local_path(str(fk))
                    if fk_path and os.path.normpath(fk_path) == target_norm:
                        fd = fv
                        matched_uri = str(fk)
                        break
            if fd is None and fmap:
                matched_uri, fd = next(iter(fmap.items()))
            if not isinstance(fd, dict):
                self._send_json({"error": "diff_not_found"}, HTTPStatus.NOT_FOUND)
                return
            orig = str(fd.get("originalContents") or "")
            mod = str(fd.get("modifiedContents") or "")
            hunks, truncated = _build_unified_diff_hunks(orig, mod)
            p_str, _, _ = _uri_to_local_path(matched_uri)
            self._send_json({
                "uri": matched_uri,
                "fileName": os.path.basename(p_str) if p_str else matched_uri,
                "relativePath": _relative_display_path(p_str),
                "language": _detect_language_from_path(p_str),
                "additions": to_int(fd.get("additions")),
                "deletions": to_int(fd.get("deletions")),
                "truncated": truncated,
                "hunks": hunks,
            })
            return

        m_step_diff = re.match(r"^/api/v1/conversations/(.+)/steps/(\d+)/diff$", path)
        if m_step_diff:
            raw_cid = m_step_diff.group(1)
            dec_cid = urllib.parse.unquote(raw_cid)
            if "/" in raw_cid or "/" in dec_cid or "\\" in dec_cid or not _is_valid_conv_id(dec_cid):
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = dec_cid.strip()
            step_idx = int(m_step_diff.group(2))
            if not LS_CLIENT.is_online:
                self._send_json({"error": "antigravity_offline"}, HTTPStatus.SERVICE_UNAVAILABLE)
                return
            cd = LS_CLIENT.call_json(
                LS_SVC,
                "GetCodeActionDiff",
                {"cascadeId": conv_id, "stepIndex": step_idx},
                timeout=6.0,
            )
            diff_obj = (cd or {}).get("diff") or {}
            ud = diff_obj.get("unifiedDiff") or {}
            raw_lines = ud.get("lines") or []
            if not isinstance(raw_lines, list) or not raw_lines:
                self._send_json({"error": "step_diff_not_found"}, HTTPStatus.NOT_FOUND)
                return
            start_ln = max(1, to_int(diff_obj.get("startLine")) or 1)
            hunks, adds, dels, truncated = _build_hunks_from_ls_unified_lines(raw_lines, start_line=start_ln)
            hint_uri = (qs.get("uri") or [""])[0].strip()
            p_str, _, _ = _uri_to_local_path(hint_uri)
            self._send_json({
                "uri": _local_path_to_file_uri(p_str) if p_str else hint_uri,
                "fileName": os.path.basename(p_str) if p_str else f"Step #{step_idx}",
                "relativePath": _relative_display_path(p_str),
                "language": _detect_language_from_path(p_str),
                "additions": adds,
                "deletions": dels,
                "truncated": truncated,
                "hunks": hunks,
            })
            return

        self._send_json({"error": "not_found"}, HTTPStatus.NOT_FOUND)

    def do_POST(self) -> None:
        self._body_consumed = False
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path

        if CONSOLE_BACKEND is not None and CONSOLE_BACKEND.handle_console_post(
            self,
            path,
            port=PORT,
            token_rotator=rotate_bridge_token,
            public_url_file=PUBLIC_URL_FILE,
            invalidate_funnel_cb=invalidate_funnel_cache,
            ls_client=LS_CLIENT,
        ):
            return

        if not self._authorized():
            return

        if path in ("/api/v1/push/register", "/api/v1/push/test"):
            data, raw, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            if not data and raw.strip() != b"{}":
                self._send_json({"ok": False, "message": "无效的请求"}, HTTPStatus.BAD_REQUEST)
                return
            try:
                self._send_json(PUSH.register(data) if path.endswith("/register") else PUSH.test(data))
            except OSError:
                self._send_json({"ok": False, "message": "无法保存设备"}, HTTPStatus.INTERNAL_SERVER_ERROR)
            return

        if path == "/api/v1/projects":
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            name = str(data.get("name") or "")
            raw_folders = data.get("folderPaths")
            folder_paths = [str(p) for p in raw_folders if isinstance(p, str)] if isinstance(raw_folders, list) else []
            if not folder_paths and isinstance(data.get("folderPath"), str) and data["folderPath"].strip():
                folder_paths = [data["folderPath"].strip()]
            create_dir = bool(data.get("createDirectory"))
            ok, payload = PROJECTS_MANAGER.create_project(name=name, folder_paths=folder_paths, create_directory=create_dir)
            self._send_json(payload, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        m_proj_upd = re.match(r"^/api/v1/projects/([^/]+)/update$", path)
        if m_proj_upd:
            pid = urllib.parse.unquote(m_proj_upd.group(1))
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            name = str(data["name"]) if "name" in data and data["name"] is not None else None
            folder_paths = (
                [str(p) for p in data["folderPaths"] if isinstance(p, str)]
                if isinstance(data.get("folderPaths"), list)
                else None
            )
            archived = bool(data["archived"]) if "archived" in data and data["archived"] is not None else None
            ok, payload = PROJECTS_MANAGER.update_project(project_id=pid, name=name, folder_paths=folder_paths, archived=archived)
            self._send_json(payload, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        m_proj_del = re.match(r"^/api/v1/projects/([^/]+)/delete$", path)
        if m_proj_del:
            self._read_json()
            pid = urllib.parse.unquote(m_proj_del.group(1))
            ok, payload = PROJECTS_MANAGER.delete_project(project_id=pid)
            self._send_json(payload, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        if path == "/api/v1/fs/mkdir":
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            parent_path = str(data.get("parentPath") or "")
            name = str(data.get("name") or "")
            ok, payload = PROJECTS_MANAGER.create_directory(parent_path=parent_path, name=name)
            self._send_json(payload, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        if path in ("/api/v1/studio/quotas/refresh", "/api/v1/studio/quota/refresh"):
            self._read_json()
            groups = STUDIO.refresh_quotas_and_models(force_refresh=True)
            self._send_json(
                {
                    "quotaGroups": groups,
                    "quotaUpdatedAt": utc_now_iso(),
                    "antigravityOnline": LS_CLIENT.is_online,
                }
            )
            return

        if path.startswith("/product.v1.ConversationService/"):
            method = path.rsplit("/", 1)[-1]
            data, raw, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return

            # CreateConversation 智能解析 projectId（支持 UUID、项目名、路径与全局工作区）
            if method == "CreateConversation" and isinstance(data, dict) and "projectId" in data:
                raw_pid = data.get("projectId")
                resolved_pid = PROJECTS_MANAGER.resolve_project_id(str(raw_pid) if raw_pid is not None else None)
                patched = dict(data)
                if resolved_pid:
                    patched["projectId"] = resolved_pid
                else:
                    patched.pop("projectId", None)
                data = patched
                raw = json.dumps(patched, ensure_ascii=False, separators=(",", ":")).encode("utf-8")

            # 用户从手机端主动重命名会话时记录豁免，避免自动翻译覆写手工英文标题
            if method == "UpdateConversation" and isinstance(data, dict):
                upd_cid = str(data.get("conversationId") or "").strip()
                upd_title = str(((data.get("annotations") or {}).get("title")) or "").strip()
                if upd_cid and upd_title:
                    TITLE_TRANSLATOR.record_manual_title(upd_cid, upd_title)

            non_idempotent = method in ("CreateConversation", "DeleteConversation", "UpdateConversation")
            proxied = LS_CLIENT.call_raw(CONV_SVC, method, raw, timeout=10.0, retry_on_error=not non_idempotent)
            if proxied is not None:
                code, resp_bytes = proxied
                if method in ("CreateConversation", "DeleteConversation", "UpdateConversation"):
                    PROJECTS_MANAGER.invalidate()
                if method in ("DeleteConversation", "UpdateConversation"):
                    HISTORY_CACHE.invalidate(str(data.get("conversationId") or ""))
                if method == "ListConversations" and code == 200:
                    resp_bytes = enrich_conversation_list_bytes(resp_bytes)
                elif method == "GetConversation" and code == 200:
                    resp_bytes = enrich_single_conversation_bytes(resp_bytes)
                self._send_raw_json(resp_bytes, status=code)
                return

            if method == "ListConversations":
                convs = STORE.list_conversations(include_archived=bool(data.get("includeArchived")))
                for c in convs:
                    enrich_conversation_preview(c)
                self._send_json({"conversations": convs, "nextPageToken": ""})
            elif method == "GetConversation":
                conv = STORE.get_conversation(data.get("conversationId", ""))
                if not conv:
                    self._send_json({"error": "conversation_not_found"}, HTTPStatus.NOT_FOUND)
                else:
                    self._send_json(conv)
            elif method == "CreateConversation":
                conv = STORE.create_conversation(data)
                self._send_json({"conversation": conv})
            elif method == "UpdateConversation":
                conv = STORE.update_conversation(data.get("conversationId", ""), data.get("annotations") or {})
                if not conv:
                    self._send_json({"error": "conversation_not_found"}, HTTPStatus.NOT_FOUND)
                else:
                    self._send_json(conv)
            elif method == "DeleteConversation":
                STORE.delete_conversation(data.get("conversationId", ""))
                self._send_json({})
            else:
                self._send_json({"error": "unknown_method"}, HTTPStatus.NOT_FOUND)
            return

        matched_viewed, conv_id_viewed = _extract_conv_route_id(path, "viewed")
        if matched_viewed:
            if not conv_id_viewed:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            raw_viewed = to_float(data.get("viewedAt"))
            viewed_ts, attention_cnt = STUDIO.mark_conversation_viewed(conv_id_viewed, viewed_ts=raw_viewed)
            self._send_json(
                {
                    "status": "ok",
                    "conversationId": conv_id_viewed,
                    "viewedAt": viewed_ts,
                    "attentionCount": attention_cnt,
                }
            )
            return

        matched_cancel, conv_id_cancel = _extract_conv_route_id(path, "cancel")
        if matched_cancel:
            if not conv_id_cancel:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            self._read_json()
            conv_id = conv_id_cancel
            with _CANCEL_LOCK:
                ev = CANCEL_EVENTS.get(conv_id)
            if ev:
                ev.set()
            ok_cancel = RUN_MANAGER.cancel(conv_id)
            if ok_cancel:
                self._send_json({"status": "cancelling", "applied": True})
            else:
                self._send_json(
                    {"status": "failed", "applied": False, "error": "cancel_rpc_failed"},
                    HTTPStatus.SERVICE_UNAVAILABLE,
                )
            return

        matched_approval, conv_id_approval = _extract_conv_route_id(path, "approval")
        if matched_approval:
            if not conv_id_approval:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = conv_id_approval
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            self._send_json(
                {
                    "status": "desktop_required",
                    "applied": False,
                    "desktopRequired": True,
                    "conversationId": conv_id,
                    "approvalId": str(data.get("approvalId") or ""),
                    "decision": str(data.get("decision") or ""),
                    "message": "Antigravity Language Server 未暴露外部审批 RPC，远程审批请求未在桌面端生效，请在 Mac 桌面端完成操作确认。",
                }
            )
            return

        matched_uploads, conv_id_uploads = _extract_conv_route_id(path, "uploads")
        if matched_uploads:
            if not conv_id_uploads:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = conv_id_uploads
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            raw_b64 = str(data.get("dataBase64") or "").strip()
            orig_name = str(data.get("fileName") or "attachment.bin").strip()
            mime = str(data.get("mimeType") or "").strip()
            if not raw_b64:
                self._send_json({"error": "empty_file"}, HTTPStatus.BAD_REQUEST)
                return
            try:
                file_bytes = base64.b64decode(raw_b64, validate=False)
            except Exception:
                self._send_json({"error": "invalid_base64"}, HTTPStatus.BAD_REQUEST)
                return
            if not file_bytes or len(file_bytes) > 18 * 1024 * 1024:
                self._send_json({"error": "file_too_large_or_empty"}, HTTPStatus.BAD_REQUEST)
                return

            safe_base = re.sub(r"[^A-Za-z0-9._\-\u4e00-\u9fff]+", "_", os.path.basename(orig_name)).strip("._") or "attachment"
            if len(safe_base) > 80:
                stem, ext = os.path.splitext(safe_base)
                safe_base = stem[:64] + ext[:16]
            brain_root = BRAIN_DIR.resolve()
            upload_dir = _safe_brain_subpath(conv_id, ".user_uploaded")
            if upload_dir is None or not upload_dir.is_relative_to(brain_root):
                self._send_json({"error": "invalid_upload_path"}, HTTPStatus.FORBIDDEN)
                return
            upload_dir.mkdir(parents=True, exist_ok=True)
            unique_name = f"mobile_{int(time.time() * 1000)}_{secrets.token_hex(3)}_{safe_base}"
            dest = (upload_dir / unique_name).resolve()
            if not dest.is_relative_to(brain_root):
                self._send_json({"error": "invalid_upload_path"}, HTTPStatus.FORBIDDEN)
                return
            try:
                dest.write_bytes(file_bytes)
            except Exception as exc:
                self._send_json({"error": f"write_failed: {exc}"}, HTTPStatus.INTERNAL_SERVER_ERROR)
                return
            if not mime:
                mime = mimetypes.guess_type(str(dest))[0] or "application/octet-stream"
            resolved_path = str(dest.resolve())
            self._send_json({
                "id": unique_name,
                "uri": _local_path_to_file_uri(resolved_path),
                "path": resolved_path,
                "fileName": orig_name,
                "mimeType": mime,
                "sizeBytes": len(file_bytes),
                "isImage": mime.lower().startswith("image/"),
            })
            return

        matched_question, question_id = _extract_conv_route_id(path, "question")
        if matched_question:
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
            elif not question_id:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
            else:
                payload, status = _submit_question(question_id, data)
                self._send_json(payload, status)
            return

        matched_queue, conv_id_queue = _extract_conv_route_id(path, "queue")
        if matched_queue:
            if not conv_id_queue:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = conv_id_queue
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            prompt = (data.get("prompt") or "").strip()
            attachments = data.get("attachments") if isinstance(data.get("attachments"), list) else []
            if not prompt and not attachments:
                self._send_json({"error": "empty_prompt"}, HTTPStatus.BAD_REQUEST)
                return
            model = str(data.get("model") or "gemini-4-neon-high")
            permission_preset = str(data.get("permissionPreset") or "auto")
            client_message_id = data.get("clientMessageId")
            if not LS_CLIENT.is_online:
                self._send_json(
                    {"error": "当前未检测到正在运行的 Antigravity 桌面程序"},
                    HTTPStatus.SERVICE_UNAVAILABLE,
                )
                return
            ok, result_payload = RUN_MANAGER.enqueue_message(
                conv_id=conv_id,
                prompt=prompt,
                model=model,
                permission_preset=permission_preset,
                client_message_id=client_message_id if isinstance(client_message_id, str) else None,
                attachments=attachments,
            )
            self._send_json(result_payload, HTTPStatus.OK if ok else HTTPStatus.BAD_GATEWAY)
            return

        matched_stream, conv_id_stream = _extract_conv_route_id(path, "stream")
        if matched_stream:
            if not conv_id_stream:
                self._send_json({"error": "invalid_conversation_id"}, HTTPStatus.BAD_REQUEST)
                return
            conv_id = conv_id_stream
            data, _, too_large = self._read_json()
            if too_large:
                self._send_payload_too_large()
                return
            prompt = (data.get("prompt") or "").strip()
            attachments = data.get("attachments") if isinstance(data.get("attachments"), list) else []
            raw_last_id = (self.headers.get("Last-Event-ID") or "").strip()
            last_event_id: int | None = None
            if raw_last_id:
                try:
                    last_event_id = int(raw_last_id)
                except Exception:
                    last_event_id = None
            client_message_id = data.get("clientMessageId")
            resume_only = bool(data.get("resumeOnly"))

            if not prompt and not attachments and not resume_only and last_event_id is None:
                self._send_json({"error": "empty_prompt"}, HTTPStatus.BAD_REQUEST)
                return

            model = str(data.get("model") or "gemini-4-neon-high")
            permission_preset = str(data.get("permissionPreset") or "auto")

            raw_coalesce = to_int(data.get("coalesceMs"))
            coalesce_ms = max(20, min(2000, raw_coalesce)) if raw_coalesce > 0 else 0
            raw_ping = to_float(data.get("pingInterval"))
            ping_interval = max(2.0, min(60.0, raw_ping)) if (raw_ping is not None and raw_ping > 0) else 8.0
            stream_lite = bool(data.get("lite"))

            if LS_CLIENT.is_online:
                self._handle_ls_backed_stream(
                    conv_id=conv_id,
                    prompt=prompt,
                    model=model,
                    permission_preset=permission_preset,
                    client_message_id=client_message_id if isinstance(client_message_id, str) else None,
                    last_event_id=last_event_id,
                    resume_only=resume_only,
                    attachments=attachments,
                    coalesce_ms=coalesce_ms,
                    ping_interval=ping_interval,
                    lite=stream_lite,
                )
            elif SDK_AVAILABLE:
                self._handle_sdk_stream(conv_id, prompt, model, lite=stream_lite)
            else:
                self._send_json(
                    {"error": "当前未检测到正在运行的 Antigravity 桌面程序"},
                    HTTPStatus.SERVICE_UNAVAILABLE,
                )
            return

        self._send_json({"error": "not_found"}, HTTPStatus.NOT_FOUND)

    def _emit_sse(self, seq: int, payload: dict[str, Any]) -> bool:
        out = dict(payload)
        out["seq"] = seq
        line = f"id: {seq}\ndata: {json.dumps(out, ensure_ascii=False, separators=(',', ':'))}\n\n".encode("utf-8")
        return self._safe_write(line)

    def _emit_sse_ping(self) -> bool:
        return self._safe_write(b": ping\n\n")

    def _handle_ls_backed_stream(
        self,
        conv_id: str,
        prompt: str,
        model: str,
        permission_preset: str = "auto",
        client_message_id: str | None = None,
        last_event_id: int | None = None,
        resume_only: bool = False,
        attachments: list[dict[str, Any]] | None = None,
        coalesce_ms: int = 0,
        ping_interval: float = 8.0,
        lite: bool = False,
    ) -> None:
        """向指定 conv_id 的原会话发送用户消息（绝不新建对话），并支持幂等去重、Last-Event-ID 断线续传与手表省流合并"""
        self.close_connection = True
        try:
            self.connection.settimeout(None)
        except Exception:
            pass

        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("X-Accel-Buffering", "no")
        self.send_header("Connection", "close")
        self.end_headers()
        if not self._safe_write(b": connected\n\n"):
            return

        session, after_seq = RUN_MANAGER.acquire_or_start(
            conv_id=conv_id,
            prompt=prompt,
            model=model,
            permission_preset=permission_preset,
            client_message_id=client_message_id,
            last_event_id=last_event_id,
            resume_only=resume_only,
            attachments=attachments,
        )

        try:
            for item in session.iter_events(
                after_seq=after_seq,
                ping_interval=ping_interval,
                coalesce_ms=coalesce_ms,
            ):
                if item is None:
                    if not self._emit_sse_ping():
                        return
                    continue
                seq, payload = item
                out_payload = _apply_stream_lite_filter(payload) if lite else payload
                if not self._emit_sse(seq, out_payload):
                    return
            self._safe_write(b"data: [DONE]\n\n")
        except Exception:
            pass

    def _handle_sdk_stream(self, conv_id: str, prompt: str, model: str, lite: bool = False) -> None:
        self.close_connection = True
        cancel_event = threading.Event()
        with _CANCEL_LOCK:
            CANCEL_EVENTS[conv_id] = cancel_event

        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("X-Accel-Buffering", "no")
        self.send_header("Connection", "close")
        self.end_headers()

        STORE.append_message(
            conv_id,
            {
                "id": str(uuid.uuid4()),
                "role": "user",
                "content": prompt,
                "thinking": "",
                "isThinkingActive": False,
                "isStreaming": False,
                "toolCalls": [],
                "approvals": [],
                "artifacts": [],
                "createdAt": time.time(),
            },
        )

        seq = 0
        collected_thinking: list[str] = []
        collected_content: list[str] = []
        thinking_start: float | None = None

        async def run_agent() -> None:
            nonlocal seq, thinking_start
            config = LocalAgentConfig(capabilities=CapabilitiesConfig())
            async with Agent(config) as agent:
                response = await agent.chat(prompt)

                async def pump_thoughts() -> None:
                    nonlocal seq, thinking_start
                    if hasattr(response, "thoughts"):
                        async for thought in response.thoughts:
                            if cancel_event.is_set():
                                break
                            if thinking_start is None:
                                thinking_start = time.monotonic()
                            text = str(thought)
                            collected_thinking.append(text)
                            seq += 1
                            self._emit_sse(seq, {"type": "thought_delta", "delta": text})
                        if thinking_start is not None:
                            seq += 1
                            self._emit_sse(
                                seq,
                                {
                                    "type": "thought_done",
                                    "durationSeconds": round(time.monotonic() - thinking_start, 2),
                                },
                            )

                async def pump_tools() -> None:
                    nonlocal seq
                    if hasattr(response, "tool_calls"):
                        async for call in response.tool_calls:
                            if cancel_event.is_set():
                                break
                            seq += 1
                            self._emit_sse(
                                seq,
                                {
                                    "type": "tool_call_start",
                                    "toolId": getattr(call, "id", str(uuid.uuid4())),
                                    "toolName": getattr(call, "name", "工具"),
                                    "toolSummary": pretty_tool_category(getattr(call, "name", "工具")),
                                    "toolArgs": json.dumps(getattr(call, "args", {}), ensure_ascii=False),
                                },
                            )

                async def pump_tokens() -> None:
                    nonlocal seq
                    async for token in response:
                        if cancel_event.is_set():
                            break
                        text = str(token)
                        collected_content.append(text)
                        seq += 1
                        if not self._emit_sse(seq, {"type": "text_delta", "delta": text}):
                            cancel_event.set()
                            break

                await asyncio.gather(pump_thoughts(), pump_tools(), pump_tokens())

        try:
            asyncio.run(run_agent())
        except Exception as exc:
            seq += 1
            self._emit_sse(seq, {"type": "error", "error": str(exc)})
        finally:
            seq += 1
            try:
                self._emit_sse(seq, {"type": "done"})
                self.wfile.write(b"data: [DONE]\n\n")
                self.wfile.flush()
            except Exception:
                pass
            with _CANCEL_LOCK:
                if CANCEL_EVENTS.get(conv_id) is cancel_event:
                    CANCEL_EVENTS.pop(conv_id, None)
            STORE.append_message(
                conv_id,
                {
                    "id": str(uuid.uuid4()),
                    "role": "assistant",
                    "content": "".join(collected_content),
                    "thinking": "".join(collected_thinking),
                    "isThinkingActive": False,
                    "isStreaming": False,
                    "toolCalls": [],
                    "approvals": [],
                    "artifacts": [],
                    "createdAt": time.time(),
                    "modelLabel": model,
                },
            )


class ReusableThreadingHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def handle_error(self, request: Any, client_address: Any) -> None:
        _, exc, _ = sys.exc_info()
        if isinstance(exc, (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, TimeoutError, socket.timeout)):
            return
        super().handle_error(request, client_address)


class SleepInhibitor:
    """托管 macOS caffeinate -i -s -w，允许息屏与锁屏但阻止系统休眠以保持远程/公网转发不断线。"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._proc: subprocess.Popen[bytes] | None = None
        self._disabled = os.environ.get("BRIDGE_DISABLE_CAFFEINATE", "").strip().lower() in ("1", "true", "yes")
        self._bin = shutil.which("caffeinate") or ("/usr/bin/caffeinate" if os.path.exists("/usr/bin/caffeinate") else None)

    def start(self) -> bool:
        with self._lock:
            if self._disabled or not self._bin:
                return False
            if self._proc is not None and self._proc.poll() is None:
                return True
            try:
                # 仅防空闲/插电系统休眠，绝不传 -d / -u，确保可正常息屏与锁屏
                self._proc = subprocess.Popen(
                    [self._bin, "-i", "-s", "-w", str(os.getpid())],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                )
                return self._proc.poll() is None
            except Exception:
                self._proc = None
                return False

    def ensure_active(self) -> bool:
        if self.is_active():
            return True
        return self.start()

    def is_active(self) -> bool:
        with self._lock:
            return self._proc is not None and self._proc.poll() is None

    def stop(self) -> None:
        with self._lock:
            proc = self._proc
            self._proc = None
        if proc is not None and proc.poll() is None:
            try:
                proc.terminate()
                proc.wait(timeout=1.5)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass


SLEEP_INHIBITOR = SleepInhibitor()


def start_bonjour_advertisement(hostname: str, port: int, lan_ip: str, ts_ip: str | None) -> subprocess.Popen[bytes] | None:
    if os.environ.get("BRIDGE_DISABLE_BONJOUR", "").strip() in ("1", "true", "yes"):
        return None
    if not shutil.which("dns-sd"):
        return None
    txt = [f"version={LS_CLIENT.version or '2.38.0'}"]
    if lan_ip and lan_ip != "127.0.0.1":
        txt.append(f"lan={lan_ip}")
    if ts_ip:
        txt.append(f"ts={ts_ip}")
    return subprocess.Popen(
        ["dns-sd", "-R", hostname, "_antigravity._tcp", "local", str(port), *txt],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def main() -> None:
    hostname = socket.gethostname().removesuffix(".local")
    lan_ip = get_lan_ip()
    ts_ip = get_tailscale_ip()
    prevent_sleep_ok = SLEEP_INHIBITOR.start()
    bonjour = start_bonjour_advertisement(hostname, PORT, lan_ip, ts_ip)
    server = ReusableThreadingHTTPServer((HOST, PORT), BridgeHandler)

    cleanup_done = False

    def _cleanup() -> None:
        nonlocal cleanup_done
        if cleanup_done:
            return
        cleanup_done = True
        SLEEP_INHIBITOR.stop()
        if bonjour and bonjour.poll() is None:
            try:
                bonjour.terminate()
                bonjour.wait(timeout=1.5)
            except Exception:
                try:
                    bonjour.kill()
                except Exception:
                    pass

    atexit.register(_cleanup)

    shutdown_requested = False

    def _shutdown_watcher() -> None:
        while not shutdown_requested:
            time.sleep(0.2)
        try:
            server.shutdown()
        except Exception:
            pass

    threading.Thread(target=_shutdown_watcher, name="ShutdownWatcher", daemon=True).start()

    def _handle_sig(signum: int, frame: Any) -> None:
        nonlocal shutdown_requested
        # 绝不在信号处理函数中获取任何锁或调用 SLEEP_INHIBITOR.stop()，交由主循环退出清理
        shutdown_requested = True

    signal.signal(signal.SIGTERM, _handle_sig)
    signal.signal(signal.SIGINT, _handle_sig)

    online, ls_h, ls_p, _, ls_v = LS_CLIENT.discover(force=True)
    funnel_url = get_tailscale_funnel_url(PORT)
    print("=" * 60)
    print("GravityRemote Mac 伴侣服务已启动")
    print(f"主机名称: {hostname}")
    print(f"本机控制台: http://127.0.0.1:{PORT}")
    print(f"局域网地址: http://{lan_ip}:{PORT}")
    if funnel_url:
        print(f"外网地址: {funnel_url}")
    print(f"访问令牌: {get_current_token()}")
    print(f"反重力客户端: {f'已连接 (v{ls_v})' if online else '未检测到运行（将在启动后自动接入）'}")
    print(f"防休眠守护: {'已启用（息屏锁屏不断连）' if prevent_sleep_ok else '未启用'}")
    print("=" * 60)
    sys.stdout.flush()

    try:
        server.serve_forever(poll_interval=0.25)
    except (KeyboardInterrupt, SystemExit):
        pass
    finally:
        shutdown_requested = True
        server.server_close()
        _cleanup()


if __name__ == "__main__":
    main()
