#!/usr/bin/env python3
import hashlib
import os
import sys
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_STORED

assets = Path("app/src/main/assets")
manifest = (assets / "model.properties").read_bytes()
properties = dict(line.split("=", 1) for line in manifest.decode().splitlines())
payload = {"model.properties": manifest}
for name in ("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"):
    data = (Path("build/model-payload") / name).read_bytes()
    assert hashlib.sha256(data).hexdigest() == properties[name], name
    payload[name] = data
for name in ("NOTICE.md", "sherpa-onnx-LICENSE"):
    payload[name] = (assets / "licenses" / name).read_bytes()
output = Path(sys.argv[1]) if len(sys.argv) == 2 else Path("build/release") / os.environ["MODEL_PACK"]
with ZipFile(output, "w", ZIP_STORED) as archive:
    for name, data in payload.items():
        archive.writestr(ZipInfo(name), data)
with ZipFile(output) as archive:
    assert archive.namelist() == list(payload)
    assert archive.testzip() is None
    assert all(archive.read(name) == expected for name, expected in payload.items())
assert output.stat().st_size <= 96 * 1024 * 1024
