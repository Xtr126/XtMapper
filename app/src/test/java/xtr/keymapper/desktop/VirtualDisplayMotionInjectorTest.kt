package xtr.keymapper.desktop

import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.server.event.MouseEventHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class VirtualDisplayMotionInjectorTest {

    @Test
    fun multiPointerTouchAndCancelLifecycle() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        var time = 100L
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { time },
        )

        assertTrue(injector.noPointersDown())

        injector.injectTouch(MotionEvent.ACTION_DOWN, 10, 1.0f, 120f, 240f)
        assertFalse(injector.noPointersDown())
        assertEquals(MotionEvent.ACTION_DOWN, recorded.last().action)
        assertEquals(1, recorded.last().pointers.size)
        assertEquals(InputDevice.SOURCE_TOUCHSCREEN, recorded.last().source)

        time = 116L
        injector.injectTouch(MotionEvent.ACTION_DOWN, 11, 1.0f, 300f, 400f)
        val secondDown = recorded.last()
        assertEquals(
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            secondDown.action,
        )
        assertEquals(listOf(0, 1), secondDown.pointers.map { it.id })
        assertEquals(100L, secondDown.downTime)

        time = 132L
        injector.injectTouch(MotionEvent.ACTION_MOVE, 10, 0.0f, 130f, 250f)
        assertEquals(MotionEvent.ACTION_MOVE, recorded.last().action)
        assertEquals(2, recorded.last().pointers.size)

        time = 148L
        injector.injectTouch(MotionEvent.ACTION_UP, 11, 0.0f, 300f, 400f)
        val secondUp = recorded.last()
        assertEquals(
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            secondUp.action,
        )
        assertEquals(listOf(0, 1), secondUp.pointers.map { it.id })
        assertFalse(injector.noPointersDown())

        time = 164L
        injector.cancelTouches()
        val cancel = recorded.last()
        assertEquals(MotionEvent.ACTION_CANCEL, cancel.action)
        assertEquals(listOf(0), cancel.pointers.map { it.id })
        assertTrue(injector.noPointersDown())

        // Subsequent cancel when no pointers are held must be a no-op.
        val countBefore = recorded.size
        injector.cancelTouches()
        assertEquals(countBefore, recorded.size)
    }

    @Test
    fun mouseClickEmitsButtonPressAndReleaseSequence() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        var time = 500L
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { time },
        )

        injector.injectMouseClick(
            pointerId = MouseEventHandler.pointerId.toLong(),
            x = 250f,
            y = 350f,
            pressed = true,
            actionButton = MotionEvent.BUTTON_SECONDARY,
        )
        assertEquals(2, recorded.size)
        assertEquals(MotionEvent.ACTION_DOWN, recorded[0].action)
        assertEquals(MotionEvent.ACTION_BUTTON_PRESS, recorded[1].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, recorded[1].actionButton)
        assertEquals(InputDevice.SOURCE_MOUSE, recorded[1].source)
        assertFalse(injector.noPointersDown())

        time = 540L
        injector.injectMouseClick(
            pointerId = MouseEventHandler.pointerId.toLong(),
            x = 250f,
            y = 350f,
            pressed = false,
            actionButton = MotionEvent.BUTTON_SECONDARY,
        )
        assertEquals(4, recorded.size)
        assertEquals(MotionEvent.ACTION_BUTTON_RELEASE, recorded[2].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, recorded[2].actionButton)
        assertEquals(MotionEvent.ACTION_UP, recorded[3].action)
        assertTrue(injector.noPointersDown())
    }

    @Test
    fun scrollStepDispatchesVerticalScrollEvent() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { 42L },
        )

        injector.injectScrollStep(100f, 200f, -0.5f)
        val spec = recorded.single()
        assertEquals(MotionEvent.ACTION_SCROLL, spec.action)
        assertEquals(-0.5f, spec.verticalScroll, 0.0001f)
        assertEquals(InputDevice.SOURCE_MOUSE, spec.source)
    }

    @Test
    fun mouseButtonMaskEmitsDownOnFirstPressAndUpOnFinalRelease() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        var time = 1000L
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { time },
        )
        val mousePid = MouseEventHandler.pointerId.toLong()

        injector.injectMouseClick(mousePid, 100f, 200f, true, MotionEvent.BUTTON_SECONDARY)
        // Duplicate press of already-held button is a no-op.
        injector.injectMouseClick(mousePid, 100f, 200f, true, MotionEvent.BUTTON_SECONDARY)
        assertEquals(2, recorded.size)
        assertEquals(MotionEvent.ACTION_DOWN, recorded[0].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, recorded[0].buttonState)
        assertEquals(MotionEvent.ACTION_BUTTON_PRESS, recorded[1].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, recorded[1].actionButton)
        assertEquals(MotionEvent.BUTTON_SECONDARY, recorded[1].buttonState)

        time = 1020L
        injector.injectMouseClick(mousePid, 110f, 210f, true, MotionEvent.BUTTON_TERTIARY)
        assertEquals(3, recorded.size)
        assertEquals(MotionEvent.ACTION_BUTTON_PRESS, recorded[2].action)
        assertEquals(MotionEvent.BUTTON_TERTIARY, recorded[2].actionButton)
        assertEquals(MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY, recorded[2].buttonState)
        assertEquals(1000L, recorded[2].downTime)

        time = 1040L
        injector.injectMouseClick(mousePid, 110f, 210f, false, MotionEvent.BUTTON_SECONDARY)
        assertEquals(4, recorded.size)
        assertEquals(MotionEvent.ACTION_BUTTON_RELEASE, recorded[3].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, recorded[3].actionButton)
        assertEquals(MotionEvent.BUTTON_TERTIARY, recorded[3].buttonState)
        assertFalse(injector.noPointersDown())

        time = 1060L
        injector.injectMouseClick(mousePid, 110f, 210f, false, MotionEvent.BUTTON_TERTIARY)
        assertEquals(6, recorded.size)
        assertEquals(MotionEvent.ACTION_BUTTON_RELEASE, recorded[4].action)
        assertEquals(MotionEvent.BUTTON_TERTIARY, recorded[4].actionButton)
        assertEquals(0, recorded[4].buttonState)
        assertEquals(MotionEvent.ACTION_UP, recorded[5].action)
        assertEquals(0, recorded[5].buttonState)
        assertEquals(1000L, recorded[5].downTime)
        assertTrue(injector.noPointersDown())

        // Releasing a button that is not held is a no-op.
        injector.injectMouseClick(mousePid, 110f, 210f, false, MotionEvent.BUTTON_TERTIARY)
        assertEquals(6, recorded.size)
    }

    @Test
    fun mouseStreamExcludesActiveTouchFingersAndCancelsSeparately() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        var time = 200L
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { time },
        )
        val mousePid = MouseEventHandler.pointerId

        // Active mapped finger uses the same numeric pointerId as MouseEventHandler.
        injector.injectTouch(MotionEvent.ACTION_DOWN, mousePid, 1.0f, 10f, 20f)
        time = 210L
        injector.injectMouseClick(mousePid.toLong(), 300f, 400f, true, MotionEvent.BUTTON_SECONDARY)

        assertEquals(3, recorded.size)
        val mouseDown = recorded[1]
        val mousePress = recorded[2]
        assertEquals(MotionEvent.ACTION_DOWN, mouseDown.action)
        assertEquals(InputDevice.SOURCE_MOUSE, mouseDown.source)
        assertEquals(listOf(MotionEvent.TOOL_TYPE_MOUSE), mouseDown.pointers.map { it.toolType })
        assertEquals(MotionEvent.ACTION_BUTTON_PRESS, mousePress.action)
        assertEquals(listOf(MotionEvent.TOOL_TYPE_MOUSE), mousePress.pointers.map { it.toolType })

        time = 220L
        injector.injectTouch(MotionEvent.ACTION_MOVE, mousePid, 0.0f, 15f, 25f)
        val fingerMove = recorded[3]
        assertEquals(InputDevice.SOURCE_TOUCHSCREEN, fingerMove.source)
        assertEquals(listOf(MotionEvent.TOOL_TYPE_FINGER), fingerMove.pointers.map { it.toolType })

        time = 230L
        injector.cancelTouches()
        val cancels = recorded.drop(4)
        assertEquals(2, cancels.size)
        assertEquals(MotionEvent.ACTION_CANCEL, cancels[0].action)
        assertEquals(InputDevice.SOURCE_TOUCHSCREEN, cancels[0].source)
        assertEquals(listOf(MotionEvent.TOOL_TYPE_FINGER), cancels[0].pointers.map { it.toolType })
        assertEquals(MotionEvent.ACTION_CANCEL, cancels[1].action)
        assertEquals(InputDevice.SOURCE_MOUSE, cancels[1].source)
        assertEquals(listOf(MotionEvent.TOOL_TYPE_MOUSE), cancels[1].pointers.map { it.toolType })
        assertTrue(injector.noPointersDown())
    }

    @Test
    fun cancelTouchesWaitsForInFlightTouchDispatch() {
        val actions = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val firstDispatchEntered = CountDownLatch(1)
        val delayFirstDispatch = AtomicBoolean(true)
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { spec ->
                if (spec.action == MotionEvent.ACTION_DOWN && delayFirstDispatch.compareAndSet(true, false)) {
                    firstDispatchEntered.countDown()
                    Thread.sleep(80)
                }
                actions += spec.action
            },
            uptimeClock = { 100L },
        )

        val touchThread = Thread {
            injector.injectTouch(MotionEvent.ACTION_DOWN, 1, 1.0f, 50f, 60f)
        }
        val cancelThread = Thread {
            assertTrue(firstDispatchEntered.await(2, TimeUnit.SECONDS))
            injector.cancelTouches()
        }

        touchThread.start()
        cancelThread.start()
        touchThread.join(3000)
        cancelThread.join(3000)
        assertFalse(touchThread.isAlive)
        assertFalse(cancelThread.isAlive)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL), actions)
        assertTrue(injector.noPointersDown())
    }

    @Test
    fun moveAndUpDropUnknownPointersWithoutAllocating() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { 100L },
        )

        // With no active pointers, MOVE, UP, and non-mouse click release are dropped.
        injector.injectTouch(MotionEvent.ACTION_MOVE, 99, 0.0f, 10f, 20f)
        injector.injectTouch(MotionEvent.ACTION_UP, 99, 0.0f, 10f, 20f)
        injector.injectMouseClick(99L, 10f, 20f, pressed = false, actionButton = MotionEvent.BUTTON_PRIMARY)
        assertTrue(recorded.isEmpty())
        assertTrue(injector.noPointersDown())

        // Unknown pointer events while another pointer is active are also dropped.
        injector.injectTouch(MotionEvent.ACTION_DOWN, 10, 1.0f, 50f, 60f)
        injector.injectTouch(MotionEvent.ACTION_MOVE, 99, 0.0f, 10f, 20f)
        injector.injectTouch(MotionEvent.ACTION_UP, 99, 0.0f, 10f, 20f)
        injector.injectMouseClick(99L, 10f, 20f, pressed = false, actionButton = MotionEvent.BUTTON_PRIMARY)
        assertEquals(1, recorded.size)
        assertEquals(MotionEvent.ACTION_DOWN, recorded[0].action)
        assertEquals(listOf(0), recorded[0].pointers.map { it.id })

        // Active pointer lifts normally; subsequent stale MOVE/UP are dropped.
        injector.injectTouch(MotionEvent.ACTION_UP, 10, 0.0f, 50f, 60f)
        injector.injectTouch(MotionEvent.ACTION_MOVE, 10, 0.0f, 55f, 65f)
        injector.injectTouch(MotionEvent.ACTION_UP, 10, 0.0f, 55f, 65f)
        assertEquals(2, recorded.size)
        assertEquals(MotionEvent.ACTION_UP, recorded[1].action)
        assertTrue(injector.noPointersDown())
    }

    @Test
    fun hoverMoveDoesNotAllocateOrDisturbPointerState() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { 50L },
        )

        injector.injectTouch(MotionEvent.ACTION_HOVER_MOVE, 50, 1.0f, 12f, 34f)
        assertEquals(1, recorded.size)
        assertEquals(MotionEvent.ACTION_HOVER_MOVE, recorded[0].action)
        assertEquals(InputDevice.SOURCE_TOUCHSCREEN, recorded[0].source)
        assertEquals(12f, recorded[0].pointers.single().x, 0.0001f)
        assertEquals(34f, recorded[0].pointers.single().y, 0.0001f)
        assertTrue(injector.noPointersDown())

        // cancelTouches must be a no-op because hover did not allocate a tracked pointer.
        injector.cancelTouches()
        assertEquals(1, recorded.size)

        injector.injectTouch(MotionEvent.ACTION_DOWN, 10, 1.0f, 50f, 60f)
        assertEquals(2, recorded.size)
        assertEquals(MotionEvent.ACTION_DOWN, recorded[1].action)
        assertEquals(listOf(0), recorded[1].pointers.map { it.id })
    }

    @Test
    fun hoverMoveIsDroppedWhileTouchOrMouseIsDown() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { 50L },
        )
        val mousePid = MouseEventHandler.pointerId.toLong()

        // Dropped while a touch pointer is active.
        injector.injectTouch(MotionEvent.ACTION_DOWN, 10, 1.0f, 50f, 60f)
        injector.injectTouch(MotionEvent.ACTION_HOVER_MOVE, 50, 1.0f, 12f, 34f)
        assertEquals(1, recorded.size)

        // Dropped while a mouse button is active even after touch lifts.
        injector.injectTouch(MotionEvent.ACTION_UP, 10, 0.0f, 50f, 60f)
        injector.injectMouseClick(mousePid, 100f, 200f, pressed = true, actionButton = MotionEvent.BUTTON_SECONDARY)
        injector.injectTouch(MotionEvent.ACTION_HOVER_MOVE, 50, 1.0f, 12f, 34f)
        assertEquals(4, recorded.size)

        // Dispatched again once both touch and mouse streams are idle.
        injector.injectMouseClick(mousePid, 100f, 200f, pressed = false, actionButton = MotionEvent.BUTTON_SECONDARY)
        injector.injectTouch(MotionEvent.ACTION_HOVER_MOVE, 50, 1.0f, 12f, 34f)
        assertEquals(7, recorded.size)
        assertEquals(MotionEvent.ACTION_HOVER_MOVE, recorded.last().action)
    }

    @Test
    fun cancelMouseAndReleaseTouchPointersLeaveOtherFingersActive() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        var time = 300L
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { time },
        )
        val mousePid = MouseEventHandler.pointerId.toLong()

        injector.injectTouch(MotionEvent.ACTION_DOWN, 10, 1.0f, 10f, 20f)
        time = 310L
        injector.injectTouch(MotionEvent.ACTION_DOWN, 20, 1.0f, 300f, 400f)
        time = 320L
        injector.injectMouseClick(mousePid, 500f, 600f, pressed = true, actionButton = MotionEvent.BUTTON_SECONDARY)

        time = 330L
        injector.cancelMouse()
        assertEquals(5, recorded.size)
        assertEquals(MotionEvent.ACTION_CANCEL, recorded[4].action)
        assertEquals(InputDevice.SOURCE_MOUSE, recorded[4].source)
        assertFalse(injector.noPointersDown())

        // Release only pointer 20 (ignoring unknown 999); pointer 10 stays active.
        time = 340L
        injector.releaseTouchPointers(listOf(20, 999))
        assertEquals(6, recorded.size)
        val releaseSpec = recorded[5]
        assertEquals(
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            releaseSpec.action,
        )
        assertEquals(listOf(0, 1), releaseSpec.pointers.map { it.id })
        assertEquals(300f, releaseSpec.pointers[1].x, 0.0001f)
        assertEquals(400f, releaseSpec.pointers[1].y, 0.0001f)
        assertEquals(0f, releaseSpec.pointers[1].pressure, 0.0001f)
        assertFalse(injector.noPointersDown())

        // Pointer 10 can still move and lift cleanly.
        time = 350L
        injector.injectTouch(MotionEvent.ACTION_MOVE, 10, 0.0f, 15f, 25f)
        assertEquals(MotionEvent.ACTION_MOVE, recorded[6].action)
        assertEquals(listOf(0), recorded[6].pointers.map { it.id })
        time = 360L
        injector.injectTouch(MotionEvent.ACTION_UP, 10, 0.0f, 15f, 25f)
        assertEquals(MotionEvent.ACTION_UP, recorded[7].action)
        assertTrue(injector.noPointersDown())
    }

    @Test
    fun duplicateDownForActivePointerIsDropped() {
        val recorded = mutableListOf<VirtualDisplayMotionInjector.MotionEventSpec>()
        var time = 100L
        val injector = VirtualDisplayMotionInjector(
            dispatcher = { recorded += it },
            uptimeClock = { time },
        )

        injector.injectTouch(MotionEvent.ACTION_DOWN, 37, 1.0f, 130f, 307f)
        time = 110L
        injector.injectTouch(MotionEvent.ACTION_DOWN, 37, 1.0f, 130f, 307f)
        assertEquals(1, recorded.size)
        assertEquals(MotionEvent.ACTION_DOWN, recorded[0].action)

        // After UP, a subsequent DOWN is accepted normally.
        time = 120L
        injector.injectTouch(MotionEvent.ACTION_UP, 37, 0.0f, 130f, 307f)
        time = 130L
        injector.injectTouch(MotionEvent.ACTION_DOWN, 37, 1.0f, 130f, 307f)
        assertEquals(3, recorded.size)
        assertEquals(MotionEvent.ACTION_UP, recorded[1].action)
        assertEquals(MotionEvent.ACTION_DOWN, recorded[2].action)
    }
}
