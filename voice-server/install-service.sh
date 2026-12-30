#!/usr/bin/env bash
# Install and start the voice server as a systemd user service.
# Usage: bash voice-server/install-service.sh [private LAN or Tailscale IPv4]
set -euo pipefail
cd "$(dirname "$0")"
project="$(pwd -P)"
root="${NEST_VOICE_HOME:-$HOME/.local/share/nest-voice}"
[[ -x "$root/venv/bin/python" ]] || { echo 'Run bash voice-server/setup.sh first.'; exit 1; }
command -v systemctl >/dev/null || { echo 'systemd is required for the service unit. Use run.sh instead.'; exit 1; }
umask 077
if [[ ! -s "$root/token" ]]; then python3 -c 'import secrets; print(secrets.token_urlsafe(32))' > "$root/token"; fi
bind="${1:-$(tailscale ip -4 2>/dev/null | head -1 || true)}"
if [[ -z "$bind" ]]; then echo 'Supply your desktop private LAN address: bash voice-server/install-service.sh 192.168.x.x'; exit 1; fi
printf 'NEST_VOICE_TOKEN=%s\nNEST_VOICE_BIND=%s\n' "$(cat "$root/token")" "$bind" > "$root/voice.env"
unit_dir="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"
mkdir -p "$unit_dir"
sed "s|@PROJECT_DIR@|$project|g" nest-voice.service > "$unit_dir/nest-voice.service"
systemctl --user daemon-reload
systemctl --user enable --now nest-voice.service
systemctl --user --no-pager status nest-voice.service || true
printf '\nPhone: Voice / style -> Neural LAN\nBase URL: http://%s:8880/v1\nSpeech token (keep private): %s\n' "$bind" "$(cat "$root/token")"
