#!/bin/bash
# Checks a built AAR: each ABI has libtinyasr_jni.so, 16 KB page aligned (Google Play), exporting the JNI functions.
set -euo pipefail
AAR="$1"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/29.0.13113456}"
# A stale ANDROID_NDK_HOME (an NDK that was removed) falls back to the pinned one.
[ -d "$NDK" ] || NDK="$SDK/ndk/29.0.13113456"
READELF="$(ls "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-readelf | head -1)"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
unzip -q "$AAR" -d "$TMP"
for abi in arm64-v8a x86_64; do
  so="$TMP/jni/$abi/libtinyasr_jni.so"
  [ -f "$so" ] || { echo "missing $abi/libtinyasr_jni.so"; exit 1; }
  "$READELF" -lW "$so" | awk '/LOAD/ && $NF != "0x4000" { bad=1 } END { exit bad }' \
    || { echo "$abi/libtinyasr_jni.so is not 16 KB aligned"; exit 1; }
  n=$("$READELF" --dyn-syms -W "$so" | grep -c 'Java_com_saitawngpha_tinyasr_NativeTinyAsr_' || true)
  [ "$n" -ge 21 ] || { echo "$abi: only $n JNI functions exported"; exit 1; }
  echo "$abi: $(du -h "$so" | cut -f1), 16 KB aligned, $n JNI functions"
done
