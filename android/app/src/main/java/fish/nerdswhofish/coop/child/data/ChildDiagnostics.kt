package fish.nerdswhofish.coop.child.data

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

internal enum class ChildOperation(val wire: String) {
    SESSION("child.session"),
    FEED("child.feed"),
    DISCOVERY("child.discovery"),
    PLAYBACK("child.playback"),
}

internal class ChildDiagnostics(
    private val transport: ChildTransport,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val inFlight = AtomicBoolean()

    fun report(
        operation: ChildOperation,
        succeeded: Boolean,
        durationMs: Long,
        traceparent: String,
        server: ServerAddress,
        token: String,
        enabled: Boolean,
    ) {
        if (!enabled || succeeded && operation == ChildOperation.PLAYBACK || !inFlight.compareAndSet(false, true)) return
        val event = ClientEvent(operation.wire, if (succeeded) "success" else "failure", durationMs.coerceIn(0, 120_000))
        scope.launch {
            try {
                transport.execute(
                    ChildRequest(
                        "POST",
                        "${server.apiBase}/child/client-events",
                        token,
                        childJson.encodeToString(event),
                        traceparent,
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ChildApiException) {
                // Diagnostics must not retry or affect the original operation.
            } finally {
                inFlight.set(false)
            }
        }
    }
}

@Serializable
private class ClientEvent(val operation: String, val outcome: String, val durationMs: Long)
