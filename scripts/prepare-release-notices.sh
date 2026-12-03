#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$PWD/build/release"
assets="$PWD/app/src/main/assets/licenses"
mkdir -p "$out" "$assets"
archive="$out/eigen-5.0.1.tar.gz"
curl --fail --location --retry 3 --output "$archive.tmp" https://gitlab.com/libeigen/eigen/-/archive/5.0.1/eigen-5.0.1.tar.gz
printf '%s  %s\n' e9c326dc8c05cd1e044c71f30f1b2e34a6161a3b6ecf445d56b53ff1669e3dec "$archive.tmp" | sha256sum -c -
mv "$archive.tmp" "$archive"
python3 - "$archive" "$assets" <<'PY'
import sys, tarfile, pathlib
archive, out = sys.argv[1], pathlib.Path(sys.argv[2])
with tarfile.open(archive, 'r:gz') as t:
    for name in ('COPYING.APACHE','COPYING.BSD','COPYING.MINPACK','COPYING.MPL2','COPYING.README','LICENSE'):
        member = t.getmember('eigen-5.0.1/' + name)
        assert member.isfile(), name
        (out / ('eigen-' + name)).write_bytes(t.extractfile(member).read())
PY
# Exact NDK used by upstream sherpa Android libs workflow 45014220417.
ndk="$ANDROID_HOME/ndk/30.0.16248370"
if [ ! -f "$ndk/source.properties" ]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --channel=3 "ndk;30.0.16248370"
fi
grep -E '^Pkg.Revision *= *30\.0\.16248370([[:space:]]|$)' "$ndk/source.properties"
test -s "$ndk/NOTICE"
cp "$ndk/NOTICE" "$assets/android-ndk-30-NOTICE"
# Some NDK versions separate toolchain notices.
if [ -s "$ndk/NOTICE.toolchain" ]; then
  cp "$ndk/NOTICE.toolchain" "$assets/android-ndk-30-NOTICE.toolchain"
fi
