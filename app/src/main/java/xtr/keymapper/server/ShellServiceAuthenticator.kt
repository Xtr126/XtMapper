package xtr.keymapper.server

import java.util.concurrent.atomic.AtomicBoolean

/** Accepts one response only when both the challenge and Binder caller UID match. */
internal class ShellServiceAuthenticator(
    private val expectedChallenge: Long,
    private val expectedUids: Set<Int>,
    private val onAuthenticated: () -> Unit,
) {
    constructor(
        expectedChallenge: Long,
        expectedUid: Int,
        onAuthenticated: () -> Unit,
    ) : this(expectedChallenge, setOf(expectedUid), onAuthenticated)

    private val accepted = AtomicBoolean(false)

    val isAuthenticated: Boolean
        get() = accepted.get()

    fun authenticate(callingUid: Int, challenge: Long): Boolean {
        if (callingUid !in expectedUids || challenge != expectedChallenge) return false
        if (!accepted.compareAndSet(false, true)) return false
        onAuthenticated()
        return true
    }

    companion object {
        const val ROOT_UID = 0
        const val SHELL_UID = 2000
        val PRIVILEGED_SHELL_UIDS = setOf(SHELL_UID, ROOT_UID)

        fun isPrivilegedUid(uid: Int): Boolean = uid in PRIVILEGED_SHELL_UIDS
    }
}
