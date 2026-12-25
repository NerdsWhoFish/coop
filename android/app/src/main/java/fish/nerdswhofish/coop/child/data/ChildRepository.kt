package fish.nerdswhofish.coop.child.data

import android.content.Context
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ChildRepository internal constructor(
    private val store: CredentialStore,
    private val transport: ChildTransport,
) {
    constructor(context: Context) : this(
        KeystoreCredentialStore(context.applicationContext),
        HttpsChildTransport,
    )

    private val lock = Mutex()
    private var credential: StoredCredential? = null
    private val mutableSession = MutableStateFlow<ChildSession?>(null)
    val session: StateFlow<ChildSession?> = mutableSession.asStateFlow()

    suspend fun restore(): ChildSession? = lock.withLock {
        mutableSession.value?.let { return@withLock it }
        val saved = withContext(Dispatchers.IO) { store.read() } ?: return@withLock null
        val profile = try {
            api(saved).profile()
        } catch (error: ChildApiException) {
            if (error.kind != ChildFailure.INVALID_SESSION) throw error
            clearRevokedCredential()
            return@withLock null
        }
        startSession(saved, profile)
    }

    suspend fun pair(serverAddress: String, code: String, deviceName: String): ChildSession =
        pair(ServerAddress.normalize(serverAddress), code, deviceName)

    suspend fun pairLink(scannedValue: String, deviceName: String): ChildSession {
        val link = PairingLink.parse(scannedValue)
        return pair(link.server, link.code, deviceName)
    }

    private suspend fun pair(server: ServerAddress, code: String, deviceName: String): ChildSession =
        lock.withLock {
            if (credential != null) throw ChildApiException(ChildFailure.FORBIDDEN)
            // Once the server redeems the one-use code, leaving the pairing screen must not
            // discard the only successful response containing the device token.
            withContext(NonCancellable) {
                val response = ChildApi(server, token = null, transport).pair(code, deviceName)
                if (!isDeviceToken(response.token)) throw ChildApiException(ChildFailure.UNEXPECTED)
                val paired = StoredCredential(server, response.token)
                withContext(Dispatchers.IO) { store.write(paired) }
                startSession(paired, response.child)
            }
        }

    suspend fun refreshProfile(): ChildProfile {
        val active = requireCredential()
        val profile = authorized(active) { profile() }
        lock.withLock {
            if (credential !== active) throw ChildApiException(ChildFailure.INVALID_SESSION)
            mutableSession.value = ChildSession(active.server, profile)
        }
        return profile
    }

    suspend fun unpair() {
        lock.withLock {
            val active = mutableSession.value ?: return
            if (!active.profile.allowSelfUnpair) throw ChildApiException(ChildFailure.FORBIDDEN)
            withContext(Dispatchers.IO + NonCancellable) {
                store.clear()
                endSession()
            }
        }
    }

    suspend fun feed(limit: Int? = null, cursor: String? = null): VideoPage =
        authorized { feed(limit, cursor) }

    suspend fun discovery(limit: Int = 4): List<Discovery> = authorized { discovery(limit) }

    suspend fun shorts(session: String, offset: Int, limit: Int = 8): List<Video> =
        authorized { shorts(session, offset, limit) }

    suspend fun subscriptions(): List<Channel> = authorized { subscriptions() }

    suspend fun setSubscribed(channelId: String, subscribed: Boolean) =
        authorized { setSubscribed(channelId, subscribed) }

    suspend fun channel(id: String): ChannelPage = authorized { channel(id) }

    suspend fun search(query: String, channelId: String? = null): SearchResults =
        authorized { search(query, channelId) }

    suspend fun watch(videoId: String): WatchPage = authorized { watch(videoId) }

    suspend fun locateVideoChannel(videoId: String): String = authorized {
        locateVideoChannel(videoId)
    }

    suspend fun react(videoId: String, reaction: Reaction?) = authorized { react(videoId, reaction) }

    suspend fun recordWatch(videoId: String, startedAt: Instant, secondsWatched: Int) = authorized {
        recordWatch(videoId, startedAt, secondsWatched)
    }

    suspend fun updatePlayback(videoId: String, state: PlaybackState): Boolean = authorized {
        updatePlayback(videoId, state)
    }

    suspend fun requests(): List<ChannelRequest> = authorized { requests() }

    suspend fun requestChannel(channelId: String, promptedByVideoId: String? = null): ChannelRequest =
        authorized { requestChannel(channelId, promptedByVideoId) }

    suspend fun approveWebLink(scannedValue: String) = authorized { approveWebLink(scannedValue) }

    private fun api(active: StoredCredential) = ChildApi(active.server, active.token, transport)

    private suspend fun requireCredential(): StoredCredential = lock.withLock {
        credential ?: throw ChildApiException(ChildFailure.INVALID_SESSION)
    }

    private suspend fun <T> authorized(action: suspend ChildApi.() -> T): T =
        authorized(requireCredential(), action)

    private suspend fun <T> authorized(
        active: StoredCredential,
        action: suspend ChildApi.() -> T,
    ): T {
        val result = try {
            api(active).action()
        } catch (error: ChildApiException) {
            if (error.kind == ChildFailure.INVALID_SESSION) {
                lock.withLock {
                    if (credential === active) clearRevokedCredential()
                }
            }
            throw error
        }
        lock.withLock {
            if (credential !== active) throw ChildApiException(ChildFailure.INVALID_SESSION)
        }
        return result
    }

    private fun startSession(active: StoredCredential, profile: ChildProfile): ChildSession =
        ChildSession(active.server, profile).also {
            credential = active
            mutableSession.value = it
        }

    private suspend fun clearRevokedCredential() {
        withContext(Dispatchers.IO + NonCancellable) {
            endSession()
            store.clear()
        }
    }

    private fun endSession() {
        credential = null
        mutableSession.value = null
    }

    companion object {
        private var applicationRepository: ChildRepository? = null

        @Synchronized
        fun forApplication(context: Context): ChildRepository =
            applicationRepository ?: ChildRepository(context).also { applicationRepository = it }
    }
}
