package com.dha.axisforge.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MacroEngineTest {

    private class RecordingCallbacks(
        private val onTap: (Long, List<Pair<Float, Float>>, Long) -> Unit = { _, _, _ -> },
        private val onMouse: (String, Long) -> Unit = { _, _ -> }
    ) : MacroEngine.Callbacks {
        val taps = CopyOnWriteArrayList<Long>()
        val mouseActions = CopyOnWriteArrayList<String>()
        val keyDowns = CopyOnWriteArrayList<String>()
        val keyUps = CopyOnWriteArrayList<String>()
        val switches = CopyOnWriteArrayList<Int>()

        override fun tapPoints(runId: Long, points: List<Pair<Float, Float>>, durationMs: Long) {
            taps.add(runId)
            onTap(runId, points, durationMs)
        }

        override fun swipePoints(runId: Long, points: List<Pair<Float, Float>>, durationMs: Long) = Unit
        override fun keyDown(key: String) {
            keyDowns.add(key)
        }

        override fun keyUp(key: String) {
            keyUps.add(key)
        }

        override fun mouseAction(action: String, delayMs: Long) {
            mouseActions.add(action)
            onMouse(action, delayMs)
        }

        override fun switchMapping(targetSlot: Int) {
            switches.add(targetSlot)
        }
    }

    @Test
    fun holdLoop_doesNotOverlapDuringTrailingSleep() {
        val concurrent = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val firstTapLatch = CountDownLatch(1)
        val callbacks = RecordingCallbacks(onTap = { _, _, _ ->
            val now = concurrent.incrementAndGet()
            maxConcurrent.accumulateAndGet(now, ::maxOf)
            firstTapLatch.countDown()
            Thread.sleep(25)
            concurrent.decrementAndGet()
        })
        val engine = MacroEngine(callbacks)
        val script = """
            loop 0
              tap 100 100 10
              sleep 120
            endloop
        """.trimIndent()

        engine.onMacroKeyDown("KEY_Q", script)
        assertTrue(firstTapLatch.await(2, TimeUnit.SECONDS))
        // Repeated key down while sleeping must NOT start a second overlapping run
        engine.onMacroKeyDown("KEY_Q", script)
        engine.onMacroKeyUp("KEY_Q", script)
        Thread.sleep(200)
        engine.stopAll()

        assertEquals(1, maxConcurrent.get())
        assertEquals(1, callbacks.taps.toSet().size)
    }

    @Test
    fun holdLoop_retriggerDuringSleepContinuesSameRun() {
        val twoTapsLatch = CountDownLatch(2)
        val callbacks = RecordingCallbacks(onTap = { _, _, _ ->
            twoTapsLatch.countDown()
        })
        val engine = MacroEngine(callbacks)
        val script = """
            loop 0
              tap 50 50 10
              sleep 100
            endloop
        """.trimIndent()

        engine.onMacroKeyDown("KEY_E", script)
        Thread.sleep(30)
        engine.onMacroKeyUp("KEY_E", script)
        // Retrigger while still inside the 100ms sleep cooldown
        Thread.sleep(20)
        engine.onMacroKeyDown("KEY_E", script)

        assertTrue("Expected hold loop to continue after retrigger", twoTapsLatch.await(2, TimeUnit.SECONDS))
        engine.onMacroKeyUp("KEY_E", script)
        engine.stopAll()
        assertEquals("Both iterations should belong to the same runId", 1, callbacks.taps.toSet().size)
    }

    @Test
    fun onRelease_executesAfterKeyUp() {
        val releaseLatch = CountDownLatch(1)
        val callbacks = RecordingCallbacks(onMouse = { action, _ ->
            if (action == "on") releaseLatch.countDown()
        })
        val engine = MacroEngine(callbacks)
        val script = """
            mouse off
            onrelease
            mouse on
        """.trimIndent()

        engine.onMacroKeyDown("KEY_LEFTCTRL", script)
        Thread.sleep(50)
        assertTrue(callbacks.mouseActions.contains("off"))
        engine.onMacroKeyUp("KEY_LEFTCTRL", script)
        assertTrue(releaseLatch.await(2, TimeUnit.SECONDS))
        assertEquals(listOf("off", "on"), callbacks.mouseActions.toList())
        engine.stopAll()
    }

    @Test
    fun stopAll_cancelsActiveFiniteLoop() {
        val tapCount = AtomicInteger(0)
        val callbacks = RecordingCallbacks(onTap = { _, _, _ ->
            tapCount.incrementAndGet()
        })
        val engine = MacroEngine(callbacks)
        val script = """
            loop 50
              tap 10 10 10
              sleep 40
            endloop
        """.trimIndent()

        engine.onMacroKeyDown("KEY_R", script)
        Thread.sleep(60)
        engine.stopAll()
        val afterStop = tapCount.get()
        Thread.sleep(150)
        assertTrue("Loop should stop shortly after stopAll()", tapCount.get() <= afterStop + 1)
    }

    @Test
    fun stopAll_releasesHeldKeyDownFromCancelledMacro() {
        val keyDownLatch = CountDownLatch(1)
        val keyUpLatch = CountDownLatch(1)
        val callbacks = object : MacroEngine.Callbacks {
            override fun tapPoints(runId: Long, points: List<Pair<Float, Float>>, durationMs: Long) = Unit
            override fun swipePoints(runId: Long, points: List<Pair<Float, Float>>, durationMs: Long) = Unit
            override fun keyDown(key: String) {
                if (key == "KEY_A") keyDownLatch.countDown()
            }
            override fun keyUp(key: String) {
                if (key == "KEY_A") keyUpLatch.countDown()
            }
            override fun mouseAction(action: String, delayMs: Long) = Unit
            override fun switchMapping(targetSlot: Int) = Unit
        }
        val engine = MacroEngine(callbacks)
        val script = """
            keydown KEY_A
            sleep 500
            keyup KEY_A
        """.trimIndent()

        engine.onMacroKeyDown("KEY_F", script)
        assertTrue("Expected keydown KEY_A", keyDownLatch.await(2, TimeUnit.SECONDS))
        engine.stopAll()
        assertTrue("Expected keyup KEY_A after stopAll()", keyUpLatch.await(2, TimeUnit.SECONDS))
    }
}
