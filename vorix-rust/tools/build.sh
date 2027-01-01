#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ndk="${ANDROID_NDK_HOME:-}"
if [[ -d "${ANDROID_HOME:-}/ndk/$1" ]]; then ndk="$ANDROID_HOME/ndk/$1"; fi
case "$(uname -s)" in
    Linux) host=linux-x86_64 ;;
    Darwin) host=darwin-x86_64 ;;
    *) echo "Run on Linux or macOS with the Android NDK installed"; exit 1 ;;
esac
toolchain="$ndk/toolchains/llvm/prebuilt/$host/bin"
out=$2
build_abi() {
    local target=$1 abi=$2 cc="$toolchain/${3}26-clang"
    test -x "$cc" || { echo "Missing NDK toolchain: $cc"; exit 1; }
    rustup target add "$target"
    local key="CARGO_TARGET_$(echo "$target" | tr 'a-z-' 'A-Z_')_LINKER"
    env "$key=$cc" RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" cargo build --locked --release --lib --target "$target"
    local lib="target/$target/release/libvorix.so"
    "$toolchain/llvm-readelf" --dyn-syms -W "$lib" | grep ' ANativeActivity_onCreate$'
    mkdir -p "$out/$abi"
    cp "$lib" "$out/$abi/"
}
build_abi aarch64-linux-android arm64-v8a aarch64-linux-android
build_abi armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi
build_abi x86_64-linux-android x86_64 x86_64-linux-android
