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
[[ "$MODEL_PACK" == Friday-ASR-* || "$BOOTSTRAP_MODELS" == 1 ]] || exit 0
mkdir -p build/model-payload
base=https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24
fetch "$base/encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx" build/model-payload/encoder.onnx 563fde436d16cf7607cf408cd6b30909819d03162652ef389c2450ced3f45ac1
fetch "$base/decoder-epoch-99-avg-1-chunk-16-left-128.onnx" build/model-payload/decoder.onnx 7bf787f90b194b307e5a4ad6a34fadb4e748304c35f78a8d66358a05b13ee6ef
fetch "$base/joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx" build/model-payload/joiner.onnx d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297
fetch "$base/tokens.txt" build/model-payload/tokens.txt 49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb
