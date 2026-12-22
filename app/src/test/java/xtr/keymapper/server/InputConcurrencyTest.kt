package xtr.keymapper.server

import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.server.event.MouseEventHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class InputConcurrencyTest {

    private data class PointerSnapshot(
        val id: Int,
        val toolType: Int,
        val x: Float,
        val y: Float,
        val pressure: Float,
    )

    private data class DispatchedEvent(
        val downTime: Long,
        val eventTime: Long,
        val action: Int,
        val pointerCount: Int,
        val pointers: List<PointerSnapshot>,
        val buttonState: Int,
        val source: Int,
        val actionButton: Int?,
    )

    private fun createTestInput(recorded: MutableList<DispatchedEvent>): Input {
        val clock = AtomicLong(100L)
        return Input(
            displayId = 0,
            uptimeClock = { clock.incrementAndGet() },
            touchDispatcher = { downTime, eventTime, action, count, props, coords, buttonState, source, actionButton ->
                val snapshots = (0 until count).map { i ->
                    PointerSnapshot(
                        id = props[i]!!.id,
                        toolType = props[i]!!.toolType,
                        x = coords[i]!!.x,
                        y = coords[i]!!.y,
                        pressure = coords[i]!!.pressure,
                    )
                }
                synchronized(recorded) {
                    recorded.add(
                        DispatchedEvent(
                            downTime = downTime,
                            eventTime = eventTime,
                            action = action,
                            pointerCount = count,
                            pointers = snapshots,
                            buttonState = buttonState,
                            source = source,
                            actionButton = actionButton,
                        )
                    )
                }
            }
        )
    }

    private fun assertValidMotionStream(events: List<DispatchedEvent>) {
        val activeLocalIds = mutableSetOf<Int>()
        for ((index, event) in events.withIndex()) {
            val masked = event.action and 0xff
            val actionIndex = (event.action ushr MotionEvent.ACTION_POINTER_INDEX_SHIFT) and 0xff
            val ids = event.pointers.map { it.id }
            assertEquals("Duplicate pointer IDs in event #$index: $event", ids.size, ids.toSet().size)

            when (masked) {
                MotionEvent.ACTION_SCROLL -> {
                    assertEquals(1, event.pointerCount)
                    assertEquals(InputDevice.SOURCE_MOUSE, event.source)
                    assertEquals(MotionEvent.TOOL_TYPE_MOUSE, event.pointers[0].toolType)
                }
                MotionEvent.ACTION_HOVER_MOVE -> {
                    assertTrue("Hover injected while pointers were active at #$index", activeLocalIds.isEmpty())
                    assertEquals(1, event.pointerCount)
                }
                MotionEvent.ACTION_DOWN -> {
                    assertTrue("ACTION_DOWN while activeIds=$activeLocalIds at #$index", activeLocalIds.isEmpty())
                    assertEquals(1, event.pointerCount)
                    activeLocalIds.add(ids[0])
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    assertTrue("ACTION_POINTER_DOWN with empty activeIds at #$index", activeLocalIds.isNotEmpty())
                    assertTrue("Invalid actionIndex=$actionIndex for count=${event.pointerCount}", actionIndex in 0 until event.pointerCount)
                    val newId = ids[actionIndex]
                    assertFalse("Duplicate pointer ID $newId on POINTER_DOWN at #$index", newId in activeLocalIds)
                    assertEquals(activeLocalIds.size + 1, event.pointerCount)
                    assertEquals(activeLocalIds + newId, ids.toSet())
                    activeLocalIds.add(newId)
                }
                MotionEvent.ACTION_MOVE -> {
                    assertTrue("ACTION_MOVE with no active pointers at #$index", activeLocalIds.isNotEmpty())
                    assertEquals(activeLocalIds, ids.toSet())
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    assertTrue("ACTION_POINTER_UP needs >1 pointer at #$index", activeLocalIds.size > 1)
                    assertTrue("Invalid actionIndex=$actionIndex for count=${event.pointerCount}", actionIndex in 0 until event.pointerCount)
                    val liftedId = ids[actionIndex]
                    assertTrue("Lifted ID $liftedId not active at #$index", liftedId in activeLocalIds)
                    assertEquals(activeLocalIds, ids.toSet())
                    activeLocalIds.remove(liftedId)
                }
                MotionEvent.ACTION_UP -> {
                    assertEquals("ACTION_UP expected 1 active pointer at #$index, was $activeLocalIds", 1, activeLocalIds.size)
                    assertEquals(1, event.pointerCount)
                    assertTrue(ids[0] in activeLocalIds)
                    activeLocalIds.clear()
                }
                MotionEvent.ACTION_CANCEL -> {
                    assertEquals(activeLocalIds, ids.toSet())
                    activeLocalIds.clear()
                }
                MotionEvent.ACTION_BUTTON_PRESS,
                MotionEvent.ACTION_BUTTON_RELEASE -> {
                    assertEquals(InputDevice.SOURCE_MOUSE, event.source)
                    assertEquals(activeLocalIds, ids.toSet())
                }
                else -> throw AssertionError("Unexpected MotionEvent action $masked at #$index")
            }
        }
    }

    @Test
    fun noPointersDownDoesNotMutateOrCleanActivePointers() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)

        assertTrue(input.noPointersDown())
        input.injectTouch(MotionEvent.ACTION_DOWN, 1, 1.0f, 10f, 20f)
        assertFalse(input.noPointersDown())
        input.injectTouch(MotionEvent.ACTION_MOVE, 1, 0.0f, 15f, 25f)
        assertFalse(input.noPointersDown())
        input.injectTouch(MotionEvent.ACTION_UP, 1, 0.0f, 15f, 25f)
        assertTrue(input.noPointersDown())

        assertEquals(
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP),
            events.map { it.action }
        )
        assertValidMotionStream(events)
    }

    @Test
    fun orphanUpAndMoveAreDroppedWhileDuplicateDownBecomesMove() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)

        // Orphan UP and MOVE before DOWN must be silently dropped
        input.injectTouch(MotionEvent.ACTION_UP, 5, 0f, 10f, 10f)
        input.injectTouch(MotionEvent.ACTION_MOVE, 5, 0f, 20f, 20f)
        assertTrue(events.isEmpty())

        // Duplicate DOWN converts to MOVE rather than emitting a second DOWN
        input.injectTouch(MotionEvent.ACTION_DOWN, 5, 1f, 30f, 40f)
        input.injectTouch(MotionEvent.ACTION_DOWN, 5, 1f, 35f, 45f)
        input.injectTouch(MotionEvent.ACTION_UP, 5, 0f, 35f, 45f)

        // Orphan mouse release is also dropped
        input.injectMouseClick(MouseEventHandler.pointerId.toLong(), 1f, 2f, pressed = false, MotionEvent.BUTTON_SECONDARY)

        assertEquals(
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP),
            events.map { it.action }
        )
        assertValidMotionStream(events)
    }

    @Test
    fun perPointerToolTypeIsPreservedWhenEarlierPointerLifts() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)

        input.injectTouch(MotionEvent.ACTION_DOWN, 1, 1f, 10f, 10f)
        input.injectMouseClick(MouseEventHandler.pointerId.toLong(), 50f, 60f, pressed = true, MotionEvent.BUTTON_SECONDARY)
        input.injectTouch(MotionEvent.ACTION_UP, 1, 0f, 10f, 10f)
        input.injectMouseClick(MouseEventHandler.pointerId.toLong(), 55f, 65f, pressed = false, MotionEvent.BUTTON_SECONDARY)

        assertValidMotionStream(events)
        val mouseReleaseEvent = events.last()
        assertEquals(MotionEvent.ACTION_UP, mouseReleaseEvent.action)
        assertEquals(MotionEvent.TOOL_TYPE_MOUSE, mouseReleaseEvent.pointers.single().toolType)
        assertEquals(InputDevice.SOURCE_MOUSE, mouseReleaseEvent.source)
    }

    @Test
    fun cancelTouchesClearsPressedMouseButtons() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)
        val mousePid = MouseEventHandler.pointerId.toLong()

        input.injectMouseClick(mousePid, 50f, 60f, pressed = true, MotionEvent.BUTTON_SECONDARY)
        input.injectMouseClick(mousePid, 50f, 60f, pressed = true, MotionEvent.BUTTON_TERTIARY)
        input.cancelTouches()
        assertTrue(input.noPointersDown())

        val afterCancelIndex = events.size
        input.injectMouseClick(mousePid, 70f, 80f, pressed = true, MotionEvent.BUTTON_SECONDARY)
        input.injectMouseClick(mousePid, 70f, 80f, pressed = false, MotionEvent.BUTTON_SECONDARY)

        val afterCancel = events.subList(afterCancelIndex, events.size)
        assertEquals(
            listOf(
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_BUTTON_PRESS,
                MotionEvent.ACTION_BUTTON_RELEASE,
                MotionEvent.ACTION_UP,
            ),
            afterCancel.map { it.action }
        )
        assertEquals(MotionEvent.BUTTON_SECONDARY, afterCancel[0].buttonState)
        assertNull(afterCancel[0].actionButton)
        assertEquals(MotionEvent.BUTTON_SECONDARY, afterCancel[1].buttonState)
        assertEquals(MotionEvent.BUTTON_SECONDARY, afterCancel[1].actionButton)
        assertEquals(0, afterCancel[2].buttonState)
        assertEquals(MotionEvent.BUTTON_SECONDARY, afterCancel[2].actionButton)
        assertEquals(0, afterCancel[3].buttonState)
        assertNull(afterCancel[3].actionButton)
        assertTrue(input.noPointersDown())
        assertValidMotionStream(events)
    }

    @Test
    fun partialMouseButtonReleasePreservesActionButtonAndKeepsPointerOpen() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)
        val mousePid = MouseEventHandler.pointerId.toLong()

        // Step 1: Press right button
        input.injectMouseClick(mousePid, 50f, 60f, pressed = true, MotionEvent.BUTTON_SECONDARY)
        assertEquals(2, events.size)
        assertEquals(MotionEvent.ACTION_DOWN, events[0].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, events[0].buttonState)
        assertNull(events[0].actionButton)
        assertEquals(MotionEvent.ACTION_BUTTON_PRESS, events[1].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, events[1].buttonState)
        assertEquals(MotionEvent.BUTTON_SECONDARY, events[1].actionButton)

        // Step 2: Press middle button while right is held
        val step2Start = events.size
        input.injectMouseClick(mousePid, 50f, 60f, pressed = true, MotionEvent.BUTTON_TERTIARY)
        val step2Events = events.subList(step2Start, events.size)
        assertEquals(1, step2Events.size)
        assertEquals(MotionEvent.ACTION_BUTTON_PRESS, step2Events[0].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY, step2Events[0].buttonState)
        assertEquals(MotionEvent.BUTTON_TERTIARY, step2Events[0].actionButton)

        // Step 3: Release right button while middle remains held (partial release)
        val step3Start = events.size
        input.injectMouseClick(mousePid, 50f, 60f, pressed = false, MotionEvent.BUTTON_SECONDARY)
        val step3Events = events.subList(step3Start, events.size)
        assertEquals(1, step3Events.size)
        assertEquals(MotionEvent.ACTION_BUTTON_RELEASE, step3Events[0].action)
        assertEquals(MotionEvent.BUTTON_SECONDARY, step3Events[0].actionButton)
        assertEquals(MotionEvent.BUTTON_TERTIARY, step3Events[0].buttonState)
        assertFalse(input.noPointersDown())

        // Step 4: Release middle button (final release)
        val step4Start = events.size
        input.injectMouseClick(mousePid, 50f, 60f, pressed = false, MotionEvent.BUTTON_TERTIARY)
        val step4Events = events.subList(step4Start, events.size)
        assertEquals(
            listOf(MotionEvent.ACTION_BUTTON_RELEASE, MotionEvent.ACTION_UP),
            step4Events.map { it.action }
        )
        assertEquals(MotionEvent.BUTTON_TERTIARY, step4Events[0].actionButton)
        assertEquals(0, step4Events[0].buttonState)
        assertEquals(0, step4Events[1].buttonState)
        assertNull(step4Events[1].actionButton)
        assertTrue(input.noPointersDown())

        assertValidMotionStream(events)
    }

    @Test
    fun scrollUsesIsolatedBuffersAndDoesNotMutateTouchState() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)

        input.injectTouch(MotionEvent.ACTION_DOWN, 0, 1f, 123f, 456f)
        input.dispatchScrollForTest(999f, 888f, 3f)
        input.onScrollEvent(999f, 888f, 3f)
        input.cancelScroll()
        input.injectTouch(MotionEvent.ACTION_UP, 0, 0f, 124f, 457f)

        val scrollEvents = events.filter { it.action == MotionEvent.ACTION_SCROLL }
        assertTrue("Expected at least one scroll event", scrollEvents.isNotEmpty())
        assertTrue(events.any { it.action == MotionEvent.ACTION_UP && it.pointers[0].x == 124f && it.pointers[0].toolType == MotionEvent.TOOL_TYPE_FINGER })
        assertValidMotionStream(events)
    }

    @Test
    fun concurrentMultiThreadedTouchMouseHoverAndScrollMaintainValidMotionEventStream() {
        val events = mutableListOf<DispatchedEvent>()
        val input = createTestInput(events)

        val threadCount = 8
        val pool = Executors.newFixedThreadPool(threadCount)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threadCount)
        val failure = AtomicReference<Throwable?>(null)

        // 5 keyboard pointer worker threads
        repeat(5) { pid ->
            pool.execute {
                try {
                    start.await()
                    for (step in 0 until 400) {
                        val action = when (step % 4) {
                            0 -> MotionEvent.ACTION_DOWN
                            1, 2 -> MotionEvent.ACTION_MOVE
                            else -> MotionEvent.ACTION_UP
                        }
                        input.injectTouch(action, pid, if (action == MotionEvent.ACTION_DOWN) 1f else 0f, step.toFloat(), pid.toFloat())
                    }
                    input.injectTouch(MotionEvent.ACTION_UP, pid, 0f, 0f, 0f)
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }
        }

        // Mouse aim + hover + right-click thread
        pool.execute {
            try {
                start.await()
                val aimPid = MouseEventHandler.pointerId + 1
                for (step in 0 until 350) {
                    when (step % 5) {
                        0 -> input.injectTouch(MotionEvent.ACTION_DOWN, aimPid, 1f, 300f, 300f)
                        1 -> input.injectTouch(MotionEvent.ACTION_MOVE, aimPid, 0f, 310f + step, 300f)
                        2 -> input.injectHoverIfIdle(MouseEventHandler.pointerId, 10f, 20f)
                        3 -> input.injectMouseClick(MouseEventHandler.pointerId.toLong(), 50f, 50f, step % 2 == 0, MotionEvent.BUTTON_SECONDARY)
                        else -> input.injectTouch(MotionEvent.ACTION_UP, aimPid, 0f, 320f, 300f)
                    }
                    input.noPointersDown()
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                done.countDown()
            }
        }

        // Scroll thread
        pool.execute {
            try {
                start.await()
                for (step in 0 until 100) {
                    input.dispatchScrollForTest(200f, 200f, if (step % 2 == 0) 0.5f else -0.5f)
                    input.onScrollEvent(200f, 200f, if (step % 2 == 0) 0.5f else -0.5f)
                    if (step % 25 == 0) input.cancelScroll()
                    Thread.sleep(1)
                }
                input.cancelScroll()
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                done.countDown()
            }
        }

        // Periodic cancel / state probe thread
        pool.execute {
            try {
                start.await()
                for (step in 0 until 200) {
                    input.noPointersDown()
                    if (step % 50 == 49) input.cancelTouches()
                    Thread.sleep(1)
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                done.countDown()
            }
        }

        start.countDown()
        try {
            assertTrue(done.await(20, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
            input.cancelScroll()
            input.cancelTouches()
        }
        assertTrue(input.noPointersDown())
        failure.get()?.let { throw AssertionError("Unexpected concurrency error", it) }

        val snapshot = synchronized(events) { events.toList() }
        assertTrue("Expected dispatched events", snapshot.isNotEmpty())
        assertValidMotionStream(snapshot)
    }
}
