package fish.nerdswhofish.coop.child.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChildDiagnosticsTest {
    @Test
    fun `relay opts in and sends one bounded event with the original trace context`() = runTest {
        val requests = mutableListOf<ChildRequest>()
        val finish = CompletableDeferred<Unit>()
        val relay = ChildDiagnostics(
            ChildTransport { request ->
                requests += request
                finish.await()
                ChildResponse(204, "")
            },
            this,
        )
        val server = ServerAddress.normalize("coop.example")
        val traceparent = "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01"
        relay.report(ChildOperation.FEED, true, 50, traceparent, server, "fixture", enabled = false)
        relay.report(ChildOperation.PLAYBACK, true, 50, traceparent, server, "fixture", enabled = true)
        relay.report(ChildOperation.PLAYBACK, false, 975_000, traceparent, server, "fixture", enabled = true)
        relay.report(ChildOperation.SESSION, false, 40, traceparent, server, "fixture", enabled = true)
        runCurrent()

        val request = requests.single()
        assertEquals("https://coop.example/api/v1/child/client-events", request.url)
        assertEquals("POST", request.method)
        assertEquals(traceparent, request.traceparent)
        assertEquals("""{"operation":"child.playback","outcome":"failure","durationMs":120000}""", request.body)
        finish.complete(Unit)
    }
}
