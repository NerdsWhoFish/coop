package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val shuffleSession = rememberSaveable { UUID.randomUUID().toString() }
    var videos by remember { mutableStateOf<List<Video>>(emptyList()) }
    var offset by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var ended by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val pager = rememberPagerState(pageCount = { videos.size })
    val scope = rememberCoroutineScope()
    val needsPage = videos.isEmpty() || pager.settledPage >= videos.size - 2

    LaunchedEffect(needsPage, offset, retry) {
        if (!needsPage || ended || error != null) return@LaunchedEffect
        loading = true
        childCall { repository.shorts(shuffleSession, offset, limit = 8) }
            .onSuccess { page ->
                videos = videos + page
                ended = page.size < 8
                offset += page.size
            }
            .onFailure { error = it.childMessage() }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            Box(Modifier.weight(1f)) { ScreenHeading("Shorts") }
            if (videos.isNotEmpty()) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.settledPage - 1) } },
                    enabled = pager.settledPage > 0 && !pager.isScrollInProgress,
                ) { Icon(Icons.Filled.KeyboardArrowUp, "Previous short", tint = WatchCyan) }
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.settledPage + 1) } },
                    enabled = pager.settledPage < videos.lastIndex && !pager.isScrollInProgress,
                ) { Icon(Icons.Filled.KeyboardArrowDown, "Next short", tint = WatchCyan) }
            }
        }
        val message = error
        when {
            videos.isEmpty() && loading -> LoadingPanel("Finding Shorts…")
            videos.isEmpty() && message != null -> StatusPanel(
                "Couldn't open Shorts", message, action = "Try again", onAction = { error = null; retry += 1 },
            )
            videos.isEmpty() -> StatusPanel("No Shorts yet", "Shorts from your approved channels will show up here.")
            else -> {
                VerticalPager(
                    state = pager,
                    key = { it },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { index ->
                    val video = videos[index]
                    if (index == pager.settledPage) {
                        ShortBody(
                            video.id, repository, session, leases, onOpen, onChanged, onNotice,
                        )
                    } else {
                        WatchImage(session.server.resolveMediaUrl(video.thumbnailUrl), Modifier.fillMaxSize())
                    }
                }
                if (message != null && pager.settledPage >= videos.lastIndex) {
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
        ShortBody(videoId, repository, session, leases, onOpen, onChanged, onNotice)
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
) {
    var failure by remember(videoId) { mutableStateOf<Throwable?>(null) }
    var reload by remember(videoId) { mutableIntStateOf(0) }
    var page by remember(videoId) { mutableStateOf<WatchPage?>(null) }

    LaunchedEffect(videoId, reload) {
        failure = null
        childCall { repository.watch(videoId) }
            .onSuccess { page = it }
            .onFailure { failure = it }
    }

    val current = page
    val error = failure
    when {
        error != null -> UnavailableVideo(videoId, error, repository, onOpen, onNotice) { reload += 1 }
        current == null -> LoadingPanel("Opening Short…")
        else -> BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val detailsHeight = (maxHeight - 200.dp).coerceIn(56.dp, 195.dp)
            Column(
                Modifier.widthIn(max = 570.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlayerSurface(
                    current.video, session, leases,
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().weight(1f),
                    onVideoLink = { if (it != videoId) onOpen(ChildRoute.Watch(it)) },
                )
                Column(
                    Modifier.fillMaxWidth().heightIn(max = detailsHeight)
                        .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        current.video.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChannelLink(current.video.channelTitle, onClick = { onOpen(ChildRoute.Channel(current.video.channelId)) })
                    WatchActions(current, repository, onChanged, onNotice)
                }
            }
        }
    }
}
