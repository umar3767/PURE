#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PIN=c8828d50f5eac2fc7089ce1089d7ce9095c61b5e
NDK=28.2.13676358
SDK="${ANDROID_HOME:?Set ANDROID_HOME}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
git init -q "$WORK/td"
git -C "$WORK/td" fetch --depth=1 https://github.com/tdlib/td.git "$PIN"
git -C "$WORK/td" checkout --detach FETCH_HEAD
test "$(git -C "$WORK/td" rev-parse HEAD)" = "$PIN"
cd "$WORK/td/example/android"
# Limit the official OpenSSL build to the same ABI as the APK.
sed -i 's/for ABI in arm64-v8a armeabi-v7a x86_64 x86 ; do/for ABI in arm64-v8a ; do/' build-openssl.sh
export CMAKE_BUILD_PARALLEL_LEVEL=2
bash build-openssl.sh "$SDK" "$NDK" "$WORK/openssl" openssl-3.5.9
bash build-tdlib.sh "$SDK" "$NDK" "$WORK/openssl" c++_static Java 26 arm64-v8a
test -f tdlib/java/org/drinkless/tdlib/TdApi.java
test -f tdlib/libs/arm64-v8a/libtdjni.so
mkdir -p "$ROOT/vendor/tdlib"
cp -R tdlib/java tdlib/libs "$ROOT/vendor/tdlib/"
cp "$WORK/td/LICENSE_1_0.txt" "$ROOT/vendor/tdlib/"
printf '%s\n' "$PIN" > "$ROOT/vendor/tdlib/COMMIT"
