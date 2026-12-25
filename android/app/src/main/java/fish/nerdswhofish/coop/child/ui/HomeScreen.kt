package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.data.Channel
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.Discovery
import fish.nerdswhofish.coop.child.data.Video
import fish.nerdswhofish.coop.child.links.rememberCoopQrScanner
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var fetching by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(revision, reload, session.profile.channelDiscoveryEnabled) {
        fetching = true
        error = null
        try {
            coroutineScope {
                val feed = async { childCall { repository.feed(limit = 20) } }
                val subscriptions = async { childCall { repository.subscriptions() } }
                val discovery = async {
                    if (session.profile.channelDiscoveryEnabled) childCall { repository.discovery() }
                    else Result.success(emptyList())
                }
                feed.await().onSuccess {
                    videos = it.items
                    cursor = it.nextCursor
                }.onFailure { error = it.childMessage() }
                subscriptions.await().onSuccess { channels = it }
                discovery.await().onSuccess { discoveries = it }
            }
        } finally {
            fetching = false
        }
    }

    WatchPane {
        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WatchBrand(Modifier.size(43.dp))
                    Text(
                        "Cooper Watch",
                        modifier = Modifier.weight(1f).padding(start = 10.dp),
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
            item {
                Text("Hey, ${session.profile.name}!", style = MaterialTheme.typography.displaySmall)
            }
            if (fetching && videos.isEmpty() && discoveries.isEmpty()) {
                item { LoadingPanel("Finding your videos…") }
            }
            error?.let { message ->
                item {
                    StatusPanel(
                        "Couldn't load your videos", message, action = "Try again",
                        onAction = { reload += 1 },
                    )
                }
            }
            if (!fetching && error == null && videos.isEmpty() && discoveries.isEmpty()) {
                item {
                    StatusPanel(
                        "Your shelf is ready",
                        "Videos from your approved channels will show up here.",
                        action = "Check again",
                        onAction = { reload += 1 },
                    )
                }
            }
            videos.firstOrNull()?.let { feature ->
                item(key = "feature:${feature.id}") {
                    VideoCard(
                        feature, session.server.resolveMediaUrl(feature.thumbnailUrl),
                        modifier = Modifier.fillMaxWidth(),
                        featured = true,
                        onVideo = { onVideo(feature, false) },
                        onChannel = { onChannel(feature.channelId) },
                    )
                }
            }
            val subscribedIds = channels.mapTo(mutableSetOf()) { it.id }
            val subscribedVideos = videos.drop(1).filter { it.channelId in subscribedIds }.take(6)
            if (subscribedVideos.isNotEmpty()) {
                item { SectionTitle("From your subscriptions") }
                item { VideoShelf(subscribedVideos, session, onVideo, onChannel) }
            }
            if (session.profile.channelDiscoveryEnabled && discoveries.isNotEmpty()) {
                item { SectionTitle("Discover") }
                item {
                    DiscoveryShelf(discoveries, session, onVideo, onChannel)
                }
            }
            if (videos.size > 1) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("More for you", Modifier.weight(1f))
                        IconButton(onClick = { reload += 1 }, enabled = !fetching && !loadingMore) {
                            Icon(Icons.Filled.Refresh, "Reload recommendations", tint = WatchCyan)
                        }
                    }
                }
                items(videos.drop(1), key = { "feed:${it.id}" }) { video ->
                    VideoCard(
                        video, session.server.resolveMediaUrl(video.thumbnailUrl),
                        modifier = Modifier.fillMaxWidth(),
                        onVideo = { onVideo(video, false) },
                        onChannel = { onChannel(video.channelId) },
                    )
                }
            }
            cursor?.let { next ->
                item {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loadingMore && !fetching,
                        onClick = {
                            loadingMore = true
                            scope.launch {
                                try {
                                    childCall { repository.feed(limit = 20, cursor = next) }
                                        .onSuccess {
                                            if (cursor == next) {
                                                videos = (videos + it.items).distinctBy(Video::id)
                                                cursor = it.nextCursor?.takeUnless { value -> value == next }
                                            }
                                        }
                                        .onFailure { onNotice(it.childMessage()) }
                                } finally {
                                    loadingMore = false
                                }
                            }
                        },
                    ) { Text(if (loadingMore) "Finding more…" else "More videos") }
                }
            }
        }
    }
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
internal fun WatchPane(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 690.dp).fillMaxWidth()) { content() }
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
