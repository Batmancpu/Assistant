#!/usr/bin/env bash
set -euo pipefail
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
model=sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01
curl --fail --location --retry 3 --max-time 90 --max-filesize 20000000 \
  --output "$temp/kws.tar.bz2" "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/$model.tar.bz2"
test "$(wc -c < "$temp/kws.tar.bz2")" -eq 17626723
sha256sum "$temp/kws.tar.bz2"
python3 - "$temp/kws.tar.bz2" "$model" <<'PY'
import hashlib
import sys
import tarfile
from pathlib import PurePosixPath

with tarfile.open(sys.argv[1], "r:bz2") as archive:
    for member in archive:
        if not member.isfile():
            continue
        path = PurePosixPath(member.name)
        assert path.parts[0] == sys.argv[2] and ".." not in path.parts
        assert 0 < member.size <= 30_000_000
        data = archive.extractfile(member).read()
        print(f"{hashlib.sha256(data).hexdigest()} {member.size} {str(path)!r}")
        if path.name.startswith(("README", "LICENSE", "NOTICE")):
            for line in data.decode().splitlines()[:200]:
                print("  " + repr(line))
PY
