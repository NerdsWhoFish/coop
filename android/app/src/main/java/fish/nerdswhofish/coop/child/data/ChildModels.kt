package fish.nerdswhofish.coop.child.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class ChildSession(
    val server: ServerAddress,
    val profile: ChildProfile,
)

@Serializable
data class ChildProfile(
    val id: String,
    val name: String,
    val avatarId: String? = null,
    val shortsEnabled: Boolean,
    val watchPageAutoplay: Boolean,
    val videoSearchTiles: Boolean = false,
    val channelDiscoveryEnabled: Boolean,
    val webLinkingEnabled: Boolean,
    val allowSelfUnpair: Boolean,
)

@Serializable
data class Video(
    val id: String,
    val channelId: String,
    val title: String,
    val isShort: Boolean,
    val channelTitle: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Int? = null,
    val publishedAt: String? = null,
    val locked: Boolean = false,
)

@Serializable
data class VideoPage(
    val items: List<Video>,
    val nextCursor: String? = null,
)

@Serializable
data class Channel(
    val id: String,
    val title: String,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val bannerUrl: String? = null,
    val subscriberCount: Long? = null,
    val youtubeUrl: String? = null,
)

@Serializable
enum class ChannelState {
    @SerialName("allowed")
    ALLOWED,

    @SerialName("requestable")
    REQUESTABLE,

    @SerialName("blocked")
    BLOCKED,
}

@Serializable
data class ChannelPage(
    val channel: Channel,
    val state: ChannelState,
    val subscribed: Boolean,
    val videos: List<Video>,
    val pendingRequest: Boolean = false,
)

@Serializable
data class SearchChannel(
    val id: String,
    val title: String,
    val state: ChannelState,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val bannerUrl: String? = null,
    val subscriberCount: Long? = null,
    val youtubeUrl: String? = null,
    val pendingRequest: Boolean = false,
)

@Serializable
data class SearchResults(
    val channels: List<SearchChannel>,
    val videos: List<Video>,
)

@Serializable
data class Discovery(
    val video: Video,
    val reason: String,
    val pendingRequest: Boolean,
)

@Serializable
data class WatchPage(
    val video: Video,
    val embedUrl: String,
    val autoplay: Boolean,
    val reaction: Reaction? = null,
    val shareUrl: String? = null,
)

@Serializable
enum class Reaction {
    @SerialName("like")
    LIKE,

    @SerialName("dislike")
    DISLIKE,
}

@Serializable
enum class PlaybackState {
    @SerialName("started")
    STARTED,

    @SerialName("heartbeat")
    HEARTBEAT,

    @SerialName("stopped")
    STOPPED,
}

@Serializable
enum class RequestStatus {
    @SerialName("pending")
    PENDING,

    @SerialName("approved")
    APPROVED,

    @SerialName("denied")
    DENIED,
}

@Serializable
data class ChannelRequest(
    val id: String,
    val childId: String,
    val channel: Channel,
    val status: RequestStatus,
    val createdAt: String,
    val childName: String? = null,
    val promptedByVideo: Video? = null,
    val note: String? = null,
    val decidedAt: String? = null,
    val decidedByName: String? = null,
)

enum class ChildFailure(val childMessage: String) {
    INVALID_SERVER("Enter the address of your Coop server."),
    HTTPS_REQUIRED("Coop requires a secure HTTPS server."),
    INVALID_PAIRING_CODE("That pairing code is invalid or expired."),
    INVALID_PAIRING_LINK("That isn’t a Coop pairing code."),
    INVALID_WEB_LINK("That isn’t a Coop computer-link code."),
    DIFFERENT_SERVER("That computer is connected to a different Coop server."),
    INVALID_SESSION("This device needs to be paired again."),
    FORBIDDEN("A grown-up controls this setting."),
    NOT_FOUND("That isn’t available right now."),
    SHORTS_DISABLED("Shorts are turned off."),
    SEARCH_BUDGET_EXHAUSTED("You’ve reached your search limit. Try again tomorrow."),
    RATE_LIMITED("Too many tries. Wait a little and try again."),
    CONNECTION("Can’t reach Coop. Check your connection and try again."),
    STORAGE("This device couldn’t save its Coop pairing."),
    UNEXPECTED("Coop couldn’t finish that. Try again."),
}

class ChildApiException(val kind: ChildFailure) : Exception(kind.childMessage)
