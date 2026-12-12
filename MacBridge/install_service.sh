#!/usr/bin/env bash
set -euo pipefail

LABEL="com.gravityremote.bridge"
PLIST_PATH="${HOME}/Library/LaunchAgents/${LABEL}.plist"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
BRIDGE_SCRIPT="${SCRIPT_DIR}/antigravity_bridge.py"
LOG_DIR="${BRIDGE_DATA_DIR:-${HOME}/.gravityremote}"
LOG_FILE="${LOG_DIR}/bridge.log"
PORT="${BRIDGE_PORT:-8765}"
UID_NUM="$(id -u)"

if [[ -n "${BRIDGE_WORKSPACE:-}" ]]; then
  WORKSPACE_DIR="${BRIDGE_WORKSPACE}"
elif [[ -f "${REPO_DIR}/setup.sh" ]]; then
  WORKSPACE_DIR="${REPO_DIR}"
else
  WORKSPACE_DIR="${HOME}"
fi

find_python3() {
  local cand
  for cand in \
    "/opt/homebrew/bin/python3" \
    "/usr/local/bin/python3" \
    /Library/Frameworks/Python.framework/Versions/*/bin/python3 \
    "$(command -v python3 2>/dev/null || true)"; do
    [[ -n "$cand" && "$cand" != "/usr/bin/python3" && -x "$cand" ]] || continue
    if "$cand" -c 'import http.server, json' >/dev/null 2>&1; then
      printf '%s\n' "$cand"
      return 0
    fi
  done
  if [[ -x "/usr/bin/python3" ]] && xcode-select -p >/dev/null 2>&1; then
    if /usr/bin/python3 -c 'import http.server, json' >/dev/null 2>&1; then
      printf '%s\n' "/usr/bin/python3"
      return 0
    fi
  fi
  return 1
}

PYTHON_BIN="${BRIDGE_PYTHON_BIN:-$(find_python3 || true)}"
if [[ -z "${PYTHON_BIN}" ]]; then
  echo "未检测到可用的 Python 3 运行环境，请先安装 Xcode Command Line Tools（xcode-select --install）或 Python 3。" >&2
  exit 1
fi

detect_funnel_url() {
  local ts_bin="/Applications/Tailscale.app/Contents/MacOS/Tailscale"
  if [[ ! -x "$ts_bin" ]]; then
    ts_bin="$(command -v tailscale || true)"
  fi
  if [[ -z "$ts_bin" ]]; then
    return 0
  fi
  "$ts_bin" funnel status --json 2>/dev/null | /usr/bin/python3 -c '
import json, sys
port = sys.argv[1]
try:
    data = json.load(sys.stdin)
except Exception:
    sys.exit(0)
allow = data.get("AllowFunnel") or {}
web = data.get("Web") or {}
suffixes = (f"127.0.0.1:{port}", f"localhost:{port}", f"0.0.0.0:{port}")
for hp, cfg in web.items():
    if not allow.get(hp):
        continue
    for h in (cfg.get("Handlers") or {}).values():
        proxy = str((h or {}).get("Proxy") or "").strip().rstrip("/")
        if any(proxy.endswith(s) for s in suffixes):
            print(f"https://{hp[:-4]}" if hp.endswith(":443") else f"https://{hp}")
            sys.exit(0)
' "$PORT" 2>/dev/null || true
}

cmd="${1:-install}"

case "$cmd" in
  install)
    mkdir -p "${HOME}/Library/LaunchAgents" "${LOG_DIR}"
    PUBLIC_URL="${BRIDGE_PUBLIC_URL:-$(detect_funnel_url)}"
    if [[ -n "${PUBLIC_URL}" ]]; then
      printf '%s\n' "${PUBLIC_URL}" > "${LOG_DIR}/public_url"
    fi
    PUBLIC_URL_ENV=""
    if [[ -n "${PUBLIC_URL}" ]]; then
      PUBLIC_URL_ENV="    <key>BRIDGE_PUBLIC_URL</key>
    <string>${PUBLIC_URL}</string>"
    fi
    cat > "${PLIST_PATH}" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key>
  <string>${LABEL}</string>
  <key>ProgramArguments</key>
  <array>
    <string>${PYTHON_BIN}</string>
    <string>${BRIDGE_SCRIPT}</string>
  </array>
  <key>WorkingDirectory</key>
  <string>${WORKSPACE_DIR}</string>
  <key>EnvironmentVariables</key>
  <dict>
    <key>PATH</key>
    <string>/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin</string>
    <key>BRIDGE_HOST</key>
    <string>0.0.0.0</string>
    <key>BRIDGE_PORT</key>
    <string>${PORT}</string>
    <key>BRIDGE_DATA_DIR</key>
    <string>${LOG_DIR}</string>
    <key>BRIDGE_WORKSPACE</key>
    <string>${WORKSPACE_DIR}</string>
${PUBLIC_URL_ENV}
    <key>PYTHONUNBUFFERED</key>
    <string>1</string>
  </dict>
  <key>RunAtLoad</key>
  <true/>
  <key>KeepAlive</key>
  <true/>
  <key>StandardOutPath</key>
  <string>${LOG_FILE}</string>
  <key>StandardErrorPath</key>
  <string>${LOG_FILE}</string>
</dict>
</plist>
EOF
    launchctl bootout "gui/${UID_NUM}/${LABEL}" 2>/dev/null || true
    sleep 1
    launchctl bootstrap "gui/${UID_NUM}" "${PLIST_PATH}"
    launchctl kickstart -k "gui/${UID_NUM}/${LABEL}"
    echo "GravityRemote 后台常驻服务已启动（端口 ${PORT}）"
    echo "本机控制台: http://127.0.0.1:${PORT}"
    echo "日志文件: ${LOG_FILE}"
    ;;
  uninstall)
    launchctl bootout "gui/${UID_NUM}/${LABEL}" 2>/dev/null || true
    rm -f "${PLIST_PATH}"
    echo "已卸载 GravityRemote 后台服务 ${LABEL}"
    ;;
  status)
    launchctl print "gui/${UID_NUM}/${LABEL}" | head -n 40 || echo "GravityRemote 后台服务未运行"
    ;;
  *)
    echo "用法: $0 {install|uninstall|status}"
    exit 1
    ;;
esac
