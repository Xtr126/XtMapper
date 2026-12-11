---
name: service-debugging
description: Debug XtMapper startup, Binder handoff, shell server crashes, and mouse/keyboard input delivery issues using synchronized app and server logcat captures. Use whenever troubleshooting "connecting to server", missing input, shell startup crashes, or service lifecycle issues.
---

# Debugging Startup and Mouse Input

Use this workflow when XtMapper stays on "connecting to server," detects a mouse without receiving input in Java, crashes during shell startup, or hits service-related issues. Commands below target the debug package `xtr.keymapper.debug`.

## 1. Capture both app and server logs

Build and install the debug APK, then open XtMapper once so it regenerates `xtMapper.sh` with the current APK and native library paths (always regenerate after reinstalling or updating).

Start logcat in a separate host terminal **before** starting the server (the script's built-in `--pid` logcat misses app-process logs like Binder receipt and profile activation):

```bash
adb logcat -v threadtime 'xtmapper-startup:V' 'xtmapper-server:V' 'xtmapper-evdev:V' 'xtmapper-mouse-lifecycle:V' 'XtMapperMouse:V' 'TouchPointer:V' 'startServer:V' 'AndroidRuntime:E' '*:S' | tee xtmapper-debug.log
```

Start the shell server in another terminal:

```bash
adb shell sh /sdcard/Android/data/xtr.keymapper.debug/files/xtMapper.sh
```

Enable the profile, move the mouse, reproduce the failure, then stop capture with Ctrl+C. Record device/Android version, profile name, pointer mode, activation method (shell/root/Shizuku), and whether it was a fresh server launch. Quote `'*:S'` so the host shell does not expand it.

| Tag | What it reveals |
| --- | --- |
| `xtmapper-startup` | `MainActivity` shell marker/Binder receipt, service selection, profile disabled state, `startServer()` calls |
| `xtmapper-server` | Shell launch result, evdev discovery queued to main handler, service construction, JNI return values, shutdown |
| `xtmapper-evdev` | Kotlin event monitor opens, access/read failures, disconnects, owner-thread shutdown |
| `xtmapper-mouse-lifecycle` | Discovery, service connect/disconnect, deferred/skipped opens, retries, success |
| `XtMapperMouse` | Native device opening, FDs, `EVIOCGRAB`, input reads, JNI callback diagnostics |
| `TouchPointer`, `startServer` | App-side connection warnings and exceptions |
| `AndroidRuntime` | Fatal Java/Kotlin exceptions |

For crashes with missing context, immediately dump unfiltered buffers:

```bash
adb logcat -b main -b system -b crash -d -v threadtime > xtmapper-full.log
```

### Emulator & reinstall caveats

- **`EACCES` overwriting `xtMapper.sh` after reinstall**: Stale esdfs/FUSE dentry after UID change.
  - With a root `adbd` shell (`adb root`): `adb shell '[ -w /proc/sys/vm/drop_caches ] && rm -f /sdcard/Android/data/xtr.keymapper.debug/files/xtMapper.sh && sync && echo 2 > /proc/sys/vm/drop_caches'`, then relaunch the app.
  - When `adbd` runs as UID 2000 but root is available via `su`: `adb shell "su -c '[ -w /proc/sys/vm/drop_caches ] && rm -f /sdcard/Android/data/xtr.keymapper.debug/files/xtMapper.sh && sync && echo 2 > /proc/sys/vm/drop_caches'"`, then relaunch the app.
  - Without root: `adb reboot`, then relaunch XtMapper to regenerate `xtMapper.sh`.
- **`uid=0` vs `uid=2000`**: Both pass non-Wayland Binder authentication and Android 14+ launch checks. On emulators where `uid=2000` cannot write `/dev/uinput`, run `xtMapper.sh` under `adb root` (`uid=0`) rather than `adb unroot`.

## 2. Follow startup in stages

1. **Shell launches app**: `shell startup` with `autoLaunch=true`, Binder delivery, activity launch result.
2. **App receives Binder**: `MainActivity.onCreate` logs Binder receipt (`shellMarker=true binderPresent=true`), then hands the Binder to `RemoteServiceHelper.setAuthenticatedShellServiceBinder` (when Android exposes a verified launching UID) or `RemoteServiceHelper.authenticateShellServiceBinder` (challenge callback path) before validating and caching it.
3. **Profile activation**: Check `connectRemoteService`, callback, and `disabled`. `profile disabled; startServer skipped` means no input service is created (enable via card menu). Shell init selects `Default` (see `waydroid` skill `references/shell-startup.md`).
4. **Server receives startup**: `startServer: requested`, main-handler execution, `InputService` construction, mouse lock setup, connection to mouse lifecycle state.
5. **Discovery joins service**: `waiting for input service` (discovery first) or `waiting for device discovery` (service first) are both normal until `connect` follows. Repeated relative events in the same state are suppressed; each failed open is still logged and retries.
6. **Device opens & events reach Java**: Lifecycle open attempt -> JNI call & nonnegative FD -> grab/read/callback diagnostics. A nonnegative FD proves `open()`, not grab/read/JNI delivery.

## 3. Separate kernel detection from event delivery

Inspect kernel input independently when needed (note an exclusive grab can hide events from a second reader):

```bash
adb shell getevent -lp
adb shell getevent -lt /dev/input/event10
```

Narrow by where logs stop:
- Discovery but no `connect`: service startup / profile activation.
- Negative JNI FD: native errno / permissions.
- Open succeeds, grab fails: `EVIOCGRAB` diagnostics.
- Reads occur, Java sees nothing: JNI callback diagnostics / exceptions.

## 4. Known findings & regression checks

- **Server cursor fallback**: On Android 15+ (`SDK_INT >= 35`) when running outside the app UID, and whenever `IWindowManager.openSession` rejects the server cursor overlay on Android 14 QPR3+ (e.g. `Unknown pid=… uid=2000`), the server skips or disables the server cursor window and delegates cursor rendering to the client via the `startServer()` callback on its main handler without altering the saved pointer mode (`POINTER_OVERLAY` stays overlay-only without opening `uinput`, `POINTER_COMBINED` retains `uinput` alongside the client overlay, and `POINTER_SYSTEM` skips client overlay callbacks). Look for `Server cursor unavailable` (server) and `Attached client cursor overlay` (app).
  - Opt-in device test (install debug APK with `adb install -r` and test APK with `adb install -r -t`):
    ```bash
    adb shell am instrument -w -e shellCursorFallbackTest true \
      -e class xtr.keymapper.server.ShellCursorFallbackTest \
      xtr.keymapper.debug.test/androidx.test.runner.AndroidJUnitRunner
    ```
- **Local unit tests**:
  ```bash
  ./gradlew :app:testDebugUnitTest --tests xtr.keymapper.server.MouseDeviceConnectionTest --tests xtr.keymapper.keymap.KeymapProfilesTest --console=plain
  ```
