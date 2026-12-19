#!/usr/bin/env python3
"""Report compressed APK bytes by category without unpacking models."""
import json
import sys
import zipfile
from pathlib import Path

apk = Path(sys.argv[1])
groups = {}
with zipfile.ZipFile(apk) as archive:
    for entry in archive.infolist():
        if entry.is_dir():
            continue
        name = entry.filename
        category = ("models" if name.startswith("assets/bootstrap/") else
                    "native" if name.startswith("lib/") else
                    "assets" if name.startswith("assets/") else
                    "dex" if name.endswith(".dex") else "other")
        row = groups.setdefault(category, {"compressed": 0, "uncompressed": 0})
        row["compressed"] += entry.compress_size
        row["uncompressed"] += entry.file_size
print(json.dumps({"apk_bytes": apk.stat().st_size, "entries": groups}, indent=2))
