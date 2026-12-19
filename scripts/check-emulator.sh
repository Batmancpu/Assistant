#!/usr/bin/env bash
set -euo pipefail
apk=${1:?debug APK required}
package=com.mangoloads.siri
test -s "$apk"
adb wait-for-device
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 35
adb logcat -b crash -c
# Establish offline state before installation and first launch.
adb shell cmd connectivity airplane-mode enable
adb install -r "$apk"
adb shell pm clear "$package" | grep -q Success
adb shell am start -W -n "$package/.MainActivity" | tee /tmp/friday-start.txt
grep -q 'Status: ok' /tmp/friday-start.txt
sleep 5
adb shell pidof "$package" >/dev/null
adb shell pm grant "$package" android.permission.RECORD_AUDIO
adb shell pm grant "$package" android.permission.POST_NOTIFICATIONS
adb shell am force-stop "$package"
adb install -r "$apk"
adb shell am start -W -n "$package/.MainActivity" | grep -q 'Status: ok'
adb shell input keyevent 26
sleep 2
adb shell input keyevent 26
adb shell wm dismiss-keyguard
adb shell am force-stop "$package"
adb shell am start -W -n "$package/.MainActivity" | grep -q 'Status: ok'
sleep 3
adb shell pidof "$package" >/dev/null
crashes=$(adb logcat -b crash -d)
if grep -E 'FATAL EXCEPTION|Fatal signal|Abort message' <<< "$crashes"; then
  echo 'Emulator crash detected'
  exit 1
fi
echo 'Offline clean install, reinstall, restart and lock/unlock smoke checks passed'
