# Wayland client dependencies

Initialize the upstream submodules from the XtMapper repository root with
`git submodule update --init --recursive`. The recorded commits pin these releases:

| Submodule | Release | Upstream license files |
| --- | --- | --- |
| [Wayland](https://gitlab.freedesktop.org/wayland/wayland) | 1.24.0 | `wayland/COPYING` |
| [libffi](https://github.com/libffi/libffi) | 3.4.6 | `libffi/LICENSE` |
| [wayland-protocols](https://gitlab.freedesktop.org/wayland/wayland-protocols) | 1.50 | `wayland-protocols/COPYING` and the individual protocol XML files |

ndk-build compiles the Wayland client and libffi sources into the Android JNI
library. The `generated/` directory contains the Android Wayland configuration,
per-ABI libffi headers, and client protocol bindings. Ordinary builds use these
checked-in files with the Android toolchain.

After updating a pin, set `ANDROID_NDK_HOME` to the Linux NDK version configured
in `app/build.gradle.kts` and run
`app/src/main/cpp/refresh-wayland-client.sh` from the repository root. The script
uses the checked-out upstream revisions and requires a host C toolchain, Bash,
Git, tar, Meson, Ninja, pkg-config, Autoconf, Automake, Libtool, and the Expat
development package. Expat is used by the host scanner only.
