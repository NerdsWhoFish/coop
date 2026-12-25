package fish.nerdswhofish.coop.child.data

import java.time.Instant
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal val childJson = Json { ignoreUnknownKeys = true }

internal class ChildApi(
    private val server: ServerAddress,
    private val token: String?,
    private val transport: ChildTransport,
    private val diagnostics: ChildDiagnostics? = null,
) {
    suspend fun pair(code: String, deviceName: String): PairingResponse = decode(
        request(
            method = "POST",
            path = "/child/pair",
            body = childJson.encodeToString(PairingBody(code.trim(), deviceName)),
            badRequest = ChildFailure.INVALID_PAIRING_CODE,
        ),
    )

    suspend fun profile(): ChildProfile = decode(request(path = "/child/me", operation = ChildOperation.SESSION))

    suspend fun feed(limit: Int?, cursor: String?): VideoPage = decode(
        request(
            path = "/child/feed" + query("limit" to limit?.toString(), "cursor" to cursor),
            operation = ChildOperation.FEED,
        ),
    )

    suspend fun discovery(limit: Int): List<Discovery> = decode<DiscoveryPage>(
        request(path = "/child/discovery" + query("limit" to limit.toString()), operation = ChildOperation.DISCOVERY),
    ).items

    suspend fun shorts(session: String, offset: Int, limit: Int): List<Video> = decode<VideoPage>(
        request(
            path = "/child/shorts" + query(
                "session" to session,
                "offset" to offset.toString(),
                "limit" to limit.toString(),
            ),
            notFound = ChildFailure.SHORTS_DISABLED,
        ),
    ).items

    suspend fun subscriptions(): List<Channel> = decode(request(path = "/child/subscriptions"))

    suspend fun setSubscribed(channelId: String, subscribed: Boolean) {
        request(
            method = if (subscribed) "PUT" else "DELETE",
            path = "/child/subscriptions/${segment(channelId)}",
            expected = 204,
        )
    }

    suspend fun channel(id: String): ChannelPage = decode(
        request(path = "/child/channels/${segment(id)}"),
    )

    suspend fun search(query: String, channelId: String?): SearchResults = decode(
        request(
            path = "/child/search" + query("q" to query, "channelId" to channelId),
            rateLimited = ChildFailure.SEARCH_BUDGET_EXHAUSTED,
        ),
    )

    suspend fun watch(videoId: String): WatchPage = decode(
        request(path = "/child/videos/${segment(videoId)}"),
    )

    suspend fun locateVideoChannel(videoId: String): String = decode<LocatedChannel>(
        request(path = "/child/videos/${segment(videoId)}/channel"),
    ).channelId

    suspend fun react(videoId: String, reaction: Reaction?) {
        request(
            method = if (reaction == null) "DELETE" else "PUT",
            path = "/child/videos/${segment(videoId)}/reaction",
            expected = 204,
            body = reaction?.let { childJson.encodeToString(ReactionBody(it)) },
        )
    }

    suspend fun recordWatch(videoId: String, startedAt: Instant, secondsWatched: Int) {
        request(
            method = "POST",
            path = "/child/videos/${segment(videoId)}/watch",
            expected = 204,
            body = childJson.encodeToString(WatchBody(startedAt.toString(), secondsWatched)),
        )
    }

    suspend fun updatePlayback(videoId: String, state: PlaybackState): Boolean = decode<Lease>(
        request(
            method = "PUT",
            path = "/child/playback",
            body = childJson.encodeToString(PlaybackBody(videoId, state)),
            operation = ChildOperation.PLAYBACK,
        ),
    ).allowed

    suspend fun requests(): List<ChannelRequest> = decode(request(path = "/child/requests"))

    suspend fun requestChannel(channelId: String, promptedByVideoId: String?): ChannelRequest =
        decode(
            request(
                method = "POST",
                path = "/child/requests",
                expected = 201,
                body = childJson.encodeToString(ChannelRequestBody(channelId, promptedByVideoId)),
            ),
        )

    suspend fun approveWebLink(scannedValue: String) {
        val approval = WebLinkApproval.parse(scannedValue, server)
        request(
            method = "POST",
            path = "/child/web-links/${segment(approval.id)}/approve",
            expected = 204,
            body = childJson.encodeToString(WebLinkApprovalBody(approval.token)),
        )
    }

    suspend fun registerAndroidPush(pushToken: String) {
        request(
            path = "/child/android-push-token",
            method = "PUT",
            expected = 204,
            body = childJson.encodeToString(PushTokenBody(pushToken)),
        )
    }

    suspend fun unregisterAndroidPush() {
        request(path = "/child/android-push-token", method = "DELETE", expected = 204)
    }

    private suspend fun request(
        path: String,
        method: String = "GET",
        expected: Int = 200,
        body: String? = null,
        badRequest: ChildFailure = ChildFailure.UNEXPECTED,
        notFound: ChildFailure = ChildFailure.NOT_FOUND,
        rateLimited: ChildFailure = ChildFailure.RATE_LIMITED,
        operation: ChildOperation? = null,
    ): String {
        val traceId = UUID.randomUUID().toString().replace("-", "")
        val spanId = UUID.randomUUID().toString().replace("-", "").take(16)
        val traceparent = "00-$traceId-$spanId-01"
        val start = System.nanoTime()
        val response = transport.execute(ChildRequest(method, "${server.apiBase}$path", token, body, traceparent))
        if (operation != null && token != null) {
            diagnostics?.report(
                operation, response.status == expected, (System.nanoTime() - start) / 1_000_000,
                traceparent, server, token, response.nativeTelemetryEnabled,
            )
        }
        if (response.status == expected) return response.body
        throw ChildApiException(
            when (response.status) {
                400 -> badRequest
                401 -> if (token == null) ChildFailure.UNEXPECTED else ChildFailure.INVALID_SESSION
                403 -> ChildFailure.FORBIDDEN
                404 -> notFound
                429 -> rateLimited
                else -> ChildFailure.UNEXPECTED
            },
        )
    }

    private inline fun <reified Result> decode(body: String): Result = try {
        childJson.decodeFromString<Result>(body)
    } catch (_: SerializationException) {
        throw ChildApiException(ChildFailure.UNEXPECTED)
    }

    private fun query(vararg parameters: Pair<String, String?>): String {
        val present = parameters.mapNotNull { (key, value) ->
            value?.let { "$key=${encodeUrlValue(it)}" }
        }
        return if (present.isEmpty()) "" else present.joinToString("&", prefix = "?")
    }

    private fun segment(id: String): String {
        if (id.isEmpty() || id == "." || id == "..") {
            throw ChildApiException(ChildFailure.NOT_FOUND)
        }
        return encodeUrlValue(id)
    }
}

@Serializable
internal class PairingResponse(val token: String, val child: ChildProfile)

@Serializable
private class PairingBody(val code: String, val deviceName: String)

@Serializable
private class PushTokenBody(val token: String)

@Serializable
private class DiscoveryPage(val items: List<Discovery>)

@Serializable
private class LocatedChannel(val channelId: String)

@Serializable
private class ReactionBody(val kind: Reaction)

@Serializable
private class WatchBody(val startedAt: String, val secondsWatched: Int)

@Serializable
private class PlaybackBody(val videoId: String, val state: PlaybackState)

@Serializable
private class Lease(val allowed: Boolean)

@Serializable
private class ChannelRequestBody(val channelId: String, val promptedByVideoId: String? = null)

@Serializable
private class WebLinkApprovalBody(val approvalToken: String)
