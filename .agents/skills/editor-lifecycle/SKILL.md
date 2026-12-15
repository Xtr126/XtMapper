---
name: editor-lifecycle
description: Keymap editor launch paths, save call sites, and resize/animation timing behavior. Use whenever modifying EditorUI, EditorActivity, EditorService, ShowKeymapService, or investigating saved component position resets.
---

# Editor Save Lifecycle

## Launch paths

- **MainActivity**: `MainActivity.startEditor()` starts `EditorActivity` with the selected profile extra. `EditorActivity.onCreate()` creates an `EditorUI` in `START_EDITOR` mode and calls `open()`, which attaches the editor view and calls `loadKeymapAndObserveSizeChanges()`.
- **Notification**: `TouchPointer` uses the `editorOverlay` setting to choose between an application overlay (`EditorService`) or an Activity (`EditorActivity`). Both the Activity and Service `PendingIntent`s include `selectedProfile`; `EditorService.onStartCommand()` falls back to `TouchPointer.currentSelectedProfile` and then `Default` only when that extra is absent.
- **Keyboard shortcut**: `KeyEventHandler.handleKeyboardShortcuts()` calls `IRemoteServiceCallback.launchEditor()`, implemented by `TouchPointer` to start `EditorService` with the selected profile extra. `EditorService` uses `editorOverlay` to present an overlay or forward to `EditorActivity`.

## Save & orientation-reload paths

`EditorUI.saveKeymap()` serializes each editor component with `toConfigLine()` and stores the resulting profile with the current key-container dimensions.

1. **`closeEditor()` (persists to storage)**: Calls `saveKeymap()` whenever the editor is in `START_EDITOR` mode, then tears down the editor UI (unregisters listeners, destroys settings view, removes editor view, invokes `onEditorClosed()` to finish the Activity or stop `EditorService`). Triggered by the Save menu action and `EditorActivity.onDestroy()` if the editor is still present. `closeEditor()` is **not** a reversible hide operation.
2. **`loadKeymapAndObserveSizeChanges()` (in-memory orientation reload)**: Installs a layout-change listener. Only when the orientation class genuinely changes between portrait and landscape (`(oldWidth > oldHeight) != (newWidth > newHeight)`) and a profile is already loaded, the listener calls `reloadKeymap(snapshotCurrentKeymap(oldWidth, oldHeight))` using an in-memory `KeymapProfile` snapshot—without calling `saveKeymap()`. Note that display-only `ShowKeymapService` also calls this method before showing its overlay, so the view is not attached on every call path.

## Possible orientation-reload & animation timing issue

`loadKeymap()` builds editor components from profile data. Components animate their views to stored positions during construction (e.g., regular keys animate for 1 second), and both `snapshotCurrentKeymap()` and `saveKeymap()` read positions from the live views.

If an orientation-class change occurs after components are created but before animations complete, `snapshotCurrentKeymap()` can capture intermediate live view positions (potentially near `(0,0)`) and pass that in-memory snapshot into `reloadKeymap()` (which is only persisted if `closeEditor()` / `saveKeymap()` subsequently runs). This is a hypothesis to verify, not a confirmed root cause for every reproduction. When investigating, compare orientation-class layout changes, `snapshotCurrentKeymap()` / `reloadKeymap()` invocations, component animation completion, and the coordinates captured before any later `closeEditor()` / `saveKeymap()` persistence.
