package fish.nerdswhofish.coop.child.ui

import fish.nerdswhofish.coop.child.data.Video

internal data class ShortOccurrence(val offset: Int, val video: Video)

internal data class ShortsQueue(
    val entries: List<ShortOccurrence> = emptyList(),
    val nextOffset: Int = 0,
    val exhausted: Boolean = false,
    private val unavailable: Set<String> = emptySet(),
) {
    fun append(page: List<Video>): ShortsQueue = copy(
        entries = entries + page.mapIndexedNotNull { index, video ->
            if (video.id in unavailable) null else ShortOccurrence(nextOffset + index, video)
        },
        nextOffset = nextOffset + page.size,
        exhausted = page.isEmpty(),
    )

    fun remove(videoId: String): ShortsQueue = copy(
        entries = entries.filterNot { it.video.id == videoId },
        unavailable = unavailable + videoId,
    )

    fun nextPageAfter(offset: Int): Int = entries.indexOfFirst { it.offset > offset }.coerceAtLeast(0)
}
