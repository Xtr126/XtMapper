---
name: logging-and-crash-reporting
description: Persistent file logging (XtLogger), opt-in shared log coordinator protocol, and XtCrash integration boundary constraints. Use when modifying XtLogger, log files/rotation, Environment metadata, or XtCrash crash-reporting integration.
---

# Logging and Crash Reporting

## Persistent file logging (`XtLogger`)

- Daily log files are written to `XtMapper/Logs` on shared storage (`XtMapper-Debug/Logs` for debug builds), enabled from the main screen by granting All-files access (Android 11+).
- Production `XtLogger` writes each process role (`app`, `shell`, `shizuku`, `root`) to its own `xtmapper[-role]-YYYY-MM-DD.log` file, wrapped in `SESSION START` / `SESSION END` markers, with bounded size, rotation, and retention.
- Session metadata records the detected runtime environment (`Environment.name`, applied by `RemoteServiceShell` and `MainActivity`).
- **Opt-in coordinator protocol**: Implements a single shared `xtmapper-YYYY-MM-DD.log` per date with a shared daily byte cap, no same-day rollover, and receipt-backed legacy migration. It is **not** enabled automatically in production; activation and merge acceptance require cross-UID Android exclusion/descriptor-close probes, physical-file telemetry/lifecycle/`END` evidence, and shell-server restart checks.

## Crash-reporting boundary (`XtCrash`)

- **Target design (not an existing integration in `XtMapper`)**:
  - `XtCrash` prepares the canonical crash report, constructs destination URLs (GitHub/GitLab issue URLs, email, custom), and exposes the prepared report and URL through its public contract.
  - `XtMapper` handles application logging (`XtLogger`) and session metadata (`Environment.name`), would receive the prepared report and URL from `XtCrash`, and must retain its existing Android reporting fallbacks. `XtMapper` must **never** reconstruct destination URLs itself.
  - Before integrating, contributors must verify that the selected `XtCrash` artifact version supports the required routing and report-action APIs.
- **Report-action handler constraints**:
  - Runs in the separate `:xtcrash_error` process: use class-based / `Serializable` configuration only—never a live object, lambda, or singleton from the main app process.
  - Results must distinguish: durably accepted / not handled / definite failure before acceptance / uncertain (acceptance may already have occurred). Never trigger automatic duplicate reporting on an uncertain handoff.
  - Perform bounded acceptance work only; never block on diagnostic export, browser navigation, page loading, or remote submission.
  - Preserve destination-specific fallbacks (no destination → Android Sharesheet; email → email flow; GitHub/GitLab → `XtCrash`-generated issue URL; custom → configured sender). After acceptance or uncertain acceptance, Android sharing is user-triggered only.
  - If a Linux host browser handoff is implemented, internal status `link_delivered` means only that the URL was handed off to the default-browser mechanism ("Link delivered to the default browser on Linux."), not that a page loaded or an issue was submitted. Keep diagnostic-export status independent of browser-handoff status.
