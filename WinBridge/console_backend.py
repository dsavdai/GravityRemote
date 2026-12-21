#!/usr/bin/env python3
"""
GravityRemote Windows 端本地控制台后端模块：
- 严格限定仅本机 loopback（127.0.0.1 / ::1）且无外部代理头访问
- 提供反重力连接状态、局域网配对码与离线矢量二维码（ISO 18004 QR SVG）
- 提供 Tailscale 状态探测、安全防冲突一键开启 Funnel、自定义外网地址管理
- 提供开机常驻自启（Windows 登录启动）控制与 GitHub Releases 自动检查更新
"""

from __future__ import annotations

if __package__:
    from . import windows_runtime as win
else:
    import windows_runtime as win
import winreg
import json
import os
import re
import secrets
import shutil
import socket
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http import HTTPStatus
from pathlib import Path
from typing import Any, Callable

WEB_DIR = Path(__file__).resolve().parent / "web"
RELEASE_CONFIG_FILE = Path(__file__).resolve().parent / "release_config.json"
INSTALL_SCRIPT = Path(__file__).resolve().parent / "install_service.ps1"
SERVICE_NAME = "GravityRemoteBridge"
TAILSCALE_DOWNLOAD_URL = "https://tailscale.com/download/windows"
TAILSCALE_FUNNEL_PORTS = (443, 8443, 10000)

_UPDATE_CACHE_LOCK = threading.Lock()
_UPDATE_CACHE: dict[str, Any] = {"ts": 0.0, "result": None}
_UPDATE_CACHE_TTL = 300.0


def load_release_config() -> dict[str, str]:
    cfg = {
        "appName": "GravityRemote",
        "version": "1.0.0",
        "githubRepo": "miracle09140327/GravityRemote",
    }
    try:
        if RELEASE_CONFIG_FILE.is_file():
            raw = json.loads(RELEASE_CONFIG_FILE.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                for k in ("appName", "version", "githubRepo"):
                    v = str(raw.get(k) or "").strip()
                    if v:
                        cfg[k] = v
    except Exception:
        pass
    env_repo = os.environ.get("GRAVITY_GITHUB_REPO", "").strip()
    if env_repo:
        cfg["githubRepo"] = env_repo
    env_ver = os.environ.get("GRAVITY_APP_VERSION", "").strip()
    if env_ver:
        cfg["version"] = env_ver
    return cfg


def is_local_console_request(client_ip: str, headers: Any) -> bool:
    """严防通过 Tailscale Funnel / 局域网 / 反代越权访问本机管理控制台。"""
    ip = str(client_ip or "").strip()
    if ip not in ("127.0.0.1", "::1"):
        return False
    if hasattr(headers, "get_all") and any(len(headers.get_all(k, [])) > 1 for k in ("Host", "Origin")):
        return False
    host = headers.get("Host", "").lower()
    if not re.fullmatch(r"(127\.0\.0\.1|\[::1\]|localhost)(:\d{1,5})?", host):
        return False
    if headers.get("Origin", "http://" + host).lower() != "http://" + host:
        return False
    if headers.get("Sec-Fetch-Site") in ("cross-site", "same-site"):
        return False
    # Reject proxy-specific extensions even if their value is empty.
    for key in headers:
        key = key.lower().replace("_", "-")
        if key in ("x-gravityremote-tray", "x-requested-with"):
            continue
        if key.startswith(("x-", "forwarded", "tailscale-", "cf-", "proxy-", "fastly-",
                           "fly-", "cdn-", "true-client-", "client-ip", "via", "cloudfront-")):
            return False
    return True


# ---------------------------------------------------------------------------
# 零第三方依赖 ISO 18004 QR Code（Byte Mode, ECC Level L, Version 1..15）
# ---------------------------------------------------------------------------

_GF_EXP = [0] * 512
_GF_LOG = [0] * 256
_x = 1
for _i in range(255):
    _GF_EXP[_i] = _x
    _GF_LOG[_x] = _i
    _x <<= 1
    if _x & 0x100:
        _x ^= 0x11D
for _i in range(255, 512):
    _GF_EXP[_i] = _GF_EXP[_i - 255]


def _gf_mul(a: int, b: int) -> int:
    if a == 0 or b == 0:
        return 0
    return _GF_EXP[_GF_LOG[a] + _GF_LOG[b]]


def _rs_generator_poly(deg: int) -> list[int]:
    poly = [1]
    for i in range(deg):
        nxt = [0] * (len(poly) + 1)
        factor = _GF_EXP[i]
        for j, coef in enumerate(poly):
            nxt[j] ^= coef
            nxt[j + 1] ^= _gf_mul(coef, factor)
        poly = nxt
    return poly


def _rs_encode(data: list[int], ec_len: int) -> list[int]:
    gen = _rs_generator_poly(ec_len)
    rem = list(data) + [0] * ec_len
    for i in range(len(data)):
        coef = rem[i]
        if coef != 0:
            for j in range(len(gen)):
                rem[i + j] ^= _gf_mul(gen[j], coef)
    return rem[len(data) :]


# Version 1..15 ECC Level L: (total_data_cw, ec_cw_per_block, g1_blocks, g1_data_cw, g2_blocks, g2_data_cw)
_QR_L_SPEC: dict[int, tuple[int, int, int, int, int, int]] = {
    1: (19, 7, 1, 19, 0, 0),
    2: (34, 10, 1, 34, 0, 0),
    3: (55, 15, 1, 55, 0, 0),
    4: (80, 20, 1, 80, 0, 0),
    5: (108, 26, 1, 108, 0, 0),
    6: (136, 18, 2, 68, 0, 0),
    7: (156, 20, 2, 78, 0, 0),
    8: (194, 24, 2, 97, 0, 0),
    9: (232, 30, 2, 116, 0, 0),
    10: (274, 18, 2, 68, 2, 69),
    11: (324, 20, 4, 81, 0, 0),
    12: (370, 24, 2, 92, 2, 93),
    13: (428, 26, 4, 107, 0, 0),
    14: (461, 30, 3, 115, 1, 116),
    15: (523, 22, 5, 87, 1, 88),
}

_QR_ALIGN_POS: dict[int, list[int]] = {
    1: [],
    2: [6, 18],
    3: [6, 22],
    4: [6, 26],
    5: [6, 30],
    6: [6, 34],
    7: [6, 22, 38],
    8: [6, 24, 42],
    9: [6, 26, 46],
    10: [6, 28, 50],
    11: [6, 30, 54],
    12: [6, 32, 58],
    13: [6, 34, 62],
    14: [6, 26, 46, 66],
    15: [6, 26, 48, 70],
}


def _bch_format_bits(ec_bits: int, mask_id: int) -> int:
    data = (ec_bits << 3) | mask_id
    rem = data << 10
    for shift in range(4, -1, -1):
        if (rem >> (shift + 10)) & 1:
            rem ^= 0x537 << shift
    return ((data << 10) | rem) ^ 0x5412


def _bch_version_bits(ver: int) -> int:
    rem = ver << 12
    for shift in range(5, -1, -1):
        if (rem >> (shift + 12)) & 1:
            rem ^= 0x1F25 << shift
    return (ver << 12) | rem


def _build_qr_matrix(text: str) -> list[list[bool]]:
    payload = text.encode("utf-8")
    ver = 0
    for v in range(1, 16):
        total_data_cw = _QR_L_SPEC[v][0]
        count_bits = 8 if v <= 9 else 16
        cap_bytes = (total_data_cw * 8 - 4 - count_bits) // 8
        if len(payload) <= cap_bytes:
            ver = v
            break
    if ver == 0:
        raise ValueError("Pairing link exceeds QR v15 capacity")

    total_data_cw, ec_len, g1_blk, g1_cw, g2_blk, g2_cw = _QR_L_SPEC[ver]
    count_bits = 8 if ver <= 9 else 16

    bits: list[int] = []

    def push_bits(val: int, width: int) -> None:
        for shift in range(width - 1, -1, -1):
            bits.append((val >> shift) & 1)

    push_bits(0b0100, 4)  # Byte mode
    push_bits(len(payload), count_bits)
    for b in payload:
        push_bits(b, 8)

    max_bits = total_data_cw * 8
    term_len = min(4, max_bits - len(bits))
    push_bits(0, term_len)
    while len(bits) % 8 != 0:
        bits.append(0)

    data_cw: list[int] = []
    for i in range(0, len(bits), 8):
        v_byte = 0
        for j in range(8):
            v_byte = (v_byte << 1) | bits[i + j]
        data_cw.append(v_byte)

    pad_bytes = (0xEC, 0x11)
    p_idx = 0
    while len(data_cw) < total_data_cw:
        data_cw.append(pad_bytes[p_idx & 1])
        p_idx += 1

    # Split into RS blocks & interleave
    data_blocks: list[list[int]] = []
    ec_blocks: list[list[int]] = []
    offset = 0
    for _ in range(g1_blk):
        blk = data_cw[offset : offset + g1_cw]
        offset += g1_cw
        data_blocks.append(blk)
        ec_blocks.append(_rs_encode(blk, ec_len))
    for _ in range(g2_blk):
        blk = data_cw[offset : offset + g2_cw]
        offset += g2_cw
        data_blocks.append(blk)
        ec_blocks.append(_rs_encode(blk, ec_len))

    final_cw: list[int] = []
    max_data_len = max(len(b) for b in data_blocks)
    for i in range(max_data_len):
        for b in data_blocks:
            if i < len(b):
                final_cw.append(b[i])
    for i in range(ec_len):
        for eb in ec_blocks:
            final_cw.append(eb[i])

    size = ver * 4 + 17
    modules: list[list[bool]] = [[False] * size for _ in range(size)]
    is_func: list[list[bool]] = [[False] * size for _ in range(size)]

    def set_func(r: int, c: int, dark: bool) -> None:
        if 0 <= r < size and 0 <= c < size:
            modules[r][c] = dark
            is_func[r][c] = True

    # Finder patterns + separators
    for fr, fc in ((0, 0), (0, size - 7), (size - 7, 0)):
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = fr + dr, fc + dc
                if 0 <= r < size and 0 <= c < size:
                    in_outer = 0 <= dr <= 6 and 0 <= dc <= 6
                    on_border = dr in (0, 6) or dc in (0, 6)
                    in_center = 2 <= dr <= 4 and 2 <= dc <= 4
                    set_func(r, c, in_outer and (on_border or in_center))

    # Timing patterns
    for i in range(8, size - 8):
        dark = (i % 2 == 0)
        set_func(6, i, dark)
        set_func(i, 6, dark)

    # Alignment patterns (skip only the 3 corners overlapping finder patterns)
    pos = _QR_ALIGN_POS[ver]
    for r0 in pos:
        for c0 in pos:
            if (r0 == pos[0] and c0 == pos[0]) or (r0 == pos[0] and c0 == pos[-1]) or (r0 == pos[-1] and c0 == pos[0]):
                continue
            for dr in range(-2, 3):
                for dc in range(-2, 3):
                    d = max(abs(dr), abs(dc))
                    set_func(r0 + dr, c0 + dc, d != 1)

    # Reserve format info + dark module
    for i in range(9):
        if i != 6:
            set_func(8, i, False)
            set_func(i, 8, False)
    for i in range(8):
        set_func(8, size - 1 - i, False)
        set_func(size - 1 - i, 8, False)
    set_func(size - 8, 8, True)

    # Version info (>= 7)
    if ver >= 7:
        vbits = _bch_version_bits(ver)
        for i in range(18):
            bit = bool((vbits >> i) & 1)
            a = size - 11 + (i % 3)
            b = i // 3
            set_func(a, b, bit)
            set_func(b, a, bit)

    # Place data bits
    all_bits: list[bool] = []
    for cw in final_cw:
        for shift in range(7, -1, -1):
            all_bits.append(bool((cw >> shift) & 1))

    bit_idx = 0
    upward = True
    col = size - 1
    while col > 0:
        if col == 6:
            col -= 1
        rows = range(size - 1, -1, -1) if upward else range(size)
        for r in rows:
            for dc in (0, -1):
                c = col + dc
                if not is_func[r][c]:
                    modules[r][c] = all_bits[bit_idx] if bit_idx < len(all_bits) else False
                    bit_idx += 1
        upward = not upward
        col -= 2

    def mask_cond(mid: int, r: int, c: int) -> bool:
        if mid == 0:
            return (r + c) % 2 == 0
        if mid == 1:
            return r % 2 == 0
        if mid == 2:
            return c % 3 == 0
        if mid == 3:
            return (r + c) % 3 == 0
        if mid == 4:
            return ((r // 2) + (c // 3)) % 2 == 0
        if mid == 5:
            return ((r * c) % 2) + ((r * c) % 3) == 0
        if mid == 6:
            return (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
        return (((r + c) % 2) + ((r * c) % 3)) % 2 == 0

    def apply_format(mat: list[list[bool]], mid: int) -> None:
        # ECC level L format indicator = 01
        fb = _bch_format_bits(0b01, mid)
        for i in range(6):
            mat[8][i] = bool((fb >> (14 - i)) & 1)
        mat[8][7] = bool((fb >> 8) & 1)
        mat[8][8] = bool((fb >> 7) & 1)
        mat[7][8] = bool((fb >> 6) & 1)
        for i in range(6):
            mat[5 - i][8] = bool((fb >> (5 - i)) & 1)
        for i in range(8):
            mat[8][size - 1 - i] = bool((fb >> i) & 1)
        for i in range(7):
            mat[size - 1 - i][8] = bool((fb >> (14 - i)) & 1)
        mat[size - 8][8] = True

    def penalty_score(mat: list[list[bool]]) -> int:
        score = 0
        for r in range(size):
            run = 1
            for c in range(1, size):
                if mat[r][c] == mat[r][c - 1]:
                    run += 1
                else:
                    if run >= 5:
                        score += run - 2
                    run = 1
            if run >= 5:
                score += run - 2
        for c in range(size):
            run = 1
            for r in range(1, size):
                if mat[r][c] == mat[r - 1][c]:
                    run += 1
                else:
                    if run >= 5:
                        score += run - 2
                    run = 1
            if run >= 5:
                score += run - 2
        for r in range(size - 1):
            for c in range(size - 1):
                v = mat[r][c]
                if v == mat[r][c + 1] == mat[r + 1][c] == mat[r + 1][c + 1]:
                    score += 3
        dark_cnt = sum(1 for r in range(size) for c in range(size) if mat[r][c])
        k = abs(dark_cnt * 20 - size * size * 10) // (size * size)
        score += k * 10
        return score

    best_score = 10**9
    best_mat = modules
    for mid in range(8):
        cand = [row[:] for row in modules]
        for r in range(size):
            for c in range(size):
                if not is_func[r][c] and mask_cond(mid, r, c):
                    cand[r][c] = not cand[r][c]
        apply_format(cand, mid)
        sc = penalty_score(cand)
        if sc < best_score:
            best_score = sc
            best_mat = cand
    return best_mat


_QR_SVG_CACHE_LOCK = threading.Lock()
_QR_SVG_CACHE: dict[str, str] = {}


def generate_qr_svg(text: str) -> str:
    with _QR_SVG_CACHE_LOCK:
        hit = _QR_SVG_CACHE.get(text)
        if hit is not None:
            return hit
    mat = _build_qr_matrix(text)
    n = len(mat)
    quiet = 4
    total = n + quiet * 2
    parts = [
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total} {total}" shape-rendering="crispEdges">',
        f'<rect width="{total}" height="{total}" fill="#FFFFFF"/>',
        '<path fill="#0E1116" d="',
    ]
    d_cmds: list[str] = []
    for r in range(n):
        row = mat[r]
        c = 0
        while c < n:
            if row[c]:
                start = c
                while c < n and row[c]:
                    c += 1
                run_w = c - start
                d_cmds.append(f"M{start + quiet},{r + quiet}h{run_w}v1h-{run_w}z")
            else:
                c += 1
    parts.append("".join(d_cmds))
    parts.append('"/></svg>')
    svg = "".join(parts)
    with _QR_SVG_CACHE_LOCK:
        if len(_QR_SVG_CACHE) > 16:
            _QR_SVG_CACHE.clear()
        _QR_SVG_CACHE[text] = svg
    return svg


# ---------------------------------------------------------------------------
# Tailscale / Windows 登录启动 / Antigravity / GitHub 更新探测与操作
# ---------------------------------------------------------------------------


def find_app(folder, exe):
    for base in win.PROGRAM_DIRS:
        app = base / folder / exe
        if app.is_file():
            return str(app)
    return shutil.which(exe)


def _find_tailscale_bin():
    return find_app("Tailscale", "tailscale.exe")


def antigravity_app():
    return find_app("antigravity", "Antigravity.exe")


_status_lock = threading.Lock()
_cached_apps = None
_cached_time = -1e9


def local_apps():
    global _cached_apps, _cached_time
    with _status_lock:
        if _cached_apps is None or time.monotonic() - _cached_time > 15:
            _cached_apps = win.proxy_info()
            _cached_time = time.monotonic()
        return _cached_apps


def _parse_funnel_status_json(ts_bin: str, target_port: int) -> tuple[str | None, list[dict[str, Any]]]:
    """返回 (指向当前端口的 funnel_url, 所有已占用的 funnel 端口列表)"""
    matched_url: str | None = None
    occupied: list[dict[str, Any]] = []
    try:
        raw = subprocess.check_output(
            [ts_bin, "funnel", "status", "--json"],
            stderr=subprocess.DEVNULL,
            encoding="utf-8", errors="replace", creationflags=win.HIDDEN,
            timeout=3.5,
        )
        data = json.loads(raw or "{}") or {}
    except Exception:
        return None, [{"httpsPort": p, "isCurrentService": False, "unknown": True} for p in TAILSCALE_FUNNEL_PORTS]

    allow_map = data.get("AllowFunnel") or {}
    web_map = data.get("Web") or {}
    suffixes = (f"127.0.0.1:{target_port}", f"localhost:{target_port}", f"0.0.0.0:{target_port}")

    for host_port, cfg in web_map.items():
        p_num = 443
        if ":" in host_port:
            try:
                p_num = int(host_port.rsplit(":", 1)[1])
            except ValueError:
                p_num = 443
        url = f"https://{host_port[:-4]}" if host_port.endswith(":443") else f"https://{host_port}"
        handlers = (cfg or {}).get("Handlers") or {}
        proxy_target = ""
        is_mine = False
        for h_cfg in handlers.values():
            proxy = str((h_cfg or {}).get("Proxy") or "").strip().rstrip("/")
            if proxy and not proxy_target:
                proxy_target = proxy
            if (allow_map.get(host_port) and len(handlers) == 1 and "/" in handlers
                    and proxy in {f"http://{sfx}" for sfx in suffixes}):
                is_mine = True
        occupied.append({"httpsPort": p_num, "url": url, "proxy": proxy_target, "isCurrentService": is_mine})
        if is_mine and matched_url is None:
            matched_url = url
    for port in TAILSCALE_FUNNEL_PORTS:
        if str(port) in (data.get("TCP") or {}) and not any(i["httpsPort"] == port for i in occupied):
            occupied.append({"httpsPort": port, "isCurrentService": False})
    return matched_url, occupied


def get_tailscale_overview(port: int, public_url_file: Path) -> dict[str, Any]:
    ts_bin = _find_tailscale_bin()
    installed = bool(ts_bin)
    app_exists = bool(find_app("Tailscale", "tailscale-ipn.exe"))
    running = False
    logged_in = False
    backend_state = "NotInstalled" if not installed else "Stopped"
    dns_name = ""
    tailscale_ip = ""

    if ts_bin:
        try:
            raw = subprocess.check_output([ts_bin, "status", "--json"], stderr=subprocess.DEVNULL, encoding="utf-8", errors="replace", creationflags=win.HIDDEN, timeout=3.5)
            st = json.loads(raw or "{}")
            backend_state = str(st.get("BackendState") or "Unknown")
            running = backend_state == "Running"
            self_node = st.get("Self") or {}
            dns_name = str(self_node.get("DNSName") or "").rstrip(".")
            ips = self_node.get("TailscaleIPs") or []
            for ip in ips:
                if isinstance(ip, str) and "." in ip:
                    tailscale_ip = ip
                    break
            logged_in = running and bool(dns_name or tailscale_ip)
        except Exception:
            backend_state = "Stopped"

    funnel_url: str | None = None
    occupied: list[dict[str, Any]] = []
    if ts_bin and logged_in:
        funnel_url, occupied = _parse_funnel_status_json(ts_bin, port)

    custom_url = ""
    if public_url_file.is_file():
        try:
            saved = public_url_file.read_text(encoding="utf-8").strip().rstrip("/")
            if saved and saved != funnel_url:
                custom_url = saved
        except Exception:
            pass

    custom_url = os.getenv("BRIDGE_PUBLIC_URL", "").strip().rstrip("/") or custom_url
    effective_public_url = custom_url or funnel_url or None
    enabled, apps = local_apps()
    occupied_ports = [item["httpsPort"] for item in occupied if not item["isCurrentService"]]
    available_ports = [p for p in TAILSCALE_FUNNEL_PORTS if p not in occupied_ports]

    if funnel_url and not custom_url:
        stage = "ready"
    elif custom_url:
        stage = "custom_ready"
    elif not installed:
        stage = "not_installed"
    elif not logged_in:
        stage = "need_login"
    else:
        stage = "need_funnel"

    return {
        "stage": stage,
        "installed": installed,
        "appExists": app_exists,
        "running": running,
        "loggedIn": logged_in,
        "backendState": backend_state,
        "dnsName": dns_name,
        "tailscaleIp": tailscale_ip,
        "funnelUrl": funnel_url,
        "customPublicUrl": custom_url or None,
        "effectivePublicUrl": effective_public_url,
        "occupiedPorts": occupied,
        "availableFunnelPorts": available_ports,
        "downloadUrl": TAILSCALE_DOWNLOAD_URL,
        "proxyDetected": enabled,
        "proxyApps": apps,
        "shadowrocketInstalled": "Shadowrocket" in apps,
    }


def enable_tailscale_funnel(port: int, public_url_file: Path, invalidate_cb: Callable[[], None] | None = None) -> tuple[bool, dict[str, Any]]:
    ts_bin = _find_tailscale_bin()
    if not ts_bin:
        return False, {"error": "not_installed", "message": "未检测到 Tailscale，请先安装 Tailscale 客户端。"}

    ov = get_tailscale_overview(port, public_url_file)
    if not ov["loggedIn"]:
        return False, {"error": "not_logged_in", "message": "Tailscale 尚未登录或未启动，请先在系统托盘打开并登录 Tailscale。"}

    if ov["funnelUrl"]:
        public_url_file.unlink(missing_ok=True)
        if invalidate_cb:
            invalidate_cb()
        return True, {"url": ov["funnelUrl"], "message": "外网转发已处于开启状态。"}

    if any(item.get("unknown") for item in ov["occupiedPorts"]):
        return False, {"message": "无法确认现有转发配置，已取消操作。"}
    try:
        listening = win.listening_ports()
    except (OSError, subprocess.SubprocessError):
        return False, {"message": "无法检查本机端口占用。"}
    avail = [p for p in ov["availableFunnelPorts"] if p not in listening]
    if not avail:
        return False, {
            "error": "ports_full",
            "message": "Tailscale Funnel 的 3 个可用公网端口（443 / 8443 / 10000）均已被本机其他服务占用。为避免覆盖原有服务，请先释放一个端口或使用自定义外网地址。",
            "occupiedPorts": ov["occupiedPorts"],
        }

    chosen_port = avail[0]
    cmd = [ts_bin, "funnel", "--bg", f"--https={chosen_port}", str(port)]
    try:
        proc = subprocess.run(cmd, capture_output=True, encoding="utf-8", errors="replace", creationflags=win.HIDDEN, timeout=14.0)
        combined = ((proc.stdout or "") + "\n" + (proc.stderr or "")).strip()
    except subprocess.TimeoutExpired as timeout:
        output = (timeout.stdout or b"") + (timeout.stderr or b"")
        approval = re.search(r"https://login\.tailscale\.com/\S+", output.decode("utf-8", "ignore"))
        if approval:
            return False, {"error": "funnel_approval_required", "approvalUrl": approval.group(0)}
        return False, {
            "error": "timeout",
            "message": "开启外网转发超时，请检查代理软件（如 Clash Verge 或 v2rayN）是否阻塞了 Tailscale 连接，或前往 Tailscale 控制台确认已开启 Funnel 权限。",
        }
    except Exception as exc:
        return False, {"error": "exec_failed", "message": f"执行 Tailscale 命令失败：{exc}"}

    auth_match = re.search(r"https://login\.tailscale\.com/\S+", combined)
    if auth_match:
        auth_url = auth_match.group(0).rstrip(".,;)")
        return False, {
            "error": "funnel_approval_required",
            "approvalUrl": auth_url,
            "message": "首次开启需要在 Tailscale 网页后台点一次「Enable Funnel」，授权后回到这里点击「重新检测」即可。",
        }

    if proc.returncode != 0:
        return False, {
            "error": "command_failed",
            "message": combined or "开启外网转发失败，请检查 Tailscale 状态后重试。",
        }

    new_url, _ = _parse_funnel_status_json(ts_bin, port)
    if not new_url:
        return False, {"message": "未能确认外网转发已生效，请重新检测。"}
    public_url_file.unlink(missing_ok=True)
    if invalidate_cb:
        invalidate_cb()

    return True, {
        "url": new_url,
        "httpsPort": chosen_port,
        "message": f"外网转发已通过公网端口 {chosen_port} 开启。",
    }


def disable_tailscale_funnel(port: int, public_url_file: Path, invalidate_cb: Callable[[], None] | None = None) -> tuple[bool, dict[str, Any]]:
    ts_bin = _find_tailscale_bin()
    if not ts_bin:
        return False, {"error": "not_installed", "message": "未检测到 Tailscale。"}
    _, occupied = _parse_funnel_status_json(ts_bin, port)
    mine = [item for item in occupied if item["isCurrentService"]]
    if any(item.get("unknown") for item in occupied):
        return False, {"message": "无法读取 Funnel 配置。"}
    if not mine:
        return True, {"message": "当前服务未开启 Tailscale 外网转发。"}
    for item in mine:
        hp = item["httpsPort"]
        try:
            subprocess.run([ts_bin, "funnel", f"--https={hp}", "off"], capture_output=True,
                           creationflags=win.HIDDEN, timeout=10.0, check=True)
        except (OSError, subprocess.SubprocessError):
            return False, {"message": f"关闭端口 {hp} 的转发失败，请检查 Tailscale。"}
    try:
        if public_url_file.exists():
            saved = public_url_file.read_text(encoding="utf-8").strip()
            if any(saved == it["url"] for it in mine):
                public_url_file.unlink(missing_ok=True)
    except Exception:
        pass
    if invalidate_cb:
        invalidate_cb()
    return True, {"message": "已关闭当前服务的外网转发（不影响电脑上其他端口的转发）。"}


def get_launch_agent_status():
    mode = None
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Run") as key:
            if winreg.QueryValueEx(key, SERVICE_NAME)[0]:
                mode = "Run"
    except OSError:
        pass
    if not mode:
        try:
            xml = subprocess.check_output([str(win.SYSTEM / "schtasks.exe"), "/Query", "/TN", SERVICE_NAME, "/XML"],
                                          stderr=subprocess.DEVNULL, creationflags=win.HIDDEN, timeout=3)
            if b"<Enabled>false</Enabled>" not in xml.replace(b"\0", b""):
                mode = "ScheduledTask"
        except (OSError, subprocess.SubprocessError):
            pass
    return {"installed": bool(mode), "loaded": bool(mode), "label": SERVICE_NAME, "mode": mode}


def manage_launch_agent(action: str, port: int) -> tuple[bool, dict[str, Any]]:
    if action not in ("install", "uninstall"):
        return False, {"error": "invalid_action", "message": "不支持的操作类型。"}
    if not INSTALL_SCRIPT.is_file():
        return False, {"error": "missing_script", "message": "未找到服务安装脚本。"}
    env = dict(os.environ)
    env["BRIDGE_PORT"] = str(port)
    env.setdefault("BRIDGE_DATA_DIR", str(Path.home() / ".gravityremote"))
    try:
        proc = subprocess.run(
            [*win.PS, "-File", str(INSTALL_SCRIPT), action],
            capture_output=True,
            encoding="utf-8", errors="replace", creationflags=win.HIDDEN,
            timeout=15.0,
            env=env,
        )
        out = ((proc.stdout or "") + "\n" + (proc.stderr or "")).strip()
        if proc.returncode != 0:
            return False, {"error": "script_failed", "message": out or "操作后台服务失败。"}
        return True, {"message": "已开启 Windows 登录自启。" if action == "install" else "已关闭开机自启服务。", "detail": out}
    except Exception as exc:
        return False, {"error": "exec_failed", "message": f"执行失败：{exc}"}


def _parse_semver(tag: str) -> tuple[int, ...]:
    cleaned = str(tag or "").strip().lstrip("vV")
    nums = re.findall(r"\d+", cleaned)
    return tuple(int(n) for n in nums[:4]) if nums else (0,)


def _is_newer_version(latest: str, current: str) -> bool:
    a = _parse_semver(latest)
    b = _parse_semver(current)
    max_len = max(len(a), len(b))
    a_pad = a + (0,) * (max_len - len(a))
    b_pad = b + (0,) * (max_len - len(b))
    return a_pad > b_pad


def check_github_update(force: bool = False) -> dict[str, Any]:
    cfg = load_release_config()
    current_ver = cfg["version"]
    repo = cfg["githubRepo"]
    releases_page = f"https://github.com/{repo}/releases"

    now = time.monotonic()
    with _UPDATE_CACHE_LOCK:
        cached = _UPDATE_CACHE.get("result")
        if not force and cached is not None and (now - float(_UPDATE_CACHE.get("ts") or 0.0)) < _UPDATE_CACHE_TTL:
            return dict(cached)

    api_url = f"https://api.github.com/repos/{repo}/releases/latest"
    req = urllib.request.Request(
        api_url,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": f"GravityRemote/{current_ver}",
        },
    )

    proxy_url = win.system_proxy()
    openers: list[urllib.request.OpenerDirector] = []
    if proxy_url:
        openers.append(urllib.request.build_opener(urllib.request.ProxyHandler({"https": proxy_url, "http": proxy_url})))
    openers.append(urllib.request.build_opener(urllib.request.ProxyHandler({})))

    last_err = ""
    http_status = 0
    payload: dict[str, Any] | None = None

    for opener in openers:
        try:
            with opener.open(req, timeout=6.0) as resp:
                http_status = getattr(resp, "status", 200)
                payload = json.loads(resp.read(512 * 1024).decode("utf-8", errors="ignore"))
                break
        except urllib.error.HTTPError as exc:
            http_status = exc.code
            last_err = f"HTTP {exc.code}"
            if exc.code == 404:
                break
        except Exception as exc:
            last_err = str(exc)

    if payload is None and http_status in (403, 429):
        # 匿名访问 GitHub API 触发代理出口限流时，自动无感降级读取公开 releases/latest 重定向标签
        class _NoRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, req, fp, code, msg, headers, newurl):
                return None

        web_url = f"https://github.com/{repo}/releases/latest"
        for use_proxy in ([proxy_url, None] if proxy_url else [None]):
            try:
                handlers: list[Any] = [_NoRedirect()]
                handlers.append(urllib.request.ProxyHandler({"https": use_proxy, "http": use_proxy} if use_proxy else {}))
                op = urllib.request.build_opener(*handlers)
                wreq = urllib.request.Request(web_url, headers={"User-Agent": f"GravityRemote/{current_ver}"})
                try:
                    op.open(wreq, timeout=6.0)
                    http_status = 404
                    break
                except urllib.error.HTTPError as exc:
                    loc = str(exc.headers.get("Location") or "")
                    if exc.code in (301, 302, 303, 307, 308) and "/releases/tag/" in loc:
                        tag = urllib.parse.unquote(loc.split("/releases/tag/", 1)[1].split("?", 1)[0]).strip()
                        payload = {"tag_name": tag, "name": tag, "html_url": loc, "body": ""}
                        http_status = 200
                        break
                    if exc.code == 404:
                        http_status = 404
                        break
            except Exception:
                continue

    if isinstance(payload, dict) and payload.get("tag_name"):
        latest_tag = str(payload.get("tag_name") or "").strip()
        latest_ver = latest_tag.lstrip("vV")
        has_update = _is_newer_version(latest_ver, current_ver)
        body = str(payload.get("body") or "").strip()
        if len(body) > 480:
            body = body[:480].rstrip() + "…"
        result = {
            "status": "update_available" if has_update else "up_to_date",
            "hasUpdate": has_update,
            "currentVersion": current_ver,
            "latestVersion": latest_ver,
            "releaseName": str(payload.get("name") or latest_tag),
            "releaseUrl": str(payload.get("html_url") or releases_page),
            "releaseNotes": body,
            "publishedAt": str(payload.get("published_at") or ""),
            "repo": repo,
            "message": f"发现新版本 v{latest_ver}" if has_update else f"当前已是最新版本 v{current_ver}",
        }
    elif http_status == 404:
        result = {
            "status": "no_release",
            "hasUpdate": False,
            "currentVersion": current_ver,
            "latestVersion": current_ver,
            "releaseUrl": releases_page,
            "releaseNotes": "",
            "repo": repo,
            "message": f"当前版本 v{current_ver}（GitHub 尚未发布更高公开版本）",
        }
    else:
        result = {
            "status": "error",
            "hasUpdate": False,
            "currentVersion": current_ver,
            "latestVersion": None,
            "releaseUrl": releases_page,
            "releaseNotes": "",
            "repo": repo,
            "message": f"暂时无法连接到 GitHub 检查更新（{last_err or '网络超时'}），请确认网络后重试。",
        }

    with _UPDATE_CACHE_LOCK:
        _UPDATE_CACHE["ts"] = time.monotonic()
        _UPDATE_CACHE["result"] = dict(result)
    return result


def build_pairing_code(hostname: str, lan_url: str | None, remote_url: str | None, token: str) -> str:
    params: list[tuple[str, str]] = [("name", hostname)]
    if lan_url:
        params.append(("lan", lan_url))
    if remote_url:
        params.append(("remote", remote_url))
    if token:
        params.append(("token", token))
    return "gravityremote://pair?" + urllib.parse.urlencode(params, quote_via=urllib.parse.quote)


def handle_console_get(
    handler: Any,
    path: str,
    qs: dict[str, list[str]],
    *,
    port: int,
    token_getter: Callable[[], str],
    lan_ip_getter: Callable[[], str],
    studio: Any,
    ls_client: Any,
    sleep_inhibitor: Any,
    public_url_file: Path,
) -> bool:
    """处理本机桌面控制台静态资源与管理 GET 接口。返回 True 表示已处理。"""
    is_console_route = path in ("/", "/console", "/index.html", "/app.css", "/app.js") or path.startswith("/assets/") or path.startswith("/local/api/")
    if not is_console_route:
        return False

    if not is_local_console_request(handler.client_address[0], handler.headers):
        handler._send_json({"error": "forbidden"}, HTTPStatus.FORBIDDEN)
        return True

    if path == "/local/api/status":
        hostname = socket.gethostname().removesuffix(".local")
        lan_ip = lan_ip_getter()
        lan_url = f"http://{lan_ip}:{port}" if lan_ip and lan_ip != "127.0.0.1" else f"http://127.0.0.1:{port}"
        ts_ov = get_tailscale_overview(port, public_url_file)
        flags = studio.get_health_flags()
        tok = token_getter()
        pairing_code = build_pairing_code(hostname, lan_url, ts_ov["effectivePublicUrl"], tok)
        # Long custom tunnel URLs can exceed QR v15. Never truncate the token.
        qr_code = pairing_code if len(pairing_code) <= 520 else build_pairing_code(hostname, lan_url, None, tok)
        cfg = load_release_config()
        handler._send_json(
            {
                "appName": cfg["appName"],
                "version": cfg["version"],
                "githubRepo": cfg["githubRepo"],
                "hostname": hostname,
                "port": port,
                "bridgeOnline": True,
                "preventSleepActive": sleep_inhibitor.is_active(),
                "launchAgent": get_launch_agent_status(),
                "antigravity": {
                    "online": bool(flags.get("antigravityOnline")),
                    "appInstalled": bool(antigravity_app()),
                    "version": ls_client.version if flags.get("antigravityOnline") else None,
                    "runningConversations": int(flags.get("runningConversations") or 0),
                },
                "lan": {
                    "ip": lan_ip,
                    "url": lan_url,
                    "bonjourActive": handler.server.mdns.active,
                    "token": tok,
                    "pairingCode": pairing_code,
                    "qrSvg": generate_qr_svg(qr_code) if len(qr_code) <= 520 else "",
                },
                "remote": ts_ov,
                "showcaseActive": bool(os.environ.get("GRAVITY_SHOWCASE_IDS", "").strip()),
            }
        )
        return True

    if path == "/local/api/check-update":
        force = (qs.get("force") or ["0"])[0] in ("1", "true", "True")
        handler._send_json(check_github_update(force=force))
        return True

    # 静态前端资源
    rel = "index.html" if path in ("/", "/console", "/index.html") else path.lstrip("/")
    try:
        root = WEB_DIR.resolve()
        target = (root / rel).resolve()
        if not target.is_relative_to(root) or not target.is_file():
            handler._send_json({"error": "not_found"}, HTTPStatus.NOT_FOUND)
            return True
        data = target.read_bytes()
        ctype = "application/octet-stream"
        if target.suffix == ".html":
            ctype = "text/html; charset=utf-8"
        elif target.suffix == ".css":
            ctype = "text/css; charset=utf-8"
        elif target.suffix == ".js":
            ctype = "application/javascript; charset=utf-8"
        elif target.suffix == ".png":
            ctype = "image/png"
        elif target.suffix == ".svg":
            ctype = "image/svg+xml"
        handler.send_response(HTTPStatus.OK)
        handler.send_header("Content-Type", ctype)
        handler.send_header("Content-Length", str(len(data)))
        handler.send_header("Cache-Control", "no-store")
        handler.send_header("X-Frame-Options", "DENY")
        handler.end_headers()
        handler.wfile.write(data)
        handler.wfile.flush()
    except Exception:
        handler._send_json({"error": "read_failed"}, HTTPStatus.INTERNAL_SERVER_ERROR)
    return True


def handle_console_post(
    handler: Any,
    path: str,
    *,
    port: int,
    token_rotator: Callable[[], str],
    public_url_file: Path,
    invalidate_funnel_cb: Callable[[], None],
    ls_client: Any,
) -> bool:
    """处理本机桌面控制台管理 POST 接口。返回 True 表示已处理。"""
    if not path.startswith("/local/api/"):
        return False

    if not is_local_console_request(handler.client_address[0], handler.headers):
        handler._send_json({"error": "forbidden"}, HTTPStatus.FORBIDDEN)
        return True

    data, _, too_large = handler._read_json()
    if too_large:
        handler._send_payload_too_large()
        return True

    if path == "/local/api/shutdown":
        if handler.headers.get("X-GravityRemote-Tray") != "1":
            handler._send_json({"error": "forbidden"}, HTTPStatus.FORBIDDEN)
        else:
            handler._send_json({"ok": True})
            handler.close_connection = True
            threading.Thread(target=handler.server.shutdown, daemon=True).start()
        return True

    if path == "/local/api/open-antigravity":
        app = antigravity_app()
        if not app:
            handler._send_json({"ok": False, "message": "未在 Windows 上找到 Antigravity，请先安装桌面端。"}, HTTPStatus.NOT_FOUND)
            return True
        try:
            subprocess.Popen([app], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except OSError as exc:
            handler._send_json({"ok": False, "message": str(exc)}, HTTPStatus.INTERNAL_SERVER_ERROR)
            return True
        ls_client.invalidate()
        handler._send_json({"ok": True, "message": "正在启动 Antigravity 桌面端…"})
        return True

    if path == "/local/api/tailscale/open":
        app = find_app("Tailscale", "tailscale-ipn.exe")
        if not app:
            handler._send_json({"ok": False, "message": "尚未安装 Tailscale，请先点击下载安装。"}, HTTPStatus.NOT_FOUND)
            return True
        try:
            subprocess.Popen([app], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except OSError as exc:
            handler._send_json({"ok": False, "message": str(exc)}, HTTPStatus.INTERNAL_SERVER_ERROR)
            return True
        handler._send_json({"ok": True, "message": "已打开 Tailscale，请在系统托盘完成登录。"})
        return True

    if path == "/local/api/tailscale/enable-funnel":
        ok, payload = enable_tailscale_funnel(port, public_url_file, invalidate_cb=invalidate_funnel_cb)
        handler._send_json({"ok": ok, **payload}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
        return True

    if path == "/local/api/tailscale/disable-funnel":
        ok, payload = disable_tailscale_funnel(port, public_url_file, invalidate_cb=invalidate_funnel_cb)
        handler._send_json({"ok": ok, **payload}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
        return True

    if path == "/local/api/public-url":
        raw_url = str(data.get("url") or "").strip().rstrip("/")
        if not raw_url:
            try:
                public_url_file.unlink(missing_ok=True)
            except Exception:
                pass
            invalidate_funnel_cb()
            handler._send_json({"ok": True, "url": None, "message": "已清除自定义外网地址。"})
            return True
        if not (raw_url.startswith("https://") or raw_url.startswith("http://")):
            raw_url = "https://" + raw_url
        if not re.fullmatch(r"https?://[^/\s?#@]+(?:/[^\s?#]*)?", raw_url):
            handler._send_json({"ok": False, "message": "请填写有效的 HTTP 或 HTTPS 地址。"}, HTTPStatus.BAD_REQUEST)
            return True
        try:
            public_url_file.write_text(raw_url + "\n", encoding="utf-8")
            invalidate_funnel_cb()
            handler._send_json({"ok": True, "url": raw_url, "message": "已保存自定义外网地址，手机连上局域网后将自动同步。"})
        except Exception as exc:
            handler._send_json({"ok": False, "message": f"保存失败：{exc}"}, HTTPStatus.INTERNAL_SERVER_ERROR)
        return True

    if path == "/local/api/token/rotate":
        new_tok = token_rotator()
        handler._send_json({"ok": True, "token": new_tok, "message": "已生成新访问令牌，请用新配对码或新令牌更新已连接手机。"})
        return True

    if path == "/local/api/service/install":
        ok, payload = manage_launch_agent("install", port)
        handler._send_json({"ok": ok, **payload}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
        return True

    if path == "/local/api/service/uninstall":
        ok, payload = manage_launch_agent("uninstall", port)
        handler._send_json({"ok": ok, **payload}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
        return True

    if path == "/local/api/test-remote":
        target = str(data.get("url") or "").strip().rstrip("/")
        if not re.fullmatch(r"https?://[^/\s?#@]+(?:/[^\s?#]*)?", target):
            handler._send_json({"ok": False, "message": "请提供 HTTP 或 HTTPS 外网地址。"}, HTTPStatus.BAD_REQUEST)
            return True
        t0 = time.monotonic()
        try:
            req = urllib.request.Request(f"{target}/health", method="GET")
            # Test the tunnel itself, bypassing WinINET and environment proxies.
            opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
            with opener.open(req, timeout=7.0) as resp:
                ms = int((time.monotonic() - t0) * 1000)
                handler._send_json({"ok": True, "latencyMs": ms, "message": f"外网通道已畅通，响应延迟 {ms} 毫秒。"})
        except urllib.error.HTTPError as exc:
            ms = int((time.monotonic() - t0) * 1000)
            if exc.code == 401:
                handler._send_json({"ok": True, "latencyMs": ms, "message": f"外网通道已畅通（已开启令牌保护），延迟 {ms} 毫秒。"})
            else:
                handler._send_json({"ok": False, "message": f"外网地址返回 HTTP {exc.code}，请检查转发配置。"})
        except Exception as exc:
            handler._send_json({"ok": False, "message": f"外网通道暂未连通（{exc}），请检查 Tailscale 与代理软件设置。"})
        return True

    handler._send_json({"error": "not_found"}, HTTPStatus.NOT_FOUND)
    return True
