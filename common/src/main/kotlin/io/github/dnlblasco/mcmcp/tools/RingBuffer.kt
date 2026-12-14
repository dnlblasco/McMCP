package io.github.dnlblasco.mcmcp.tools

/** Thread-safe buffer of the most recent items, addressable by an ever increasing cursor. */
class RingBuffer<T : Any>(private val capacity: Int) {
    class Page<T>(val items: List<T>, val cursor: Long)

    private val items = ArrayDeque<T>()
    private var total = 0L

    @Synchronized
    fun add(item: T) {
        if (items.size == capacity) items.removeFirst()
        items.addLast(item)
        total++
    }

    /**
     * Without [since], returns the newest [limit] matching items. With [since], returns the oldest [limit]
     * matching items added after that cursor, so that a caller can page forward without gaps.
     */
    fun read(limit: Int, since: Long? = null, matches: (T) -> Boolean = { true }): Page<T> {
        val (snapshot, end) = synchronized(this) { items.toList() to total }
        val first = end - snapshot.size
        if (since == null) return Page(snapshot.filter(matches).takeLast(limit), end)

        val result = mutableListOf<T>()
        var index = (since.coerceIn(first, end) - first).toInt()
        while (index < snapshot.size && result.size < limit) {
            val item = snapshot[index++]
            if (matches(item)) result += item
        }
        return Page(result, first + index)
    }
}
