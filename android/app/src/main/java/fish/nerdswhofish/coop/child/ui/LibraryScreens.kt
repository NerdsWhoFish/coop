package fish.nerdswhofish.coop.child.ui

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildFailure
import fish.nerdswhofish.coop.child.data.ChannelPage
import fish.nerdswhofish.coop.child.data.ChannelRequest
import fish.nerdswhofish.coop.child.data.ChannelState
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.Discovery
import fish.nerdswhofish.coop.child.data.RequestStatus
import fish.nerdswhofish.coop.child.data.SearchResults
import fish.nerdswhofish.coop.child.data.Video
import java.text.NumberFormat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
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
                modifier = Modifier.width(300.dp),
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
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(discoveries, key = { it.video.id }) { discovery ->
            DiscoveryCard(discovery, session, onVideo, Modifier.width(300.dp))
        }
    }
}

@Composable
internal fun DiscoveryHeading(title: String = "Discover") {
    Text(title, style = MaterialTheme.typography.titleLarge, color = WatchYellow)
    Text(
        "These match what you enjoy, but a grown-up still has to unlock the channel.",
        modifier = Modifier.padding(top = 5.dp, bottom = 12.dp),
        color = WatchMuted,
    )
}

@Composable
internal fun DiscoveryCard(
    discovery: Discovery,
    session: ChildSession,
    onVideo: (Video, Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val video = discovery.video
    VideoCard(
        video, session.server.resolveMediaUrl(video.thumbnailUrl),
        modifier = modifier.border(1.dp, WatchYellow.copy(alpha = 0.4f), WatchCardShape),
        locked = true,
        pending = discovery.pendingRequest,
        lockedAction = "Preview channel",
        footnote = if (discovery.pendingRequest) "${discovery.reason}\nWaiting for a grown-up" else discovery.reason,
        onVideo = { onVideo(video, true) },
        onChannel = { onVideo(video, true) },
    )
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
            RefreshableLibrary(result, "Opening subscriptions…") { channels ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = libraryPadding,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (channels.isEmpty()) {
                        item { StatusPanel("No subscriptions yet", "Open an approved channel and tap Subscribe.") }
                    }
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
    onRequested: (ChannelRequest) -> Unit,
) {
    val result = rememberLibraryResult(revision) { repository.channel(route.id) }
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    WatchPane(maxWidth = 980.dp) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading(result.data?.channel?.title ?: "Channel", onBack)
            RefreshableLibrary(result, "Opening channel…") { page ->
                val channel = page.channel
                if (page.state == ChannelState.BLOCKED) {
                    StatusPanel("Channel unavailable", ChildFailure.NOT_FOUND.childMessage)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(245.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = libraryPadding,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            session.server.resolveMediaUrl(channel.bannerUrl)?.let {
                                WatchImage(it, Modifier.fillMaxWidth().aspectRatio(5f).clip(WatchCardShape))
                            }
                            Row(
                                modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                session.server.resolveMediaUrl(channel.thumbnailUrl)?.let {
                                    WatchImage(it, Modifier.size(54.dp).clip(CircleShape))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(channel.title, style = MaterialTheme.typography.titleLarge)
                                    channel.subscriberCount?.let {
                                        Text(
                                            "${NumberFormat.getIntegerInstance().format(it)} YouTube subscribers",
                                            color = WatchMuted,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                            channel.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = WatchMuted, maxLines = 5, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (session.profile.videoSearchTiles) {
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { onOpen(ChildRoute.Search(channel.id, channel.title)) },
                                    ) {
                                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Text("Search ${channel.title}", Modifier.padding(start = 8.dp), maxLines = 2)
                                    }
                                }
                                Button(
                                    enabled = !working && !result.loading && (page.state == ChannelState.ALLOWED || !page.pendingRequest),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = when {
                                            page.subscribed -> WatchLime
                                            page.state == ChannelState.REQUESTABLE -> WatchYellow
                                            else -> WatchCyan
                                        },
                                        contentColor = WatchInk,
                                    ),
                                    onClick = {
                                        if (working || result.loading) return@Button
                                        working = true
                                        scope.launch {
                                            try {
                                                if (page.state == ChannelState.ALLOWED) {
                                                    val next = !page.subscribed
                                                    childCall { repository.setSubscribed(route.id, next) }
                                                        .onSuccess {
                                                            result.data = page.copy(subscribed = next)
                                                            onChanged()
                                                        }
                                                        .onFailure { onNotice(it.childMessage()) }
                                                } else {
                                                    childCall { repository.requestChannel(route.id, route.videoId) }
                                                        .onSuccess {
                                                            result.data = page.copy(pendingRequest = true)
                                                            onRequested(it)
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
                                            page.pendingRequest && page.state == ChannelState.REQUESTABLE -> "Asked"
                                            page.state == ChannelState.REQUESTABLE -> "Ask to watch"
                                            page.subscribed -> "Subscribed"
                                            else -> "Subscribe"
                                        },
                                    )
                                }
                            }
                        }
                        if (page.state == ChannelState.REQUESTABLE) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    "A grown-up needs to approve this channel before you can watch its videos.",
                                    color = WatchMuted,
                                )
                            }
                        } else if (page.videos.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                StatusPanel("No videos yet", "New videos from this channel will show up here.")
                            }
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
    state: SearchState,
    requests: List<ChannelRequest>,
    onBack: (() -> Unit)?,
    onChannel: (String) -> Unit,
    onVideo: (Video, Boolean) -> Unit,
    onRequested: (ChannelRequest) -> Unit,
    onNotice: (String) -> Unit,
    onClearScope: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val reconnect = rememberWatchReconnection()
    val latestRequests = remember(requests) {
        requests.asReversed().associate { it.channel.id to it.status }
    }
    val matches = state.matches
    val resultChannelIds = remember(matches) {
        matches?.let { (it.channels.map { channel -> channel.id } + it.videos.map(Video::channelId)).toSet() }.orEmpty()
    }
    val resolvedRequests = latestRequests.filter { (id, status) -> id in resultChannelIds && status != RequestStatus.PENDING }
    val pendingChannels = state.displayMatches?.channels.orEmpty()
        .filter { it.pendingRequest && it.id !in latestRequests }.map { it.id }.toSet() +
        latestRequests.filterValues { it == RequestStatus.PENDING }.keys

    LaunchedEffect(channel?.channelId) {
        if (channel != null && state.draft.isBlank()) focusRequester.requestFocus()
    }
    LaunchedEffect(state.responseVersion, resolvedRequests, reconnect) {
        if (matches != null && resolvedRequests.isNotEmpty()) {
            state.reconcile(matches, resolvedRequests.keys, repository::channel) { repository.watch(it).video }
        }
    }
    val search: () -> Unit = {
        if (state.draft.isNotBlank() && !state.loading) {
            focus.clearFocus()
            scope.launch { state.submit { repository.search(it, channel?.channelId) } }
        }
    }
    val ask: (Video) -> Unit = { video ->
        scope.launch {
            state.ask(video, video.channelId in pendingChannels, repository::requestChannel)
                ?.onSuccess(onRequested)?.onFailure { onNotice(it.childMessage()) }
        }
    }
    WatchPane(maxWidth = 980.dp) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading("Find something", onBack)
            OutlinedTextField(
                value = state.draft,
                onValueChange = { state.draft = it },
                label = {
                    Text(channel?.let { "Search ${it.channelTitle}" }
                        ?: if (session.profile.videoSearchTiles) "Channels and videos" else "Channels")
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(focusRequester),
                singleLine = true,
                trailingIcon = {
                    Row {
                        if (state.draft.isNotEmpty()) {
                            IconButton(onClick = { state.clear() }) {
                                Icon(Icons.Filled.Close, "Clear search")
                            }
                        }
                        IconButton(onClick = search, enabled = state.draft.isNotBlank() && !state.loading) {
                            Icon(Icons.Filled.Search, "Run search", tint = WatchCyan)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            if (channel != null) {
                OutlinedButton(
                    onClick = { (onClearScope ?: onBack)?.invoke() },
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                ) { Text("Search all channels") }
            }
            WatchRefresh(refreshing = state.loading && matches != null, onRefresh = search) {
                val displayMatches = state.displayMatches
                val channels = displayMatches?.channels.orEmpty().filterNot { it.state == ChannelState.BLOCKED }
                val videos = if (session.profile.videoSearchTiles) displayMatches?.videos.orEmpty() else emptyList()
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(245.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = libraryPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when {
                        state.failure != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                            StatusPanel(
                                "Couldn't search", state.failure.orEmpty(), action = "Try again", onAction = search,
                            )
                        }
                        matches == null && state.loading -> item(span = { GridItemSpan(maxLineSpan) }) {
                            LoadingPanel("Looking for matches…")
                        }
                        matches == null -> item(span = { GridItemSpan(maxLineSpan) }) {
                            StatusPanel(
                                "What sounds good?",
                                if (session.profile.videoSearchTiles) "Find a favorite channel or look for a video."
                                else "Find a favorite channel or ask a grown-up about a new one.",
                            )
                        }
                        channels.isEmpty() && videos.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                            StatusPanel("No matches", "Try a different search.")
                        }
                    }
                    if (channels.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Channels") }
                    }
                    items(channels, key = { "channel:${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { match ->
                        ChannelRow(
                            match.title, session.server.resolveMediaUrl(match.thumbnailUrl),
                            when {
                                match.id in pendingChannels -> "Waiting for a grown-up"
                                match.state == ChannelState.REQUESTABLE -> "Ask to watch"
                                else -> null
                            },
                        ) { onChannel(match.id) }
                    }
                    if (videos.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Videos") }
                    }
                    items(videos, key = { "video:${it.id}" }) { video ->
                        val pending = video.locked && video.channelId in pendingChannels
                        VideoCard(
                            video, session.server.resolveMediaUrl(video.thumbnailUrl),
                            modifier = Modifier.fillMaxWidth(),
                            pending = pending,
                            working = video.locked && video.channelId in state.asking,
                            enabled = !pending,
                            onVideo = {
                                if (video.locked) ask(video)
                                else onVideo(video, false)
                            },
                            onChannel = if (video.locked) null else {
                                { onChannel(video.channelId) }
                            },
                        )
                    }
                }
            }
        }
    }
}

internal class SearchState {
    var draft by mutableStateOf("")
    var matches by mutableStateOf<SearchResults?>(null)
        private set
    var displayMatches by mutableStateOf<SearchResults?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var asking by mutableStateOf(emptySet<String>())
        private set
    var responseVersion by mutableIntStateOf(0)
        private set
    private var generation = 0
    private var submitted = ""

    fun clear() {
        generation += 1
        draft = ""
        matches = null
        displayMatches = null
        failure = null
        loading = false
        submitted = ""
        responseVersion += 1
    }

    suspend fun submit(search: suspend (String) -> SearchResults) {
        val query = draft.trim()
        if (query.isEmpty() || loading) return
        val current = ++generation
        if (query != submitted) {
            matches = null
            displayMatches = null
        }
        submitted = query
        loading = true
        failure = null
        try {
            childCall { search(query) }.onSuccess {
                if (generation == current) {
                    displayMatches = it
                    matches = it
                    responseVersion += 1
                }
            }.onFailure {
                if (generation == current) failure = it.childMessage()
            }
        } finally {
            if (generation == current) loading = false
        }
    }

    suspend fun reconcile(
        source: SearchResults,
        channelIds: Set<String>,
        loadChannel: suspend (String) -> ChannelPage,
        loadVideo: suspend (String) -> Video,
    ) {
        val current = displayMatches ?: return
        val version = responseVersion
        val updated = reconcileSearchMatches(current, channelIds, loadChannel, loadVideo)
        if (matches === source && responseVersion == version) displayMatches = updated
    }

    suspend fun ask(
        video: Video,
        pending: Boolean,
        request: suspend (String, String) -> ChannelRequest,
    ): Result<ChannelRequest>? {
        val id = video.channelId
        if (!video.locked || pending || id in asking) return null
        asking += id
        try {
            return childCall { request(id, video.id) }
        } finally {
            asking -= id
        }
    }
}

internal suspend fun reconcileSearchMatches(
    matches: SearchResults,
    channelIds: Set<String>,
    loadChannel: suspend (String) -> ChannelPage,
    loadVideo: suspend (String) -> Video,
): SearchResults {
    val channels = matches.channels.associateByTo(linkedMapOf()) { it.id }
    val videos = matches.videos.associateByTo(linkedMapOf()) { it.id }
    for (id in channelIds) {
        val channelMatches = videos.values.filter { it.channelId == id }
        if (id !in channels && channelMatches.isEmpty()) continue
        val page = childCall { loadChannel(id) }
        val policy = page.getOrNull()
        when {
            policy?.state == ChannelState.BLOCKED || page.exceptionOrNull().isNotFound() -> {
                channels.remove(id)
                channelMatches.forEach { videos.remove(it.id) }
            }
            policy != null -> {
                channels[id]?.let { channels[id] = it.copy(state = policy.state, pendingRequest = policy.pendingRequest) }
                if (policy.state == ChannelState.ALLOWED) {
                    val watchable = policy.videos.associateBy { it.id }
                    for (video in channelMatches) {
                        val inChannel = watchable[video.id]
                        if (inChannel != null) {
                            videos[video.id] = inChannel
                        } else {
                            // The channel page is paginated. Recheck the exact video before clearing its lock.
                            val refreshed = childCall { loadVideo(video.id) }
                            refreshed.onSuccess { videos[video.id] = it }
                                .onFailure { if (it.isNotFound()) videos.remove(video.id) }
                        }
                    }
                } else {
                    channelMatches.filterNot { it.locked }.forEach { videos.remove(it.id) }
                }
            }
        }
    }
    return SearchResults(channels.values.toList(), videos.values.toList())
}

@Composable
internal fun RequestsScreen(
    repository: ChildRepository,
    revision: Int,
    onBack: () -> Unit,
) {
    val result = rememberLibraryResult(revision) { repository.requests() }
    WatchPane {
        Column(Modifier.fillMaxSize()) {
            ScreenHeading("My requests", onBack)
            RefreshableLibrary(result, "Checking your requests…") { requests ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = libraryPadding,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (requests.isEmpty()) {
                        item {
                            StatusPanel("No asks yet", "When you ask for a locked channel, the answer will show up here.")
                        }
                    }
                    items(requests, key = { it.id }) { request -> RequestRow(request) }
                }
            }
        }
    }
}

@Composable
private fun RequestRow(request: ChannelRequest) {
    val (icon, label, tint) = when (request.status) {
        RequestStatus.PENDING -> Triple(Icons.Filled.Schedule, "Waiting for a grown-up", WatchYellow)
        RequestStatus.APPROVED -> Triple(Icons.Filled.CheckCircle, "Approved", WatchLime)
        RequestStatus.DENIED -> Triple(Icons.Filled.Cancel, "Not this time", MaterialTheme.colorScheme.error)
    }
    Surface(Modifier.fillMaxWidth(), shape = WatchCardShape, color = WatchPanel) {
        Row(
            Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = tint)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(request.channel.title, style = MaterialTheme.typography.titleMedium)
                Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private class LibraryResult<T> {
    var data by mutableStateOf<T?>(null)
    var failure by mutableStateOf<Throwable?>(null)
    var loading by mutableStateOf(true)
    var retry by mutableIntStateOf(0)
        private set

    fun reload() {
        if (!loading) {
            loading = true
            retry += 1
        }
    }
}

@Composable
private fun <T : Any> rememberLibraryResult(key: Any?, request: suspend () -> T): LibraryResult<T> {
    val result = remember { LibraryResult<T>() }
    val reconnect = rememberWatchReconnection()
    LaunchedEffect(reconnect) {
        if (reconnect > 0 && result.failure != null) result.reload()
    }
    LaunchedEffect(key, result.retry) {
        result.loading = true
        result.failure = null
        try {
            childCall(request).onSuccess { result.data = it }.onFailure {
                if (!it.isConnectionFailure()) result.data = null
                result.failure = it
            }
        } finally {
            result.loading = false
        }
    }
    return result
}

@Composable
private fun <T : Any> RefreshableLibrary(result: LibraryResult<T>, message: String, content: @Composable (T) -> Unit) {
    val data = result.data
    val failure = result.failure
    WatchRefresh(refreshing = result.loading && data != null, onRefresh = result::reload) {
        if (data != null && failure == null) {
            content(data)
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    if (failure == null) {
                        LoadingPanel(message)
                    } else {
                        StatusPanel("Couldn't open this yet", failure.childMessage(), action = "Try again", onAction = result::reload)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchRefresh(refreshing: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { content() }
}

@Composable
internal fun rememberWatchReconnection(): Int {
    val manager = LocalContext.current.getSystemService(ConnectivityManager::class.java)
    val count by produceState(0, manager) {
        if (manager == null) return@produceState
        callbackFlow {
            var connected = manager.activeNetwork
            var validated = manager.getNetworkCapabilities(connected)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
                    val nowValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    if (network != connected || (nowValidated && !validated)) trySend(Unit)
                    connected = network
                    validated = nowValidated
                }

                override fun onLost(network: Network) {
                    if (connected == network) {
                        connected = null
                        validated = false
                    }
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            awaitClose { manager.unregisterNetworkCallback(callback) }
        }.collect { value += 1 }
    }
    return count
}

internal fun Throwable?.isConnectionFailure(): Boolean =
    (this as? ChildApiException)?.kind == ChildFailure.CONNECTION

private fun Throwable?.isNotFound(): Boolean =
    (this as? ChildApiException)?.kind == ChildFailure.NOT_FOUND
