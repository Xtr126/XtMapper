---
name: waydroid
description: Waydroid native Wayland capture backend, standalone WaylandCaptureDiagnostics procedure, and Waydroid shell startup authentication/profile rules. Use when working on Waydroid mode, libxtmapper_wayland, wayland_launcher, RemoteServiceShell Waydroid startup, or Wayland capture diagnostics.
---

# Waydroid Capture & Shell Startup

XtMapper's Waydroid capture runs an Android-native Wayland client (`libxtmapper_wayland.so`) inside the Android container, connecting to Waydroid's host compositor socket and mapping a transparent overlay (`org.xtmapper.WaylandCapture`) above the Waydroid window. `cage-xtmapper` is discontinued upstream; legacy Cage stdin support is retained only for optional community forks.

## Key invariants

- **Detection & mode**: Detect Waydroid via Android `SystemProperties` (`waydroid.tools_version`, `waydroid.xdg_runtime_dir`, `waydroid.wayland_display`; ignore literal `None` and generic `ro.hardware.egl=mesa`). Do not read host `/var/lib/waydroid/waydroid.prop`. Keep environment detection independent of selected launch mode (Root / Shizuku / Waydroid) and input backend.
- **Launcher & UID auth**: `start-waydroid.sh` runs via `sudo waydroid shell` (augmenting `BOOTCLASSPATH`, `-Djava.class.path`, `-Djava.library.path`). `wayland_launcher` opens the compositor socket as UID 0 and drops to UID 2000 (`SHELL_UID`) before exec; keep `--native-wayland-fd` restricted to `uid=2000`. Non-Wayland shell startup accepts `uid=2000` or `uid=0`.
- **Capture ownership**: One native dispatch thread owns all Wayland objects; Binder/main-handler calls enqueue commands (`connect`, `setCaptureVisible`, `close`) with generation tracking. Never block Android's main looper. Hide releases locks/confinement and held mapped inputs, then commits a null buffer to unmap (never `set_minimized`).
- **Profile provenance**: Native Wayland uses physical evdev key codes + NDK-generated labels. Do not silently feed legacy Cage XKB-symbol profiles into the native backend; require explicit copy-and-rebind migration.
- **Instrumentation tests**: Waydroid-mode `startPointer` tests must include `ProfileShortcuts` entries so `KeymapProfile.isNativeWaylandReady()` returns `true` (otherwise `offerWaydroidProfileMigration` intercepts `startPointer`). Run `waydroid prop set persist.waydroid.width`/`height` as the **session user** (not `sudo`/`pkexec`, which reports `WayDroid session is stopped`); changes apply live inside the running container without restarting it.
- **Privileged inspection & helpers**: When host `sudo` is password-gated, use `pkexec waydroid shell` (e.g., to inspect app `shared_prefs/` when `run-as` fails with `setegid(AID_PACKAGE_INFO)` on Waydroid Android 17). Launch persistent UID 0 test helpers such as `ShellAuthScenario` with `nohup setsid` so exiting `waydroid shell` does not send `SIGHUP`.

## Standalone Wayland capture diagnostics

Use `xtr.keymapper.wayland.WaylandCaptureDiagnostics` (`org.xtmapper.WaylandCaptureDiagnostics`, shows 10 s / hides 5 s / shows 10 s) to test compositor connection, focus, and placement independently of input mapping:

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -v threadtime 'xtmapper-wayland-diagnostics:V' 'AndroidRuntime:E' '*:S'
```

Inside `sudo waydroid shell` (or `adb shell` for UID 2000 comparison):

```sh
id; id -Z; getenforce
runtime=$(getprop waydroid.xdg_runtime_dir)
display=$(getprop waydroid.wayland_display)
case "$display" in /*) endpoint=$display ;; *) endpoint=$runtime/$display ;; esac
ls -ldZ "$runtime" "$endpoint"
grep -F "$endpoint" /proc/self/mountinfo

pkg=xtr.keymapper.debug
apk=$(pm path "$pkg" | sed -n '1s/^package://p')
package_info=$(dumpsys package "$pkg")
lib_base=$(printf '%s\n' "$package_info" | sed -n 's/^    legacyNativeLibraryDir=//p')
abi=$(printf '%s\n' "$package_info" | sed -n 's/^    primaryCpuAbi=//p')
case "$abi" in
  arm64-v8a) isa=arm64 ;; armeabi-v7a|armeabi) isa=arm ;; x86|x86_64) isa=$abi ;;
  *) echo "Unsupported APK ABI: $abi" >&2; exit 1 ;;
esac
/system/bin/app_process "-Djava.class.path=$apk" "-Djava.library.path=$lib_base/$isa" \
  / xtr.keymapper.wayland.WaylandCaptureDiagnostics
```

If `BOOTCLASSPATH` is missing in a fresh Waydroid shell, export the running image's `BOOTCLASSPATH` (e.g. from `adb shell 'printf "%s\n" "$BOOTCLASSPATH"'`). Keep socket permissions and SELinux policy untouched.

Exit codes: `0` = both shows committed and received keyboard + pointer enter; `2` = invalid config; `3` = socket connect failed; `4` = capability exchange failed; `5` = surface/dispatch failed; `6` = missing focus on either show.

## Detailed specifications

Read these references when modifying the Wayland capture backend or shell startup authentication:
- [Capture architecture & validation spec](references/capture-architecture.md)
- [Shell startup authentication & auto-start spec](references/shell-startup.md)
