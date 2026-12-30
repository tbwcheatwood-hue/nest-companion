#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root="${NEST_VOICE_HOME:-$HOME/.local/share/nest-voice}"
mkdir -p "$root/models"
python3 -m venv "$root/venv"
"$root/venv/bin/pip" install 'kokoro-onnx==0.7.0' 'soundfile==0.14.0'
base=https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.1
fetch(){
 local name="$1" digest="$2"
 if [[ -f "$root/models/$name" ]] && printf '%s  %s\n' "$digest" "$root/models/$name" | sha256sum --check --status; then return; fi
 curl --fail --location --retry 2 "$base/$name" --output "$root/models/$name.part"
 printf '%s  %s\n' "$digest" "$root/models/$name.part" | sha256sum --check
 mv "$root/models/$name.part" "$root/models/$name"
}
fetch kokoro-v1.0.onnx beb0d1848dee9a49da392cc3df26958d46cfa35d321edf434f52949153f0df3a
fetch voices-v1.0.bin bca610b8308e8d99f32e6fe4197e7ec01679264efed0cac9140fe9c29f1fbf7d
"$root/venv/bin/python" server.py --models "$root/models" --self-test "$root/test.wav"
printf '\nVoice ready. Run bash voice-server/run.sh from the project root.\n'
