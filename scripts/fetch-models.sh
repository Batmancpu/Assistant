#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/release-env.sh
mkdir -p app/libs
fetch() {
  local url="$1" dest="$2" digest="$3"
  if [ -f "$dest" ] && printf '%s  %s\n' "$digest" "$dest" | sha256sum -c - >/dev/null 2>&1; then return; fi
  curl --fail --location --retry 3 --output "$dest.tmp" "$url"
  printf '%s  %s\n' "$digest" "$dest.tmp" | sha256sum -c -
  mv "$dest.tmp" "$dest"
}
fetch https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar app/libs/sherpa-onnx-2.0.3.aar 4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50
[[ "$MODEL_PACK" == Friday-ASR-* ]] || exit 0
mkdir -p build/model-payload
base=https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17/resolve/d42f2d9f7ca24806fb667456a18a9f1b60f70d16
fetch "$base/encoder-epoch-99-avg-1.int8.onnx" build/model-payload/encoder.onnx 3810755ce7c3ab26b42a8bcf39d191308fa27fb0f53358823ba46141d03b7eb3
fetch "$base/decoder-epoch-99-avg-1.int8.onnx" build/model-payload/decoder.onnx 21e2a2acd961b3ac72f55be2f10f1a285e1b0b0ba010d7c0b6eab141411b163c
fetch "$base/joiner-epoch-99-avg-1.int8.onnx" build/model-payload/joiner.onnx e085d73b593cf9b0707f370dbd656d58327d3fe36d80d849202ef81df02cb01e
fetch "$base/tokens.txt" build/model-payload/tokens.txt 49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb
