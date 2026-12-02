#!/usr/bin/env bash
set -euo pipefail
# Only a disposable CI emulator with synthetic data. No real Telegram account.
export ANDROID_SERIAL=emulator-5554
diag=app/build/device-qa-diagnostics
mkdir -p "$diag"
# A boot property alone is insufficient: Android's system services can still restart.
wait_ready() {
  local good=0
  for ((attempt=0; attempt<90; attempt++)); do
    if [[ "$(timeout 8s adb get-state 2>/dev/null || true)" == device ]] &&
       [[ "$(timeout 8s adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]] &&
       timeout 8s adb shell service check activity 2>/dev/null | grep -q 'found' &&
       timeout 8s adb shell service check package 2>/dev/null | grep -q 'found' &&
       timeout 8s adb shell service check settings 2>/dev/null | grep -q 'found'; then
      good=$((good+1))
      if ((good >= 5)); then return 0; fi
    else
      good=0
    fi
    sleep 2
  done
  echo "::error::Android system services did not become stable"
  return 1
}
finish() {
  local rc=$?
  trap - EXIT
  if ((rc != 0)); then
    timeout 15s adb devices -l > "$diag/devices.txt" 2>&1 || true
    timeout 30s adb logcat -d -b all -t 4000 > "$diag/logcat.txt" 2>&1 || true
    timeout 10s adb shell getprop > "$diag/properties.txt" 2>&1 || true
    free -h > "$diag/host-memory.txt" || true
    df -h > "$diag/host-disk.txt" || true
  fi
  timeout 10s adb shell wm size reset || true
  timeout 10s adb shell wm density reset || true
  timeout 10s adb shell settings put system font_scale 1.0 || true
  exit "$rc"
}
trap finish EXIT
wait_ready
for spec in '320 568 1.0' '360 640 1.0' '393 873 1.0' '640 360 1.3'; do
  read -r width height scale <<< "$spec"
  echo "Device QA: ${width}x${height}, font_scale=$scale"
  wait_ready
  adb shell wm density 160
  adb shell wm size "${width}x${height}"
  adb shell settings put system font_scale "$scale"
  wait_ready
  # Delete only test screenshots on the disposable synthetic device.
  if adb shell pm path app.pure.cleaner | grep -q '^package:'; then
    adb shell run-as app.pure.cleaner rm -rf files/qa
  fi
  gradle --no-daemon --max-workers=2 -Psynthetic :app:connectedSyntheticAndroidTest
  out="app/build/synthetic-screenshots/${width}x${height}-${scale}/qa"
  mkdir -p "$out"
  for screen in HOME SCAN RESULT DELETE_PROGRESS DELETE_RESULT; do
    adb exec-out run-as app.pure.cleaner cat "files/qa/$screen.png" > "$out/$screen.png"
    python3 -c 'import sys; assert open(sys.argv[1],"rb").read(8)==b"\x89PNG\r\n\x1a\n"' "$out/$screen.png"
  done
done
