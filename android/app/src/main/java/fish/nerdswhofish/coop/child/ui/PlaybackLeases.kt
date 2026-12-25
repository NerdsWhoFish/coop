package fish.nerdswhofish.coop.child.ui

import fish.nerdswhofish.coop.child.data.PlaybackState
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class PlaybackLeases(
    private val update: suspend (String, PlaybackState) -> Boolean,
    private val record: suspend (String, Instant, Int) -> Unit,
) {
    private val lock = Mutex()

    suspend fun maintain(
        videoId: String,
        watchTime: WatchTime,
        onGranted: (Boolean) -> Unit = {},
        onStopped: (PlaybackStop) -> Unit,
    ) {
        var startedAt: Instant? = null
        var seconds = 0
        try {
            lock.withLock {
                try {
                    // The server holds one lease per device. Finish releasing it before
                    // starting a new lease, including a return to the very same video.
                    startedAt = Instant.now()
                    val allowed = withContext(NonCancellable) { update(videoId, PlaybackState.STARTED) }
                    currentCoroutineContext().ensureActive()
                    if (!allowed) {
                        onStopped(PlaybackStop.Blocked)
                        return@withLock
                    }
                    onGranted(true)
                    while (true) {
                        delay(15_000)
                        val renewed = update(videoId, PlaybackState.HEARTBEAT)
                        currentCoroutineContext().ensureActive()
                        if (!renewed) {
                            onStopped(PlaybackStop.Blocked)
                            return@withLock
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (exception: Exception) {
                    currentCoroutineContext().ensureActive()
                    onStopped(PlaybackStop.Failed(exception.childMessage()))
                } finally {
                    onGranted(false)
                    seconds = watchTime.endSegment()
                    withContext(NonCancellable) { childCall { update(videoId, PlaybackState.STOPPED) } }
                }
            }
        } finally {
            val start = startedAt
            if (start != null && seconds > 0) {
                withContext(NonCancellable) { childCall { record(videoId, start, seconds) } }
            }
        }
    }
}

internal sealed class PlaybackStop(val message: String) {
    data object Blocked : PlaybackStop("Your grown-up blocked this video. Pick something else to watch.")
    class Failed(message: String) : PlaybackStop(message)
}

internal class WatchTime(private val now: () -> Long = System::nanoTime) {
    private var beganPlaying: Long? = null
    private var elapsedNanos = 0L

    fun playing(active: Boolean) {
        if (active) {
            if (beganPlaying == null) beganPlaying = now()
            return
        }
        val start = beganPlaying ?: return
        elapsedNanos += (now() - start).coerceAtLeast(0)
        beganPlaying = null
    }

    fun endSegment(): Int {
        playing(false)
        val seconds = (elapsedNanos / 1_000_000_000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        elapsedNanos = 0
        return seconds
    }
}
