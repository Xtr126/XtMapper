# Working on XtMapper

XtMapper maps keyboard and mouse input to Android touch. Application code lives in
`app/src/main/java/xtr/keymapper/`, Binder interfaces in `app/src/main/aidl/`,
and native input code in `app/src/main/cpp/` (built by `app/Android.mk`).

- Keep changes focused and preserve unrelated edits. Put user-facing UI and toast
  strings in resources.
- Preserve stored mappings and metadata when toggling a profile. Shell startup
  selects Default independently of the last selected profile, and accepts both
  `uid=2000` (`SHELL_UID`) and `uid=0` (`ROOT_UID`) for non-Wayland Binder
  authentication and Android 14+ launch-UID checks (keep `--native-wayland-fd`
  restricted to `uid=2000`, matching `wayland_launcher.cpp`). Do not work around
  auth checks with `adb unroot` when `uid=0` is needed for `/dev/uinput` or
  `/dev/input/event*`.
- Keep mouse connection state on the main handler. Discovery, a successful device
  open, and delivered events are distinct. Preserve native descriptor/thread
  ownership and service teardown.
- Use [development setup](docs/development.md) and [validation](docs/validation.md).
  Report what ran, what passed, and what still needs device verification.
- Open and future PRs need instrumentation tests when the changed behavior
  depends on Android runtime integration. A human must review generated code
  and its validation before merge.

For startup or input issues, follow [service debugging](docs/service-debugging.md)
and capture both app and server logs. For editor changes, read the
[editor save lifecycle](docs/editor-lifecycle.md).
