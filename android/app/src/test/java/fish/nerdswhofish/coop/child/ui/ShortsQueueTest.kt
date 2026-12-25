package fish.nerdswhofish.coop.child.ui

import fish.nerdswhofish.coop.child.data.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsQueueTest {
    private val first = Video(id = "first", channelId = "channel", title = "First", isShort = true)
    private val blocked = Video(id = "blocked", channelId = "channel", title = "Blocked", isShort = true)
    private val last = Video(id = "last", channelId = "channel", title = "Last", isShort = true)

    @Test
    fun `wrapped pages preserve distinct occurrences of the same video`() {
        val queue = ShortsQueue().append(listOf(first, last)).append(listOf(first, last))

        assertEquals(listOf(first, last, first, last), queue.entries.map { it.video })
        assertEquals(listOf(0, 1, 2, 3), queue.entries.map { it.offset })
        assertEquals(4, queue.nextOffset)
        assertFalse(queue.exhausted)
    }

    @Test
    fun `block removes repeated occurrences and advances to the next available short`() {
        val queue = ShortsQueue()
            .append(listOf(first, blocked, blocked, last))
            .remove(blocked.id)
            .append(listOf(blocked, first))

        assertEquals(listOf(first, last, first), queue.entries.map { it.video })
        assertEquals(listOf(0, 3, 5), queue.entries.map { it.offset })
        assertEquals(1, queue.nextPageAfter(1))
        assertEquals(0, queue.nextPageAfter(5))
        assertEquals(6, queue.nextOffset)
    }

    @Test
    fun `a removed final short leaves the server offset intact until the empty response`() {
        val open = ShortsQueue().append(listOf(blocked)).remove(blocked.id)
        val empty = open.append(emptyList())

        assertEquals(emptyList<ShortOccurrence>(), open.entries)
        assertFalse(open.exhausted)
        assertEquals(0, open.nextPageAfter(0))
        assertEquals(1, empty.nextOffset)
        assertTrue(empty.exhausted)
    }
}
