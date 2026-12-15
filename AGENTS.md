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
- Use the [`build-and-validate`](.agents/skills/build-and-validate/SKILL.md) skill
  for development setup, instrumentation, and pre-merge validation. Report what ran,
  what passed, and what still needs device verification.
- Open and future PRs need instrumentation tests when the changed behavior
  depends on Android runtime integration. A human must review generated code
  and its validation before merge.

Project skills live in `.agents/skills/` (symlinked at `.claude/skills/`):

- [`build-and-validate`](.agents/skills/build-and-validate/SKILL.md) — build, JVM/host native tests, Android instrumentation, and PR validation
- [`service-debugging`](.agents/skills/service-debugging/SKILL.md) — startup, Binder handoff, and mouse input debugging (capture both app and server logs)
- [`waydroid`](.agents/skills/waydroid/SKILL.md) — Waydroid native Wayland capture architecture, diagnostics, and shell startup auth
- [`editor-lifecycle`](.agents/skills/editor-lifecycle/SKILL.md) — keymap editor launch paths, save call sites, and resize/animation timing
- [`kotlin-input-reader`](.agents/skills/kotlin-input-reader/SKILL.md) — `EvdevReader` input monitor architecture and validation
- [`logging-and-crash-reporting`](.agents/skills/logging-and-crash-reporting/SKILL.md) — `XtLogger` persistent logging and `XtCrash` integration boundary

