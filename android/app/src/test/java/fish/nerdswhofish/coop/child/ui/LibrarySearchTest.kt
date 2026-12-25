package fish.nerdswhofish.coop.child.ui

import fish.nerdswhofish.coop.child.data.Channel
import fish.nerdswhofish.coop.child.data.ChannelPage
import fish.nerdswhofish.coop.child.data.ChannelRequest
import fish.nerdswhofish.coop.child.data.ChannelState
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildFailure
import fish.nerdswhofish.coop.child.data.RequestStatus
import fish.nerdswhofish.coop.child.data.SearchChannel
import fish.nerdswhofish.coop.child.data.SearchResults
import fish.nerdswhofish.coop.child.data.Video
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    @Test
    fun `an approval refreshes cached gated results without a new search`() = runTest {
        val visible = Video("visible", "keep", "Visible", isShort = false)
        val approved = Video("approved", "approve", "Approved", isShort = false, locked = true)
        val hidden = Video("hidden", "approve", "Hidden", isShort = false, locked = true)
        val blocked = Video("blocked", "block", "Blocked", isShort = false, locked = true)
        val state = SearchState()
        state.draft = "  video  "
        val searches = mutableListOf<String>()
        state.submit { term ->
            searches += term
            SearchResults(
                listOf(
                    SearchChannel("approve", "Approving channel", ChannelState.REQUESTABLE, pendingRequest = true),
                    SearchChannel("block", "Blocking channel", ChannelState.REQUESTABLE),
                ),
                listOf(visible, approved, hidden, blocked),
            )
        }

        val videoChecks = mutableListOf<String>()
        state.reconcile(
            source = checkNotNull(state.matches),
            channelIds = setOf("approve", "block"),
            loadChannel = {
                if (it == "block") throw ChildApiException(ChildFailure.NOT_FOUND)
                ChannelPage(Channel(it, "Approving channel"), ChannelState.ALLOWED, subscribed = false, videos = emptyList())
            },
            loadVideo = {
                videoChecks += it
                if (it == "hidden") throw ChildApiException(ChildFailure.NOT_FOUND)
                approved.copy(locked = false)
            },
        )

        assertEquals(listOf("video"), searches)
        assertEquals(listOf("approved", "hidden"), videoChecks)
        val display = checkNotNull(state.displayMatches)
        assertEquals(listOf(visible, approved.copy(locked = false)), display.videos)
        assertEquals(
            listOf(SearchChannel("approve", "Approving channel", ChannelState.ALLOWED)),
            display.channels,
        )
    }

    @Test
    fun `an approved channel does not unlock a video whose policy check fails`() = runTest {
        val locked = Video("video", "channel", "Video", isShort = false, locked = true)
        val result = reconcileSearchMatches(
            SearchResults(emptyList(), listOf(locked)),
            setOf("channel"),
            loadChannel = {
                ChannelPage(Channel(it, "Channel"), ChannelState.ALLOWED, subscribed = false, videos = emptyList())
            },
            loadVideo = { throw ChildApiException(ChildFailure.CONNECTION) },
        )
        assertEquals(listOf(locked), result.videos)
    }

    @Test
    fun `asking sends the prompting video and rejects a duplicate ask for the channel`() = runTest {
        val state = SearchState()
        val first = Video("first", "channel", "First", isShort = false, locked = true)
        val second = first.copy(id = "second")
        val request = ChannelRequest(
            "request", "child", Channel("channel", "Channel"), RequestStatus.PENDING, "2026-12-24T00:00:00Z",
        )
        val finish = CompletableDeferred<ChannelRequest>()
        val asks = mutableListOf<Pair<String, String>>()
        val send: suspend (String, String) -> ChannelRequest = { channel, video ->
            asks += channel to video
            finish.await()
        }

        val task = launch(start = CoroutineStart.UNDISPATCHED) {
            assertEquals(request, state.ask(first, pending = false, send)?.getOrThrow())
        }
        assertTrue("channel" in state.asking)
        assertNull(state.ask(second, pending = false, send))
        finish.complete(request)
        task.join()
        assertFalse("channel" in state.asking)
        assertNull(state.ask(second, pending = true, send))
        assertNull(state.ask(second.copy(locked = false), pending = false, send))
        assertEquals(listOf("channel" to "first"), asks)
    }

    @Test
    fun `clearing a search ignores results from an earlier in flight search`() = runTest {
        val state = SearchState()
        state.draft = "old query"
        val finish = CompletableDeferred<SearchResults>()
        val task = launch(start = CoroutineStart.UNDISPATCHED) { state.submit { finish.await() } }
        state.clear()
        finish.complete(SearchResults(listOf(SearchChannel("old", "Old result", ChannelState.ALLOWED)), emptyList()))
        task.join()
        assertNull(state.displayMatches)
        assertFalse(state.loading)
        assertEquals("", state.draft)
    }

    @Test
    fun `duration uses hours only when the video lasts at least an hour`() {
        assertEquals("2:03", formatVideoDuration(123))
        assertEquals("1:02:03", formatVideoDuration(3723))
    }
}
