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
fetch_pack v0.0.3 Friday-ASR-zipformer-en-20m-v1.zip asr.zip 08aee01cb718290dabacab6c3bc9de02c31d6538bc5b7462f870bfd760bc8e00
fetch_pack v0.0.5 Friday-KWS-gigaspeech-en-v1.zip kws.zip e72f544f332cea68961293a2bd161c77098ae51d4a1703c630ab95736b537bf5
