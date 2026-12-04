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
    # Preserve any synthetic screenshots already captured, even if an assertion fails.
    if [[ -n "${width:-}" && -n "${height:-}" && -n "${scale:-}" ]]; then
      partial="app/build/synthetic-screenshots/${width}x${height}-${scale}/failed"
      mkdir -p "$partial"
      for screen in AUTH HOME HOME_ENABLED SCAN RESULT RESULT_EMPTY CONFIRM DELETE_PROGRESS DELETE_RESULT AUTH_PHONE AUTH_CODE AUTH_PASSWORD AUTH_EMAIL AUTH_EMAIL_CODE AUTH_ERROR AUTH_IME; do
        if timeout 10s adb exec-out run-as app.pure.cleaner.next cat "files/qa/$screen.png" > "$partial/$screen.png" 2>/dev/null; then
          python3 -c 'import sys; data=open(sys.argv[1],"rb").read(); assert data.startswith(bytes.fromhex("89504e470d0a1a0a")) and data.endswith(bytes.fromhex("0000000049454e44ae426082"))' "$partial/$screen.png" || rm -f "$partial/$screen.png"
        else
          rm -f "$partial/$screen.png"
        fi
      done
    fi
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
# AGP's connected test task can uninstall its APKs after instrumentation.
# Install the already-built synthetic pair explicitly and retain it for screenshots.
mapfile -t app_apks < <(find app/build/outputs/apk/synthetic -maxdepth 1 -type f -name '*.apk')
mapfile -t test_apks < <(find app/build/outputs/apk/androidTest/synthetic -maxdepth 1 -type f -name '*.apk')
[[ ${#app_apks[@]} == 1 && ${#test_apks[@]} == 1 ]]
adb install -r -t "${app_apks[0]}"
adb install -r -t "${test_apks[0]}"
adb shell pm path app.pure.cleaner.next | grep -q '^package:'
adb shell pm list instrumentation | tee "$diag/instrumentation.txt"
grep -F 'app.pure.cleaner.next.test/android.test.InstrumentationTestRunner' "$diag/instrumentation.txt"
for spec in '320 568 1.0' '360 640 1.0' '393 873 1.0' '430 932 1.0' '393 873 1.3' '393 873 2.0' '640 360 1.3'; do
  read -r width height scale <<< "$spec"
  echo "Device QA: ${width}x${height}, font_scale=$scale"
  wait_ready
  adb shell wm density 160
  adb shell wm size "${width}x${height}"
  adb shell settings put system font_scale "$scale"
  wait_ready
  # Only synthetic screenshots on the disposable CI device.
  adb shell run-as app.pure.cleaner.next rm -rf files/qa
  report="$diag/instrumentation-${width}x${height}-${scale}.txt"
  # Direct instrumentation is the same test APK/runner; no Gradle uninstall.
  timeout 240s adb shell am instrument -w -r -e class app.pure.cleaner.SyntheticDeviceTest app.pure.cleaner.next.test/android.test.InstrumentationTestRunner | tee "$report"
  # adb may return zero even on test failure; validate actual runner status/count.
  grep -Eq -- '^OK \(3 tests\)[[:space:]]*$' "$report"
  grep -Eq -- '^INSTRUMENTATION_CODE: -1[[:space:]]*$' "$report"
  [[ $(grep -Ec -- '^INSTRUMENTATION_STATUS_CODE: 0[[:space:]]*$' "$report") == 3 ]]
  if grep -Eq -- '^INSTRUMENTATION_STATUS_CODE: -[0-9]+[[:space:]]*$|FAILURES!!!|INSTRUMENTATION_FAILED|shortMsg=' "$report"; then
    echo "::error::Instrumentation reported a failed or incomplete test"
    exit 1
  fi
  screens=(AUTH HOME HOME_ENABLED SCAN RESULT RESULT_EMPTY CONFIRM DELETE_PROGRESS DELETE_RESULT)
  if [[ "$width $height $scale" == "393 873 1.0" ]]; then
    screens+=(AUTH_PHONE AUTH_CODE AUTH_PASSWORD AUTH_EMAIL AUTH_EMAIL_CODE AUTH_ERROR AUTH_IME)
  fi
  out="app/build/synthetic-screenshots/${width}x${height}-${scale}/qa"
  mkdir -p "$out"
  adb shell run-as app.pure.cleaner.next ls -l files/qa | tee "$diag/screens-${width}x${height}-${scale}.txt"
  for screen in "${screens[@]}"; do
    echo "Retrieving $screen"
    adb exec-out run-as app.pure.cleaner.next cat "files/qa/$screen.png" > "$out/$screen.png"
    python3 -c 'import sys; p=sys.argv[1]; data=open(p,"rb").read(); assert data.startswith(bytes.fromhex("89504e470d0a1a0a")) and data.endswith(bytes.fromhex("0000000049454e44ae426082")), f"Invalid PNG: {p} ({len(data)} bytes)"' "$out/$screen.png"
  done
done
