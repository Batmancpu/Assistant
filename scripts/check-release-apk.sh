#!/usr/bin/env bash
set -euo pipefail
source scripts/release-env.sh
apk="$1"
permissions="$("$ANDROID_TOOLS/aapt" dump permissions "$apk")"
actual="$(sed -nE "s/^uses-permission[^:]*: name='([^']+)'.*/\1/p" <<< "$permissions" | sort)"
expected=$'android.permission.FOREGROUND_SERVICE\nandroid.permission.FOREGROUND_SERVICE_MICROPHONE\nandroid.permission.MODIFY_AUDIO_SETTINGS\nandroid.permission.POST_NOTIFICATIONS\nandroid.permission.RECEIVE_BOOT_COMPLETED\nandroid.permission.RECORD_AUDIO\nandroid.permission.SCHEDULE_EXACT_ALARM\nandroid.permission.USE_BIOMETRIC\nandroid.permission.WRITE_SETTINGS\ncom.android.alarm.permission.SET_ALARM'
test "$actual" = "$expected" || { printf 'Unexpected permission set\n%s\n' "$permissions"; exit 1; }
badging="$("$ANDROID_TOOLS/aapt" dump badging "$apk")"
grep -F "package: name='$PACKAGE_ID' versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" <<< "$badging"
grep -F "launchable-activity: name='$PACKAGE_ID.MainActivity'" <<< "$badging"
"$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer" manifest print "$apk" | python3 scripts/check-components.py "$PACKAGE_ID"
test "$BOOTSTRAP_MODELS" = 1 || { echo "Full bootstrap required until owner confirms provisioning"; exit 1; }
python3 scripts/verify-apk.py "$apk"
python3 scripts/check-visual-assets.py
branding_resources="$("$ANDROID_TOOLS/aapt2" dump resources "$apk")"
for entry in mipmap/ic_friday mipmap/ic_friday_foreground mipmap/ic_friday_background drawable/ic_friday_mono drawable/ic_friday_tile drawable/ic_friday_notification drawable/ic_friday_sphere drawable/ic_friday_splash style/FridayLaunchTheme; do
  grep -F "$entry" <<< "$branding_resources" >/dev/null || { echo "Missing compiled identity resource: $entry"; exit 1; }
done

if [[ "${2:-}" == signed ]]; then
  signature="$("$ANDROID_TOOLS/apksigner" verify --verbose --print-certs "$apk")"
  test "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<< "$signature")" -eq 1
  grep -Fx "Signer #1 certificate SHA-256 digest: $SIGNER_SHA256" <<< "$signature"
fi
