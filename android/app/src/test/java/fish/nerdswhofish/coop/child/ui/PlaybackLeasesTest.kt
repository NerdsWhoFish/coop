package fish.nerdswhofish.coop.child.ui

import fish.nerdswhofish.coop.child.data.PlaybackState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackLeasesTest {
    @Test
    fun `watch time includes playback and excludes pauses`() {
        var now = 0L
        val time = WatchTime { now }

        now = 5_000_000_000
        time.playing(true)
        now = 6_000_000_000
        time.playing(true)
        now = 7_000_000_000
        time.playing(false)
        now = 12_000_000_000
        time.playing(true)
        now = 15_000_000_000

        assertEquals(5, time.endSegment())
        assertEquals(0, time.endSegment())
    }

    @Test
    fun `heartbeat denial stops playback and records the watched segment`() = runTest {
        val states = mutableListOf<PlaybackState>()
        val reports = mutableListOf<Int>()
        val grants = mutableListOf<Boolean>()
        val stopped = mutableListOf<PlaybackStop>()
        val leases = PlaybackLeases(
            update = { _, state ->
                states += state
                state != PlaybackState.HEARTBEAT
            },
            record = { _, _, seconds -> reports += seconds },
        )
        val watchTime = WatchTime { testScheduler.currentTime * 1_000_000 }

        val job = launch { leases.maintain("video", watchTime, grants::add, stopped::add) }
        runCurrent()
        advanceTimeBy(4_000)
        watchTime.playing(true)
        advanceTimeBy(11_000)
        runCurrent()
        job.join()

        assertEquals(listOf(PlaybackState.STARTED, PlaybackState.HEARTBEAT, PlaybackState.STOPPED), states)
        assertEquals(listOf(PlaybackStop.Blocked), stopped)
        assertEquals(listOf(true, false), grants)
        assertEquals(listOf(11), reports)
    }

    @Test
    fun `player gets no grant while start is pending or denied`() = runTest {
        val answer = CompletableDeferred<Boolean>()
        val grants = mutableListOf<Boolean>()
        val stopped = mutableListOf<PlaybackStop>()
        val leases = PlaybackLeases(
            update = { _, state -> if (state == PlaybackState.STARTED) answer.await() else true },
            record = { _, _, _ -> },
        )
        val job = launch { leases.maintain("video", WatchTime(), grants::add, stopped::add) }
        runCurrent()
        assertEquals(emptyList<Boolean>(), grants)
        answer.complete(false)
        job.join()

        assertEquals(listOf(false), grants)
        assertEquals(listOf(PlaybackStop.Blocked), stopped)
    }

    @Test
    fun `a start response after cancellation releases the lease without granting playback`() = runTest {
        val answer = CompletableDeferred<Boolean>()
        val states = mutableListOf<PlaybackState>()
        val grants = mutableListOf<Boolean>()
        val leases = PlaybackLeases(
            update = { _, state ->
                states += state
                if (state == PlaybackState.STARTED) answer.await() else true
            },
            record = { _, _, _ -> },
        )
        val job = launch { leases.maintain("video", WatchTime(), grants::add) {} }
        runCurrent()
        job.cancel()
        answer.complete(true)
        job.join()

        assertEquals(listOf(PlaybackState.STARTED, PlaybackState.STOPPED), states)
        assertEquals(listOf(false), grants)
    }

    @Test
    fun `returning to the same video waits for the outgoing lease to stop`() = runTest {
        val states = mutableListOf<PlaybackState>()
        val finishStop = CompletableDeferred<Unit>()
        val leases = PlaybackLeases(
            update = { _, state ->
                states += state
                if (state == PlaybackState.STOPPED) finishStop.await()
                true
            },
            record = { _, _, _ -> },
        )
        val outgoing = launch { leases.maintain("same-video", WatchTime()) {} }
        runCurrent()
        outgoing.cancel()
        val incoming = launch { leases.maintain("same-video", WatchTime()) {} }
        runCurrent()

        assertEquals(listOf(PlaybackState.STARTED, PlaybackState.STOPPED), states)

        finishStop.complete(Unit)
        runCurrent()
        assertEquals(listOf(PlaybackState.STARTED, PlaybackState.STOPPED, PlaybackState.STARTED), states)
        incoming.cancel()
        incoming.join()
    }
}
