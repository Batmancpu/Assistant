#!/usr/bin/env bash
set -euo pipefail
source scripts/release-env.sh
apk="$1"
permissions="$("$ANDROID_TOOLS/aapt" dump permissions "$apk")"
actual="$(sed -nE "s/^uses-permission[^:]*: name='([^']+)'.*/\1/p" <<< "$permissions" | sort)"
expected=$'android.permission.RECORD_AUDIO\nandroid.permission.USE_BIOMETRIC\ncom.android.alarm.permission.SET_ALARM'
test "$actual" = "$expected" || { printf 'Unexpected permission set\n%s\n' "$permissions"; exit 1; }
badging="$("$ANDROID_TOOLS/aapt" dump badging "$apk")"
grep -F "package: name='$PACKAGE_ID' versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" <<< "$badging"
grep -F "launchable-activity: name='$PACKAGE_ID.MainActivity'" <<< "$badging"
tree="$("$ANDROID_TOOLS/aapt" dump xmltree "$apk" AndroidManifest.xml)"
components="$(grep -E '^ +E: (activity|activity-alias|provider|receiver|service)( |$)' <<< "$tree")"
test "$(wc -l <<< "$components")" = 1
grep -E 'E: activity ' <<< "$components"
python3 scripts/verify-apk.py "$apk"

if [[ "${2:-}" == signed ]]; then
  signature="$("$ANDROID_TOOLS/apksigner" verify --verbose --print-certs "$apk")"
  test "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<< "$signature")" -eq 1
  grep -Fx "Signer #1 certificate SHA-256 digest: $SIGNER_SHA256" <<< "$signature"
fi
