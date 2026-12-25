package fish.nerdswhofish.coop.child.data

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChildRepositoryTest {
    @Test
    fun `pairing sends the manual code as entered and restores the authorized profile`() =
        runBlocking {
            val store = MemoryCredentials()
            val transport = RecordingTransport(
                ChildResponse(200, """{"token":"paired_device","child":$PROFILE}"""),
                ChildResponse(200, PROFILE.replace("Morgan", "Avery")),
            )
            val repository = ChildRepository(store, transport)

            val paired = repository.pair(" coop.example/child/// ", "  acde fghj  ", "Tablet")

            assertEquals("Morgan", paired.profile.name)
            assertEquals(paired, repository.session.value)
            assertRequest(
                transport.requests[0],
                "POST",
                "/child/pair",
                """{"code":"acde fghj","deviceName":"Tablet"}""",
                token = null,
                apiBase = "https://coop.example/child/api/v1",
            )
            val restarted = ChildRepository(store, transport)
            assertNull(restarted.session.value)
            assertEquals("Avery", restarted.restore()?.profile?.name)
            assertEquals("Avery", restarted.session.value?.profile?.name)
            assertRequest(
                transport.requests[1], "GET", "/child/me",
                apiBase = "https://coop.example/child/api/v1",
            )
            assertTrue(transport.requests[0].traceparent != transport.requests[1].traceparent)
        }

    @Test
    fun `pairing QR uses the server and code from the parent payload`() = runBlocking {
        val transport = RecordingTransport(
            ChildResponse(200, """{"token":"paired_device","child":$PROFILE}"""),
        )
        val repository = ChildRepository(MemoryCredentials(), transport)

        repository.pairLink("https://coop.example/prefix/pair?code=ACDE-FGHJ", "Tablet")

        assertRequest(
            transport.requests.single(),
            "POST",
            "/child/pair",
            """{"code":"ACDE-FGHJ","deviceName":"Tablet"}""",
            token = null,
            apiBase = "https://coop.example/prefix/api/v1",
        )
    }

    @Test
    fun `invalid pairings and malformed responses show fixed errors without storing credentials`() =
        runBlocking {
            val store = MemoryCredentials()
            val repository = ChildRepository(
                store,
                RecordingTransport(
                    ChildResponse(400, "sensitive body"),
                    ChildResponse(429, "sensitive body"),
                    ChildResponse(200, """{"token":"paired_device","child":{"name":"incomplete"}}"""),
                ),
            )

            assertFailure(ChildFailure.INVALID_PAIRING_CODE) {
                repository.pair("coop.example", "wrong", "Tablet")
            }
            assertFailure(ChildFailure.RATE_LIMITED) {
                repository.pair("coop.example", "retry", "Tablet")
            }
            assertFailure(ChildFailure.UNEXPECTED) {
                repository.pair("coop.example", "retry", "Tablet")
            }
            assertNull(store.credential)
            assertNull(repository.session.value)
        }

    @Test
    fun `browse calls encode queries and preserve policy flags from the server`() = runBlocking {
        val transport = RecordingTransport(
            ChildResponse(200, PROFILE),
            ChildResponse(200, """{"items":[$VIDEO],"nextCursor":"next"}"""),
            ChildResponse(200, """{"items":[{"video":$LOCKED_VIDEO,"reason":"Because","pendingRequest":true}]}"""),
            ChildResponse(200, """{"items":[$SHORT_VIDEO]}"""),
            ChildResponse(200, """[$CHANNEL]"""),
            ChildResponse(204, ""),
            ChildResponse(204, ""),
            ChildResponse(200, """
                {"channel":$CHANNEL,"state":"requestable","videos":[],"subscribed":false,"pendingRequest":true}
            """.trimIndent()),
            ChildResponse(200, """
                {"channels":[{"id":"channel1","title":"Science","state":"requestable"}],"videos":[$LOCKED_VIDEO]}
            """.trimIndent()),
            ChildResponse(429, "{}"),
            ChildResponse(404, "{}"),
        )
        val repository = ChildRepository(storedCredentials(), transport)
        repository.restore()

        assertEquals("next", repository.feed(10, "next /=+").nextCursor)
        assertTrue(repository.discovery().single().pendingRequest)
        assertTrue(repository.shorts("shuffle?", 4).single().isShort)
        assertEquals("Science", repository.subscriptions().single().title)
        repository.setSubscribed("channel1", true)
        repository.setSubscribed("channel1", false)
        assertEquals(ChannelState.REQUESTABLE, repository.channel("channel1").state)
        assertTrue(repository.search("a & b?", "channel1").videos.single().locked)
        assertFailure(ChildFailure.SEARCH_BUDGET_EXHAUSTED) { repository.search("earth") }
        assertFailure(ChildFailure.SHORTS_DISABLED) { repository.shorts("shuffle", 0) }

        val paths = transport.requests.map { it.method to it.url.removePrefix(API_BASE) }
        assertEquals(
            listOf(
                "GET" to "/child/me",
                "GET" to "/child/feed?limit=10&cursor=next%20%2F%3D%2B",
                "GET" to "/child/discovery?limit=4",
                "GET" to "/child/shorts?session=shuffle%3F&offset=4&limit=8",
                "GET" to "/child/subscriptions",
                "PUT" to "/child/subscriptions/channel1",
                "DELETE" to "/child/subscriptions/channel1",
                "GET" to "/child/channels/channel1",
                "GET" to "/child/search?q=a%20%26%20b%3F&channelId=channel1",
                "GET" to "/child/search?q=earth",
                "GET" to "/child/shorts?session=shuffle&offset=0&limit=8",
            ),
            paths,
        )
        assertTrue(transport.requests.all { it.token == "paired_device" })
    }

    @Test
    fun `watch mutations and requests use the shared API contract`() = runBlocking {
        val transport = RecordingTransport(
            ChildResponse(200, PROFILE),
            ChildResponse(200, """
                {"video":$VIDEO,"embedUrl":"https://www.youtube-nocookie.com/embed/video1","autoplay":true,"reaction":"like"}
            """.trimIndent()),
            ChildResponse(200, """{"channelId":"channel1"}"""),
            ChildResponse(204, ""),
            ChildResponse(204, ""),
            ChildResponse(204, ""),
            ChildResponse(200, """{"allowed":true}"""),
            ChildResponse(200, """{"allowed":false}"""),
            ChildResponse(200, """{"allowed":true}"""),
            ChildResponse(200, "[$REQUEST]"),
            ChildResponse(201, REQUEST),
        )
        val repository = ChildRepository(storedCredentials(), transport)
        repository.restore()

        assertEquals(Reaction.LIKE, repository.watch("video1").reaction)
        assertEquals("channel1", repository.locateVideoChannel("video1"))
        repository.react("video1", Reaction.DISLIKE)
        repository.react("video1", null)
        repository.recordWatch("video1", Instant.parse("2026-09-10T12:15:00Z"), 42)
        assertTrue(repository.updatePlayback("video1", PlaybackState.STARTED))
        assertFalse(repository.updatePlayback("video1", PlaybackState.HEARTBEAT))
        assertTrue(repository.updatePlayback("video1", PlaybackState.STOPPED))
        assertEquals(RequestStatus.PENDING, repository.requests().single().status)
        assertEquals("request1", repository.requestChannel("channel1", "video1").id)

        assertRequest(transport.requests[1], "GET", "/child/videos/video1")
        assertRequest(transport.requests[2], "GET", "/child/videos/video1/channel")
        assertRequest(
            transport.requests[3], "PUT", "/child/videos/video1/reaction", """{"kind":"dislike"}""",
        )
        assertRequest(transport.requests[4], "DELETE", "/child/videos/video1/reaction")
        assertRequest(
            transport.requests[5], "POST", "/child/videos/video1/watch",
            """{"startedAt":"2026-09-10T12:15:00Z","secondsWatched":42}""",
        )
        assertRequest(
            transport.requests[6], "PUT", "/child/playback", """{"videoId":"video1","state":"started"}""",
        )
        assertRequest(
            transport.requests[7], "PUT", "/child/playback", """{"videoId":"video1","state":"heartbeat"}""",
        )
        assertRequest(
            transport.requests[8], "PUT", "/child/playback", """{"videoId":"video1","state":"stopped"}""",
        )
        assertRequest(transport.requests[9], "GET", "/child/requests")
        assertRequest(
            transport.requests[10], "POST", "/child/requests",
            """{"channelId":"channel1","promptedByVideoId":"video1"}""",
        )
    }

    @Test
    fun `browser approval sends its short-lived secret only to the paired server`() = runBlocking {
        val transport = RecordingTransport(ChildResponse(200, PROFILE), ChildResponse(204, ""))
        val repository = ChildRepository(storedCredentials(), transport)
        repository.restore()
        val code = "coop://link?server=https%3A%2F%2Fcoop.example&id=$LINK_ID&approval=scan_value"

        assertFailure(ChildFailure.DIFFERENT_SERVER) {
            repository.approveWebLink(code.replace("coop.example", "other.example"))
        }
        assertFailure(ChildFailure.INVALID_WEB_LINK) {
            repository.approveWebLink(code.replace(LINK_ID, "not-a-link-id"))
        }
        assertEquals(1, transport.requests.size)

        repository.approveWebLink(code)
        assertRequest(
            transport.requests[1], "POST", "/child/web-links/$LINK_ID/approve",
            """{"approvalToken":"scan_value"}""",
        )
    }

    @Test
    fun `a queued approval from an older pairing cannot notify the new pairing`() = runBlocking {
        val store = MemoryCredentials(StoredCredential(ServerAddress.normalize("coop.example"), "paired_device", 200))
        val repository = ChildRepository(store, RecordingTransport())

        assertFalse(repository.matchesPairingAt(199))
        assertTrue(repository.matchesPairingAt(201))
        store.clear()
        assertFalse(repository.matchesPairingAt(201))
    }

    @Test
    fun `self-unpair honors updated parent policy and erases the local credential`() = runBlocking {
        val store = storedCredentials()
        val transport = RecordingTransport(
            ChildResponse(200, PROFILE),
            ChildResponse(200, PROFILE.replace("allowSelfUnpair\":false", "allowSelfUnpair\":true")),
        )
        val repository = ChildRepository(store, transport)
        repository.restore()

        assertFailure(ChildFailure.FORBIDDEN) { repository.unpair() }
        assertNotNull(store.credential)
        assertTrue(repository.refreshProfile().allowSelfUnpair)
        assertTrue(repository.session.value!!.profile.allowSelfUnpair)
        repository.unpair()

        assertNull(repository.session.value)
        assertNull(store.credential)
        assertEquals(2, transport.requests.size)
        assertNull(ChildRepository(store, transport).restore())
    }

    @Test
    fun `revocation from any authorized route clears the credential`() = runBlocking {
        val store = storedCredentials()
        val transport = RecordingTransport(ChildResponse(200, PROFILE), ChildResponse(401, "private"))
        val repository = ChildRepository(store, transport)
        repository.restore()

        assertFailure(ChildFailure.INVALID_SESSION) { repository.feed() }
        assertNull(store.credential)
        assertNull(repository.session.value)
        assertFailure(ChildFailure.INVALID_SESSION) { repository.requests() }
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `a startup network failure retains the saved device for retry`() = runBlocking {
        val store = storedCredentials()
        var attempts = 0
        val repository = ChildRepository(
            store,
            ChildTransport {
                if (++attempts == 1) throw ChildApiException(ChildFailure.CONNECTION)
                ChildResponse(200, PROFILE)
            },
        )

        assertFailure(ChildFailure.CONNECTION) { repository.restore() }
        assertNotNull(store.credential)
        assertNull(repository.session.value)
        assertEquals("Morgan", repository.restore()?.profile?.name)
    }

    @Test
    fun `leaving the pairing screen does not lose a redeemed code`() = runBlocking {
        val store = MemoryCredentials()
        val requestStarted = CompletableDeferred<Unit>()
        val responseAllowed = CompletableDeferred<Unit>()
        val repository = ChildRepository(
            store,
            ChildTransport {
                requestStarted.complete(Unit)
                responseAllowed.await()
                ChildResponse(200, """{"token":"paired_device","child":$PROFILE}""")
            },
        )

        val pairingScreen = launch { repository.pair("coop.example", "ACDE-FGHJ", "Tablet") }
        requestStarted.await()
        pairingScreen.cancel()
        responseAllowed.complete(Unit)
        pairingScreen.join()

        assertEquals("paired_device", store.credential?.token)
        assertEquals("Morgan", repository.session.value?.profile?.name)
    }

    @Test
    fun `obsolete revocation cannot delete a newly paired device`() = runBlocking {
        val store = storedCredentials()
        val requestStarted = CompletableDeferred<Unit>()
        val responseAllowed = CompletableDeferred<Unit>()
        val transport = ChildTransport { request ->
            when {
                request.url.endsWith("/child/feed") -> {
                    requestStarted.complete(Unit)
                    responseAllowed.await()
                    ChildResponse(401, "")
                }
                request.url.endsWith("/child/pair") -> {
                    ChildResponse(200, """{"token":"new_device","child":$PROFILE}""")
                }
                else -> ChildResponse(
                    200,
                    PROFILE.replace("allowSelfUnpair\":false", "allowSelfUnpair\":true"),
                )
            }
        }
        val repository = ChildRepository(store, transport)
        repository.restore()

        val staleRequest = async { assertFailure(ChildFailure.INVALID_SESSION) { repository.feed() } }
        requestStarted.await()
        repository.unpair()
        repository.pair("coop.example", "ACDE-FGHJ", "Tablet")
        responseAllowed.complete(Unit)
        staleRequest.await()

        assertEquals("new_device", store.credential?.token)
        assertEquals("Morgan", repository.session.value?.profile?.name)
    }

    private fun storedCredentials() = MemoryCredentials(
        StoredCredential(ServerAddress.normalize("coop.example"), "paired_device"),
    )

    private fun assertRequest(
        request: ChildRequest,
        method: String,
        path: String,
        body: String? = null,
        token: String? = "paired_device",
        apiBase: String = API_BASE,
    ) {
        assertEquals(method, request.method)
        assertEquals("$apiBase$path", request.url)
        assertEquals(body?.let(Json::parseToJsonElement), request.body?.let(Json::parseToJsonElement))
        assertEquals(token, request.token)
        assertTrue(Regex("00-[0-9a-f]{32}-[0-9a-f]{16}-01").matches(request.traceparent))
    }

    private suspend fun assertFailure(expected: ChildFailure, action: suspend () -> Unit) {
        try {
            action()
            fail("Expected ${expected.name}")
        } catch (error: ChildApiException) {
            assertEquals(expected, error.kind)
            assertEquals(expected.childMessage, error.message)
        }
    }

    private class MemoryCredentials(var credential: StoredCredential? = null) : CredentialStore {
        override fun read() = credential
        override fun write(credential: StoredCredential) {
            this.credential = credential
        }
        override fun clear() {
            credential = null
        }
    }

    private class RecordingTransport(vararg responses: ChildResponse) : ChildTransport {
        private val queued = ArrayDeque(responses.toList())
        val requests = mutableListOf<ChildRequest>()

        override suspend fun execute(request: ChildRequest): ChildResponse {
            requests += request
            return queued.removeFirst()
        }
    }

    private companion object {
        const val API_BASE = "https://coop.example/api/v1"
        const val LINK_ID = "de86b8d4-a800-49ce-abbd-6804a57e466a"
        const val PROFILE = """{"id":"child1","name":"Morgan","shortsEnabled":true,"watchPageAutoplay":true,"channelDiscoveryEnabled":true,"webLinkingEnabled":true,"allowSelfUnpair":false}"""
        const val VIDEO = """{"id":"video1","channelId":"channel1","title":"How stuff works","isShort":false}"""
        const val LOCKED_VIDEO = """{"id":"locked1","channelId":"channel1","title":"How stuff works","isShort":false,"locked":true}"""
        const val SHORT_VIDEO = """{"id":"short1","channelId":"channel1","title":"How stuff works","isShort":true}"""
        const val CHANNEL = """{"id":"channel1","title":"Science"}"""
        const val REQUEST = """{"id":"request1","childId":"child1","channel":$CHANNEL,"status":"pending","createdAt":"2026-09-10T12:15:00Z"}"""
    }
}
