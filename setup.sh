#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BRIDGE_DIR="${REPO_DIR}/MacBridge"
PORT="${BRIDGE_PORT:-8765}"
DATA_DIR="${BRIDGE_DATA_DIR:-${HOME}/.gravityremote}"

echo ""
echo "=============================================="
echo "  GravityRemote — Mac 一键安装与配置向导"
echo "=============================================="
echo ""

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "当前仅支持在 macOS 上运行电脑端服务。"
  exit 1
fi

has_usable_python3() {
  local cand
  for cand in "/opt/homebrew/bin/python3" "/usr/local/bin/python3" "$(command -v python3 2>/dev/null || true)"; do
    [[ -n "$cand" && "$cand" != "/usr/bin/python3" && -x "$cand" ]] && return 0
  done
  if [[ -x "/usr/bin/python3" ]] && xcode-select -p >/dev/null 2>&1; then
    return 0
  fi
  return 1
}

if ! has_usable_python3; then
  echo "未检测到可用的 Python 3，请先安装 Xcode Command Line Tools：xcode-select --install"
  exit 1
fi

echo "1/3 正在检查本机反重力（Antigravity）客户端..."
if [[ -d "/Applications/Antigravity.app" ]]; then
  echo "    已检测到 Antigravity.app"
else
  echo "    提示：未在 /Applications 找到 Antigravity.app，请先安装并登录桌面端。"
fi

echo ""
echo "2/3 正在安装开机自启与息屏防休眠后台服务（端口 ${PORT}）..."
BRIDGE_PORT="${PORT}" BRIDGE_DATA_DIR="${DATA_DIR}" bash "${BRIDGE_DIR}/install_service.sh" install

# 等待本地控制台就绪
for _ in $(seq 1 20); do
  if curl -s -m 1 "http://127.0.0.1:${PORT}/local/api/status" >/dev/null 2>&1; then
    break
  fi
  sleep 0.4
done

echo ""
echo "3/3 检查外网远程转发环境（Tailscale）..."
TS_BIN="/Applications/Tailscale.app/Contents/MacOS/Tailscale"
[[ ! -x "$TS_BIN" ]] && TS_BIN="$(command -v tailscale || true)"

if [[ -n "$TS_BIN" ]]; then
  echo "    已检测到 Tailscale，可在控制台一键开启外网加密转发（手机端无需安装 Tailscale）。"
else
  echo "    尚未安装 Tailscale：局域网已可直接连接；如需出门远程连接，可在控制台内一键下载 Tailscale。"
fi

CONSOLE_URL="http://127.0.0.1:${PORT}"
echo ""
echo "配置完成！正在打开 GravityRemote 电脑端控制台：${CONSOLE_URL}"
echo "如未自动弹出，请手动在浏览器打开上方地址。"
echo ""

open "${CONSOLE_URL}" >/dev/null 2>&1 || true
