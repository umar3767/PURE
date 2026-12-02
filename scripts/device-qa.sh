#!/usr/bin/env bash
set -euo pipefail
# Only a disposable emulator with synthetic data. No real Telegram account.
for spec in '320 568 1.0' '360 640 1.0' '393 873 1.0' '640 360 1.3'; do
  read -r width height scale <<< "$spec"
  adb shell wm density 160
  adb shell wm size "${width}x${height}"
  adb shell settings put system font_scale "$scale"
  gradle --no-daemon -Psynthetic :app:connectedSyntheticAndroidTest
  mkdir -p "app/build/synthetic-screenshots/${width}x${height}-${scale}"
  adb pull /sdcard/Android/data/app.pure.cleaner/files/qa "app/build/synthetic-screenshots/${width}x${height}-${scale}/"
done
adb shell wm size reset
adb shell wm density reset
adb shell settings put system font_scale 1.0
