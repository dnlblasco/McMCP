package io.github.dnlblasco.mcmcp.bridge

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class ClientTimeoutException(message: String) : ToolException(message)

/** Runs work on the client thread on behalf of other threads. */
class ClientBridge(
    private val clientThread: Executor,
    private val timeout: Duration = Duration.ofSeconds(5),
) {
    /**
     * Runs [block] on [clientThread] and waits for its result. Must not be called from the client thread.
     * If the wait times out before [block] has started, [block] will not run at all.
     */
    fun <T> call(block: () -> T): T = callAsync { CompletableFuture.completedFuture(block()) }

    /** Like [call], for work that is started on [clientThread] and finishes later. */
    fun <T> callAsync(timeout: Duration = this.timeout, block: () -> CompletableFuture<T>): T {
        val future = CompletableFuture<T>()
        clientThread.execute {
            if (future.isDone) return@execute
            try {
                block().whenComplete { value, error ->
                    if (error == null) future.complete(value) else future.completeExceptionally(error)
                }
            } catch (e: Throwable) {
                future.completeExceptionally(e)
            }
        }
        return try {
            future.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(false)
            throw ClientTimeoutException("The game did not respond within ${timeout.toMillis()} ms. It may be loading or frozen, try again.")
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }
}
