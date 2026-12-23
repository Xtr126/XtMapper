# Wayland client dependencies

Initialize the upstream submodules from the XtMapper repository root with
`git submodule update --init --recursive`. The recorded commits pin these releases:

| Submodule | Release | Mirror | Upstream license files |
| --- | --- | --- | --- |
| [Wayland](https://gitlab.freedesktop.org/wayland/wayland) | 1.24.0 | [XtMapper-dev/wayland](https://github.com/XtMapper-dev/wayland) | `wayland/COPYING` |
| [libffi](https://github.com/libffi/libffi) | 3.4.6 | [XtMapper-dev/libffi](https://github.com/XtMapper-dev/libffi) | `libffi/LICENSE` |
| [wayland-protocols](https://gitlab.freedesktop.org/wayland/wayland-protocols) | 1.50 | [XtMapper-dev/wayland-protocols](https://github.com/XtMapper-dev/wayland-protocols) | `wayland-protocols/COPYING` and the individual protocol XML files |

`.gitmodules` points to the read-only GitHub mirrors under
`https://github.com/XtMapper-dev/*` for CI reliability (for example, when
`gitlab.freedesktop.org` experiences transient outages). The upstream links
above remain the canonical references.

The monthly workflow
[`.github/workflows/sync-third-party-mirrors.yml`](../../../../../.github/workflows/sync-third-party-mirrors.yml)
runs on the 1st of each month (and via `workflow_dispatch`) to:

1. Fetch branches and tags from each upstream repository and push updates to
   `XtMapper-dev/*` when the optional `MIRROR_SYNC_TOKEN` repository secret is
   configured with push access to those mirror repositories.
2. Check each submodule's pinned commit against the latest stable upstream
   release tag and open or update a single pull request against `dev` on branch
   `chore/update-third-party-submodules` when newer releases are available.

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
