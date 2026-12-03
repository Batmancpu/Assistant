#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$PWD/build/release"
apk="$out/Assistant-0.0.1-arm64.apk"
tag=v0.0.1
cert=67c53c0e72d091de77440126a1ffcc6e6759f8c8c80ea8754bfe2be283cec70c
tools="$ANDROID_HOME/build-tools/35.0.0"
verify_apk() {
  local file="$1"
  "$tools/apksigner" verify --verbose --print-certs "$file" > "$out/verify.log"
  test "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' "$out/verify.log")" -eq 1
  grep -Fx "Signer #1 certificate SHA-256 digest: $cert" "$out/verify.log"
  "$tools/aapt" dump badging "$file" > "$out/badging.txt"
  grep "^package: name='com.mangoloads.assistant' versionCode='1' versionName='0.0.1'" "$out/badging.txt"
  "$tools/aapt" dump permissions "$file" > "$out/permissions.txt"
  if grep -E 'android.permission.(INTERNET|ACCESS_NETWORK_STATE)' "$out/permissions.txt"; then exit 1; fi
  python3 scripts/verify-apk.py "$file"
}
verify_apk "$apk"
(cd "$out" && sha256sum -c SHA256SUMS.txt)
# Only publish from the exact tested main commit. Never overwrite an existing tag/asset.
test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/heads/main" --jq .object.sha)" = "$GITHUB_SHA"
if gh release view "$tag" --repo "$GITHUB_REPOSITORY" >/dev/null 2>&1; then
  echo "Release already exists; verifying, never replacing it."
else
  # B1 is the first release. Future batches must bump versionCode and adapt the release gate.
  test "$(gh api "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq 'length')" = 0
  gh release create "$tag" "$apk" "$out/eigen-5.0.1.tar.gz" "$out/SHA256SUMS.txt" "$out/BUILD-PROVENANCE.txt" \
    --repo "$GITHUB_REPOSITORY" --target "$GITHUB_SHA" --title "Assistant v0.0.1 — B1 speech benchmark" \
    --notes-file "$out/RELEASE-NOTES.md" --latest
fi
# Verify the actual remotely published asset bytes and metadata, not just local build output.
gh api "repos/$GITHUB_REPOSITORY/releases/tags/$tag" > "$out/release.json"
test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/tags/$tag" --jq .object.sha)" = "$GITHUB_SHA"
python3 - "$out/release.json" "$out" <<'PY'
import sys,json,pathlib,hashlib
r=json.load(open(sys.argv[1])); p=pathlib.Path(sys.argv[2])
assert r['tag_name']=='v0.0.1' and not r['draft'] and not r['prerelease'], r['tag_name']
expected={'Assistant-0.0.1-arm64.apk','eigen-5.0.1.tar.gz','SHA256SUMS.txt','BUILD-PROVENANCE.txt'}
assets={a['name']:a for a in r['assets']}
assert set(assets)==expected, list(assets)
for n,a in assets.items():
    data=(p/n).read_bytes()
    assert a['state']=='uploaded' and a['size']==len(data), n
    if a.get('digest'): assert a['digest']=='sha256:'+hashlib.sha256(data).hexdigest(), n
print('Release URL:',r['html_url'])
print('APK asset ID:',assets['Assistant-0.0.1-arm64.apk']['id'])
print('APK asset URL:',assets['Assistant-0.0.1-arm64.apk']['browser_download_url'])
PY
download="$(mktemp -d)"
trap 'rm -rf "$download"' EXIT
gh release download "$tag" --repo "$GITHUB_REPOSITORY" --dir "$download"
for f in Assistant-0.0.1-arm64.apk eigen-5.0.1.tar.gz SHA256SUMS.txt BUILD-PROVENANCE.txt; do
  cmp "$out/$f" "$download/$f"
done
(cd "$download" && sha256sum -c SHA256SUMS.txt)
verify_apk "$download/Assistant-0.0.1-arm64.apk"
echo "Published APK SHA-256: $(sha256sum "$download/Assistant-0.0.1-arm64.apk" | cut -d ' ' -f1)"
echo "Published normal release verified; exact source $GITHUB_SHA"
