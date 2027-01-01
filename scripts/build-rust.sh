#!/bin/bash
# Builds dkaraush/tinyasr (Rust, C API) as a static library per Android ABI with the NDK:
#   build/rust/<abi>/libtinyasr.a  and  build/rust/include/{tinyasr.h,tinylid.h}
# The Gradle module links these into libtinyasr_jni.so. Gradle runs this script itself before CMake.
#
#   TINYASR_COMMIT    tinyasr commit (default: the one in TINYASR_COMMIT)
#   ABIS              space-separated subset of "arm64-v8a x86_64" (default: both)
#   ANDROID_NDK_HOME  the NDK (default: $ANDROID_HOME/ndk/<NDK_VERSION>)
#   NO_RUSTUP=1       don't call rustup (the Android standard libraries come from elsewhere, e.g. RUSTFLAGS=--sysroot)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TINYASR_COMMIT="${TINYASR_COMMIT:-$(tr -d '[:space:]' < "$ROOT/TINYASR_COMMIT")}"
ABIS="${ABIS:-arm64-v8a x86_64}"
NDK_VERSION=29.0.13113456 # keep in step with tinyasr/build.gradle.kts
ANDROID_API=24
WORK="$ROOT/build"
SRC="$WORK/tinyasr"
OUT="$WORK/rust"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}"
# A stale ANDROID_NDK_HOME (an NDK that was removed) falls back to the pinned one.
[ -d "$NDK" ] || NDK="$SDK/ndk/$NDK_VERSION"
[ -d "$NDK" ] || { echo "NDK not found at $NDK (set ANDROID_NDK_HOME)"; exit 1; }
TOOLCHAIN="$(ls -d "$NDK"/toolchains/llvm/prebuilt/* | head -1)/bin"

rust_target() {
  case "$1" in
    arm64-v8a) echo aarch64-linux-android ;;
    x86_64) echo x86_64-linux-android ;;
    *) echo "unsupported ABI $1" >&2; exit 1 ;;
  esac
}

# Sources only: the repository also holds ~2 GB of models.
if [ "$(cat "$SRC/.commit" 2>/dev/null)" != "$TINYASR_COMMIT" ]; then
  rm -rf "$SRC"
  git clone -q --filter=blob:none --no-checkout https://github.com/dkaraush/tinyasr.git "$SRC"
  git -C "$SRC" sparse-checkout set --no-cone /src /include /Cargo.toml /LICENSE
  git -C "$SRC" checkout -q "$TINYASR_COMMIT"
  echo "$TINYASR_COMMIT" > "$SRC/.commit"
fi

TARGETS=""
for abi in $ABIS; do TARGETS="$TARGETS $(rust_target "$abi")"; done
[ "${NO_RUSTUP:-}" = 1 ] || rustup target add $TARGETS
rustc --version

for abi in $ABIS; do
  t="$(rust_target "$abi")"
  T="$(echo "$t" | tr 'a-z-' 'A-Z_')"
  echo "== $abi ($t)"
  export "CARGO_TARGET_${T}_LINKER=$TOOLCHAIN/${t}${ANDROID_API}-clang"
  export "CC_${t//-/_}=$TOOLCHAIN/${t}${ANDROID_API}-clang" "AR_${t//-/_}=$TOOLCHAIN/llvm-ar"
  (cd "$SRC" && cargo build -q --release --features c-api --target "$t")
  mkdir -p "$OUT/$abi"
  cp "$SRC/target/$t/release/libtinyasr.a" "$OUT/$abi/libtinyasr.a"
done

mkdir -p "$OUT/include"
cp "$SRC/include/tinyasr.h" "$SRC/include/tinylid.h" "$OUT/include/"
cp "$SRC/LICENSE" "$OUT/LICENSE-tinyasr.txt"
echo "$TINYASR_COMMIT" > "$OUT/.commit"
echo "built $OUT ($ABIS) from tinyasr@$TINYASR_COMMIT"
