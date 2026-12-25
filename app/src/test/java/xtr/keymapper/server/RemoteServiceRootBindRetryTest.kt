package xtr.keymapper.server

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import xtr.keymapper.IRemoteService
import java.io.FileDescriptor

class RemoteServiceRootBindRetryTest {

    private class FakeBinder : IBinder {
        override fun getInterfaceDescriptor(): String? = null
        override fun pingBinder(): Boolean = true
        override fun isBinderAlive(): Boolean = true
        override fun queryLocalInterface(descriptor: String): IInterface? = null
        override fun dump(fd: FileDescriptor, args: Array<out String>?) {}
        override fun dumpAsync(fd: FileDescriptor, args: Array<out String>?) {}
        override fun transact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = true
        override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {}
        override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int): Boolean = true
    }

    private class FakeDriver : RemoteServiceHelper.RootBindDriver {
        val binds = ArrayList<RemoteServiceHelper.RemoteServiceConnection>()
        val unbinds = ArrayList<ServiceConnection>()
        val delays = ArrayList<Long>()
        private val pending = ArrayDeque<Runnable>()

        override fun bind(connection: ServiceConnection) {
            binds += connection as RemoteServiceHelper.RemoteServiceConnection
        }

        override fun unbind(connection: ServiceConnection) {
            unbinds += connection
        }

        override fun postDelayed(delayMillis: Long, task: Runnable) {
            delays += delayMillis
            pending.addLast(task)
        }

        fun runPending() {
            while (pending.isNotEmpty()) pending.removeFirst().run()
        }

        val hasPending: Boolean get() = pending.isNotEmpty()
    }

    private val component = ComponentName("xtr.keymapper", "xtr.keymapper.server.RootRemoteService")
    private val results = ArrayList<IRemoteService?>()
    private val driver = FakeDriver()

    @Before
    fun setUp() {
        RemoteServiceHelper.resetRootBindStateForTest()
    }

    @After
    fun tearDown() {
        RemoteServiceHelper.resetRootBindStateForTest()
    }

    private fun newConnection(generation: Long = RemoteServiceHelper.backendGenerationForTest()) =
        RemoteServiceHelper.RemoteServiceConnection(
            { remote -> results += remote },
            generation,
            requestedShizuku = false,
            shizukuArgs = null,
            enforceModeMatch = false,
            rootBindDriver = driver,
        )

    @Test
    fun retiringBinderOnFirstAttempt_isRetriedAndDeliversFreshBinder() {
        val retiring = FakeBinder()
        RemoteServiceHelper.markBinderRetiringForTest(retiring, true)

        newConnection().onServiceConnected(component, retiring)

        // The callback is preserved, not failed, and the stale connection is released.
        assertTrue(results.isEmpty())
        assertEquals(1, driver.unbinds.size)
        assertTrue(driver.hasPending)
        assertEquals(listOf(RemoteServiceHelper.ROOT_BIND_RETRY_DELAY_MILLIS), driver.delays)

        driver.runPending()
        assertEquals(1, driver.binds.size)

        val fresh = FakeBinder()
        driver.binds[0].onServiceConnected(component, fresh)

        assertEquals(1, results.size)
        assertNotNull(results[0])
        assertEquals(fresh, results[0]!!.asBinder())
    }

    @Test
    fun retiringBinderOnEveryAttempt_failsWithNullAfterRetryCap() {
        val retiring = FakeBinder()
        RemoteServiceHelper.markBinderRetiringForTest(retiring, true)

        newConnection().onServiceConnected(component, retiring)
        var attempts = 0
        while (driver.hasPending) {
            driver.runPending()
            attempts++
            assertTrue("retries must be bounded", attempts <= RemoteServiceHelper.MAX_ROOT_BIND_RETRIES)
            driver.binds.last().onServiceConnected(component, retiring)
        }

        assertEquals(RemoteServiceHelper.MAX_ROOT_BIND_RETRIES, driver.binds.size)
        assertEquals(listOf<IRemoteService?>(null), results)
    }

    @Test
    fun supersededRequest_failsCleanlyWithoutRebinding() {
        val retiring = FakeBinder()
        RemoteServiceHelper.markBinderRetiringForTest(retiring, true)

        newConnection().onServiceConnected(component, retiring)
        assertTrue(driver.hasPending)

        RemoteServiceHelper.prepareForBackendSwitch()
        driver.runPending()

        assertTrue(driver.binds.isEmpty())
        assertEquals(1, results.size)
        assertNull(results[0])
    }
}
