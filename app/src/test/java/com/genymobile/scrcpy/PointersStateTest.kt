package com.genymobile.scrcpy

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PointersStateTest {

    @Test
    fun addUpdateAndCleanupReusesLowestLocalId() {
        val state = PointersState()
        val props = Array<MotionEvent.PointerProperties?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerProperties()
        }
        val coords = Array<MotionEvent.PointerCoords?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerCoords()
        }

        val firstIdx = state.getPointerIndex(100L)
        state[firstIdx].apply {
            point = Point(10f, 20f)
            pressure = 1f
            isUp = false
        }
        val secondIdx = state.getPointerIndex(200L)
        state[secondIdx].apply {
            point = Point(30f, 40f)
            pressure = 1f
            isUp = false
        }
        assertEquals(0, firstIdx)
        assertEquals(1, secondIdx)
        assertEquals(0, state[firstIdx].localId)
        assertEquals(1, state[secondIdx].localId)

        // Release first pointer and flush via update()
        state[firstIdx].isUp = true
        assertEquals(2, state.update(props, coords))
        assertEquals(0, state.findPointerIndex(200L))
        assertEquals(-1, state.findPointerIndex(100L))

        // Next allocated pointer should reuse localId = 0
        val thirdIdx = state.getPointerIndex(300L)
        assertEquals(1, thirdIdx)
        assertEquals(0, state[thirdIdx].localId)
    }

    @Test
    fun findPointerIndexDoesNotAllocateNewPointer() {
        val state = PointersState()
        assertEquals(-1, state.findPointerIndex(42L))
        assertFalse(state.hasActivePointers())
        assertEquals(0, state.getPointerIndex(42L))
    }

    @Test
    fun hasActivePointersReflectsDownAndUpStateWithoutMutating() {
        val state = PointersState()
        val props = Array<MotionEvent.PointerProperties?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerProperties()
        }
        val coords = Array<MotionEvent.PointerCoords?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerCoords()
        }

        assertFalse(state.hasActivePointers())

        val idx = state.getPointerIndex(1L)
        state[idx].apply {
            point = Point(1f, 2f)
            pressure = 1f
            isUp = false
        }
        assertTrue(state.hasActivePointers())

        state[idx].isUp = true
        assertFalse(state.hasActivePointers())
        // hasActivePointers must not have removed the pending UP pointer before update() runs
        assertEquals(0, state.findPointerIndex(1L))
        assertEquals(1, state.update(props, coords))
        assertEquals(-1, state.findPointerIndex(1L))
    }

    @Test
    fun updatePreservesPerPointerToolTypeAcrossIndexShifts() {
        val state = PointersState()
        val props = Array<MotionEvent.PointerProperties?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerProperties()
        }
        val coords = Array<MotionEvent.PointerCoords?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerCoords()
        }

        val fingerIdx = state.getPointerIndex(1L)
        state[fingerIdx].apply {
            point = Point(10f, 10f)
            pressure = 1f
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val mouseIdx = state.getPointerIndex(36L)
        state[mouseIdx].apply {
            point = Point(50f, 50f)
            pressure = 1f
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }

        assertEquals(2, state.update(props, coords))
        assertEquals(MotionEvent.TOOL_TYPE_FINGER, props[0]!!.toolType)
        assertEquals(MotionEvent.TOOL_TYPE_MOUSE, props[1]!!.toolType)

        // Finger lifts; mouse shifts to index 0 and must keep TOOL_TYPE_MOUSE
        state[state.findPointerIndex(1L)].isUp = true
        assertEquals(2, state.update(props, coords))
        assertEquals(1, state.update(props, coords))
        assertEquals(MotionEvent.TOOL_TYPE_MOUSE, props[0]!!.toolType)
    }

    @Test
    fun concurrentAccessDoesNotThrowOrCorruptState() {
        val state = PointersState()
        val writeLock = Any()
        val props = Array<MotionEvent.PointerProperties?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerProperties()
        }
        val coords = Array<MotionEvent.PointerCoords?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerCoords()
        }
        val threads = 6
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val failure = AtomicReference<Throwable?>(null)

        repeat(threads) { threadId ->
            pool.execute {
                try {
                    start.await()
                    val pointerId = (threadId % 5).toLong()
                    for (iter in 0 until 500) {
                        synchronized(writeLock) {
                            val idx = state.getPointerIndex(pointerId)
                            if (idx != -1) {
                                val p = state[idx]
                                p.point = Point(iter.toFloat(), threadId.toFloat())
                                p.pressure = 1f
                                p.isUp = iter % 3 == 0
                            }
                            if (iter % 2 == 0) {
                                state.update(props, coords)
                            }
                        }
                        state.findPointerIndex(pointerId)
                        state.hasActivePointers()
                        if (iter % 50 == 0) {
                            synchronized(writeLock) {
                                state.update(props, coords)
                            }
                        }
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
            pool.shutdownNow()
        }
        failure.get()?.let { throw AssertionError("Unexpected concurrency failure", it) }
    }
}
