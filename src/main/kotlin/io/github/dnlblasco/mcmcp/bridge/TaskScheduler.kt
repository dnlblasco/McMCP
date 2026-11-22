package io.github.dnlblasco.mcmcp.bridge

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.util.concurrent.CompletableFuture

/** Work that spans several game ticks. All methods run on the client thread. */
interface TickTask<T : Any> {
    /** Advances the task by one tick. Returns the result once finished, or null to keep running. */
    fun tick(): T?

    /** Called exactly once when the task stops, whether it finished, failed or was cancelled. */
    fun cleanup() {}
}

/** Runs at most one [TickTask] at a time. Only to be used from the client thread. */
class TaskScheduler {
    private class Running<T : Any>(val task: TickTask<T>, val future: CompletableFuture<T>) {
        fun step(): Boolean {
            val result = task.tick() ?: return false
            task.cleanup()
            future.complete(result)
            return true
        }

        fun fail(error: Throwable) {
            try {
                task.cleanup()
            } finally {
                future.completeExceptionally(error)
            }
        }
    }

    private var running: Running<*>? = null

    fun <T : Any> start(task: TickTask<T>): CompletableFuture<T> {
        if (running != null) throw ToolException("Another action is still running. Wait for it or call release_all.")
        val future = CompletableFuture<T>()
        running = Running(task, future)
        return future
    }

    fun tick() {
        val current = running ?: return
        try {
            if (current.step() && running === current) running = null
        } catch (e: Throwable) {
            running = null
            current.fail(e)
        }
    }

    /** Stops the running task, if any. Returns whether there was one. */
    fun cancel(reason: String): Boolean {
        val current = running ?: return false
        running = null
        current.fail(ToolException(reason))
        return true
    }
}
