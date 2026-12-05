#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/release-env.sh
test "${RELEASE_READY:-1}" = 1 || { echo 'Checkpoint publication prohibited'; exit 1; }
out="$PWD/build/release"
apk="$out/$APK_NAME"
files=("$APK_NAME" eigen-5.0.1.tar.gz SHA256SUMS.txt BUILD-PROVENANCE.txt)
if [[ -n "$MODEL_PACK" ]]; then files+=("$MODEL_PACK"); fi
if [[ "${RECOVERY_PACKS:-0}" == 1 ]]; then files+=("Friday-ASR-zipformer2-en-v2.zip" "Friday-KWS-gigaspeech-en-v1.zip"); fi
tag="$TAG"
bash scripts/check-release-apk.sh "$apk" signed
(cd "$out" && sha256sum -c SHA256SUMS.txt)
# Only publish from the exact tested main commit. Never overwrite an existing tag/asset.
test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/heads/main" --jq .object.sha)" = "$GITHUB_SHA"
if gh release view "$tag" --repo "$GITHUB_REPOSITORY" >/dev/null 2>&1; then
  echo "Release already exists; verifying, never replacing it."
else
  # Use the actual previous public APK to establish monotonic Android versionCode.
  previous="$(gh api "repos/$GITHUB_REPOSITORY/releases/latest" --jq .tag_name)"
  old="$(mktemp -d)"
  trap 'rm -rf "$old"' EXIT
  gh release download "$previous" --repo "$GITHUB_REPOSITORY" --pattern '*.apk' --dir "$old"
  shopt -s nullglob
  prior_apks=("$old"/*.apk)
  test "${#prior_apks[@]}" -eq 1
  signature="$("$ANDROID_TOOLS/apksigner" verify --print-certs "${prior_apks[0]}")"
  test "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<< "$signature")" -eq 1
  grep -Fx "Signer #1 certificate SHA-256 digest: $SIGNER_SHA256" <<< "$signature"
  badging="$("$ANDROID_TOOLS/aapt" dump badging "${prior_apks[0]}")"
  prior_code="$(sed -nE "s/^package: .* versionCode='([1-9][0-9]*)'.*/\1/p" <<< "$badging")"
  [[ "$prior_code" =~ ^[1-9][0-9]*$ ]]
  (( VERSION_CODE > prior_code ))
  rm -rf "$old"
  trap - EXIT
  test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/heads/main" --jq .object.sha)" = "$GITHUB_SHA"
  paths=()
  for file in "${files[@]}"; do paths+=("$out/$file"); done
  gh release create "$tag" "${paths[@]}" \
    --repo "$GITHUB_REPOSITORY" --target "$GITHUB_SHA" --title "Friday $TAG" \
    --notes-file "$out/RELEASE-NOTES.md" --latest
fi
# Verify the actual remotely published asset bytes and metadata, not just local build output.
gh api "repos/$GITHUB_REPOSITORY/releases/tags/$tag" > "$out/release.json"
test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/tags/$tag" --jq .object.sha)" = "$GITHUB_SHA"
python3 - "$out/release.json" "$out" "$TAG" "$APK_NAME" "$MODEL_PACK" "${RECOVERY_PACKS:-0}" <<'PY'
import sys,json,pathlib,hashlib
r=json.load(open(sys.argv[1])); p=pathlib.Path(sys.argv[2])
tag, apk_name, model_pack, recovery = sys.argv[3:]
assert r['tag_name']==tag and not r['draft'] and not r['prerelease'], r['tag_name']
expected={apk_name,'eigen-5.0.1.tar.gz','SHA256SUMS.txt','BUILD-PROVENANCE.txt'}
if model_pack: expected.add(model_pack)
if recovery == '1': expected.update({'Friday-ASR-zipformer2-en-v2.zip', 'Friday-KWS-gigaspeech-en-v1.zip'})
assets={a['name']:a for a in r['assets']}
assert set(assets)==expected, list(assets)
for n,a in assets.items():
    data=(p/n).read_bytes()
    assert a['state']=='uploaded' and a['size']==len(data), n
    assert a['digest']=='sha256:'+hashlib.sha256(data).hexdigest(), n
print('Release URL:',r['html_url'])
print('APK asset ID:',assets[apk_name]['id'])
print('APK asset URL:',assets[apk_name]['browser_download_url'])
PY
download="$(mktemp -d)"
trap 'rm -rf "$download"' EXIT
gh release download "$tag" --repo "$GITHUB_REPOSITORY" --dir "$download"
for f in "${files[@]}"; do
  cmp "$out/$f" "$download/$f"
done
(cd "$download" && sha256sum -c SHA256SUMS.txt)
bash scripts/check-release-apk.sh "$download/$APK_NAME" signed
echo "Published APK SHA-256: $(sha256sum "$download/$APK_NAME" | cut -d ' ' -f1)"
echo "Published normal release verified; exact source $GITHUB_SHA"
