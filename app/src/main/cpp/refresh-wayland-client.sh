#!/usr/bin/env bash
# Regenerate client bindings and libffi headers with the pinned upstream sources.
set -euo pipefail

: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the NDK configured in app/build.gradle.kts}"
toolchain="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
test -x "$toolchain/clang"
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
third_party="$root/third-party"
wayland="$third_party/wayland"
protocols="$third_party/wayland-protocols"
if [[ ! -f "$wayland/meson.build" || ! -f "$protocols/meson.build" || ! -f "$third_party/libffi/autogen.sh" ]]; then
    echo "Missing native dependencies. Run git submodule update --init --recursive." >&2
    exit 1
fi

scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
cd "$scratch"

stage="$scratch/generated"
mkdir -p "$stage/wayland" "$stage/libffi"

meson setup scanner "$wayland" -Dlibraries=false -Dscanner=true \
    -Dtests=false -Ddocumentation=false -Ddtd_validation=false
meson compile -C scanner wayland-scanner
scanner="$scratch/scanner/src/wayland-scanner"
cp "$scratch/scanner/src/wayland-version.h" "$stage/wayland/"

generate_protocol() {
    local xml="$1" header="$2" source="$3" code_mode="$4"
    "$scanner" -s client-header "$xml" "$stage/wayland/$header.h"
    "$scanner" -s "$code_mode" "$xml" "$stage/wayland/$source.c"
}
generate_protocol "$wayland/protocol/wayland.xml" wayland-client-protocol wayland-protocol public-code
generate_protocol "$protocols/stable/xdg-shell/xdg-shell.xml" xdg-shell-client xdg-shell-protocol private-code
generate_protocol "$protocols/unstable/pointer-constraints/pointer-constraints-unstable-v1.xml" pointer-constraints-client pointer-constraints-protocol private-code
generate_protocol "$protocols/unstable/relative-pointer/relative-pointer-unstable-v1.xml" relative-pointer-client relative-pointer-protocol private-code
generate_protocol "$protocols/staging/cursor-shape/cursor-shape-v1.xml" cursor-shape-client cursor-shape-protocol private-code
"$scanner" -s private-code "$protocols/stable/tablet/tablet-v2.xml" "$stage/wayland/tablet-protocol.c"

# Bootstrap Autotools in a temporary copy to keep the submodule clean.
ffi="$scratch/libffi"
mkdir "$ffi"
git -C "$third_party/libffi" archive HEAD | tar -x -C "$ffi"
(cd "$ffi" && ./autogen.sh)

configure_ffi() {
    local abi="$1" host="$2" clang_target="$3"
    mkdir -p "$scratch/ffi-$abi" "$stage/libffi/$abi"
    (
        cd "$scratch/ffi-$abi"
        "$ffi/configure" --host="$host" --build="$(bash "$ffi/config.guess")" \
            --disable-shared --disable-exec-static-tramp \
            CC="$toolchain/${clang_target}25-clang" \
            AR="$toolchain/llvm-ar" RANLIB="$toolchain/llvm-ranlib"
        cp fficonfig.h include/{ffi.h,ffitarget.h} "$stage/libffi/$abi/"
    )
}
configure_ffi armeabi-v7a arm-linux-androideabi armv7a-linux-androideabi
configure_ffi arm64-v8a aarch64-linux-android aarch64-linux-android
configure_ffi x86 i686-linux-android i686-linux-android
configure_ffi x86_64 x86_64-linux-android x86_64-linux-android

cp -R "$stage/wayland" "$stage/libffi" "$third_party/generated/"
