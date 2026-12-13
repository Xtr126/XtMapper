package xtr.keymapper.server

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class ShellServiceAuthenticationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun rootCallbackIsAcceptedForNonWaylandShellAuthentication() {
        val rootToken = ShellAuthBridgeClient.rootTokenArg(ShellAuthBridgeClient.ARG_ROOT_DAEMON_TOKEN)
        assumeNotNull(
            "Requires a pre-started UID 0 helper and -e ${ShellAuthBridgeClient.ARG_ROOT_DAEMON_TOKEN} runner arg",
            rootToken,
        )
        assertPrivilegedCallbackAccepted(ShellServiceAuthenticator.ROOT_UID, rootToken!!)
    }

    @Test
    fun shellCallbackIsAcceptedForNonWaylandShellAuthentication() {
        assertPrivilegedCallbackAccepted(ShellServiceAuthenticator.SHELL_UID, rootToken = null)
    }

    @Test
    fun appUidCallbackIsRejectedForNonWaylandShellAuthentication() {
        assumeFalse("Stop the test shell session first", RemoteServiceHelper.hasLiveShellService())
        assumeFalse(RemoteServiceHelper.isShellServiceAuthenticationPending())

        val fakeService = ShellAuthBridgeClient.LocalFakeRemoteService()
        val binder = fakeService.asBinder()
        val verified = AtomicBoolean(false)

        RemoteServiceHelper.authenticateShellServiceBinder(binder, waydroid = false) {
            verified.set(true)
        }

        assertTrue(
            "App daemon should receive the challenge",
            fakeService.authClientAnswered.await(5, TimeUnit.SECONDS),
        )
        awaitAuthenticationSettled()
        assertFalse(RemoteServiceHelper.isShellServiceAuthenticationPending())
        assertFalse("App UID callback must be rejected before version check", fakeService.versionRead.get())
        assertFalse(verified.get())
        assertFalse(RemoteServiceHelper.hasLiveShellService(binder))
    }

    private fun assertPrivilegedCallbackAccepted(expectedUid: Int, rootToken: String?) {
        assumeFalse("Stop the test shell session first", RemoteServiceHelper.hasLiveShellService())
        assumeFalse(RemoteServiceHelper.isShellServiceAuthenticationPending())

        val session = if (expectedUid == ShellServiceAuthenticator.ROOT_UID) {
            ShellAuthBridgeClient.openPreStartedRootSession(
                instrumentation = instrumentation,
                token = checkNotNull(rootToken),
            )
        } else {
            ShellAuthBridgeClient.startShellScenario(
                instrumentation = instrumentation,
                mode = ShellAuthScenario.MODE_DAEMON,
            )
        }

        session.use { activeSession ->
            val binder = activeSession.awaitDaemon()
            val verifiedLatch = CountDownLatch(1)
            val verified = AtomicBoolean(false)

            RemoteServiceHelper.authenticateShellServiceBinder(binder, waydroid = false) {
                verified.set(true)
                verifiedLatch.countDown()
            }

            assertTrue(
                "UID $expectedUid daemon should receive authenticateShellClient",
                activeSession.awaitAuthClientCalled(),
            )
            assertTrue(
                "UID $expectedUid callback should verify the shell Binder",
                verifiedLatch.await(5, TimeUnit.SECONDS),
            )
            awaitAuthenticationSettled()

            val state = activeSession.pollState()
            assertTrue(verified.get())
            assertEquals(1, state.getInt(ShellAuthBridgeProvider.EXTRA_AUTH_CLIENT_CALLS, 0))
            assertEquals(1, state.getInt(ShellAuthBridgeProvider.EXTRA_VERSION_READ_CALLS, 0))
            assertTrue(RemoteServiceHelper.hasLiveShellService(binder))
            assertFalse(RemoteServiceHelper.isWaydroidShellServiceReady)
        }
    }

    private fun awaitAuthenticationSettled() {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (RemoteServiceHelper.isShellServiceAuthenticationPending() &&
            SystemClock.elapsedRealtime() < deadline
        ) {
            SystemClock.sleep(10)
        }
    }
}
