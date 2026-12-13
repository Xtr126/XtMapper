package xtr.keymapper.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellServiceAuthenticatorTest {

    @Test
    fun `only the expected UID and challenge authenticate once`() {
        var acceptedCount = 0
        val authenticator = ShellServiceAuthenticator(
            expectedChallenge = 42L,
            expectedUid = 2_000,
        ) {
            acceptedCount++
        }

        assertFalse(authenticator.authenticate(callingUid = 10_123, challenge = 42L))
        assertFalse(authenticator.authenticate(callingUid = 2_000, challenge = 41L))
        assertFalse(authenticator.isAuthenticated)
        assertEquals(0, acceptedCount)

        assertTrue(authenticator.authenticate(callingUid = 2_000, challenge = 42L))
        assertFalse(authenticator.authenticate(callingUid = 2_000, challenge = 42L))
        assertTrue(authenticator.isAuthenticated)
        assertEquals(1, acceptedCount)
    }

    @Test
    fun `privileged shell UIDs accept both shell and root once`() {
        for (uid in listOf(ShellServiceAuthenticator.SHELL_UID, ShellServiceAuthenticator.ROOT_UID)) {
            var acceptedCount = 0
            val authenticator = ShellServiceAuthenticator(
                expectedChallenge = 99L,
                expectedUids = ShellServiceAuthenticator.PRIVILEGED_SHELL_UIDS,
            ) {
                acceptedCount++
            }

            assertFalse(authenticator.authenticate(callingUid = 10_123, challenge = 99L))
            assertFalse(authenticator.authenticate(callingUid = uid, challenge = 98L))
            assertTrue(authenticator.authenticate(callingUid = uid, challenge = 99L))
            assertFalse(authenticator.authenticate(callingUid = uid, challenge = 99L))
            assertTrue(authenticator.isAuthenticated)
            assertEquals(1, acceptedCount)
        }
    }
}
