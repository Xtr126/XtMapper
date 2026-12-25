package xtr.keymapper.server.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.element.Key
import xtr.keymapper.macro.Macro
import xtr.keymapper.server.IInputInterface
import xtr.keymapper.server.InputService
import xtr.keymapper.server.pid.PointerId
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class KeyEventHandlerMacroTest {

    private data class RecordedEvent(
        val x: Float,
        val y: Float,
        val action: Int,
        val pointerId: Int,
    )

    private class FakeInput(
        override val keymapProfile: KeymapProfile,
        override val keymapConfig: KeymapConfig = KeymapConfig(null),
    ) : IInputInterface {
        val events: MutableList<RecordedEvent> = Collections.synchronizedList(mutableListOf())
        @Volatile
        var onInject: ((RecordedEvent) -> Unit)? = null

        override fun injectEvent(x: Float, y: Float, action: Int, pointerId: Int): Boolean {
            val event = RecordedEvent(x, y, action, pointerId)
            events.add(event)
            onInject?.invoke(event)
            return true
        }

        override fun injectHoverEvent(x: Float, y: Float, pointerId: Int) = Unit
        override fun injectRightClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) = Unit
        override fun injectMiddleClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) = Unit
        override fun injectScroll(x: Float, y: Float, value: Float) = Unit
        override fun pauseResumeKeymap() = Unit
        override val keyEventHandler: KeyEventHandler get() = throw UnsupportedOperationException()
        override val mouseEventHandler: MouseEventHandler get() = throw UnsupportedOperationException()
        override val callback: IRemoteServiceCallback get() = throw UnsupportedOperationException()
        override fun moveCursorX(x: Int) = Unit
        override fun moveCursorY(y: Int) = Unit
        override fun hideCursor() = Unit
        override fun showCursor() = Unit
        override fun toggleKeyboardBlock() = Unit
        override val isKeyboardBlocked: Boolean get() = false
    }

    @Test
    fun cancellableMacroUsesDisjointPointerIdAndDoesNotReleaseHeldMappedKey() {
        val profile = KeymapProfile().apply {
            keys.add(Key().apply {
                code = "KEY_A"
                x = 100f
                y = 200f
            })
            macroIdMap["m1"] = Macro("10 20 0;30 40 0").apply {
                triggerKey = "A"
            }
        }
        val input = FakeInput(profile)
        val macroUpLatch = CountDownLatch(1)
        input.onInject = { event ->
            if (event.pointerId >= KeyEventHandler.MACRO_POINTER_ID_BASE && event.action == InputService.UP) {
                macroUpLatch.countDown()
            }
        }
        val handler = KeyEventHandler(input, cancellableMacros = true)

        handler.handleEvent("EV_KEY KEY_A DOWN")
        assertTrue("Expected cancellable macro to finish", macroUpLatch.await(2, TimeUnit.SECONDS))

        val keyDown = input.events.first { it.pointerId == 0 && it.action == InputService.DOWN }
        val macroEvents = input.events.filter { it.pointerId >= KeyEventHandler.MACRO_POINTER_ID_BASE }
        assertEquals(2, macroEvents.size)
        val macroPid = macroEvents.first().pointerId

        assertNotEquals(keyDown.pointerId, macroPid)
        assertTrue(macroPid >= KeyEventHandler.MACRO_POINTER_ID_BASE)
        assertTrue(macroPid !in setOf(PointerId.pid1.id, PointerId.pid2.id, PointerId.pid3.id))
        assertTrue(macroPid !in PointerId.dpadpid1.id until PointerId.dpadpid1.id + KeymapProfile.MAX_DPADS)
        assertEquals(listOf(InputService.DOWN, InputService.UP), macroEvents.map { it.action })
        // Mapped key pointer 0 must still be held after macro UP.
        assertTrue(input.events.none { it.pointerId == 0 && it.action == InputService.UP })

        // Key-up releases the mapped key and does NOT trigger another macro playback.
        handler.handleEvent("EV_KEY KEY_A UP")
        Thread.sleep(50)
        assertEquals(1, input.events.count { it.pointerId == 0 && it.action == InputService.UP })
        assertEquals(2, input.events.count { it.pointerId >= KeyEventHandler.MACRO_POINTER_ID_BASE })
    }

    @Test
    fun concurrentCancellableMacrosUseDistinctPointerIdsAndAreCancelledOnDemand() {
        val profile = KeymapProfile().apply {
            macroIdMap["m1"] = Macro("10 20 0;20 30 5000;30 40 0").apply {
                triggerKey = "M"
            }
            macroIdMap["m2"] = Macro("50 60 0;60 70 5000;70 80 0").apply {
                triggerKey = "N"
            }
        }
        val input = FakeInput(profile)
        val bothDownLatch = CountDownLatch(2)
        val seenMacroDownPids = Collections.synchronizedSet(mutableSetOf<Int>())
        input.onInject = { event ->
            if (event.action == InputService.DOWN && seenMacroDownPids.add(event.pointerId)) {
                bothDownLatch.countDown()
            }
        }
        val handler = KeyEventHandler(input, cancellableMacros = true)

        handler.handleEvent("EV_KEY KEY_M DOWN")
        handler.handleEvent("EV_KEY KEY_N DOWN")
        assertTrue("Expected both macros to send DOWN", bothDownLatch.await(2, TimeUnit.SECONDS))
        assertEquals(2, seenMacroDownPids.size)
        assertTrue(seenMacroDownPids.all { it >= KeyEventHandler.MACRO_POINTER_ID_BASE })

        handler.cancelPendingActions()
        Thread.sleep(100)
        // Interrupted sleeping macros must not emit MOVE or UP after cancellation.
        assertTrue(input.events.none { it.action != InputService.DOWN })
    }
}
