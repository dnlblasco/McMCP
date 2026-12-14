package io.github.dnlblasco.mcmcp.tools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RingBufferTest {
    private fun buffer(count: Int, capacity: Int = 5) = RingBuffer<Int>(capacity).apply { (1..count).forEach(::add) }

    @Test
    fun `without a cursor returns the newest items`() {
        val page = buffer(4).read(2)
        assertEquals(listOf(3, 4), page.items)
        assertEquals(4, page.cursor)
    }

    @Test
    fun `with a cursor pages forward without gaps`() {
        val buffer = buffer(5)
        val first = buffer.read(2, since = 1)
        assertEquals(listOf(2, 3), first.items)
        assertEquals(listOf(4, 5), buffer.read(2, since = first.cursor).items)
    }

    @Test
    fun `a cursor older than the buffer starts at the oldest kept item`() {
        assertEquals(listOf(4, 5, 6), buffer(8).read(3, since = 0).items)
    }

    @Test
    fun `filtered out items still advance the cursor`() {
        val page = buffer(5).read(10, since = 0) { it == 2 }
        assertEquals(listOf(2), page.items)
        assertEquals(5, page.cursor)
    }
}
