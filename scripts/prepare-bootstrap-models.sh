#!/usr/bin/env bash
set -euo pipefail
source scripts/release-env.sh
target=app/src/main/assets/bootstrap
[[ "$BOOTSTRAP_MODELS" == 0 || "$BOOTSTRAP_MODELS" == 1 ]]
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

# Validate compatibility against the immutable full installer, not an older model pack.
if [[ "$BOOTSTRAP_MODELS" == 0 ]]; then
  old="$(mktemp -d)"
  trap 'rm -rf "$old"' EXIT
  curl --fail --location --retry 3 -o "$old/full.apk" https://github.com/Batmancpu/Assistant/releases/download/v0.0.29/Friday-0.0.29-arm64.apk
  printf '%s  %s\n' 2f23279a6a4feff7f06986ff5c390a8b5a1b8004cfd24f0864ccf8be91ca0e5e "$old/full.apk" | sha256sum -c -
  "$ANDROID_TOOLS/apksigner" verify --print-certs "$old/full.apk" | grep -Fx "Signer #1 certificate SHA-256 digest: $SIGNER_SHA256"
  python3 - "$old/full.apk" <<'PY'
import sys, zipfile, pathlib
with zipfile.ZipFile(sys.argv[1]) as apk:
    root = pathlib.Path("app/src/main/assets")
    for name in ("model.properties", "kws.properties", "kws-keywords.txt", "bootstrap/asr.zip", "bootstrap/kws.zip"):
        assert apk.read("assets/" + name) == (root / name).read_bytes(), name
print("Exact full installer model compatibility verified")
PY
fi
if [[ "${RECOVERY_PACKS:-0}" == 1 ]]; then
  mkdir -p build/release
  cp "$target/asr.zip" build/release/Friday-ASR-zipformer2-en-v2.zip
  cp "$target/kws.zip" build/release/Friday-KWS-gigaspeech-en-v1.zip
fi
