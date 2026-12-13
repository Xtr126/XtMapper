package xtr.keymapper.server

import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import xtr.keymapper.IRemoteService
import xtr.keymapper.IShellAuthenticationCallback
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/** Instrumentation-side client for [ShellAuthBridgeProvider] and helper lifecycle management. */
object ShellAuthBridgeClient {
    const val ARG_ROOT_DAEMON_TOKEN = "rootDaemonToken"
    const val ARG_ROOT_LAUNCH_TOKEN = "rootLaunchToken"

    class LocalFakeRemoteService : BaseFakeRemoteService() {
        val authClientAnswered = CountDownLatch(1)
        val versionRead = AtomicBoolean(false)

        override fun authenticateShellClient(
            callback: IShellAuthenticationCallback,
            challenge: Long,
        ) {
            super.authenticateShellClient(callback, challenge)
            authClientAnswered.countDown()
        }

        override fun getVersion(): Int {
            versionRead.set(true)
            return super.getVersion()
        }
    }

    fun rootTokenArg(argName: String): String? =
        InstrumentationRegistry.getArguments().getString(argName)?.trim()?.takeIf { it.isNotEmpty() }

    fun runShell(automation: UiAutomation, command: String): String {
        val (stdout, stdin) = automation.executeShellCommandRw("sh")
        ParcelFileDescriptor.AutoCloseOutputStream(stdin).bufferedWriter().use { writer ->
            writer.write(command)
            writer.write("\n")
        }
        return ParcelFileDescriptor.AutoCloseInputStream(stdout)
            .bufferedReader().use { it.readText().trim() }
    }

    fun openPreStartedRootSession(
        instrumentation: Instrumentation,
        token: String,
    ): ShellAuthSession {
        val bridgeUri = bridgeUri(instrumentation)
        val resolver = instrumentation.targetContext.contentResolver
        openSession(resolver, bridgeUri, token, ShellServiceAuthenticator.ROOT_UID)
        return ShellAuthSession(
            resolver = resolver,
            bridgeUri = bridgeUri,
            automation = instrumentation.uiAutomation,
            token = token,
            expectedUid = ShellServiceAuthenticator.ROOT_UID,
            pid = null,
        )
    }

    fun startShellScenario(
        instrumentation: Instrumentation,
        mode: String,
        targetPackage: String = instrumentation.targetContext.packageName,
        shareIdentity: Boolean = true,
    ): ShellAuthSession {
        val shellUid = runShell(instrumentation.uiAutomation, "id -u").trim().toIntOrNull()
        check(shellUid == ShellServiceAuthenticator.SHELL_UID) {
            "Expected shell UiAutomation UID 2000, got ${shellUid ?: "unknown"} (run adb unroot first)"
        }

        val token = UUID.randomUUID().toString()
        val bridgeUri = bridgeUri(instrumentation)
        val authority = "${instrumentation.context.packageName}.shell_auth_bridge"
        val resolver = instrumentation.targetContext.contentResolver
        openSession(resolver, bridgeUri, token, ShellServiceAuthenticator.SHELL_UID)

        val classpath = listOf(instrumentation.context, instrumentation.targetContext)
            .distinctBy { it.applicationInfo.sourceDir }
            .joinToString(":") { it.applicationInfo.sourceDir }
        val scenarioArgs = listOf(
            authority,
            token,
            ShellServiceAuthenticator.SHELL_UID.toString(),
            mode,
            targetPackage,
            shareIdentity.toString(),
        ).joinToString(" ") { "'$it'" }
        val launchCommand = "env CLASSPATH='$classpath' app_process /system/bin " +
            "${ShellAuthScenario::class.java.name} $scenarioArgs </dev/null >/dev/null 2>&1 & echo \$!\n"

        var pid: Int? = null
        try {
            val (stdout, stdin) = instrumentation.uiAutomation.executeShellCommandRw("sh")
            ParcelFileDescriptor.AutoCloseOutputStream(stdin).bufferedWriter().use { script ->
                script.write(launchCommand)
            }
            val pidText = ParcelFileDescriptor.AutoCloseInputStream(stdout)
                .bufferedReader().use { it.readText().trim() }
            pid = pidText.lineSequence().lastOrNull()?.trim()?.toIntOrNull()
                ?: error("Expected helper PID for UID ${ShellServiceAuthenticator.SHELL_UID}, got: '$pidText'")
            return ShellAuthSession(
                resolver = resolver,
                bridgeUri = bridgeUri,
                automation = instrumentation.uiAutomation,
                token = token,
                expectedUid = ShellServiceAuthenticator.SHELL_UID,
                pid = pid,
            )
        } catch (t: Throwable) {
            pid?.let { killShellPid(instrumentation.uiAutomation, it) }
            runCatching { closeSession(resolver, bridgeUri, token) }
            throw t
        }
    }

    private fun bridgeUri(instrumentation: Instrumentation): Uri =
        Uri.parse("content://${instrumentation.context.packageName}.shell_auth_bridge")

    private fun openSession(
        resolver: ContentResolver,
        bridgeUri: Uri,
        token: String,
        expectedUid: Int,
    ) {
        resolver.call(
            bridgeUri,
            ShellAuthBridgeProvider.METHOD_OPEN_SESSION,
            token,
            Bundle().apply { putInt(ShellAuthBridgeProvider.EXTRA_EXPECTED_UID, expectedUid) },
        )
    }

    private fun closeSession(resolver: ContentResolver, bridgeUri: Uri, token: String) {
        resolver.call(bridgeUri, ShellAuthBridgeProvider.METHOD_CLOSE_SESSION, token, null)
    }

    private fun killShellPid(automation: UiAutomation, pid: Int) {
        runCatching { runShell(automation, "kill $pid 2>/dev/null || true") }
    }

    class ShellAuthSession(
        private val resolver: ContentResolver,
        private val bridgeUri: Uri,
        private val automation: UiAutomation,
        private val token: String,
        private val expectedUid: Int,
        private val pid: Int?,
    ) : Closeable {
        @Volatile
        private var daemonBinder: IBinder? = null

        fun pollState(): Bundle =
            resolver.call(bridgeUri, ShellAuthBridgeProvider.METHOD_POLL_STATE, token, null)
                ?: error("Bridge returned null state for session $token")

        fun awaitDaemon(timeoutMillis: Long = 15_000L): IBinder {
            val state = awaitCondition(timeoutMillis, "UID $expectedUid helper daemon") {
                it.getBoolean(ShellAuthBridgeProvider.EXTRA_DAEMON_READY, false)
            }
            val binder = checkNotNull(state.getBinder(ShellAuthBridgeProvider.EXTRA_DAEMON)) {
                "Helper daemon registered null Binder for UID $expectedUid"
            }
            daemonBinder = binder
            return binder
        }

        fun awaitAuthClientCalled(timeoutMillis: Long = 5_000L): Boolean =
            runCatching {
                awaitCondition(timeoutMillis, "UID $expectedUid authenticateShellClient") {
                    it.getInt(ShellAuthBridgeProvider.EXTRA_AUTH_CLIENT_CALLS, 0) > 0
                }
                true
            }.getOrDefault(false)

        fun awaitActivityLaunched(timeoutMillis: Long = 15_000L): Int {
            val state = awaitCondition(timeoutMillis, "UID $expectedUid activity launch") {
                it.getBoolean(ShellAuthBridgeProvider.EXTRA_ACTIVITY_LAUNCHED, false)
            }
            return state.getInt(ShellAuthBridgeProvider.EXTRA_ACTIVITY_LAUNCH_RESULT, 0)
        }

        private fun awaitCondition(
            timeoutMillis: Long,
            description: String,
            predicate: (Bundle) -> Boolean,
        ): Bundle {
            val deadline = SystemClock.elapsedRealtime() + timeoutMillis
            while (SystemClock.elapsedRealtime() < deadline) {
                val state = pollState()
                state.getString(ShellAuthBridgeProvider.EXTRA_MESSAGE)?.let { error(it) }
                if (predicate(state)) {
                    return state
                }
                SystemClock.sleep(25)
            }
            pollState().getString(ShellAuthBridgeProvider.EXTRA_MESSAGE)?.let { error(it) }
            error("Timed out waiting for $description")
        }

        override fun close() {
            val binder = daemonBinder ?: runCatching {
                pollState().getBinder(ShellAuthBridgeProvider.EXTRA_DAEMON)
            }.getOrNull()
            try {
                if (binder != null) {
                    runCatching { IRemoteService.Stub.asInterface(binder)?.destroy() }
                }
                pid?.let { killShellPid(automation, it) }
                val deadline = SystemClock.elapsedRealtime() + 5_000L
                while (SystemClock.elapsedRealtime() < deadline &&
                    (binder?.isBinderAlive == true ||
                        RemoteServiceHelper.hasLiveShellService() ||
                        RemoteServiceHelper.isShellServiceAuthenticationPending())
                ) {
                    SystemClock.sleep(25)
                }
            } finally {
                runCatching { closeSession(resolver, bridgeUri, token) }
            }
        }
    }
}
