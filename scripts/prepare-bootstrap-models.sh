#!/usr/bin/env bash
set -euo pipefail
source scripts/release-env.sh
target=app/src/main/assets/bootstrap
if [[ "$BOOTSTRAP_MODELS" == 0 ]]; then
  rm -f "$target/asr.zip" "$target/kws.zip"
  exit 0
fi
test "$BOOTSTRAP_MODELS" = 1
mkdir -p "$target"
fetch_pack() {
  local tag="$1" asset="$2" output="$3" digest="$4"
  curl --fail --location --retry 3 --output "$target/$output.tmp" \
    "https://github.com/Batmancpu/Assistant/releases/download/$tag/$asset"
  printf '%s  %s\n' "$digest" "$target/$output.tmp" | sha256sum -c -
  mv "$target/$output.tmp" "$target/$output"
}
python3 scripts/make-model-pack.py "$target/asr.zip"
printf '%s  %s\n' '1f00134ef2939108fa2a05b8eb9abe1edf06831dc4d653113b5574e6ec5a7f67' "$target/asr.zip" | sha256sum -c -
fetch_pack v0.0.5 Friday-KWS-gigaspeech-en-v1.zip kws.zip e72f544f332cea68961293a2bd161c77098ae51d4a1703c630ab95736b537bf5
