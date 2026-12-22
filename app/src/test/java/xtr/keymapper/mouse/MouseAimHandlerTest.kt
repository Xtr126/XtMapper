package xtr.keymapper.mouse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.InputEventCodes.REL_X
import xtr.keymapper.InputEventCodes.REL_Y
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.element.MouseAimConfig
import xtr.keymapper.server.IInputInterface
import xtr.keymapper.server.InputService
import xtr.keymapper.server.event.KeyEventHandler
import xtr.keymapper.server.event.MouseEventHandler
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class MouseAimHandlerTest {

    private data class InjectedTouch(val x: Float, val y: Float, val action: Int, val pointerId: Int)

    private class FakeInputInterface(
        override val keymapConfig: KeymapConfig = KeymapConfig(null).apply { swipeDelayMs = 10 },
        private val onInjectEvent: ((x: Float, y: Float, action: Int, pointerId: Int) -> Boolean)? = null,
    ) : IInputInterface {
        val injected = CopyOnWriteArrayList<InjectedTouch>()

        override val keymapProfile: KeymapProfile = KeymapProfile()
        override val callback: IRemoteServiceCallback = IRemoteServiceCallback.Default()
        override val keyEventHandler: KeyEventHandler = KeyEventHandler(this)
        override val mouseEventHandler: MouseEventHandler = MouseEventHandler(this)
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

    @Test
    fun boundsHitLiftsPointerSuppressesMovesDuringResetAndReengagesAtCenter() {
        val pending = mutableListOf<Runnable>()
        val config = MouseAimConfig(500f, 500f, 100f, 100f, 50f, 50f, true, 1f, 1f, false)
        val handler = MouseAimHandler(
            config = config,
            scheduleDelayed = { _, action -> pending.add(action) },
            cancelScheduled = { pending.clear() },
        )
        val fakeInput = FakeInputInterface()
        handler.setInterface(fakeInput)
        handler.setDimensions(1000, 1000)

        handler.resetPointer()
        assertEquals(listOf(InputService.UP), fakeInput.injected.map { it.action })
        assertEquals(1, pending.size)

        // Moves during reset gap must be suppressed so MOVE doesn't fire before DOWN
        handler.handleEvent(REL_X, 20) { _, _ -> }
        handler.handleEvent(REL_Y, 15) { _, _ -> }
        assertEquals(listOf(InputService.UP), fakeInput.injected.map { it.action })

        // Complete initial DOWN
        pending.removeAt(0).run()
        assertEquals(listOf(InputService.UP, InputService.DOWN), fakeInput.injected.map { it.action })

        // Move inside bounds emits MOVE
        handler.handleEvent(REL_X, 10) { _, _ -> }
        assertEquals(
            listOf(InputService.UP, InputService.DOWN, InputService.MOVE),
            fakeInput.injected.map { it.action }
        )

        // Exceed bounds (width = 50 -> right edge 550); triggers UP without a trailing MOVE
        handler.handleEvent(REL_X, 60) { _, _ -> }
        assertEquals(
            listOf(InputService.UP, InputService.DOWN, InputService.MOVE, InputService.UP),
            fakeInput.injected.map { it.action }
        )
        assertEquals(1, pending.size)

        // While resetting, further moves are ignored until delayed DOWN executes
        handler.handleEvent(REL_X, 5) { _, _ -> }
        assertEquals(4, fakeInput.injected.size)

        pending.removeAt(0).run()
        val last = fakeInput.injected.last()
        assertEquals(InputService.DOWN, last.action)
        assertEquals(500f, last.x)
        assertEquals(500f, last.y)
    }

    @Test
    fun stopAndCancelPendingResetInvalidateDelayedResetAction() {
        val scheduled = mutableListOf<Runnable>()
        var cancelCount = 0
        val config = MouseAimConfig(500f, 500f, 100f, 100f, 50f, 50f, true, 1f, 1f, false)
        val handler = MouseAimHandler(
            config = config,
            scheduleDelayed = { _, action -> scheduled.add(action) },
            cancelScheduled = { cancelCount++ },
        )
        val fakeInput = FakeInputInterface()
        handler.setInterface(fakeInput)
        handler.setDimensions(1000, 1000)

        handler.resetPointer()
        val staleRunnable = scheduled.single()
        val cancelsBeforeStop = cancelCount
        handler.stop()
        assertTrue(cancelCount > cancelsBeforeStop)
        val countAfterStop = fakeInput.injected.size

        // Even if an already-queued runnable fires on Looper after stop(), it must be a no-op
        staleRunnable.run()
        assertEquals(countAfterStop, fakeInput.injected.size)

        // Same check for cancelPendingReset()
        handler.resetPointer()
        val staleRunnable2 = scheduled.last()
        val cancelsBeforeCancel = cancelCount
        handler.cancelPendingReset()
        assertTrue(cancelCount > cancelsBeforeCancel)
        val countAfterCancel = fakeInput.injected.size
        staleRunnable2.run()
        assertEquals(countAfterCancel, fakeInput.injected.size)
    }

    @Test
    fun staleResetCallbackFromEarlierActivationIsIgnoredAfterRestart() {
        val scheduled = mutableListOf<Runnable>()
        val config = MouseAimConfig(500f, 500f, 100f, 100f, 50f, 50f, true, 1f, 1f, false)
        val handler = MouseAimHandler(
            config = config,
            scheduleDelayed = { _, action -> scheduled.add(action) },
            cancelScheduled = {},
        )
        val fakeInput = FakeInputInterface()
        handler.setInterface(fakeInput)
        handler.setDimensions(1000, 1000)

        handler.resetPointer()
        val staleRunnable = scheduled.single()

        handler.stop()

        handler.resetPointer()
        val currentRunnable = scheduled.last()
        val countBeforeStale = fakeInput.injected.size

        // Even though active == true again, staleRunnable must be rejected by resetGeneration
        staleRunnable.run()
        assertEquals(countBeforeStale, fakeInput.injected.size)

        handler.handleEvent(REL_X, 10) { _, _ -> }
        assertEquals(countBeforeStale, fakeInput.injected.size)

        currentRunnable.run()
        val down = fakeInput.injected.last()
        assertEquals(InputService.DOWN, down.action)
        assertEquals(500f, down.x)
        assertEquals(500f, down.y)

        handler.handleEvent(REL_X, 10) { _, _ -> }
        assertEquals(InputService.MOVE, fakeInput.injected.last().action)
    }

    @Test
    fun rejectedResetDownKeepsMovementSuppressedAndRetriesUntilAdmitted() {
        val scheduled = mutableListOf<Pair<Long, Runnable>>()
        val config = MouseAimConfig(500f, 500f, 100f, 100f, 50f, 50f, true, 1f, 1f, false)
        val handler = MouseAimHandler(
            config = config,
            scheduleDelayed = { delayMs, action -> scheduled.add(delayMs to action) },
            cancelScheduled = {},
        )
        var rejectedFirstDown = false
        val fakeInput = FakeInputInterface(
            onInjectEvent = { _, _, action, _ ->
                if (action == InputService.DOWN && !rejectedFirstDown) {
                    rejectedFirstDown = true
                    false
                } else {
                    true
                }
            }
        )
        handler.setInterface(fakeInput)
        handler.setDimensions(1000, 1000)

        handler.resetPointer()
        val initialRunnable = scheduled.removeAt(0).second
        initialRunnable.run()

        assertEquals(listOf(InputService.UP, InputService.DOWN), fakeInput.injected.map { it.action })
        assertEquals(1, scheduled.size)
        assertEquals(10L, scheduled[0].first)

        // Movement must remain suppressed while retrying the rejected DOWN
        handler.handleEvent(REL_X, 15) { _, _ -> }
        handler.handleEvent(REL_Y, 10) { _, _ -> }
        assertEquals(2, fakeInput.injected.size)

        val retryRunnable = scheduled.removeAt(0).second
        retryRunnable.run()
        assertEquals(InputService.DOWN, fakeInput.injected.last().action)
        assertTrue(scheduled.isEmpty())

        handler.handleEvent(REL_X, 10) { _, _ -> }
        val move = fakeInput.injected.last()
        assertEquals(InputService.MOVE, move.action)
        assertEquals(510f, move.x)
        assertEquals(500f, move.y)
    }

    @Test
    fun concurrentHandleEventResetAndStopDoNotThrowOrInjectMoveWhileResetting() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        val config = MouseAimConfig(500f, 500f, 100f, 100f, 40f, 40f, true, 1f, 1f, false)
        val handler = MouseAimHandler(
            config = config,
            scheduleDelayed = { delayMs, action ->
                executor.schedule(action, delayMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
            },
            cancelScheduled = {},
        )
        val fakeInput = FakeInputInterface(KeymapConfig(null).apply { swipeDelayMs = 2 })
        handler.setInterface(fakeInput)
        handler.setDimensions(1000, 1000)

        val workers = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        val done = CountDownLatch(4)
        val failure = AtomicReference<Throwable?>(null)

        repeat(4) { id ->
            workers.execute {
                try {
                    start.await()
                    for (i in 0 until 200) {
                        when ((i + id) % 4) {
                            0 -> handler.resetPointer()
                            1 -> handler.handleEvent(REL_X, 25) { _, _ -> }
                            2 -> handler.handleEvent(REL_Y, -25) { _, _ -> }
                            else -> if (i % 20 == 0) handler.stop() else handler.handleEvent(REL_X, 5) { _, _ -> }
                        }
                        Thread.sleep(1)
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }
        }

        start.countDown()
        try {
            assertTrue(done.await(15, TimeUnit.SECONDS))
        } finally {
            workers.shutdownNow()
            handler.stop()
            executor.shutdownNow()
            executor.awaitTermination(5, TimeUnit.SECONDS)
        }
        failure.get()?.let { throw AssertionError("Unexpected MouseAimHandler concurrency failure", it) }

        // Verify we never got consecutive DOWN without UP or MOVE right after UP while stopped/resetting
        var isAimDown = false
        for (event in fakeInput.injected) {
            when (event.action) {
                InputService.DOWN -> {
                    assertFalse("Duplicate DOWN injected in MouseAimHandler stream", isAimDown)
                    isAimDown = true
                }
                InputService.MOVE -> {
                    assertTrue("MOVE injected while aim pointer was up", isAimDown)
                }
                InputService.UP -> {
                    isAimDown = false
                }
            }
        }
    }
}
