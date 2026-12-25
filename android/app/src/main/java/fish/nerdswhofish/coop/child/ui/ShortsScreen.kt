package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildFailure
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.Video
import fish.nerdswhofish.coop.child.data.WatchPage
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
internal fun ShortsScreen(
    repository: ChildRepository,
    session: ChildSession,
    leases: PlaybackLeases,
    onOpen: (ChildRoute) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var shuffleSession by remember { mutableStateOf(UUID.randomUUID().toString()) }
    key(shuffleSession) {
        ShortsFeed(
            shuffleSession, repository, session, leases, onOpen, onChanged, onNotice,
            onShuffle = { shuffleSession = UUID.randomUUID().toString() },
        )
    }
}

@Composable
private fun ShortsFeed(
    shuffleSession: String,
    repository: ChildRepository,
    session: ChildSession,
    leases: PlaybackLeases,
    onOpen: (ChildRoute) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
    onShuffle: () -> Unit,
) {
    var queue by remember { mutableStateOf(ShortsQueue()) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var unavailableMessage by remember { mutableStateOf<String?>(null) }
    val entries = queue.entries
    val pager = rememberPagerState(pageCount = { queue.entries.size })
    val scope = rememberCoroutineScope()
    val needsPage = pager.settledPage >= entries.size - 3

    LaunchedEffect(needsPage, queue.nextOffset, retry) {
        if (!needsPage || queue.exhausted || error != null) return@LaunchedEffect
        childCall { repository.shorts(shuffleSession, queue.nextOffset, limit = 8) }
            .onSuccess { page -> queue = queue.append(page) }
            .onFailure { error = it.childMessage() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            Box(Modifier.weight(1f)) { ScreenHeading("Shorts") }
            IconButton(onClick = onShuffle) { Icon(Icons.Filled.Shuffle, "Shuffle Shorts", tint = WatchCyan) }
            if (entries.isNotEmpty()) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.settledPage - 1) } },
                    enabled = pager.settledPage > 0 && !pager.isScrollInProgress,
                ) { Icon(Icons.Filled.KeyboardArrowUp, "Previous short", tint = WatchCyan) }
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.settledPage + 1) } },
                    enabled = pager.settledPage < entries.lastIndex && !pager.isScrollInProgress,
                ) { Icon(Icons.Filled.KeyboardArrowDown, "Next short", tint = WatchCyan) }
            }
        }
        unavailableMessage?.let { message ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    message,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
                IconButton(onClick = { unavailableMessage = null }) {
                    Icon(Icons.Filled.Close, "Dismiss message", tint = WatchCyan)
                }
            }
        }
        val message = error
        when {
            entries.isEmpty() && message != null -> StatusPanel(
                "Couldn't open Shorts", message, action = "Try again", onAction = { error = null; retry += 1 },
            )
            entries.isEmpty() && !queue.exhausted -> LoadingPanel("Finding Shorts…")
            entries.isEmpty() -> StatusPanel(
                "No Shorts yet", "Shorts from your approved channels will show up here.",
                action = "Try again", onAction = onShuffle,
            )
            else -> {
                VerticalPager(
                    state = pager,
                    key = { entries[it].offset },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { index ->
                    val video = entries[index].video
                    if (index == pager.settledPage) {
                        val skip: (String) -> Unit = { notice ->
                            val active = queue.entries.getOrNull(pager.settledPage)
                            queue = queue.remove(video.id)
                            if (active?.video?.id == video.id) {
                                pager.requestScrollToPage(queue.nextPageAfter(active.offset))
                            }
                            unavailableMessage = notice
                        }
                        ShortBody(
                            video.id, repository, session, leases, onOpen, onChanged, onNotice,
                            preview = video,
                            onBlocked = { skip(PlaybackStop.Blocked.message) },
                            onUnavailable = skip,
                        )
                    } else {
                        ShortPlayerFrame(Modifier.fillMaxSize()) { playerModifier ->
                            WatchImage(session.server.resolveMediaUrl(video.thumbnailUrl), playerModifier)
                        }
                    }
                }
                if (message != null && pager.settledPage >= entries.lastIndex) {
                    TextButton(onClick = { error = null; retry += 1 }) { Text("Retry loading more Shorts") }
                }
            }
        }
    }
}

@Composable
internal fun SingleShortScreen(
    videoId: String,
    repository: ChildRepository,
    session: ChildSession,
    leases: PlaybackLeases,
    onBack: () -> Unit,
    onOpen: (ChildRoute) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeading("Shorts", onBack)
        ShortBody(
            videoId, repository, session, leases, onOpen, onChanged, onNotice,
        )
    }
}

@Composable
private fun ShortPlayerFrame(modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Keep the iframe's minimum viewport on short screens. YouTube letterboxes the video.
        val width = (maxHeight * 9 / 16).coerceIn(200.dp.coerceAtMost(maxWidth), maxWidth)
        val height = (width * 16 / 9).coerceAtMost(maxHeight)
        content(Modifier.width(width).height(height))
    }
}

@Composable
private fun ShortBody(
    videoId: String,
    repository: ChildRepository,
    session: ChildSession,
    leases: PlaybackLeases,
    onOpen: (ChildRoute) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
    onBlocked: () -> Unit = {},
    preview: Video? = null,
    onUnavailable: ((String) -> Unit)? = null,
) {
    var failure by remember(videoId) { mutableStateOf<Throwable?>(null) }
    var reload by remember(videoId) { mutableIntStateOf(0) }
    var page by remember(videoId) { mutableStateOf<WatchPage?>(null) }
    val skipUnavailable by rememberUpdatedState(onUnavailable)

    LaunchedEffect(videoId, reload) {
        failure = null
        childCall { repository.watch(videoId) }
            .onSuccess { page = it }
            .onFailure { exception ->
                failure = exception
                when ((exception as? ChildApiException)?.kind) {
                    ChildFailure.NOT_FOUND, ChildFailure.FORBIDDEN ->
                        skipUnavailable?.invoke("This Short is no longer available.")
                    else -> Unit
                }
            }
    }

    val current = page
    val error = failure
    when {
        error != null -> UnavailableVideo(videoId, error, repository, onOpen, onNotice) { reload += 1 }
        current == null -> ShortPlayerFrame(Modifier.fillMaxSize()) { playerModifier ->
            if (preview != null) {
                WatchImage(session.server.resolveMediaUrl(preview.thumbnailUrl), playerModifier)
            }
            LoadingPanel("Opening Short…")
        }
        else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            ShortPlayerFrame(Modifier.fillMaxWidth().weight(1f)) { playerModifier ->
                PlayerSurface(
                    current.video, session, leases,
                    modifier = playerModifier,
                    onVideoLink = { if (it != videoId) onOpen(ChildRoute.Watch(it)) },
                    loop = true,
                    onBlocked = onBlocked,
                )
            }
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        current.video.title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChannelLink(
                        current.video.channelTitle,
                        modifier = Modifier.weight(1f, fill = false),
                        onClick = { onOpen(ChildRoute.Channel(current.video.channelId)) },
                    )
                }
                WatchActions(current, repository, onChanged, onNotice, showSubscription = false)
            }
        }
    }
}
