package io.github.dnlblasco.mcmcp.bridge

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.util.concurrent.ExecutionException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TaskSchedulerTest {
    private val scheduler = TaskScheduler()

    private class Countdown(var ticks: Int, val failure: Exception? = null) : TickTask<String> {
        var cleanups = 0
        override fun tick(): String? {
            if (--ticks > 0) return null
            failure?.let { throw it }
            return "done"
        }

        override fun cleanup() {
            cleanups++
        }
    }

    @Test
    fun `completes after the required ticks and cleans up once`() {
        val task = Countdown(3)
        val future = scheduler.start(task)
        repeat(2) { scheduler.tick() }
        assertFalse(future.isDone)
        scheduler.tick()
        assertEquals("done", future.get())
        scheduler.tick()
        assertEquals(1, task.cleanups)
    }

    @Test
    fun `rejects a second task while one is running`() {
        scheduler.start(Countdown(3))
        assertThrows(ToolException::class.java) { scheduler.start(Countdown(1)) }
    }

    @Test
    fun `cancelling fails the future, cleans up and frees the slot`() {
        val task = Countdown(3)
        val future = scheduler.start(task)
        assertTrue(scheduler.cancel("stopped"))
        val error = assertThrows(ExecutionException::class.java) { future.get() }
        assertEquals("stopped", error.cause?.message)
        assertEquals(1, task.cleanups)
        scheduler.start(Countdown(1))
    }

    @Test
    fun `a throwing task fails its future and frees the slot`() {
        val task = Countdown(1, IllegalStateException("boom"))
        val future = scheduler.start(task)
        scheduler.tick()
        assertTrue(future.isCompletedExceptionally)
        assertEquals(1, task.cleanups)
        assertFalse(scheduler.cancel("nothing to cancel"))
    }
}
