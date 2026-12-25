package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.data.ChannelPage
import fish.nerdswhofish.coop.child.data.ChannelRequest
import fish.nerdswhofish.coop.child.data.ChannelState
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.Discovery
import fish.nerdswhofish.coop.child.data.RequestStatus
import fish.nerdswhofish.coop.child.data.SearchResults
import fish.nerdswhofish.coop.child.data.Video
import kotlinx.coroutines.launch

private val libraryPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)

@Composable
internal fun VideoShelf(
    videos: List<Video>,
    session: ChildSession,
    onVideo: (Video, Boolean) -> Unit,
    onChannel: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(videos, key = { it.id }) { video ->
            VideoCard(
                video, session.server.resolveMediaUrl(video.thumbnailUrl),
                modifier = Modifier.width(235.dp),
                onVideo = { onVideo(video, video.locked) },
                onChannel = { onChannel(video.channelId) },
            )
        }
    }
}

@Composable
internal fun DiscoveryShelf(
    discoveries: List<Discovery>,
    session: ChildSession,
    onVideo: (Video, Boolean) -> Unit,
    onChannel: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(discoveries, key = { it.video.id }) { discovery ->
            val video = discovery.video
            VideoCard(
                video, session.server.resolveMediaUrl(video.thumbnailUrl),
                modifier = Modifier.width(235.dp),
                locked = true,
                footnote = if (discovery.pendingRequest) "Waiting for a grown-up" else discovery.reason,
                onVideo = { onVideo(video, true) },
                onChannel = { onChannel(video.channelId) },
            )
        }
    }
}

@Composable
private fun ChannelRow(title: String, image: String?, detail: String?, onClick: () -> Unit) {
    Surface(
        shape = WatchCardShape,
        color = WatchPanel,
        modifier = Modifier.fillMaxWidth().clip(WatchCardShape).clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (image == null) {
                Box(
                    Modifier.size(50.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title.take(1).uppercase(), color = WatchCyan, style = MaterialTheme.typography.titleLarge)
                }
            } else {
                WatchImage(image, Modifier.size(50.dp).clip(CircleShape))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, color = WatchCyan, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun SubscriptionsScreen(
    repository: ChildRepository,
    session: ChildSession,
    revision: Int,
    onChannel: (String) -> Unit,
) {
    val result = rememberLibraryResult(revision) { repository.subscriptions() }
    WatchPane {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading("Subscriptions")
            LoadLibrary(result, "Opening subscriptions…") { channels ->
                if (channels.isEmpty()) {
                    StatusPanel("No subscriptions yet", "Open a channel and tap Subscribe to keep it here.")
                } else {
                    LazyColumn(contentPadding = libraryPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(channels, key = { it.id }) { channel ->
                            ChannelRow(channel.title, session.server.resolveMediaUrl(channel.thumbnailUrl), null) {
                                onChannel(channel.id)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChannelScreen(
    route: ChildRoute.Channel,
    repository: ChildRepository,
    session: ChildSession,
    revision: Int,
    onBack: () -> Unit,
    onOpen: (ChildRoute) -> Unit,
    onVideo: (Video, Boolean) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val result = rememberLibraryResult(revision) { repository.channel(route.id) }
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var local by remember(result.data) { mutableStateOf<ChannelPage?>(null) }
    WatchPane {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading("Channel", onBack)
            LoadLibrary(result, "Opening channel…") { response ->
                val page = local ?: response
                val channel = page.channel
                if (page.state == ChannelState.BLOCKED) {
                    StatusPanel("Channel unavailable", "Your grown-up controls the channels you can watch.")
                } else {
                    LazyColumn(contentPadding = libraryPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            session.server.resolveMediaUrl(channel.bannerUrl)?.let {
                                WatchImage(it, Modifier.fillMaxWidth().aspectRatio(3f).clip(WatchCardShape))
                            }
                            Row(
                                modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                session.server.resolveMediaUrl(channel.thumbnailUrl)?.let {
                                    WatchImage(it, Modifier.size(54.dp).clip(CircleShape))
                                }
                                Text(channel.title, style = MaterialTheme.typography.headlineMedium)
                            }
                            channel.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = WatchMuted, maxLines = 5, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    enabled = !working && (page.state == ChannelState.ALLOWED || !page.pendingRequest),
                                    onClick = {
                                        working = true
                                        scope.launch {
                                            try {
                                                if (page.state == ChannelState.ALLOWED) {
                                                    val next = !page.subscribed
                                                    childCall { repository.setSubscribed(route.id, next) }
                                                        .onSuccess { local = page.copy(subscribed = next); onChanged() }
                                                        .onFailure { onNotice(it.childMessage()) }
                                                } else {
                                                    childCall { repository.requestChannel(route.id, route.videoId) }
                                                        .onSuccess {
                                                            local = page.copy(pendingRequest = true)
                                                            onChanged()
                                                            onNotice("Request sent. You can check the answer in My requests.")
                                                        }
                                                        .onFailure { onNotice(it.childMessage()) }
                                                }
                                            } finally {
                                                working = false
                                            }
                                        }
                                    },
                                ) {
                                    Text(
                                        when {
                                            working -> "One moment…"
                                            page.pendingRequest && page.state == ChannelState.REQUESTABLE -> "Waiting for a grown-up"
                                            page.state == ChannelState.REQUESTABLE -> "Ask a parent"
                                            page.subscribed -> "Subscribed"
                                            else -> "Subscribe"
                                        },
                                    )
                                }
                                if (page.state == ChannelState.ALLOWED && session.profile.videoSearchTiles) {
                                    OutlinedButton(onClick = { onOpen(ChildRoute.Search(channel.id, channel.title)) }) {
                                        Text("Search this channel")
                                    }
                                }
                            }
                        }
                        if (page.state == ChannelState.REQUESTABLE) {
                            item {
                                Text(
                                    "A grown-up needs to approve this channel before you can watch its videos.",
                                    color = WatchMuted,
                                )
                            }
                        } else if (page.videos.isEmpty()) {
                            item { StatusPanel("No videos yet", "New videos from this channel will show up here.") }
                        } else {
                            items(page.videos, key = { it.id }) { video ->
                                VideoCard(
                                    video, session.server.resolveMediaUrl(video.thumbnailUrl),
                                    modifier = Modifier.fillMaxWidth(),
                                    onVideo = { onVideo(video, video.locked) },
                                    onChannel = { onOpen(ChildRoute.Channel(channel.id)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SearchScreen(
    repository: ChildRepository,
    session: ChildSession,
    channel: ChildRoute.Search?,
    revision: Int,
    onBack: (() -> Unit)?,
    onChannel: (String) -> Unit,
    onVideo: (Video, Boolean) -> Unit,
) {
    var draft by rememberSaveable(channel?.channelId) { mutableStateOf("") }
    var submitted by rememberSaveable(channel?.channelId) { mutableStateOf("") }
    var searchRevision by remember { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    val search = {
        if (draft.isNotBlank()) {
            focus.clearFocus()
            submitted = draft.trim()
            searchRevision += 1
        }
    }
    val result = if (submitted.isBlank()) null else rememberLibraryResult(
        Triple(submitted, searchRevision, revision),
    ) { repository.search(submitted, channel?.channelId) }
    WatchPane {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading(channel?.let { "Search ${it.channelTitle}" } ?: "Search", onBack)
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text(if (session.profile.videoSearchTiles) "Channels and videos" else "Channels") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = search, enabled = draft.isNotBlank() && result?.loading != true) {
                        Icon(Icons.Filled.Search, "Run search", tint = WatchCyan)
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (result?.loading != true) search() }),
            )
            if (result == null) {
                StatusPanel(
                    "What sounds good?",
                    if (session.profile.videoSearchTiles) "Find a favorite channel or look for a video."
                    else "Find a favorite channel or ask a grown-up about a new one.",
                )
            } else {
                LoadLibrary(result, "Looking for matches…") { matches: SearchResults ->
                    if (matches.channels.isEmpty() && (matches.videos.isEmpty() || !session.profile.videoSearchTiles)) {
                        StatusPanel("No matches", "Try a different search.")
                    } else {
                        LazyColumn(contentPadding = libraryPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (matches.channels.isNotEmpty()) item { SectionTitle("Channels") }
                            items(matches.channels.filterNot { it.state == ChannelState.BLOCKED }, key = { "channel:${it.id}" }) {
                                ChannelRow(
                                    it.title, session.server.resolveMediaUrl(it.thumbnailUrl),
                                    when {
                                        it.pendingRequest -> "Waiting for a grown-up"
                                        it.state == ChannelState.REQUESTABLE -> "Ask a parent"
                                        else -> null
                                    },
                                ) { onChannel(it.id) }
                            }
                            if (session.profile.videoSearchTiles && matches.videos.isNotEmpty()) {
                                item { SectionTitle("Videos") }
                                items(matches.videos, key = { "video:${it.id}" }) { video ->
                                    VideoCard(
                                        video, session.server.resolveMediaUrl(video.thumbnailUrl),
                                        modifier = Modifier.fillMaxWidth(),
                                        onVideo = { onVideo(video, video.locked) },
                                        onChannel = { onChannel(video.channelId) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RequestsScreen(
    repository: ChildRepository,
    session: ChildSession,
    revision: Int,
    onBack: () -> Unit,
    onChannel: (String) -> Unit,
) {
    val result = rememberLibraryResult(revision) { repository.requests() }
    WatchPane {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading("My requests", onBack)
            LoadLibrary(result, "Checking your requests…") { requests: List<ChannelRequest> ->
                if (requests.isEmpty()) {
                    StatusPanel("No requests yet", "When you ask for a new channel, the answer will show up here.")
                } else {
                    LazyColumn(contentPadding = libraryPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(requests, key = { it.id }) { request ->
                            ChannelRow(
                                request.channel.title,
                                session.server.resolveMediaUrl(request.channel.thumbnailUrl),
                                when (request.status) {
                                    RequestStatus.PENDING -> "Waiting for a grown-up"
                                    RequestStatus.APPROVED -> "Approved"
                                    RequestStatus.DENIED -> "Not this time"
                                },
                            ) { onChannel(request.channel.id) }
                        }
                    }
                }
            }
        }
    }
}

internal class LibraryResult<T> {
    var data by mutableStateOf<T?>(null)
    var failure by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var retry by mutableIntStateOf(0)
}

@Composable
internal fun <T : Any> rememberLibraryResult(key: Any?, request: suspend () -> T): LibraryResult<T> {
    val result = remember { LibraryResult<T>() }
    LaunchedEffect(key, result.retry) {
        result.loading = true
        result.failure = null
        childCall(request).onSuccess { result.data = it }.onFailure { result.failure = it.childMessage() }
        result.loading = false
    }
    return result
}

@Composable
internal fun <T : Any> LoadLibrary(result: LibraryResult<T>, message: String, content: @Composable (T) -> Unit) {
    val data = result.data
    val failure = result.failure
    when {
        result.loading -> LoadingPanel(message)
        failure != null -> StatusPanel("Couldn't open this yet", failure, action = "Try again", onAction = { result.retry += 1 })
        data != null -> content(data)
    }
}
