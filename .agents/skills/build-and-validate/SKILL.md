---
name: build-and-validate
description: Build, run JVM/native host tests, run Android instrumentation tests, and prepare validation summaries for XtMapper changes and pull requests. Use whenever building, testing, linting, setting up an Android test device, or validating changes before merge.
---

# Build and Validate XtMapper

Follow [BUILDING.md](../../../BUILDING.md) for SDK, NDK, JDK, and git submodule setup. Use the checked-in Gradle wrapper (`./gradlew`). Point `ANDROID_HOME` or an ignored `local.properties` at the SDK, and keep machine-specific paths and signing files out of commits.

## Standard local checks

For app code or build changes, run:

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

For native (`app/src/main/cpp/`) changes, run the Linux host suites with CMake and a C++ compiler. Set `JAVA_HOME` to your JDK and `ANDROID_NDK_HOME` to the configured NDK directory before running the diagnostics suite:

```sh
cmake -S app/src/hostTest/cpp -B build/hostTest -DCMAKE_BUILD_TYPE=Debug
cmake --build build/hostTest --parallel
ctest --test-dir build/hostTest --output-on-failure

cmake -S app/src/hostTest/nativeDiagnostics -B build/hostNativeDiagnostics -DCMAKE_BUILD_TYPE=Debug
cmake --build build/hostNativeDiagnostics --parallel
ctest --test-dir build/hostNativeDiagnostics --output-on-failure --timeout 10
```

CI runs the host native suites, JVM tests, and debug builds. Review workflow results and link to reports for failures.

## Android device setup & instrumentation

1. Run `adb devices -l` and authorize the debug host. With multiple devices, target one with `adb -s SERIAL` and set `ANDROID_SERIAL` for Gradle commands.
2. Unlock the device for UI and overlay tests. Grant overlay permission and configure the privileged startup method relevant to the PR (rooted device, Shizuku, or shell startup on Waydroid).
3. Use a device with a physical keyboard and mouse when validating real device discovery, grabs, or event delivery.

Put instrumentation tests under `app/src/androidTest/java/` matching the package under test, using AndroidX Test's `AndroidJUnitRunner`. Assert observable behavior and restore any modified app state or resources.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest
```

The debug app ID is `xtr.keymapper.debug` and the test APK ID is `xtr.keymapper.debug.test`. Run a focused test with:

```sh
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=fully.qualified.TestClass
```

Always verify `app/build/outputs/androidTest-results/connected/debug/TEST-*.xml` (or run `adb -s SERIAL shell am instrument -w -e class fully.qualified.TestClass xtr.keymapper.debug.test/androidx.test.runner.AndroidJUnitRunner`): Gradle can exit `0` (`BUILD SUCCESSFUL`) even when the XML reports `testRunFailed` (`Process crashed`).

When testing `AlertDialog` buttons via `getButton(...).performClick()`, call `instrumentation.waitForIdleSync()` before asserting dismissal or callback side effects, since `AlertDialog` dispatches button clicks asynchronously through `ButtonHandler`.

Tests such as `ShellServiceControlsTest` require both `appops set xtr.keymapper.debug SYSTEM_ALERT_WINDOW allow` and `pm grant xtr.keymapper.debug android.permission.POST_NOTIFICATIONS` (after `pm clear`, missing notifications skips them). Restore both afterward.

For tests that trigger `RemoteServiceHelper.prepareForBackendSwitch()` (e.g., via `MainActivity.selectInputMode()`), guard with `assumeFalse(RemoteServiceHelper.hasLiveShellService())` and `assumeFalse(RemoteServiceHelper.isShellServiceAuthenticationPending())`, and restore state with `RemoteServiceHelper.snapshotBackendStateForTest()` / `restoreBackendStateForTest(...)` instead of only saving `useShizuku`.

For timing or startup failures, use the `service-debugging` skill to capture both app and server logs.

## Coverage & PR reporting requirements

- Add instrumentation tests when behavior depends on Android framework integration (Binder lifecycle, permissions, overlay/editor interactions, JNI event delivery). Put pure parsing and state transitions in JVM or host native tests. For scenarios requiring specific hardware or privileges, run the relevant checks on a matching device and record the manual steps alongside the automated coverage.
- Report exact commands and results in the PR. For device runs, include Android version, device or Waydroid configuration, startup mode, exercised scenarios, and manual steps alongside automated coverage where hardware or privileges are required. Explicitly identify blocked or unverified scenarios. APK compilation alone does not verify device execution.
- A human reviewer must inspect generated code and its validation before merge, focusing on permission/process boundaries, error/teardown paths, and effects on existing mappings.
