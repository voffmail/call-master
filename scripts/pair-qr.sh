#!/usr/bin/env bash
# Print a one-time opencode pairing link and (optionally) a terminal QR code.
set -euo pipefail

PORT="${PORT:-4096}"

lan_ip() {
  local ip=""
  ip=$(ip route get 1.1.1.1 2>/dev/null | awk '{for (i = 1; i <= NF; i++) if ($i == "src") { print $(i + 1); exit }}') || true
  if [ -z "$ip" ]; then
    ip=$(hostname -I 2>/dev/null | awk '{print $1}') || true
  fi
  printf '%s' "$ip"
}

IP="${IP:-$(lan_ip)}"
if [ -z "$IP" ]; then
  echo "Could not detect the LAN IP address. Set IP=... and retry." >&2
  exit 1
fi

URL="http://$IP:$PORT"

LINK=$(opencode pair --url "$URL" 2>/dev/null | grep -oE 'https?://[^[:space:]]+/auth/connect/[A-Za-z0-9_-]+' | head -1 || true)
if [ -z "$LINK" ]; then
  echo "Could not create a pairing link. Is the opencode service running?" >&2
  exit 1
fi

echo "Pairing link (single use, 5 minutes):"
echo "  $LINK"
echo
echo "Scan this QR code in Call Master:"

if command -v qrencode >/dev/null 2>&1; then
  qrencode -t ANSIUTF8 -m 1 "$LINK"
else
  echo "  (qrencode is not installed; install it with: sudo apt install qrencode)"
  echo "  Then rerun this script. For now you can paste the link into the app."
fi
