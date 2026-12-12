#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PORT="${BRIDGE_PORT:-8765}"
CONSOLE_URL="http://127.0.0.1:${PORT}"

if ! curl -s -m 1 "${CONSOLE_URL}/local/api/status" >/dev/null 2>&1; then
  bash "${REPO_DIR}/setup.sh"
fi

# 优先使用极轻原生 macOS 独立窗口壳（仅需系统 swiftc，零浏览器杂乱标签页），无 swiftc 时回退默认浏览器
APP_DIR="${HOME}/.gravityremote/app.noindex/GravityRemote.app"
BIN_PATH="${APP_DIR}/Contents/MacOS/GravityRemote"
SRC_SWIFT="${REPO_DIR}/MacBridge/GravityRemoteMacApp.swift"
ICON_PNG="${REPO_DIR}/MacBridge/web/assets/mac_icon.png"
[[ ! -f "${ICON_PNG}" ]] && ICON_PNG="${REPO_DIR}/GravityRemote/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png"

if command -v swiftc >/dev/null 2>&1 && [[ -f "${SRC_SWIFT}" ]]; then
  if [[ ! -x "${BIN_PATH}" || "${SRC_SWIFT}" -nt "${BIN_PATH}" ]]; then
    mkdir -p "${APP_DIR}/Contents/MacOS" "${APP_DIR}/Contents/Resources"
    swiftc -O "${SRC_SWIFT}" -framework Cocoa -framework WebKit -o "${BIN_PATH}" >/dev/null 2>&1 || true
    if [[ -f "${ICON_PNG}" ]] && command -v iconutil >/dev/null 2>&1; then
      TMP_ICONSET="$(mktemp -d)/AppIcon.iconset"
      mkdir -p "${TMP_ICONSET}"
      for sz in 16 32 128 256 512; do
        sips -z "$sz" "$sz" "${ICON_PNG}" --out "${TMP_ICONSET}/icon_${sz}x${sz}.png" >/dev/null 2>&1 || true
        sz2=$((sz * 2))
        sips -z "$sz2" "$sz2" "${ICON_PNG}" --out "${TMP_ICONSET}/icon_${sz}x${sz}@2x.png" >/dev/null 2>&1 || true
      done
      iconutil -c icns "${TMP_ICONSET}" -o "${APP_DIR}/Contents/Resources/AppIcon.icns" >/dev/null 2>&1 || true
      rm -rf "$(dirname "${TMP_ICONSET}")"
    fi
    cat > "${APP_DIR}/Contents/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDisplayName</key><string>GravityRemote</string>
  <key>CFBundleExecutable</key><string>GravityRemote</string>
  <key>CFBundleIconFile</key><string>AppIcon</string>
  <key>CFBundleIdentifier</key><string>com.gravityremote.mac</string>
  <key>CFBundleName</key><string>GravityRemote</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>1.0.0</string>
  <key>NSHighResolutionCapable</key><true/>
</dict>
</plist>
EOF
  fi
  if [[ -x "${BIN_PATH}" ]]; then
    GRAVITY_CONSOLE_URL="${CONSOLE_URL}" open -n "${APP_DIR}" --args "${CONSOLE_URL}"
    exit 0
  fi
fi

open "${CONSOLE_URL}"
