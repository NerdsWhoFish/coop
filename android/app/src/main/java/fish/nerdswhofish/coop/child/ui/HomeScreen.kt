package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.Discovery
import fish.nerdswhofish.coop.child.data.Video
import fish.nerdswhofish.coop.child.links.rememberCoopQrScanner
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

private enum class HomeSection(val title: String, val compactTitle: String = title) {
    RECOMMENDATIONS("Recommendations", "For you"),
    SUBSCRIPTIONS("Subscriptions", "Subs"),
    DISCOVER("Discover", "Explore"),
}

@Composable
internal fun HomeScreen(
    repository: ChildRepository,
    session: ChildSession,
    revision: Int,
    onVideo: (Video, Boolean) -> Unit,
    onChannel: (String) -> Unit,
    onRequests: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var videos by remember { mutableStateOf<List<Video>>(emptyList()) }
    var discoveries by remember { mutableStateOf<List<Discovery>>(emptyList()) }
    var subscribedIds by remember { mutableStateOf(emptySet<String>()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var fetching by remember { mutableStateOf(true) }
    var pageLoad by remember { mutableStateOf<Job?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var section by rememberSaveable { mutableStateOf(HomeSection.RECOMMENDATIONS) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val reconnect = rememberWatchReconnection()
    val loadingMore = pageLoad?.isActive == true
    val shuffle: () -> Unit = {
        if (!fetching) {
            fetching = true
            reload += 1
            scope.launch { list.scrollToItem(0) }
        }
    }

    val loadMore: (String) -> Unit = { next ->
        if (pageLoad == null && !fetching && cursor == next) {
            pageLoad = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    childCall { repository.feed(cursor = next) }
                        .onSuccess {
                            videos = (videos + it.items).distinctBy(Video::id)
                            cursor = it.nextCursor?.takeUnless { value -> value == next }
                        }
                        .onFailure { onNotice(it.childMessage()) }
                } finally {
                    if (pageLoad === currentCoroutineContext()[Job]) pageLoad = null
                }
            }
            pageLoad?.start()
        }
    }

    LaunchedEffect(reconnect) {
        if (reconnect > 0 && error != null) shuffle()
    }
    LaunchedEffect(revision, reload, session.profile.channelDiscoveryEnabled) {
        pageLoad?.cancel()
        pageLoad = null
        fetching = true
        error = null
        try {
            coroutineScope {
                val feed = async { childCall { repository.feed() } }
                val subscriptions = async { childCall { repository.subscriptions() } }
                val discovery = async {
                    if (session.profile.channelDiscoveryEnabled) childCall { repository.discovery() }
                    else Result.success(emptyList())
                }
                feed.await().onSuccess {
                    videos = it.items
                    cursor = it.nextCursor
                }.onFailure { error = it }
                subscriptions.await()
                    .onSuccess { channels -> subscribedIds = channels.mapTo(mutableSetOf()) { it.id } }
                    .onFailure { if (error == null) error = it }
                discoveries = discovery.await().getOrDefault(emptyList())
            }
        } finally {
            fetching = false
        }
    }

    val subscribedVideos = remember(videos, subscribedIds) { videos.filter { it.channelId in subscribedIds } }
    val visibleDiscoveries = if (session.profile.channelDiscoveryEnabled) discoveries else emptyList()
    val empty = videos.isEmpty() && visibleDiscoveries.isEmpty()
    WatchPane(maxWidth = 1080.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val compact = maxWidth < 360.dp
            WatchRefresh(refreshing = fetching && !empty, onRefresh = shuffle) {
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        horizontal = if (compact) 10.dp else if (wide) 24.dp else 16.dp,
                        vertical = if (compact) 8.dp else 18.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else if (wide) 24.dp else 16.dp),
                ) {
                    item { HomeToolbar(repository, session, onRequests, onNotice, compact) }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Hey, ${session.profile.name}!",
                                modifier = Modifier.weight(1f),
                                style = if (compact) MaterialTheme.typography.headlineSmall
                                else MaterialTheme.typography.displaySmall,
                            )
                            IconButton(onClick = shuffle, enabled = !fetching) {
                                Icon(Icons.Filled.Shuffle, "Shuffle recommendations", tint = WatchCyan)
                            }
                        }
                    }
                    val failure = error
                    when {
                        failure != null -> item {
                            StatusPanel("Couldn't load your videos", failure.childMessage(), action = "Try again", onAction = shuffle)
                        }
                        fetching && empty -> item { LoadingPanel("Finding your videos…") }
                        empty -> item {
                            StatusPanel(
                                "Your shelf is ready",
                                "Videos from your approved channels will show up here.",
                                action = "Check again",
                                onAction = shuffle,
                            )
                        }
                    }
                    if (!empty) {
                        if (wide) {
                            item {
                                HomeVideoShelf(
                                    "Recommendations", videos, "Recommendations will appear as you watch.",
                                    session, onVideo, onChannel,
                                )
                            }
                            item {
                                HomeVideoShelf(
                                    "Subscriptions", subscribedVideos, "Subscribe to a channel to keep its videos here.",
                                    session, onVideo, onChannel,
                                )
                            }
                            if (visibleDiscoveries.isNotEmpty()) {
                                item {
                                    DiscoveryHeading()
                                    DiscoveryShelf(visibleDiscoveries, session, onVideo)
                                }
                            }
                        } else {
                            item { HomeSectionPicker(section) { section = it } }
                            when (section) {
                                HomeSection.RECOMMENDATIONS -> homeVideoList(
                                    videos, "Recommendations are warming up", "Watch a few videos to help Coop learn what you enjoy.",
                                    session, onVideo, onChannel,
                                )
                                HomeSection.SUBSCRIPTIONS -> homeVideoList(
                                    subscribedVideos, "No videos from subscriptions yet",
                                    "Open a channel and tap Subscribe to keep its videos here.", session, onVideo, onChannel,
                                )
                                HomeSection.DISCOVER -> {
                                    if (visibleDiscoveries.isEmpty()) {
                                        item { StatusPanel("Nothing new right now", "New channel ideas will show up here.") }
                                    } else {
                                        item { DiscoveryHeading() }
                                        items(visibleDiscoveries, key = { "discover:${it.video.id}" }) { discovery ->
                                            DiscoveryCard(discovery, session, onVideo)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    cursor?.takeIf { wide || section == HomeSection.RECOMMENDATIONS }?.let { next ->
                        item {
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !loadingMore && !fetching,
                                onClick = { loadMore(next) },
                            ) { Text(if (loadingMore) "Finding more…" else "More videos") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeToolbar(
    repository: ChildRepository,
    session: ChildSession,
    onRequests: () -> Unit,
    onNotice: (String) -> Unit,
    compact: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        WatchBrand(Modifier.size(if (compact) 32.dp else 43.dp))
        Text(
            if (compact) "Cooper" else "Cooper Watch",
            modifier = Modifier.weight(1f).padding(start = 8.dp)
                .clearAndSetSemantics { contentDescription = "Cooper Watch" },
            style = MaterialTheme.typography.titleMedium,
            color = WatchText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRequests) {
            Icon(Icons.Filled.Notifications, "My requests", tint = WatchCyan)
        }
        ProfileOptions(repository, session, onNotice)
    }
}

private fun LazyListScope.homeVideoList(
    videos: List<Video>,
    emptyTitle: String,
    emptyMessage: String,
    session: ChildSession,
    onVideo: (Video, Boolean) -> Unit,
    onChannel: (String) -> Unit,
) {
    if (videos.isEmpty()) item { StatusPanel(emptyTitle, emptyMessage) }
    items(videos, key = { "feed:${it.id}" }) { video ->
        VideoCard(
            video, session.server.resolveMediaUrl(video.thumbnailUrl),
            modifier = Modifier.fillMaxWidth(),
            onVideo = { onVideo(video, video.locked) },
            onChannel = { onChannel(video.channelId) },
        )
    }
}

@Composable
private fun HomeSectionPicker(selected: HomeSection, onSelected: (HomeSection) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 400.dp * fontScale
        val row = Modifier.fillMaxWidth().then(
            if (maxWidth < 208.dp * fontScale) Modifier.horizontalScroll(rememberScrollState())
            else Modifier,
        )
        SingleChoiceSegmentedButtonRow(row) {
            HomeSection.entries.forEachIndexed { index, section ->
                SegmentedButton(
                    selected = selected == section,
                    onClick = { onSelected(section) },
                    shape = SegmentedButtonDefaults.itemShape(index, HomeSection.entries.size),
                    icon = {},
                ) {
                    Text(
                        if (compact) section.compactTitle else section.title,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = section.title },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeVideoShelf(
    title: String,
    videos: List<Video>,
    emptyMessage: String,
    session: ChildSession,
    onVideo: (Video, Boolean) -> Unit,
    onChannel: (String) -> Unit,
) {
    SectionTitle(title, Modifier.padding(bottom = 12.dp))
    if (videos.isEmpty()) Text(emptyMessage, color = WatchMuted)
    else VideoShelf(videos, session, onVideo, onChannel)
}

@Composable
private fun ProfileOptions(
    repository: ChildRepository,
    session: ChildSession,
    onNotice: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var unlink by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var computerLink by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scan = rememberCoopQrScanner(onCode = { computerLink = it })
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.AccountCircle, "Profile options", tint = WatchViolet)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Link a computer") },
                enabled = session.profile.webLinkingEnabled && !working,
                onClick = { expanded = false; scan() },
            )
            DropdownMenuItem(
                text = { Text("Unpair this device") },
                enabled = session.profile.allowSelfUnpair && !working,
                onClick = { expanded = false; unlink = true },
            )
        }
    }
    if (unlink) {
        AlertDialog(
            onDismissRequest = { unlink = false },
            title = { Text("Unpair this device?") },
            text = { Text("You'll need a new pairing code to use Cooper Watch on this device again.") },
            confirmButton = {
                TextButton(
                    enabled = session.profile.allowSelfUnpair && !working,
                    onClick = {
                        unlink = false
                        working = true
                        scope.launch {
                            try {
                                childCall { repository.unpair() }.onFailure { onNotice(it.childMessage()) }
                            } finally {
                                working = false
                            }
                        }
                    },
                ) { Text("Unpair") }
            },
            dismissButton = { TextButton(onClick = { unlink = false }) { Text("Cancel") } },
        )
    }
    computerLink?.let { link ->
        AlertDialog(
            onDismissRequest = { computerLink = null },
            title = { Text("Link this computer?") },
            text = { Text("Only approve the code if you can see it on a computer you trust.") },
            confirmButton = {
                TextButton(
                    enabled = session.profile.webLinkingEnabled && !working,
                    onClick = {
                        computerLink = null
                        working = true
                        scope.launch {
                            try {
                                childCall { repository.approveWebLink(link) }
                                    .onSuccess { onNotice("Computer linked. It can now use your Coop profile.") }
                                    .onFailure { onNotice(it.childMessage()) }
                            } finally {
                                working = false
                            }
                        }
                    },
                ) { Text("Link computer") }
            },
            dismissButton = { TextButton(onClick = { computerLink = null }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun WatchPane(maxWidth: Dp = 690.dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}

@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier = modifier,
        color = WatchCyan,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Black,
    )
}
