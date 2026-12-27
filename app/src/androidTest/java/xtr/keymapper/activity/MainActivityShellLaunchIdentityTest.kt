package xtr.keymapper.activity

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.TouchPointer
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.server.RemoteServiceHelper
import xtr.keymapper.server.ShellAuthBridgeClient
import xtr.keymapper.server.ShellAuthBridgeProvider
import xtr.keymapper.server.ShellAuthScenario
import xtr.keymapper.server.ShellServiceAuthenticator
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MainActivityShellLaunchIdentityTest {
    private companion object {
        const val OVERLAY_APP_OP = "SYSTEM_ALERT_WINDOW"
        const val APP_OP_SUCCESS_MARKER = "__XT_APP_OP_SET__"
        const val CONTROL_PROFILE = "MainActivityShellLaunchIdentityTest"
        val validAppOpModes = setOf("allow", "ignore", "deny", "default", "foreground")
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    @Test
    fun rootLaunchedActivityAcceptsShellBinderWithoutChallengeAndAutoStartsDefault() {
        val rootToken = ShellAuthBridgeClient.rootTokenArg(ShellAuthBridgeClient.ARG_ROOT_LAUNCH_TOKEN)
        assumeNotNull(
            "Requires a pre-started UID 0 helper and -e ${ShellAuthBridgeClient.ARG_ROOT_LAUNCH_TOKEN} runner arg",
            rootToken,
        )
        assertPrivilegedLaunchAutoStartsDefault(ShellServiceAuthenticator.ROOT_UID, rootToken!!)
    }

    @Test
    fun shellLaunchedActivityAcceptsShellBinderWithoutChallengeAndAutoStartsDefault() {
        assertPrivilegedLaunchAutoStartsDefault(ShellServiceAuthenticator.SHELL_UID, rootToken = null)
    }

    @Test
    fun appUidLaunchedActivityIsNotAuthenticatedAndRejectsAppBinder() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)

        val fakeService = ShellAuthBridgeClient.LocalFakeRemoteService()
        val fakeBinder = fakeService.asBinder()

        withCleanLaunchState { launchedActivities ->
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("data", MainActivity.SHELL_INIT)
                putExtra(MainActivity.WAYDROID_SHELL_SERVICE, false)
                putExtras(Bundle().apply {
                    putBinder(MainActivity.SHELL_SERVICE_BINDER, fakeBinder)
                })
            }
            val options = ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
            context.startActivity(intent, options)

            await("MainActivity should resume after app-UID launch") {
                launchedActivities.any { !it.isFinishing && !it.isDestroyed }
            }
            assertTrue(
                "Unauthenticated launch must fall back to authenticateShellClient",
                fakeService.authClientAnswered.await(5, TimeUnit.SECONDS),
            )
            await("Shell service authentication should settle") {
                !RemoteServiceHelper.isShellServiceAuthenticationPending()
            }
            assertEquals(CONTROL_PROFILE, TouchPointer.currentSelectedProfile)
            assertFalse("App-UID callback must be rejected before version check", fakeService.versionRead.get())
            assertFalse(RemoteServiceHelper.hasLiveShellService(fakeBinder))
            assertFalse(TouchPointer.isRunning)
            assertTrue(TouchPointer.activeInstance == null)
        }
    }

    private fun assertPrivilegedLaunchAutoStartsDefault(expectedUid: Int, rootToken: String?) {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)

        withCleanLaunchState { launchedActivities ->
            val session = if (expectedUid == ShellServiceAuthenticator.ROOT_UID) {
                ShellAuthBridgeClient.openPreStartedRootSession(
                    instrumentation = instrumentation,
                    token = checkNotNull(rootToken),
                )
            } else {
                ShellAuthBridgeClient.startShellScenario(
                    instrumentation = instrumentation,
                    mode = ShellAuthScenario.MODE_LAUNCH_MAIN,
                    targetPackage = context.packageName,
                    shareIdentity = true,
                )
            }

            session.use { activeSession ->
                val daemonBinder = activeSession.awaitDaemon()
                activeSession.awaitActivityLaunched()

                await("UID $expectedUid launch should auto-start TouchPointer") {
                    TouchPointer.isRunning &&
                        TouchPointer.activeInstance != null &&
                        launchedActivities.any { !it.isFinishing && !it.isDestroyed }
                }
                await("UID $expectedUid launch should cache the shell Binder") {
                    RemoteServiceHelper.hasLiveShellService(daemonBinder)
                }

                val state = activeSession.pollState()
                assertEquals(KeymapProfiles.DEFAULT_PROFILE_NAME, TouchPointer.currentSelectedProfile)
                assertEquals(CONTROL_PROFILE, KeymapProfiles(context).getLastSelectedProfile())
                assertEquals(
                    "UID $expectedUid launch should bypass authenticateShellClient via launchedFromUid",
                    0,
                    state.getInt(ShellAuthBridgeProvider.EXTRA_AUTH_CLIENT_CALLS, 0),
                )
                assertEquals(1, state.getInt(ShellAuthBridgeProvider.EXTRA_VERSION_READ_CALLS, 0))
            }
        }
    }

    private fun withCleanLaunchState(block: (List<MainActivity>) -> Unit) {
        var idle = false
        instrumentation.runOnMainSync { idle = isTouchPointerIdle() }
        assumeTrue("Stop XtMapper before running this test", idle)
        assumeFalse("Stop the test shell session first", RemoteServiceHelper.hasLiveShellService())
        assumeFalse(RemoteServiceHelper.isShellServiceAuthenticationPending())

        val profiles = KeymapProfiles(context)
        val prefs = profiles.sharedPref
        val defaultName = KeymapProfiles.DEFAULT_PROFILE_NAME
        val priorDefault = prefs.getStringSet(defaultName, null)?.toSet()
        val priorSelection = prefs.getString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, null)
        assumeTrue(!prefs.contains(CONTROL_PROFILE))

        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val priorInputMode = settings.all["input_mode"] as? Int
        val priorPointerMode = settings.all["pointer_mode"] as? Int
        val priorAutoProfiling = settings.all["disable_auto_profile"] as? Boolean
        val priorDefaultProfileInitialized =
            settings.all[KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED] as? Boolean
        val priorTouchPointerProfile = TouchPointer.currentSelectedProfile
        val priorOverlayMode = packageAppOpMode(
            ShellAuthBridgeClient.runShell(automation, "appops get ${context.packageName} $OVERLAY_APP_OP")
        )

        val scriptFile = context.getExternalFilesDir(null)?.let { File(it, "xtMapper.sh") }
        val scriptExisted = scriptFile?.exists() == true
        val priorScriptBytes = if (scriptExisted) runCatching { scriptFile.readBytes() }.getOrNull() else null

        val launchedActivities = Collections.synchronizedList(mutableListOf<MainActivity>())
        val lifecycleMonitor = ActivityLifecycleMonitorRegistry.getInstance()
        val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
            if (activity is MainActivity && stage == Stage.RESUMED && activity !in launchedActivities) {
                launchedActivities.add(activity)
            }
        }

        try {
            instrumentation.runOnMainSync {
                lifecycleMonitor.addLifecycleCallback(lifecycleCallback)
            }
            val grantOutput = ShellAuthBridgeClient.runShell(
                automation,
                "appops set ${context.packageName} $OVERLAY_APP_OP allow && echo $APP_OP_SUCCESS_MARKER",
            )
            assertTrue("Failed to grant overlay permission for test: $grantOutput", grantOutput.contains(APP_OP_SUCCESS_MARKER))
            assertTrue(Settings.canDrawOverlays(context))

            assertTrue(
                settings.edit()
                    .putInt("input_mode", KeymapConfig.MODE_ROOT)
                    .putInt("pointer_mode", KeymapConfig.POINTER_OVERLAY)
                    .putBoolean("disable_auto_profile", true)
                    .commit()
            )
            assertTrue(
                prefs.edit()
                    .putStringSet(defaultName, setOf("ENABLED"))
                    .putStringSet(CONTROL_PROFILE, emptySet())
                    .putString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, CONTROL_PROFILE)
                    .commit()
            )

            block(launchedActivities)
        } finally {
            instrumentation.runOnMainSync {
                lifecycleMonitor.removeLifecycleCallback(lifecycleCallback)
                TouchPointer.activeInstance?.stopKeymapper()
                launchedActivities.forEach { activity ->
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        activity.finish()
                    }
                }
            }
            await("TouchPointer and MainActivity should stop during cleanup") {
                isTouchPointerIdle() &&
                    !RemoteServiceHelper.hasLiveShellService() &&
                    !RemoteServiceHelper.isShellServiceAuthenticationPending() &&
                    launchedActivities.all { it.isDestroyed || it.isFinishing }
            }
            TouchPointer.currentSelectedProfile = priorTouchPointerProfile

            if (scriptFile != null) {
                if (priorScriptBytes != null) {
                    runCatching { scriptFile.writeBytes(priorScriptBytes) }
                } else if (!scriptExisted && scriptFile.exists()) {
                    scriptFile.delete()
                }
            }

            val restoreOverlayOutput = ShellAuthBridgeClient.runShell(
                automation,
                "appops set ${context.packageName} $OVERLAY_APP_OP $priorOverlayMode && echo $APP_OP_SUCCESS_MARKER",
            )
            assertTrue(
                "Failed to restore overlay app-op: $restoreOverlayOutput",
                restoreOverlayOutput.contains(APP_OP_SUCCESS_MARKER),
            )

            val restoreSettings = settings.edit()
            if (priorInputMode == null) restoreSettings.remove("input_mode")
            else restoreSettings.putInt("input_mode", priorInputMode)
            if (priorPointerMode == null) restoreSettings.remove("pointer_mode")
            else restoreSettings.putInt("pointer_mode", priorPointerMode)
            if (priorAutoProfiling == null) restoreSettings.remove("disable_auto_profile")
            else restoreSettings.putBoolean("disable_auto_profile", priorAutoProfiling)
            if (priorDefaultProfileInitialized == null) {
                restoreSettings.remove(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED)
            } else {
                restoreSettings.putBoolean(
                    KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED,
                    priorDefaultProfileInitialized,
                )
            }
            restoreSettings.commit()

            prefs.edit()
                .putStringSet(defaultName, priorDefault)
                .remove(CONTROL_PROFILE)
                .putString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, priorSelection)
                .commit()
        }
    }

    @Suppress("DEPRECATION") // Android still reports this app's own running services.
    private fun isTouchPointerIdle(): Boolean =
        !TouchPointer.isRunning && TouchPointer.activeInstance == null &&
            context.getSystemService(ActivityManager::class.java)
                .getRunningServices(Int.MAX_VALUE)
                .none { it.service.className == TouchPointer::class.java.name }

    private fun packageAppOpMode(output: String): String {
        val lines = output.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val packageModePattern = Regex("^(?:package\\s+|default\\s+)mode\\s*:", RegexOption.IGNORE_CASE)
        val packageEntries = lines.filter(packageModePattern::containsMatchIn)
        val mode = if (packageEntries.isNotEmpty()) {
            assertEquals("Expected one package/default mode entry in appops output: $output", 1, packageEntries.size)
            packageEntries.single().substringAfter(":").trim().split(Regex("[\\s;]+"), limit = 2).first()
        } else {
            val operationEntries = lines.filter { it.startsWith("$OVERLAY_APP_OP:", ignoreCase = true) }
            assertEquals("Expected one package-scoped $OVERLAY_APP_OP entry: $output", 1, operationEntries.size)
            operationEntries.single().substringAfter(":").trim().split(Regex("[\\s;]+"), limit = 2).first()
        }
        assertTrue("Unexpected package app-op mode '$mode' in: $output", mode in validAppOpModes)
        return mode
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        assertTrue(message, condition())
    }
}
