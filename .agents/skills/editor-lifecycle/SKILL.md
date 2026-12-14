---
name: editor-lifecycle
description: Keymap editor launch paths, save call sites, and resize/animation timing behavior. Use whenever modifying EditorUI, EditorActivity, EditorService, ShowKeymapService, or investigating saved component position resets.
---

# Editor Save Lifecycle

## Launch paths

- **MainActivity**: `MainActivity.startEditor()` starts `EditorActivity` with the selected profile extra. `EditorActivity.onCreate()` creates an `EditorUI` in `START_EDITOR` mode and calls `open()`, which attaches the editor view and calls `loadKeymapAndObserveSizeChanges()`.
- **Notification**: `TouchPointer` uses the `editorOverlay` setting to choose between an application overlay (`EditorService`) or an Activity (`EditorActivity`). The Activity `PendingIntent` includes the selected profile; the Service `PendingIntent` currently does not, so `EditorService.onStartCommand()` falls back to `Default` when that extra is absent.
- **Keyboard shortcut**: `KeyEventHandler.handleKeyboardShortcuts()` calls `IRemoteServiceCallback.launchEditor()`, implemented by `TouchPointer` to start `EditorService` with the selected profile extra. `EditorService` uses `editorOverlay` to present an overlay or forward to `EditorActivity`.

## Save call sites

`EditorUI.saveKeymap()` serializes each editor component with `toConfigLine()` and stores the resulting profile with the current key-container dimensions. It is reached in two ways:

1. **`closeEditor()`**: Saves whenever the editor is in `START_EDITOR` mode, then tears down the editor UI (unregisters listeners, destroys settings view, removes editor view, invokes `onEditorClosed()` to finish the Activity or stop `EditorService`). Triggered by the Save menu action and `EditorActivity.onDestroy()` if the editor is still present. `closeEditor()` is **not** a reversible hide operation.
2. **`loadKeymapAndObserveSizeChanges()`**: Installs a layout-change listener. Whenever key-container bounds change and a profile is already loaded, the listener saves the current components and calls `reloadKeymap()` to rebuild them for the new dimensions. Note that display-only `ShowKeymapService` also calls this method before showing its overlay, so the view is not attached on every call path.

## Possible resize & animation timing issue

`loadKeymap()` builds editor components from profile data. Components animate their views to stored positions during construction (e.g., regular keys animate for 1 second), and `saveKeymap()` reads positions from the live views.

If the key container resizes after components are created but before animations complete, the layout listener can serialize intermediate positions (potentially near `(0,0)`) and then reload from that just-saved profile. This is a hypothesis to verify, not a confirmed root cause for every reproduction. When investigating, compare container size-change events, component animation completion, `saveKeymap()` calls, and the coordinates emitted per component.
