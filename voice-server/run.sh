#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root="${NEST_VOICE_HOME:-$HOME/.local/share/nest-voice}"
[[ -x "$root/venv/bin/python" ]] || { echo 'Run bash voice-server/setup.sh first.'; exit 1; }
umask 077
if [[ ! -s "$root/token" ]]; then python3 -c 'import secrets; print(secrets.token_urlsafe(32))' > "$root/token"; fi
export NEST_VOICE_TOKEN="$(cat "$root/token")"
bind="${1:-$(tailscale ip -4 2>/dev/null | head -1 || true)}"
if [[ -z "$bind" ]]; then echo 'Supply your desktop private LAN address: bash voice-server/run.sh 192.168.x.x'; exit 1; fi
printf 'On the phone: Voice / style → Neural LAN\nBase URL: http://%s:8880/v1\nSpeech token (keep private): %s\n' "$bind" "$NEST_VOICE_TOKEN"
exec "$root/venv/bin/python" server.py --models "$root/models" --bind "$bind" --port 8880
