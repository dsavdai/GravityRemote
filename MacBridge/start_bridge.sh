#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export BRIDGE_PORT="${BRIDGE_PORT:-8765}"
export BRIDGE_DATA_DIR="${BRIDGE_DATA_DIR:-${HOME}/.gravityremote}"

PYTHON_BIN="${BRIDGE_PYTHON_BIN:-}"
if [[ -z "${PYTHON_BIN}" ]]; then
  for cand in "/opt/homebrew/bin/python3" "/usr/local/bin/python3" "$(command -v python3 2>/dev/null || true)"; do
    [[ -n "$cand" && "$cand" != "/usr/bin/python3" && -x "$cand" ]] && PYTHON_BIN="$cand" && break
  done
  if [[ -z "${PYTHON_BIN}" ]] && xcode-select -p >/dev/null 2>&1 && [[ -x "/usr/bin/python3" ]]; then
    PYTHON_BIN="/usr/bin/python3"
  fi
fi

if [[ -z "${PYTHON_BIN}" ]]; then
  echo "未检测到可用 Python 3，请先执行 xcode-select --install 或安装 Python 3。" >&2
  exit 1
fi

echo "正在启动 GravityRemote Mac 伴侣服务（端口: ${BRIDGE_PORT}）..."
echo "启动完成后可访问本机控制台: http://127.0.0.1:${BRIDGE_PORT}"
exec "${PYTHON_BIN}" "${SCRIPT_DIR}/antigravity_bridge.py"
