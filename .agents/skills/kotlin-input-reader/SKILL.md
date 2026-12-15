---
name: kotlin-input-reader
description: Architecture, protocol decoding, JVM tests, and shell instrumentation for EvdevReader (Kotlin evdev input monitor replacing system getevent). Use when modifying EvdevReader, evdev event parsing, or debugging input device monitoring.
---

# Kotlin Input Monitor (`EvdevReader`)

`EvdevReader` replaces the system `getevent` subprocess dependency (issue #216). It enumerates `/dev/input/event*` using Android's Java `Os.open`, `Os.poll`, and `Os.read` APIs without launching `getevent`, preloading a helper, or adding JNI/C/C++ code. Existing native mouse and exclusive keyboard-grab paths remain in use; generated NDK constants/labels (PR #239) provide labels independently of system utilities.

## Architecture & invariants

- One worker owns all nonblocking descriptors, polls for at most 250 ms, and rescans every 1 s for hotplug or retry.
- Closing requests termination; the worker closes all descriptors in `finally`.
- Device open/read/disconnect failures log under `xtmapper-evdev` without logging every input event. A successful `open()` alone does not establish event delivery.
- Decoder handles native endianness, 16-byte (32-bit) and 24-byte (64-bit) `input_event` records, partial reads, batches, and signed relative values, formatting the existing `device: EV_KEY KEY_W DOWN` protocol for mapping/editor listeners.
- Mouse discovery stays queued to the main handler. Exclusive grabs route through the native readers. Optional Cage stdin protocol is selected before reader construction.
- Known limits: kernel `SYN_DROPPED` recovery and releasing held mappings after device loss are not implemented by this monitor.

## Local checks

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest --console=plain
```

JVM tests cover ABI/endianness, fragmented/batched records, repeat/release and unknown labels, signed mouse values, device removal, and descriptor ownership on shutdown.

## Shell instrumentation

On an unlocked test device where ADB shell can run `app_process` and register a virtual keyboard with `/system/bin/uinput`:

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=xtr.keymapper.server.input.EvdevReaderDeviceTest \
  -Pandroid.testInstrumentationRunnerArguments.evdevDeviceTest=true
```

Runs the production reader under shell UID, asserting F24 press/release delivery from real evdev nodes, descriptor closure on unplug, delivery after reconnect, and closure/delivery across reader restart. Uses `dumpsys input` to identify its virtual keyboards; may send F24 to the foreground app, so run on a test device only.

## Device validation checklist

- Exercise shell, root, and Shizuku access (including denied device opens and retry after access returns); verify actual key delivery after open.
- Test 32-bit and 64-bit server processes where available; test keyboard repeat/release, mouse movement/wheel, and multiple input devices.
- Unplug/replug devices including event-path reuse; verify discovery, reconnect, and no FD growth.
- Stop/restart mapping, reopen editor, stop service, and test exclusive keyboard/mouse grabbing (no double-delivery or interference with native grab teardown).
- Verify optional Cage stdin and mouse handling, including startup mode selection.
- For OxygenOS / Android 16 (issue #216), test editor create/save/close, WASD, tap, shooting-mode toggle, pause/resume, and editor shortcuts while capturing app/server logs + `xtmapper-evdev`.
