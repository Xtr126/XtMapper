package xtr.keymapper.activity

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.R
import xtr.keymapper.TouchPointer
import xtr.keymapper.editor.EditorActivity
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.keymap.ProfileShortcut
import xtr.keymapper.keymap.ProfileShortcuts
import xtr.keymapper.server.RemoteServiceHelper
import java.io.File
import java.util.UUID
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class WaydroidCustomDimensionsWarningTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun dismissCancelsWarningWithoutContinuingOrStarting() = withTestActivity { env ->
        val warningTitle = env.activity.getString(R.string.waydroid_custom_dimensions_title)
        val dismissText = env.activity.getString(R.string.waydroid_custom_dimensions_dismiss)
        val continueText = env.activity.getString(R.string.waydroid_custom_dimensions_continue)
        val warningMessage = env.activity.getString(R.string.waydroid_custom_dimensions_message)

        var continued = false
        val directDialog = onMainThread {
            env.activity.hasWaydroidCustomDimensions = { true }
            env.activity.isWaydroidShellServiceReady = { false }
            env.activity.isShellServiceAuthenticationPending = { false }

            assertTrue(env.activity.warnWaydroidCustomDimensionsIfNeeded { continued = true })
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertTrue(dialog.isShowing)
            assertEquals(warningTitle, dialogTitle(dialog))
            assertEquals(warningMessage, dialogMessage(dialog))
            assertEquals(continueText, dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
            assertEquals(dismissText, dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
            dialog
        }
        clickButton(directDialog, AlertDialog.BUTTON_NEGATIVE)
        onMainThread {
            assertFalse(directDialog.isShowing)
            assertFalse(continued)
        }

        // Also verify cancellation through startPointer does not open the command dialog or start the service.
        env.clearDialogs()
        val startPointerDialog = onMainThread {
            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertEquals(warningTitle, dialogTitle(dialog))
            dialog
        }
        clickButton(startPointerDialog, AlertDialog.BUTTON_NEGATIVE)
        onMainThread { assertFalse(startPointerDialog.isShowing) }
        assertEquals(1, env.shownDialogs.size)
        assertTrue(env.startedIntents.isEmpty())
    }

    @Test
    fun continueWithShellNotReadyShowsCommandDialogOnce() = withTestActivity { env ->
        val warningTitle = env.activity.getString(R.string.waydroid_custom_dimensions_title)
        val commandTitle = env.activity.getString(R.string.input_mode_waydroid)

        val warningDialog = onMainThread {
            env.activity.hasWaydroidCustomDimensions = { true }
            env.activity.isWaydroidShellServiceReady = { false }
            env.activity.isShellServiceAuthenticationPending = { false }

            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertEquals(warningTitle, dialogTitle(dialog))
            dialog
        }
        clickButton(warningDialog, AlertDialog.BUTTON_POSITIVE)
        onMainThread {
            assertFalse(warningDialog.isShowing)
            assertEquals(2, env.shownDialogs.size)
            val commandDialog = env.shownDialogs.last()
            assertTrue(commandDialog.isShowing)
            assertEquals(commandTitle, dialogTitle(commandDialog))
        }
        assertEquals(1, env.warningDialogCount())
        assertTrue(env.startedIntents.isEmpty())
    }

    @Test
    fun continueWithShellReadyRetriesStartPointerWithoutDuplicateWarning() = withTestActivity { env ->
        val warningTitle = env.activity.getString(R.string.waydroid_custom_dimensions_title)

        val warningDialog = onMainThread {
            env.activity.hasWaydroidCustomDimensions = { true }
            env.activity.isWaydroidShellServiceReady = { true }
            env.activity.isWaydroidShellCaptureEnabled = { true }
            env.activity.canDrawOverlays = { true }

            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertEquals(warningTitle, dialogTitle(dialog))
            assertTrue(env.startedIntents.isEmpty())
            dialog
        }
        clickButton(warningDialog, AlertDialog.BUTTON_POSITIVE)
        onMainThread { assertFalse(warningDialog.isShowing) }
        assertEquals(1, env.warningDialogCount())
        assertEquals(1, env.startedIntents.size)
        assertEquals(env.profileName, env.startedIntents.single().getStringExtra(EditorActivity.PROFILE_NAME))
    }

    @Test
    fun modeSelectionAndReselectionWarnWhenShellNotReady() = withTestActivity(initialMode = KeymapConfig.MODE_WAYDROID) { env ->
        val warningTitle = env.activity.getString(R.string.waydroid_custom_dimensions_title)
        val commandTitle = env.activity.getString(R.string.input_mode_waydroid)

        // Switch away to Root, then back to Waydroid while shell is not ready.
        onMainThread {
            env.activity.hasWaydroidCustomDimensions = { true }
            env.activity.isWaydroidShellServiceReady = { false }
            env.activity.selectInputMode(KeymapConfig.MODE_ROOT)
            assertEquals(KeymapConfig.MODE_ROOT, KeymapConfig(context).inputMode)
        }
        assertEquals(0, env.warningDialogCount())

        env.clearDialogs()
        val firstWarning = onMainThread {
            env.activity.selectInputMode(KeymapConfig.MODE_WAYDROID)
            assertEquals(KeymapConfig.MODE_WAYDROID, KeymapConfig(context).inputMode)
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertEquals(warningTitle, dialogTitle(dialog))
            dialog
        }
        clickButton(firstWarning, AlertDialog.BUTTON_NEGATIVE)
        onMainThread { assertFalse(firstWarning.isShowing) }
        assertEquals(1, env.shownDialogs.size)

        // Re-select Waydroid while shell is still not ready -> warns again; Continue shows command dialog once.
        env.clearDialogs()
        val reselectWarning = onMainThread {
            env.activity.selectInputMode(KeymapConfig.MODE_WAYDROID)
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertEquals(warningTitle, dialogTitle(dialog))
            dialog
        }
        clickButton(reselectWarning, AlertDialog.BUTTON_POSITIVE)
        onMainThread {
            assertFalse(reselectWarning.isShowing)
            assertEquals(2, env.shownDialogs.size)
            assertEquals(commandTitle, dialogTitle(env.shownDialogs.last()))
        }
        assertEquals(1, env.warningDialogCount())

        // Re-selecting Waydroid when shell IS ready shows neither warning nor command dialog.
        env.clearDialogs()
        onMainThread {
            env.activity.isWaydroidShellServiceReady = { true }
            env.activity.selectInputMode(KeymapConfig.MODE_WAYDROID)
        }
        assertTrue(env.shownDialogs.isEmpty())
    }

    @Test
    fun overlayPermissionRetrySkipsDuplicateWarning() = withTestActivity { env ->
        val warningTitle = env.activity.getString(R.string.waydroid_custom_dimensions_title)
        var overlayGranted = false
        var capturedOnGranted: (() -> Unit)? = null
        var overlayRequests = 0

        val warningDialog = onMainThread {
            env.activity.hasWaydroidCustomDimensions = { true }
            env.activity.isWaydroidShellServiceReady = { true }
            env.activity.isWaydroidShellCaptureEnabled = { true }
            env.activity.canDrawOverlays = { overlayGranted }
            env.activity.overlayPermissionRequester = { onGranted ->
                overlayRequests++
                capturedOnGranted = onGranted
            }

            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(1, env.shownDialogs.size)
            val dialog = env.shownDialogs.single()
            assertEquals(warningTitle, dialogTitle(dialog))
            assertEquals(0, overlayRequests)
            dialog
        }
        clickButton(warningDialog, AlertDialog.BUTTON_POSITIVE)
        onMainThread {
            assertEquals(1, overlayRequests)
            assertNotNull(capturedOnGranted)
            assertTrue(env.startedIntents.isEmpty())
            assertEquals(1, env.warningDialogCount())

            overlayGranted = true
            capturedOnGranted!!.invoke()
        }
        assertEquals(1, env.warningDialogCount())
        assertEquals(1, env.startedIntents.size)
        assertEquals(env.profileName, env.startedIntents.single().getStringExtra(EditorActivity.PROFILE_NAME))

        // Direct retry with skipWaydroidDimensionsWarning=true when overlay is missing also avoids warning.
        env.clearDialogs()
        env.startedIntents.clear()
        overlayGranted = false
        capturedOnGranted = null
        overlayRequests = 0
        onMainThread {
            env.activity.startPointer(
                displayId = null,
                autoStart = false,
                profileName = env.profileName,
                skipWaydroidDimensionsWarning = true,
            )
            assertEquals(1, overlayRequests)
            assertEquals(0, env.warningDialogCount())
            overlayGranted = true
            checkNotNull(capturedOnGranted).invoke()
        }
        assertEquals(0, env.warningDialogCount())
        assertEquals(1, env.startedIntents.size)
    }

    @Test
    fun nonWaydroidModesAndUnsetDimensionsDoNotWarn() = withTestActivity { env ->
        val commandTitle = env.activity.getString(R.string.input_mode_waydroid)

        // When hasWaydroidCustomDimensions is false, Waydroid mode skips the warning completely.
        onMainThread {
            env.activity.hasWaydroidCustomDimensions = { false }
            env.activity.isWaydroidShellServiceReady = { false }
            env.activity.isShellServiceAuthenticationPending = { false }

            assertFalse(env.activity.warnWaydroidCustomDimensionsIfNeeded { error("must not run") })
            assertTrue(env.shownDialogs.isEmpty())

            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(1, env.shownDialogs.size)
            assertEquals(commandTitle, dialogTitle(env.shownDialogs.single()))
        }
        assertEquals(0, env.warningDialogCount())

        env.clearDialogs()
        onMainThread {
            env.activity.selectInputMode(KeymapConfig.MODE_WAYDROID)
            assertEquals(1, env.shownDialogs.size)
            assertEquals(commandTitle, dialogTitle(env.shownDialogs.single()))
        }
        assertEquals(0, env.warningDialogCount())

        // Even when custom dimensions ARE set, Root and Shizuku modes do not show the Waydroid warning.
        env.clearDialogs()
        onMainThread {
            env.activity.hasWaydroidCustomDimensions = { true }
            env.activity.canDrawOverlays = { true }

            env.activity.selectInputMode(KeymapConfig.MODE_ROOT)
            assertEquals(KeymapConfig.MODE_ROOT, KeymapConfig(context).inputMode)
            assertEquals(0, env.warningDialogCount())

            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(0, env.warningDialogCount())

            env.activity.selectInputMode(KeymapConfig.MODE_SHIZUKU)
            assertEquals(KeymapConfig.MODE_SHIZUKU, KeymapConfig(context).inputMode)
            assertEquals(0, env.warningDialogCount())

            env.activity.startPointer(displayId = null, autoStart = false, profileName = env.profileName)
            assertEquals(0, env.warningDialogCount())
        }
    }

    private inner class TestEnv(
        val activity: MainActivity,
        val profileName: String,
    ) {
        val shownDialogs = mutableListOf<AlertDialog>()
        val startedIntents = mutableListOf<Intent>()

        fun warningDialogCount(): Int {
            val warningTitle = activity.getString(R.string.waydroid_custom_dimensions_title)
            return shownDialogs.count { dialogTitle(it) == warningTitle }
        }

        fun clearDialogs() {
            onMainThread {
                shownDialogs.forEach { if (it.isShowing) it.dismiss() }
                shownDialogs.clear()
            }
        }
    }

    private fun withTestActivity(
        initialMode: Int = KeymapConfig.MODE_WAYDROID,
        block: (TestEnv) -> Unit,
    ) {
        assumeFalse("Stop the test shell session first", RemoteServiceHelper.hasLiveShellService())
        assumeFalse(RemoteServiceHelper.isShellServiceAuthenticationPending())

        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val savedSettings = settings.all.toMap()
        val profiles = KeymapProfiles(context)
        val profileName = "WaydroidDimWarnTest-${UUID.randomUUID()}"
        val priorLastSelected = profiles.sharedPref.getString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, null)
        val priorTouchPointerProfile = TouchPointer.currentSelectedProfile
        val priorBackendState = RemoteServiceHelper.snapshotBackendStateForTest()
        val waydroidScript = File(context.filesDir, "start-waydroid.sh")
        val scriptExisted = waydroidScript.exists()
        val priorScriptBytes = if (scriptExisted) runCatching { waydroidScript.readBytes() }.getOrNull() else null

        var activity: MainActivity? = null
        var env: TestEnv? = null
        try {
            assertTrue(
                settings.edit()
                    .putInt("input_mode", initialMode)
                    .commit()
            )
            val shortcuts = ProfileShortcuts(mapOf(
                ProfileShortcut.EDITOR to "KEY_A",
                ProfileShortcut.GRAVE_AIM to "KEY_F12",
            ))
            assertTrue(
                profiles.sharedPref.edit()
                    .putStringSet(
                        profileName,
                        setOf("KEY_SEMANTICS 1 PHYSICAL_EVDEV", "SCREENSIZE 800 600", "ENABLED") + shortcuts.lines,
                    )
                    .putString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, profileName)
                    .commit()
            )

            val launched = instrumentation.startActivitySync(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as MainActivity
            activity = launched
            instrumentation.waitForIdleSync()

            val testEnv = TestEnv(launched, profileName)
            env = testEnv
            onMainThread {
                launched.alertDialogShownListener = { dialog -> testEnv.shownDialogs.add(dialog) }
                launched.pointerServiceStarter = { intent -> testEnv.startedIntents.add(intent) }
            }

            block(testEnv)
        } finally {
            instrumentation.runOnMainSync {
                env?.shownDialogs?.forEach { if (it.isShowing) it.dismiss() }
                activity?.let {
                    it.alertDialogShownListener = null
                    it.pointerServiceStarter = null
                    it.overlayPermissionRequester = null
                    if (!it.isFinishing && !it.isDestroyed) it.finish()
                }
            }
            instrumentation.waitForIdleSync()

            RemoteServiceHelper.restoreBackendStateForTest(priorBackendState)
            TouchPointer.currentSelectedProfile = priorTouchPointerProfile

            if (priorScriptBytes != null) {
                runCatching { waydroidScript.writeBytes(priorScriptBytes) }.getOrNull()
            } else if (!scriptExisted && waydroidScript.exists()) {
                waydroidScript.delete()
            }

            profiles.sharedPref.edit().apply {
                remove(profileName)
                if (priorLastSelected == null) remove(KeymapProfiles.KEY_LAST_SELECTED_PROFILE)
                else putString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, priorLastSelected)
            }.commit()

            settings.edit().clear().apply {
                for ((key, value) in savedSettings) when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Float -> putFloat(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is String -> putString(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }.commit()
        }
    }

    private fun dialogTitle(dialog: AlertDialog): String? =
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.text?.toString()

    private fun dialogMessage(dialog: AlertDialog): String? =
        dialog.findViewById<TextView>(android.R.id.message)?.text?.toString()

    private fun clickButton(dialog: AlertDialog, which: Int) {
        onMainThread {
            assertTrue(dialog.getButton(which).performClick())
        }
        instrumentation.waitForIdleSync()
    }

    private fun <T> onMainThread(block: () -> T): T {
        val task = FutureTask(block)
        instrumentation.runOnMainSync(task)
        return task.get()
    }
}
