package xtr.keymapper.server.pid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapProfile

class PidProviderTest {

    @Test
    fun getPid_neverAllocatesInReservedMouseOrDpadRange() {
        val provider = PidProvider()
        val mouseRange = setOf(PointerId.pid1.id, PointerId.pid2.id, PointerId.pid3.id)
        val dpadRange = (PointerId.dpadpid1.id until (PointerId.dpadpid1.id + KeymapProfile.MAX_DPADS)).toSet()
        val reservedRange = mouseRange + dpadRange + (0..35).toSet()

        for (i in 0..100) {
            val pid = provider.getPid("key_$i")
            assertFalse("Allocated PID $pid should not be in reserved range", pid in reservedRange)
            assertTrue("Allocated PID $pid should be >= 42", pid >= PidProvider.RESERVED_PID_BASE)
        }
    }

    @Test
    fun getPid_returnsConsistentIdForSameKeycodeAndReleasesCorrectly() {
        val provider = PidProvider()
        val pid1 = provider.getPid("KEY_A")
        val pid2 = provider.getPid("KEY_A")
        assertEquals(pid1, pid2)

        val pid3 = provider.getPid("KEY_B")
        assertTrue(pid1 != pid3)

        provider.releasePidFor("KEY_A")
        val pid4 = provider.getPid("KEY_A")
        assertTrue(pid4 != pid1)
    }
}
