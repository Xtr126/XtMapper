package xtr.keymapper.server.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.InputEventCodes.REL_X
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.element.Camera
import xtr.keymapper.keymap.element.MouseAimConfig
import xtr.keymapper.mouse.MouseAimHandler
import xtr.keymapper.server.IInputInterface
import xtr.keymapper.server.InputService
import xtr.keymapper.server.pid.PointerId
import java.util.concurrent.CopyOnWriteArrayList

class MouseEventHandlerTest {

    private data class InjectedTouch(val x: Float, val y: Float, val action: Int, val pointerId: Int)

    private class ScheduledQueue {
        val scheduled = mutableListOf<Pair<Long, Runnable>>()
        var cancelCount = 0

        fun schedule(delayMs: Long, action: Runnable) {
            scheduled.add(delayMs to action)
        }

        fun cancel() {
            cancelCount++
        }
    }

    private class FakeInputInterface(
        override var keymapProfile: KeymapProfile = KeymapProfile(),
        override var keymapConfig: KeymapConfig = KeymapConfig(null).apply { swipeDelayMs = 10 },
        var onInjectEvent: ((x: Float, y: Float, action: Int, pointerId: Int) -> Boolean)? = null,
    ) : IInputInterface {
        val injected = CopyOnWriteArrayList<InjectedTouch>()

        override val callback: IRemoteServiceCallback = IRemoteServiceCallback.Default()
        override val keyEventHandler: KeyEventHandler = KeyEventHandler(this)
        override lateinit var mouseEventHandler: MouseEventHandler
        override val isKeyboardBlocked: Boolean = false

        override fun injectEvent(x: Float, y: Float, action: Int, pointerId: Int): Boolean {
            injected.add(InjectedTouch(x, y, action, pointerId))
            return onInjectEvent?.invoke(x, y, action, pointerId) ?: true
        }

        override fun injectHoverEvent(x: Float, y: Float, pointerId: Int) {}
        override fun injectRightClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) {}
        override fun injectMiddleClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) {}
        override fun injectScroll(x: Float, y: Float, value: Float) {}
        override fun pauseResumeKeymap() {}
        override fun moveCursorX(x: Int) {}
        override fun moveCursorY(y: Int) {}
        override fun hideCursor() {}
        override fun showCursor() {}
        override fun toggleKeyboardBlock() {}
    }

    private fun createHarness(profile: KeymapProfile): Triple<FakeInputInterface, MutableList<ScheduledQueue>, MutableList<ScheduledQueue>> {
        val aimQueues = mutableListOf<ScheduledQueue>()
        val cameraQueues = mutableListOf<ScheduledQueue>()
        val fakeInput = FakeInputInterface(keymapProfile = profile)
        val handler = MouseEventHandler(
            mInput = fakeInput,
            aimHandlerFactory = { config ->
                val queue = ScheduledQueue()
                aimQueues.add(queue)
                MouseAimHandler(config, queue::schedule, queue::cancel)
            },
            cameraHandlerFactory = { camera ->
                val queue = ScheduledQueue()
                cameraQueues.add(queue)
                MouseAimHandler(camera, queue::schedule, queue::cancel)
            },
        )
        fakeInput.mouseEventHandler = handler
        handler.init(1000, 1000)
        return Triple(fakeInput, aimQueues, cameraQueues)
    }

    private fun aimConfig(x: Float, y: Float): MouseAimConfig =
        MouseAimConfig(x, y, 50f, 50f, 40f, 40f, true, 1f, 1f, false)

    private fun cameraConfig(x: Float, y: Float): Camera = Camera().apply {
        this.x = x
        this.y = y
        xSensitivity = 1f
        ySensitivity = 1f
    }

    @Test
    fun stopStopsActiveAimHandlerAndPreventsRetiredHandlerRetriesAfterReload() {
        val profile1 = KeymapProfile().apply { mouseAimConfig = aimConfig(100f, 100f) }
        val (fakeInput, aimQueues, _) = createHarness(profile1)
        val handler = fakeInput.mouseEventHandler
        val queue1 = aimQueues.single()

        var rejectDown = true
        fakeInput.onInjectEvent = { _, _, action, _ ->
            if (action == InputService.DOWN && rejectDown) false else true
        }

        assertTrue(handler.triggerMouseAim())
        assertTrue(handler.mouseAimActive)
        val initialRunnable1 = queue1.scheduled.removeAt(0).second
        initialRunnable1.run()
        assertEquals(1, queue1.scheduled.size)
        assertEquals(10L, queue1.scheduled[0].first)
        val retiredRetry1 = queue1.scheduled.removeAt(0).second

        val cancelsBeforeStop = queue1.cancelCount
        val countBeforeStop = fakeInput.injected.size
        handler.stop()
        assertFalse(handler.mouseAimActive)
        assertTrue(queue1.cancelCount > cancelsBeforeStop)
        val stopEvents = fakeInput.injected.subList(countBeforeStop, fakeInput.injected.size)
        assertEquals(listOf(InjectedTouch(100f, 100f, InputService.UP, PointerId.pid2.id)), stopEvents)

        fakeInput.keymapProfile = KeymapProfile().apply { mouseAimConfig = aimConfig(500f, 500f) }
        handler.init()
        val queue2 = aimQueues.last()
        assertEquals(2, aimQueues.size)

        val countAfterReload = fakeInput.injected.size
        retiredRetry1.run()
        assertEquals(countAfterReload, fakeInput.injected.size)
        assertTrue(queue1.scheduled.isEmpty())

        assertTrue(handler.triggerMouseAim())
        val initialRunnable2 = queue2.scheduled.removeAt(0).second
        initialRunnable2.run()
        assertEquals(1, queue2.scheduled.size)
        assertEquals(10L, queue2.scheduled[0].first)

        rejectDown = false
        val retryRunnable2 = queue2.scheduled.removeAt(0).second
        retryRunnable2.run()
        assertEquals(InjectedTouch(500f, 500f, InputService.DOWN, PointerId.pid2.id), fakeInput.injected.last())
        assertTrue(queue2.scheduled.isEmpty())

        handler.handleEvent(REL_X, 15)
        assertEquals(InjectedTouch(515f, 500f, InputService.MOVE, PointerId.pid2.id), fakeInput.injected.last())

        val countWhileHandler2Active = fakeInput.injected.size
        retiredRetry1.run()
        assertEquals(countWhileHandler2Active, fakeInput.injected.size)
        assertTrue(queue1.scheduled.isEmpty())
    }

    @Test
    fun stopStopsActiveCameraHandlerAndPreventsRetiredCameraRetriesAfterReload() {
        val profile1 = KeymapProfile().apply { camera = cameraConfig(120f, 140f) }
        val (fakeInput, _, cameraQueues) = createHarness(profile1)
        val handler = fakeInput.mouseEventHandler
        val queue1 = cameraQueues.single()

        var rejectDown = true
        fakeInput.onInjectEvent = { _, _, action, _ ->
            if (action == InputService.DOWN && rejectDown) false else true
        }

        handler.triggerCamera()
        assertTrue(handler.mouseAimActive)
        val initialRunnable1 = queue1.scheduled.removeAt(0).second
        initialRunnable1.run()
        assertEquals(1, queue1.scheduled.size)
        assertEquals(10L, queue1.scheduled[0].first)
        val retiredRetry1 = queue1.scheduled.removeAt(0).second

        val cancelsBeforeStop = queue1.cancelCount
        val countBeforeStop = fakeInput.injected.size
        handler.stop()
        assertFalse(handler.mouseAimActive)
        assertTrue(queue1.cancelCount > cancelsBeforeStop)
        val stopEvents = fakeInput.injected.subList(countBeforeStop, fakeInput.injected.size)
        assertEquals(listOf(InjectedTouch(120f, 140f, InputService.UP, PointerId.pid2.id)), stopEvents)

        fakeInput.keymapProfile = KeymapProfile().apply { camera = cameraConfig(520f, 540f) }
        handler.init()
        val queue2 = cameraQueues.last()
        assertEquals(2, cameraQueues.size)

        val countAfterReload = fakeInput.injected.size
        retiredRetry1.run()
        assertEquals(countAfterReload, fakeInput.injected.size)
        assertTrue(queue1.scheduled.isEmpty())

        handler.triggerCamera()
        val initialRunnable2 = queue2.scheduled.removeAt(0).second
        initialRunnable2.run()
        assertEquals(1, queue2.scheduled.size)
        assertEquals(10L, queue2.scheduled[0].first)

        rejectDown = false
        val retryRunnable2 = queue2.scheduled.removeAt(0).second
        retryRunnable2.run()
        assertEquals(InjectedTouch(520f, 540f, InputService.DOWN, PointerId.pid2.id), fakeInput.injected.last())
        assertTrue(queue2.scheduled.isEmpty())

        handler.handleEvent(REL_X, 20)
        assertEquals(InjectedTouch(540f, 540f, InputService.MOVE, PointerId.pid2.id), fakeInput.injected.last())

        val countWhileHandler2Active = fakeInput.injected.size
        retiredRetry1.run()
        assertEquals(countWhileHandler2Active, fakeInput.injected.size)
        assertTrue(queue1.scheduled.isEmpty())
    }

    @Test
    fun stopCancelsInactiveHandlersWithoutSpuriousUpAfterWaylandCancel() {
        val profile = KeymapProfile().apply {
            mouseAimConfig = aimConfig(100f, 100f)
            camera = cameraConfig(200f, 200f)
        }
        val (fakeInput, aimQueues, cameraQueues) = createHarness(profile)
        val handler = fakeInput.mouseEventHandler
        val aimQueue = aimQueues.single()
        val cameraQueue = cameraQueues.single()

        fakeInput.onInjectEvent = { _, _, action, _ -> action != InputService.DOWN }
        assertTrue(handler.triggerMouseAim())
        aimQueue.scheduled.removeAt(0).second.run()
        val retiredRetry = aimQueue.scheduled.removeAt(0).second

        handler.cancelWaylandActions()
        val countAfterCancel = fakeInput.injected.size
        val aimCancelsBeforeStop = aimQueue.cancelCount
        val cameraCancelsBeforeStop = cameraQueue.cancelCount

        handler.stop()
        assertEquals(countAfterCancel, fakeInput.injected.size)
        assertTrue(aimQueue.cancelCount > aimCancelsBeforeStop)
        assertTrue(cameraQueue.cancelCount > cameraCancelsBeforeStop)

        retiredRetry.run()
        assertEquals(countAfterCancel, fakeInput.injected.size)
        assertTrue(aimQueue.scheduled.isEmpty())
    }

    @Test
    fun switchingBetweenAimAndCameraStopsPreviouslyActiveHandlerRetries() {
        val profile = KeymapProfile().apply {
            mouseAimConfig = aimConfig(100f, 100f)
            camera = cameraConfig(200f, 200f)
        }
        val (fakeInput, aimQueues, cameraQueues) = createHarness(profile)
        val handler = fakeInput.mouseEventHandler
        val aimQueue = aimQueues.single()
        val cameraQueue = cameraQueues.single()

        fakeInput.onInjectEvent = { _, _, action, _ -> action != InputService.DOWN }
        assertTrue(handler.triggerMouseAim())
        aimQueue.scheduled.removeAt(0).second.run()
        val aimRetry = aimQueue.scheduled.removeAt(0).second

        val aimCancelsBeforeSwitch = aimQueue.cancelCount
        val cameraCancelsBeforeSwitch = cameraQueue.cancelCount
        val countBeforeSwitch = fakeInput.injected.size

        handler.triggerCamera()
        assertFalse(handler.mouseAimActive)
        assertTrue(aimQueue.cancelCount > aimCancelsBeforeSwitch)
        assertTrue(cameraQueue.cancelCount > cameraCancelsBeforeSwitch)
        val switchEvents = fakeInput.injected.subList(countBeforeSwitch, fakeInput.injected.size)
        assertEquals(listOf(InjectedTouch(100f, 100f, InputService.UP, PointerId.pid2.id)), switchEvents)

        val countAfterSwitch = fakeInput.injected.size
        aimRetry.run()
        assertEquals(countAfterSwitch, fakeInput.injected.size)
        assertTrue(aimQueue.scheduled.isEmpty())
    }

    @Test
    fun directInitWithoutStopRetiresPreviousAimAndCameraHandlers() {
        val profile1 = KeymapProfile().apply {
            mouseAimConfig = aimConfig(100f, 100f)
            camera = cameraConfig(200f, 200f)
        }
        val (fakeInput, aimQueues, cameraQueues) = createHarness(profile1)
        val handler = fakeInput.mouseEventHandler
        val aimQueue1 = aimQueues.single()
        val cameraQueue1 = cameraQueues.single()

        var rejectDown = true
        fakeInput.onInjectEvent = { _, _, action, _ ->
            if (action == InputService.DOWN && rejectDown) false else true
        }

        assertTrue(handler.triggerMouseAim())
        aimQueue1.scheduled.removeAt(0).second.run()
        val retiredAimRetry = aimQueue1.scheduled.removeAt(0).second

        val aimCancelsBeforeInit = aimQueue1.cancelCount
        val cameraCancelsBeforeInit = cameraQueue1.cancelCount
        fakeInput.keymapProfile = KeymapProfile().apply {
            mouseAimConfig = aimConfig(400f, 400f)
            camera = cameraConfig(450f, 450f)
        }
        handler.init()
        assertFalse(handler.mouseAimActive)
        assertTrue(aimQueue1.cancelCount > aimCancelsBeforeInit)
        assertTrue(cameraQueue1.cancelCount > cameraCancelsBeforeInit)

        val countAfterInit = fakeInput.injected.size
        retiredAimRetry.run()
        assertEquals(countAfterInit, fakeInput.injected.size)
        assertTrue(aimQueue1.scheduled.isEmpty())

        val aimQueue2 = aimQueues.last()
        assertEquals(2, aimQueues.size)
        assertTrue(handler.triggerMouseAim())
        aimQueue2.scheduled.removeAt(0).second.run()
        assertEquals(1, aimQueue2.scheduled.size)

        rejectDown = false
        aimQueue2.scheduled.removeAt(0).second.run()
        assertEquals(InjectedTouch(400f, 400f, InputService.DOWN, PointerId.pid2.id), fakeInput.injected.last())
    }
}
