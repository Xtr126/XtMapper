package xtr.keymapper.editor

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import xtr.keymapper.IRemoteService
import xtr.keymapper.OnKeyEventListener
import xtr.keymapper.R
import xtr.keymapper.Utils
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.editor.component.Camera
import xtr.keymapper.editor.component.Crosshair
import xtr.keymapper.editor.component.MouseWalk
import xtr.keymapper.editor.component.RightClick
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.keymap.ProfileKeySemantics
import xtr.keymapper.log.XtLogger
import xtr.keymapper.macro.MacroIdUtils
import xtr.keymapper.macro.MacroStatus
import xtr.keymapper.macro.MacroView
import xtr.keymapper.server.RemoteServiceHelper

class EditorUI(
    private val context: Context,
    private val editorCallback: EditorCallback?,
    private val profileName: String?,
    private val startMode: Int,
    private val importExportComposeView: ComposeView?
) : OnKeyEventListener.Stub() {

    // Receives keyboard input while editing a key binding
    private var keyInFocus: KeyInFocusListener? = null

    private val mHandler = Handler(Looper.getMainLooper())

    /* The active keymap config and a backup copy */
    private var profile: KeymapProfile? = null
    private var profileBackup: Set<String>? = null
    private var loadedCoordinateWidth = 0
    private var loadedCoordinateHeight = 0

    private var overlayOpen = false
    private var embeddedContainer: ViewGroup? = null
    private var stoppedShowKeymapService = false

    // The settings/catalog UI (hidden in SHOW_KEYMAP_ONLY mode)
    private val settingsOverlay: SettingsOverlay?

    // The main editor view and the container holding all key buttons
    private val mainView: ViewGroup?
    private val keysContainerView: ViewGroup

    private var macroDialog: MacroDialog? = null
    private var activeMacroCleanup: ((restoreEditorListeners: Boolean) -> Unit)? = null
    private var pendingMacroResize: Pair<Int, Int>? = null

    private val editorUiComponents = EditorUiComponentList()

    // IPC connection to the remote service that captures raw input
    private var mService: IRemoteService? = null

    init {
        val layoutInflater = context.getSystemService(LayoutInflater::class.java)

        if (startMode != SHOW_KEYMAP_ONLY) {
            settingsOverlay = SettingsOverlay(context, startMode) { profile?.keySemantics == ProfileKeySemantics.PHYSICAL_EVDEV }
            mainView = settingsOverlay.createView(layoutInflater)
            keysContainerView = settingsOverlay.binding.keyContainer

            settingsOverlay.inflateMenuResource(startMode, layoutInflater)
            settingsOverlay.setOnActionSelectedListener { id: Int ->
                this.onActionSelected(
                    id
                )
            }
        } else {
            keysContainerView = object : FrameLayout(context) {
                override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
                    if (embeddedContainer != null) false else super.dispatchTouchEvent(ev)

                override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
                    if (embeddedContainer != null) false else super.dispatchGenericMotionEvent(event)
            }
            keysContainerView.setLayoutParams(
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            settingsOverlay = null
            mainView = null
        }
    }

    fun unregisterOnKeyEventListener() {
        settingsOverlay!!.onUnRegisterKeyEventListener()
        if (mService != null) {
            try {
                mService!!.unregisterOnKeyEventListener(this)
                mService!!.resumeMouse()
                mService!!.reloadKeymap()
            } catch (_: RemoteException) {
            }
        }
        mService = null
    }

    @Throws(RemoteException::class)
    fun registerOnKeyEventListener(service: IRemoteService?) {
        mService = service
        mService!!.registerOnKeyEventListener(this)
        settingsOverlay!!.onRegisterKeyEventListener()
        mService!!.pauseMouse()
    }

    fun interface KeyInFocusListener {
        fun setText(key: String?)
    }

    fun open(overlayWindow: Boolean) {
        embeddedContainer = null
        settingsOverlay!!.overlayWindow = overlayWindow
        if (startMode != SHOW_KEYMAP_ONLY) stopShowKeymapService()
        if (mainView!!.windowToken == null && mainView.parent == null) if (overlayWindow) openOverlayWindow()
        else {
            overlayOpen = false
            if (context is EditorActivity) (context as Activity).setContentView(mainView)
            else  // For MainActivity
                (context as Activity).addContentView(
                    mainView,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
        }

        mainView.isFocusable = true
        mainView.isFocusableInTouchMode = true
        mainView.setOnKeyListener { _, keyCode, event -> onKey(keyCode, event!!) }

        loadKeymapAndObserveSizeChanges()
    }

    fun openInContainer(container: ViewGroup) {
        val root = mainView ?: return
        embeddedContainer = container
        overlayOpen = false
        settingsOverlay?.overlayWindow = false
        (root.parent as? ViewGroup)?.removeView(root)
        container.addView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.isFocusable = true
        root.isFocusableInTouchMode = true
        root.setOnKeyListener { _, keyCode, event -> onKey(keyCode, event!!) }
        root.requestFocus()
        loadKeymapAndObserveSizeChanges()
    }

    fun openSettings() {
        stopShowKeymapService()
        (context as MainActivity).addContentView(
            mainView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun stopShowKeymapService() {
        stoppedShowKeymapService = true
        context.stopService(Intent(context, ShowKeymapService::class.java))
    }

    fun showControls(alpha: Float) {
        embeddedContainer = null
        openOverlayWindow(alpha)
    }

    fun showControlsInContainer(container: ViewGroup, alpha: Float) {
        if (startMode != SHOW_KEYMAP_ONLY) return
        embeddedContainer = container
        overlayOpen = false
        (keysContainerView.parent as? ViewGroup)?.removeView(keysContainerView)
        val targetAlpha = if (alpha > 0f && alpha <= 0.8f) alpha else 0.2f
        keysContainerView.alpha = targetAlpha
        keysContainerView.isClickable = false
        keysContainerView.isFocusable = false
        container.addView(
            keysContainerView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        loadKeymapAndObserveSizeChanges()
    }

    private fun resolveTargetDimensions(): Pair<Int, Int> {
        val embedded = embeddedContainer
        if (embedded != null) {
            val w = keysContainerView.width.takeIf { it > 0 } ?: embedded.width
            val h = keysContainerView.height.takeIf { it > 0 } ?: embedded.height
            if (w > 0 && h > 0) return Pair(w, h)
        }
        val (realWidth, realHeight) = getRealScreenDimensions()
        val targetWidth =
            if (keysContainerView.width > 0 && Math.abs(keysContainerView.width - realWidth) <= 200) realWidth
            else if (keysContainerView.width > 0) keysContainerView.width
            else realWidth
        val targetHeight =
            if (keysContainerView.height > 0 && Math.abs(keysContainerView.height - realHeight) <= 200) realHeight
            else if (keysContainerView.height > 0) keysContainerView.height
            else realHeight
        return Pair(targetWidth, targetHeight)
    }

    @Suppress("DEPRECATION") // The pre-Android 11 fallback uses the legacy display metrics API.
    private fun getRealScreenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val displayManager = context.getSystemService(DisplayManager::class.java)
            val display = try {
                context.display
            } catch (_: UnsupportedOperationException) {
                null
            } ?: keysContainerView.display
                ?: displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            val displayContext = context.createDisplayContext(display)
            val bounds = displayContext.getSystemService(WindowManager::class.java)
                .maximumWindowMetrics.bounds
            Pair(bounds.width(), bounds.height())
        } else {
            val wm = context.getSystemService(WindowManager::class.java)
            val display = wm.defaultDisplay
            val metrics = DisplayMetrics()
            display.getRealMetrics(metrics)
            Pair(metrics.widthPixels, metrics.heightPixels)
        }
    }

    @Suppress("DEPRECATION") // TYPE_SYSTEM_ALERT is needed on Android versions before O.
    private fun openOverlayWindow(alpha: Float = -1f) {
        val overlayView =
            (if (startMode == SHOW_KEYMAP_ONLY) keysContainerView else mainView)!!
        if (overlayOpen) {
            removeView(overlayView)
        }

        val mWindowManager = context.getSystemService(WindowManager::class.java)
        val mParams =
            if (startMode == SHOW_KEYMAP_ONLY) Utils.getPointerLayoutParams(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT) else windowManagerLayoutParams()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            mParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        if (startMode == SHOW_KEYMAP_ONLY) {
            val targetAlpha = if (alpha > 0f && alpha <= 0.8f) alpha else 0.2f
            mParams.alpha = targetAlpha
            overlayView.setAlpha(1.0f)
            Utils.applyEmptyTouchableRegion(overlayView)
        } else {
            if (alpha < 1 && alpha > 0) overlayView.setAlpha(alpha)
        }

        mWindowManager.addView(overlayView, mParams)
        overlayOpen = true
        if (startMode != SHOW_KEYMAP_ONLY) hideSystemBars()
    }

    @Suppress("DEPRECATION") // Legacy window type and flags are required below Android O.
    private fun windowManagerLayoutParams(): WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
        WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR,
        PixelFormat.TRANSLUCENT
    )

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val overlayView =
                (if (startMode == SHOW_KEYMAP_ONLY) keysContainerView else mainView)!!
            val windowInsetsController = overlayView.getWindowInsetsController()
            if (windowInsetsController != null) {
                windowInsetsController.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                windowInsetsController.hide(WindowInsets.Type.systemBars())
            }
        }
    }

    fun onKey(keyCode: Int, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val key = if (profile?.keySemantics == ProfileKeySemantics.PHYSICAL_EVDEV) {
            ProfileKeySemantics.physicalKey(event.scanCode)?.removePrefix("KEY_")
        } else {
            KeyUtils.resolveKeyName(keyCode, event)
        } ?: return false
        if (macroDialog != null) {
            macroDialog!!.onKey(key)
            return true
        } else if (keyInFocus != null) {
            keyInFocus!!.setText(key)
            keyInFocus = null
            return true
        }
        return false
    }

    override fun onKeyEvent(event: String) {
        // e.g.: /dev/input/event3: EV_KEY KEY_X DOWN
        val inputEvent =
            event.split("\\s+".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()
        val evIndex = inputEvent.indexOf("EV_KEY")
        if (evIndex == -1 || evIndex + 2 >= inputEvent.size) return
        val code = inputEvent[evIndex + 1]
        val action = inputEvent[evIndex + 2]

        if (!code.contains("KEY_")) return
        if (action != "DOWN" && action != "00000001") return

        val key = if (code.startsWith("KEY_")) code.substring(4) else code

        // Incoming calls are not guaranteed to be executed on the main thread
        mHandler.post {
            // Physical profiles use Android hardware scan codes in the editor.
            if (profile?.keySemantics != ProfileKeySemantics.PHYSICAL_EVDEV) {
                if (macroDialog != null) macroDialog!!.onKey(key)
                else if (keyInFocus != null) {
                    keyInFocus!!.setText(key)
                    keyInFocus = null
                }
            }
            settingsOverlay?.onKey(key)
        }
    }


    fun onActionSelected(id: Int) {
        val (targetWidth, targetHeight) = resolveTargetDimensions()
        val defaultX = targetWidth / 2f
        val defaultY = targetHeight / 2f

        when (id) {
            R.id.save -> {
                closeEditor()
            }
            R.id.macro -> {
                showMacroDialog()
            }
            R.id.reset -> {
                reloadKeymap(KeymapProfiles.parse(profileBackup))
            }
            R.id.import_export -> {
                val configString = generateConfigString()
                showImportExportDialog(configString)
            }
            else -> {
                editorUiComponents.addMatchingComponentForId(
                    id,
                    mCallback,
                    context,
                    defaultX,
                    defaultY
                ) { editorUiComponents.add(it) }
            }
        }
    }

    private fun showMacroDialog() {
        macroDialog = MacroDialog(context, overlayOpen, profile!!)
        macroDialog!!.show { v ->
            if (v != null) addMacro()
            if (macroDialog != null) {
                macroDialog!!.dismiss()
                macroDialog = null
            }
        }
    }

    private fun addMacro() {
        // Stop a previous floating-key capture before macro recording consumes key events.
        keyInFocus = null
        cancelMacroRecording(clearPendingResize = false)
        val overlay = settingsOverlay ?: return
        val root = mainView ?: return
        val wasFocusable = root.isFocusable
        if (mService != null) {
            root.setFocusable(true)
        }
        val macroStatus = MacroStatus(context, overlay.binding.catalog)
        lateinit var macroView: MacroView
        lateinit var cleanup: (Boolean) -> Unit
        cleanup = { restoreEditorListeners ->
            if (activeMacroCleanup === cleanup) {
                activeMacroCleanup = null
                macroStatus.stop()
                keysContainerView.removeView(macroView)
                macroView.invalidate()
                overlay.binding.catalog.setOnClickListener(null)
                overlay.unHideButtons()
                if (restoreEditorListeners) {
                    root.setOnKeyListener { _, keyCode, event ->
                        this@EditorUI.onKey(keyCode, event!!)
                    }
                    if (mService == null) root.isFocusable = wasFocusable
                } else {
                    root.setOnKeyListener(null)
                }
            }
        }
        macroView = MacroView(context) {
            if (activeMacroCleanup !== cleanup) return@MacroView
            cleanup(true)
            val resize = pendingMacroResize
            pendingMacroResize = null
            if (resize != null && profile != null) {
                if (startMode == SHOW_KEYMAP_ONLY) reloadKeymap()
                else reloadKeymap(snapshotCurrentKeymap(resize.first, resize.second))
            }
            showMacroDialog()
        }
        activeMacroCleanup = cleanup
        // Hide existing buttons in catalog till macro finish
        overlay.hideButtons()
        macroStatus.start()

        keysContainerView.addView(macroView)
        root.setOnKeyListener { _, _, event -> macroView.onKey(event!!) }

        overlay.binding.catalog.setOnClickListener { macroView.clearCanvasAndFinish() }
    }

    private fun cancelMacroRecording(clearPendingResize: Boolean = true): Pair<Int, Int>? {
        val resize = pendingMacroResize
        if (clearPendingResize) pendingMacroResize = null
        activeMacroCleanup?.invoke(false)
        return resize
    }

    fun closeEditor() {
        val wasEmbedded = embeddedContainer != null
        val deferredResize = cancelMacroRecording()
        if (startMode == START_EDITOR) {
            if (deferredResize != null) {
                val saveWidth = loadedCoordinateWidth.takeIf { it > 0 } ?: deferredResize.first
                val saveHeight = loadedCoordinateHeight.takeIf { it > 0 } ?: deferredResize.second
                saveKeymap(widthOverride = saveWidth, heightOverride = saveHeight)
            } else {
                saveKeymap()
            }
        }
        if (startMode != SHOW_KEYMAP_ONLY) {
            settingsOverlay!!.onDestroyView()
            unregisterOnKeyEventListener()

            removeView(mainView!!)
            if (editorCallback != null) editorCallback.onEditorClosed()
            else if (!wasEmbedded) RemoteServiceHelper.reloadKeymap(context)

            if (!wasEmbedded && stoppedShowKeymapService) {
                stoppedShowKeymapService = false
                // Load keymap config after settingsOverlay wrote config
                val keymapConfig = KeymapConfig(context)
                // We stopped the service, so we must restart it
                RemoteServiceHelper.runIfActive(context) {
                    if (keymapConfig.showControls) ShowKeymapService.start(context, profileName)
                }
            }
        } else removeView(keysContainerView)

        closeImportExportDialog()
    }

    /**
     * Safely removes the editor overlay view from the WindowManager or embedded container,
     * ensuring views are detached cleanly even if removal occurs prior to window attachment.
     */
    private fun removeView(view: ViewGroup) {
        if (embeddedContainer != null) {
            (view.parent as? ViewGroup)?.removeView(view)
            embeddedContainer = null
        } else if (overlayOpen) {
            overlayOpen = false
            val wm = context.getSystemService(WindowManager::class.java)
            try {
                if (view.isAttachedToWindow) {
                    wm?.removeView(view)
                } else if (view.parent != null) {
                    wm?.removeViewImmediate(view)
                } else {
                    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            v.removeOnAttachStateChangeListener(this)
                            try {
                                wm?.removeView(v)
                            } catch (_: Exception) {}
                        }
                        override fun onViewDetachedFromWindow(v: View) {}
                    })
                }
            } catch (e: Exception) {
                Log.w("EditorUI", "Error removing overlay view", e)
            }
        }
        view.removeAllViews()
        view.invalidate()
    }

    fun loadKeymapAndObserveSizeChanges() {
        profileBackup = KeymapProfiles(context).sharedPref.getStringSet(profileName, null)?.toSet()
        keysContainerView.addOnLayoutChangeListener { _, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int ->
            val oldWidth = oldRight - oldLeft
            val oldHeight = oldBottom - oldTop
            val newWidth = right - left
            val newHeight = bottom - top
            // Reload on orientation flip, or when an embedded desktop container changes dimensions.
            val orientationChanged = oldWidth > 0 && oldHeight > 0 && (oldWidth > oldHeight) != (newWidth > newHeight)
            val embeddedResized = embeddedContainer != null && oldWidth > 0 && oldHeight > 0 &&
                (oldWidth != newWidth || oldHeight != newHeight)
            if ((orientationChanged || embeddedResized) && profile != null) {
                if (activeMacroCleanup != null) {
                    if (pendingMacroResize == null) {
                        pendingMacroResize = oldWidth to oldHeight
                    }
                } else if (startMode == SHOW_KEYMAP_ONLY) {
                    reloadKeymap()
                } else {
                    reloadKeymap(snapshotCurrentKeymap(oldWidth, oldHeight))
                }
            }
        }
        keysContainerView.post { loadKeymap() }
    }

    private fun snapshotCurrentKeymap(width: Int, height: Int): KeymapProfile {
        settingsOverlay?.updateProfileShortcuts(profile!!)
        val linesToParse = ArrayList<String?>()
        editorUiComponents.forEach { linesToParse.add(it.toConfigLine()) }
        MacroIdUtils.getLines(linesToParse, profile!!)
        profile!!.appendKeyMetadata(linesToParse)
        linesToParse.add("APPLICATION ${profile!!.packageName}")
        if (!profile!!.disabled) linesToParse.add("ENABLED")
        val coordinateWidth = loadedCoordinateWidth.takeIf { it > 0 } ?: width
        val coordinateHeight = loadedCoordinateHeight.takeIf { it > 0 } ?: height
        linesToParse.add("SCREENSIZE $coordinateWidth $coordinateHeight")
        return KeymapProfiles.parse(linesToParse.filterNotNull().filter { it.isNotBlank() }.toSet())
    }

    private fun reloadKeymap(profileToLoad: KeymapProfile? = null) {
        keysContainerView.removeAllViews()
        editorUiComponents.clear()
        loadKeymap(profileToLoad)
    }

    private fun loadKeymap(profileToLoad: KeymapProfile? = null) {
        profile = profileToLoad ?: KeymapProfiles(context).getProfile(profileName, false)
        settingsOverlay?.setProfileShortcuts(
            profile?.takeIf { it.keySemantics == ProfileKeySemantics.PHYSICAL_EVDEV }?.waydroidShortcuts
        )

        val (targetWidth, targetHeight) = resolveTargetDimensions()

        profile!!.scale(
            targetWidth.toFloat(),
            targetHeight.toFloat(),
            allowSystemInsetTolerance = embeddedContainer == null,
        )
        loadedCoordinateWidth = profile!!.xRes.takeIf { it > 0 } ?: targetWidth
        loadedCoordinateHeight = profile!!.yRes.takeIf { it > 0 } ?: targetHeight

        val editorUiComponentFactory = editorUiComponents.newFactory(mCallback, context)

        editorUiComponentFactory.addKeys(profile!!.keys)
        editorUiComponentFactory.addSwipeKeys(profile!!.swipeKeys)
        editorUiComponentFactory.addShiftKeys(profile!!.shiftKeys)
        editorUiComponentFactory.addDpads(profile!!.dpadArray)

        if (profile!!.mouseAimConfig != null) {
            editorUiComponents.add(Crosshair(mCallback, context, profile!!.mouseAimConfig!!))
        }
        if (profile!!.rightClick != null) {
            editorUiComponents.add(RightClick(mCallback, context, profile!!.rightClick))
        }
        if (profile!!.camera != null) {
            editorUiComponents.add(
                Camera(
                    mCallback,
                    context,
                    profile!!.camera!!.x,
                    profile!!.camera!!.y
                )
            )
        }
        if (profile!!.mouseWalk != null) {
            editorUiComponents.add(MouseWalk(mCallback, context, profile!!.mouseWalk))
        }
    }


    private fun saveKeymap(widthOverride: Int? = null, heightOverride: Int? = null) {
        if (startMode == SHOW_KEYMAP_ONLY) return

        settingsOverlay?.updateProfileShortcuts(profile ?: return)
        val linesToWrite = ArrayList<String?>()

        editorUiComponents.forEach { linesToWrite.add(it.toConfigLine()) }

        // Enabled macro ids
        MacroIdUtils.getLines(linesToWrite, profile!!)
        profile!!.appendKeyMetadata(linesToWrite)
        linesToWrite.removeAll { it.isNullOrBlank() }

        val profiles = KeymapProfiles(context)
        val (targetWidth, targetHeight) = resolveTargetDimensions()

        val saveWidth = widthOverride ?: targetWidth
        val saveHeight = heightOverride ?: targetHeight

        profiles.saveProfile(
            profileName, linesToWrite, profile!!.packageName, !profile!!.disabled,
            saveWidth, saveHeight
        )
    }

    private fun generateConfigString(): String {
        val linesToWrite = ArrayList<String?>()
        editorUiComponents.forEach { linesToWrite.add(it.toConfigLine()) }

        MacroIdUtils.getLines(linesToWrite, profile!!)
        profile!!.appendKeyMetadata(linesToWrite)
        return linesToWrite.filterNotNull().filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun handleImportAction() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val clipData = clipboard?.primaryClip
        if (clipData != null && clipData.itemCount > 0) {
            val text = clipData.getItemAt(0).text?.toString()
            if (!text.isNullOrBlank()) {
                val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                val importedProfile = try {
                    KeymapProfiles.parse(lines)
                } catch (e: RuntimeException) {
                    XtLogger.warn("EditorUI", "Rejected malformed keymap clipboard data", e)
                    android.widget.Toast.makeText(
                        context,
                        R.string.error_import_failed,
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    return
                }
                val currentProfile = profile ?: KeymapProfiles(context).getProfile(profileName, false)

                val hasImportedApplication = lines.any {
                    it.startsWith("APPLICATION ") && it.substringAfter("APPLICATION ").isNotBlank()
                }
                if (!hasImportedApplication) {
                    importedProfile.packageName = currentProfile.packageName
                }
                if ("ENABLED" !in lines) {
                    importedProfile.disabled = currentProfile.disabled
                }
                if (importedProfile.xRes <= 0) importedProfile.xRes = currentProfile.xRes
                if (importedProfile.yRes <= 0) importedProfile.yRes = currentProfile.yRes

                reloadKeymap(importedProfile)
                saveKeymap()
                android.widget.Toast.makeText(context, "Keymap imported from clipboard", android.widget.Toast.LENGTH_SHORT).show()
                closeImportExportDialog()
                return
            }
        }
        android.widget.Toast.makeText(context, "No valid config found on clipboard", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun handleExportAction() {
        val configString = generateConfigString()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val clip = ClipData.newPlainText("XtMapper Config", configString)
        clipboard?.setPrimaryClip(clip)
        android.widget.Toast.makeText(context, "Configuration copied to clipboard", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun showImportExportDialog(configCode: String) {

        val composeView = importExportComposeView ?: return

        // Reuse the host view tree's owners so Compose uses the Activity or Service lifecycle.
        val lifecycleOwner = (context as? LifecycleOwner)
            ?: (mainView?.findViewTreeLifecycleOwner())
            ?: error("Compose host must provide a LifecycleOwner")
        val savedStateOwner = (context as? SavedStateRegistryOwner)
            ?: (mainView?.findViewTreeSavedStateRegistryOwner())
            ?: error("Compose host must provide a SavedStateRegistryOwner")
        composeView.setViewTreeLifecycleOwner(lifecycleOwner)
        composeView.setViewTreeSavedStateRegistryOwner(savedStateOwner)
        if (context is ViewModelStoreOwner) {
            composeView.setViewTreeViewModelStoreOwner(context)
        } else if (mainView?.findViewTreeViewModelStoreOwner() != null) {
            composeView.setViewTreeViewModelStoreOwner(mainView.findViewTreeViewModelStoreOwner()!!)
        }

        composeView.setContent {
            // Kotlin's default parameters allow 4-arg Java signature
            ImportExportDialog(
                configCode,
                { closeImportExportDialog() },
                { handleImportAction() },
                { handleExportAction() }
            )
        }

        if (embeddedContainer == null && context is Activity && !overlayOpen) {
            context.addContentView(
                composeView,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        } else {
            val parent = mainView ?: error("Overlay editor has no root view")
            (composeView.parent as? ViewGroup)?.removeView(composeView)
            parent.addView(
                composeView,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        
    }

    private fun closeImportExportDialog() {
        val view = importExportComposeView ?: return

        (view.parent as? ViewGroup)?.removeView(view)

    }

    private val mCallback: EditorUiComponentCallback = object : EditorUiComponentCallback {
        override fun isOverlayOpen(): Boolean {
            return overlayOpen
        }

        override val profile: KeymapProfile get() = this@EditorUI.profile!!

        override val keysContainerView: ViewGroup get() = this@EditorUI.keysContainerView

        override fun removeComponent(component: EditorUiComponent?, vararg viewsToRemove: View?) {
            for (view in viewsToRemove) {
                keysContainerView.removeView(view)
            }
            editorUiComponents.remove(component)
        }

        override fun setOnKeyListener(keyInFocusListener: KeyInFocusListener?) {
            keyInFocus = keyInFocusListener
            if (keyInFocusListener != null) {
                mainView?.isFocusable = true
                mainView?.isFocusableInTouchMode = true
                mainView?.requestFocus()
            }
        }
    }

    companion object {
        const val START_SETTINGS: Int = 0 // Shows full editor with catalog/menu
        const val START_EDITOR: Int = 1 // Shows editor without catalog (save/reset available)
        const val SHOW_KEYMAP_ONLY: Int = 2 // Used to show an overlay with active keymapping
        fun resizeView(view: View, x: Int, y: Int) {
            val layoutParams = view.layoutParams
            layoutParams.width += x
            layoutParams.height += y
            view.requestLayout()
        }
    }
}
