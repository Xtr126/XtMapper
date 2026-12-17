package xtr.keymapper.desktop

import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.server.event.MouseEventHandler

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
        assertEquals(MotionEvent.ACTION_POINTER_DOWN, secondDown.action and MotionEvent.ACTION_MASK)
        assertEquals(2, secondDown.pointers.size)
        assertEquals(100L, secondDown.downTime)

        time = 132L
        injector.injectTouch(MotionEvent.ACTION_MOVE, 10, 0.0f, 130f, 250f)
        assertEquals(MotionEvent.ACTION_MOVE, recorded.last().action)
        assertEquals(2, recorded.last().pointers.size)

        time = 148L
        injector.injectTouch(MotionEvent.ACTION_UP, 11, 0.0f, 300f, 400f)
        assertEquals(MotionEvent.ACTION_POINTER_UP, recorded.last().action and MotionEvent.ACTION_MASK)
        assertFalse(injector.noPointersDown())

        time = 164L
        injector.cancelTouches()
        assertEquals(MotionEvent.ACTION_CANCEL, recorded.last().action)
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
}
