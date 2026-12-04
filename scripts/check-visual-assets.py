#!/usr/bin/env python3
"""Verify the approved immutable artwork and native resource references."""
import hashlib, json, pathlib, xml.etree.ElementTree as ET
root = pathlib.Path(__file__).resolve().parents[1]
manifest = json.loads((root / "branding/friday/production_asset_manifest.json").read_text())
assets = manifest["assets"]
assert len(assets) == 43
for entry in assets:
    path = root / entry["path"]
    data = path.read_bytes()
    assert len(data) == entry["bytes"], str(path)
    assert hashlib.sha256(data).hexdigest() == entry["sha256"], str(path)
    if path.suffix in (".xml", ".svg"):
        ET.fromstring(data)
assert hashlib.sha256((root / "branding/friday/original_approved_launcher.png").read_bytes()).hexdigest() == "23412f5ce94261a1636e85615c51709669fdd467796c2b31bc571756a1a930aa"
res = root / "app/src/main/res"
assert not (res / "drawable/ic_friday_sphere.xml").exists()
ns = "{http://schemas.android.com/apk/res/android}"
icon = ET.parse(res / "mipmap-anydpi-v26/ic_friday.xml").getroot()
assert {c.tag: c.get(ns+"drawable") for c in icon} == {"background":"@mipmap/ic_friday_background","foreground":"@mipmap/ic_friday_foreground","monochrome":"@drawable/ic_friday_mono"}
by_path = {entry["path"]: entry for entry in assets}
for density, size in (("mdpi",108),("hdpi",162),("xhdpi",216),("xxhdpi",324),("xxxhdpi",432)):
    for folder, name in ((f"mipmap-{density}","foreground"),(f"mipmap-{density}","background"),(f"mipmap-night-{density}","background")):
        e = by_path[f"app/src/main/res/{folder}/ic_friday_{name}.webp"]
        assert e["dimensions"] == [size,size]
        if name == "foreground":
            assert e["alpha_extrema"] == [0,255]
            x0,y0,x1,y1 = e["alpha_bbox"]
            assert max(x1-x0,y1-y0) <= size*66/108
print("Verified 43 canonical assets, source digests, adaptive density inventory and geometry")
