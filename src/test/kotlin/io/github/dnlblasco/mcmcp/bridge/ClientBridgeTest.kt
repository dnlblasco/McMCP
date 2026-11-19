package io.github.dnlblasco.mcmcp.bridge

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.time.Duration
import java.util.concurrent.Executor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ClientBridgeTest {
    @Test
    fun `returns the result of the block`() {
        assertEquals(42, ClientBridge(Executor { Thread(it).start() }).call { 42 })
    }

    @Test
    fun `rethrows the original exception`() {
        val bridge = ClientBridge(Executor { it.run() })
        val error = assertThrows(ToolException::class.java) { bridge.call { throw ToolException("boom") } }
        assertEquals("boom", error.message)
    }

    @Test
    fun `a timed out block never runs`() {
        val queued = mutableListOf<Runnable>()
        val bridge = ClientBridge(Executor { queued += it }, Duration.ofMillis(50))
        var ran = false
        assertThrows(ToolException::class.java) { bridge.call { ran = true } }
        queued.forEach { it.run() }
        assertFalse(ran)
    }
}
