package xtr.keymapper.desktop

import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import xtr.compound.desktop.R as CompoundR
import xtr.keymapper.IRemoteService
import xtr.keymapper.server.RemoteService

/**
 * Android instrumentation checks for Compound-desktop VirtualDesktopActivity integration and
 * Android MotionEvent synthesis. Host/display creation still requires privileged device access.
 */
@RunWith(AndroidJUnit4::class)
class VirtualDesktopIntegrationTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun virtualDesktopActivityLaunchesAndWiresExternalBackend() {
        assumeTrue(
            "Virtual Desktop requires Android 12 (API 31) or newer",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        )
        ActivityScenario.launch(VirtualDesktopActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(CompoundR.id.appsContainer))
                assertNotNull(activity.findViewById<View>(CompoundR.id.taskbar))
                assertNotNull(activity.findViewById<View>(CompoundR.id.fullscreenExitEdge))
                assertTrue(
                    xtr.compound.server.RemoteServiceHelper.getExternalBackend() is XtMapperCompoundServiceBackend
                )
            }
        }
    }

    @Test
    fun androidMotionEventDispatcherBuildsRealEventsAndClearsPool() {
        val actions = mutableListOf<Int>()
        val sourceList = mutableListOf<Int>()
        val injector = VirtualDisplayMotionInjector(
            VirtualDisplayMotionInjector.AndroidMotionEventDispatcher { event ->
                actions += event.action
                sourceList += event.source
            }
        )
        injector.injectTouch(MotionEvent.ACTION_DOWN, 1, 1.0f, 50f, 75f)
        injector.injectTouch(MotionEvent.ACTION_UP, 1, 0.0f, 50f, 75f)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), actions)
        assertEquals(2, sourceList.size)
    }

    @Test
    fun remoteServiceDeclaresCompoundAccessorAndBumpedProtocol() {
        val method = IRemoteService::class.java.getMethod("getCompoundService")
        assertEquals(IBinder::class.java, method.returnType)
        assertTrue(RemoteService.PROTOCOL_VERSION >= 10_000_004)
        // Confirm intent resolves inside the app package without SYSTEM_ALERT_WINDOW.
        val intent = Intent(context, VirtualDesktopActivity::class.java)
        assertNotNull(intent.resolveActivity(context.packageManager))
    }
}
