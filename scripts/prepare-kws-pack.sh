#!/usr/bin/env bash
set -euo pipefail
source scripts/release-env.sh
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
model=sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01
curl --fail --location --retry 3 --max-time 90 --max-filesize 20000000 \
  --output "$temp/kws.tar.bz2" "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/$model.tar.bz2"
printf '%s  %s\n' f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a "$temp/kws.tar.bz2" | sha256sum -c -
python3 -m venv "$temp/venv"
"$temp/venv/bin/pip" install --only-binary=:all: sentencepiece==0.2.1
"$temp/venv/bin/python" - "$temp/kws.tar.bz2" "$model" <<'PY'
import hashlib
import os
import sys
import tarfile
import zipfile
from pathlib import Path
import sentencepiece

assets = Path("app/src/main/assets")
manifest = (assets / "kws.properties").read_bytes()
config = dict(line.split("=", 1) for line in manifest.decode().splitlines())
archive, prefix = sys.argv[1:]
payload = {"model.properties": manifest}
with tarfile.open(archive, "r:bz2") as tar:
    files = {p + ".onnx": f"{p}-epoch-12-avg-2-chunk-16-left-64.int8.onnx" for p in ("encoder", "decoder", "joiner")}
    files |= {"tokens.txt": "tokens.txt", "UPSTREAM-README.md": "README.md"}
    for dest, source in files.items():
        data = tar.extractfile(f"{prefix}/{source}").read()
        assert hashlib.sha256(data).hexdigest() == config[dest], dest
        payload[dest] = data
    bpe = tar.extractfile(f"{prefix}/bpe.model").read()
assert hashlib.sha256(bpe).hexdigest() == "c8a2a0129c4ab8e463164c142f82d25649661b122c8cd0b7aab5c9e80b90ad24"
processor = sentencepiece.SentencePieceProcessor(model_proto=bpe)
tokens = {line.rsplit(" ", 1)[0] for line in payload["tokens.txt"].decode().splitlines()}
phrase = config["phrase"].upper()
pieces = processor.encode(phrase, out_type=str)
assert pieces and all(piece in tokens and piece != "<unk>" for piece in pieces)
assert processor.decode(pieces) == phrase
for negative in ("FRIDAY", "HEY BLUE", "HEY DEXTER", "AMBER ORBIT"):
    assert processor.encode(negative, out_type=str) != pieces
keywords = (" ".join(pieces) + " @HEY_FRIDAY\n").encode()
assert (assets / "kws-keywords.txt").read_bytes() == keywords
payload["keywords.txt"] = keywords
payload["LICENSE"] = (assets / "licenses" / "sherpa-onnx-LICENSE").read_bytes()
path = Path("build/release") / os.environ["MODEL_PACK"]
with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as output:
    for name, data in payload.items():
        output.writestr(zipfile.ZipInfo(name), data)
with zipfile.ZipFile(path) as check:
    assert check.testzip() is None and all(check.read(n) == data for n, data in payload.items())
print("Hey Friday BPE:", " ".join(pieces))
PY
