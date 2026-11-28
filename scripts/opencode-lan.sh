#!/usr/bin/env bash
# Expose the opencode background service to the local network and print connection details.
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

if ! command -v opencode >/dev/null 2>&1; then
  echo "opencode is not installed or not in PATH" >&2
  exit 1
fi

IP="${IP:-$(lan_ip)}"
if [ -z "$IP" ]; then
  echo "Could not detect the LAN IP address. Set IP=... and retry." >&2
  exit 1
fi

echo "Enabling LAN access for the opencode background service..."
opencode service set hostname 0.0.0.0
opencode service set port "$PORT"
opencode service restart
sleep 2

PASSWORD=$(opencode service get password 2>/dev/null || true)
if [ -z "$PASSWORD" ] && [ -f "$HOME/.config/opencode/service.json" ]; then
  PASSWORD=$(python3 - "$HOME/.config/opencode/service.json" <<'PY'
import json, sys
try:
    print(json.load(open(sys.argv[1])).get("password", ""))
except Exception:
    print("")
PY
)
fi

echo
echo "Server:   http://$IP:$PORT"
echo "User:     opencode"
echo "Password: ${PASSWORD:-<see opencode service get password>}"
echo "Check:    curl -u opencode:PASSWORD http://$IP:$PORT/api/info"
echo
echo "Pairing (scan in the app):"
"$(cd "$(dirname "$0")" && pwd)/pair-qr.sh"

cat <<'NOTE'

Keep this port inside your home network. The server uses HTTP Basic auth without TLS.
If the TUI stops connecting after this change, start it explicitly:
  opencode --server http://opencode:PASSWORD@127.0.0.1:PORT
NOTE
