package fish.nerdswhofish.coop.child.ui

import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildFailure
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.Discovery
import fish.nerdswhofish.coop.child.data.Reaction
import fish.nerdswhofish.coop.child.data.Video
import fish.nerdswhofish.coop.child.data.WatchPage
import fish.nerdswhofish.coop.child.player.CooperPlayer
import fish.nerdswhofish.coop.child.player.PlaybackState
import kotlinx.coroutines.launch

@Composable
internal fun WatchScreen(
    videoId: String,
    repository: ChildRepository,
    session: ChildSession,
    leases: PlaybackLeases,
    onBack: () -> Unit,
    onOpen: (ChildRoute) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var page by remember(videoId) { mutableStateOf<WatchPage?>(null) }
    var failure by remember(videoId) { mutableStateOf<Throwable?>(null) }
    var reload by remember(videoId) { mutableIntStateOf(0) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var requestedFullscreen by remember(videoId, landscape) { mutableStateOf<Boolean?>(null) }
    val fullscreen = requestedFullscreen ?: landscape

    BackHandler(enabled = fullscreen && page != null) { requestedFullscreen = false }
    LaunchedEffect(videoId, reload) {
        failure = null
        childCall { repository.watch(videoId) }
            .onSuccess { page = it }
            .onFailure { failure = it }
    }

    Column(
        Modifier.fillMaxSize().then(if (fullscreen) Modifier.background(Color.Black) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 900.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = WatchCyan)
            }
            Text(
                page?.video?.title ?: "Watch",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (page != null) {
                IconButton(onClick = { requestedFullscreen = !fullscreen }) {
                    Icon(
                        if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        if (fullscreen) "Exit fullscreen" else "Fullscreen",
                        tint = WatchCyan,
                    )
                }
            }
        }
        val current = page
        val error = failure
        if (current == null) {
            if (error == null) LoadingPanel("Opening video…")
            else UnavailableVideo(videoId, error, repository, onOpen, onNotice, onRetry = { reload += 1 })
        } else {
            BoxWithConstraints(
                if (fullscreen) Modifier.fillMaxWidth().weight(1f)
                else Modifier.widthIn(max = if (landscape) 600.dp else 690.dp).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val height = if (landscape) (maxWidth * 9 / 16).coerceIn(200.dp, 225.dp)
                else (maxWidth * 9 / 16).coerceIn(200.dp, 420.dp)
                PlayerSurface(
                    current.video, session, leases,
                    modifier = Modifier.fillMaxWidth().then(
                        if (fullscreen) Modifier.fillMaxHeight() else Modifier.height(height),
                    ),
                    onVideoLink = { if (it != videoId) onOpen(ChildRoute.Watch(it)) },
                )
            }
            if (!fullscreen) {
                WatchDetails(current, repository, session, onOpen, onChanged, onNotice, Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun PlayerSurface(
    video: Video,
    session: ChildSession,
    leases: PlaybackLeases,
    modifier: Modifier = Modifier,
    onVideoLink: (String) -> Unit,
) {
    var playerState by remember(video.id) { mutableStateOf(PlaybackState.LOADING) }
    var blocked by remember(video.id) { mutableStateOf<PlaybackStop?>(null) }
    var grant by remember(video.id) { mutableStateOf<Any?>(null) }
    val watchTime = remember(video.id) { WatchTime() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val playerFailed = playerState.failed
    val canWatch by rememberUpdatedState(grant != null && blocked == null && !playerFailed)
    LaunchedEffect(lifecycle, video.id, blocked, playerFailed) {
        if (blocked == null && !playerFailed) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                leases.maintain(
                    video.id,
                    watchTime,
                    onGranted = { granted -> grant = if (granted) Any() else null },
                    onStopped = { blocked = it },
                )
            }
        }
    }

    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val issue = blocked
        if (issue != null) {
            StatusPanel(
                "Playback stopped", issue.message,
                action = "Check playback".takeIf { issue is PlaybackStop.Failed },
                onAction = { playerState = PlaybackState.LOADING; blocked = null },
            )
        } else if (playerState == PlaybackState.UPDATE_REQUIRED) {
            StatusPanel(
                "This device needs a browser update",
                "Ask a grown-up to update Android System WebView and Chrome in Google Play, then reopen Cooper Watch.",
            )
        } else if (playerFailed) {
            StatusPanel(
                "Couldn't play this video",
                "Check your connection or pick something else to watch.",
                action = "Try again",
                onAction = { playerState = PlaybackState.LOADING },
            )
        } else {
            CooperPlayer(
                videoId = video.id,
                grant = grant,
                modifier = Modifier.fillMaxSize(),
                onPlaybackState = {
                    playerState = it
                    watchTime.playing(canWatch && it == PlaybackState.PLAYING)
                },
                onVideoLink = onVideoLink,
            )
            AnimatedVisibility(
                visible = playerState == PlaybackState.LOADING,
                exit = fadeOut(),
                modifier = Modifier.matchParentSize(),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    WatchImage(session.server.resolveMediaUrl(video.thumbnailUrl), Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
                    LoadingPanel("Loading video…")
                }
            }
        }
    }
}

@Composable
internal fun UnavailableVideo(
    videoId: String,
    exception: Throwable,
    repository: ChildRepository,
    onOpen: (ChildRoute) -> Unit,
    onNotice: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val unavailable = (exception as? ChildApiException)?.kind.let {
        it == ChildFailure.NOT_FOUND || it == ChildFailure.FORBIDDEN
    }
    if (checking) LoadingPanel("Checking the channel…")
    else StatusPanel(
        "Video unavailable",
        exception.childMessage(),
        action = if (unavailable) "Check channel" else "Try again",
        onAction = {
            if (!unavailable) onRetry()
            else {
                checking = true
                scope.launch {
                    try {
                        childCall { repository.locateVideoChannel(videoId) }
                            .onSuccess { onOpen(ChildRoute.Channel(it, videoId)) }
                            .onFailure { onNotice(it.childMessage()) }
                    } finally {
                        checking = false
                    }
                }
            }
        },
    )
}

@Composable
private fun WatchDetails(
    page: WatchPage,
    repository: ChildRepository,
    session: ChildSession,
    onOpen: (ChildRoute) -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var next by remember(page.video.id) { mutableStateOf<List<Video>>(emptyList()) }
    var discoveries by remember(page.video.id) { mutableStateOf<List<Discovery>>(emptyList()) }
    LaunchedEffect(page.video.id) {
        childCall { repository.feed(limit = 13) }.onSuccess { feed ->
            next = feed.items.filterNot { it.id == page.video.id }.take(12)
        }
    }
    LaunchedEffect(page.video.id, session.profile.channelDiscoveryEnabled) {
        if (session.profile.channelDiscoveryEnabled) {
            childCall { repository.discovery() }.onSuccess { items ->
                discoveries = items.filterNot { it.video.id == page.video.id }
            }
        } else discoveries = emptyList()
    }

    LazyColumn(
        modifier.widthIn(max = 690.dp).fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(page.video.title, style = MaterialTheme.typography.titleLarge)
            ChannelLink(page.video.channelTitle, onClick = { onOpen(ChildRoute.Channel(page.video.channelId)) })
            WatchActions(page, repository, onChanged, onNotice)
        }
        if (next.isNotEmpty()) {
            item { SectionTitle("Watch next") }
            items(next, key = { "next:${it.id}" }) { video ->
                VideoCard(
                    video, session.server.resolveMediaUrl(video.thumbnailUrl), modifier = Modifier.fillMaxWidth(),
                    onVideo = { onOpen(videoRoute(video, session.profile.shortsEnabled)) },
                    onChannel = { onOpen(ChildRoute.Channel(video.channelId)) },
                )
            }
        }
        if (discoveries.isNotEmpty()) {
            item { SectionTitle("Discover") }
            item {
                DiscoveryShelf(
                    discoveries, session,
                    { video, locked -> onOpen(videoRoute(video, session.profile.shortsEnabled, locked)) },
                    { onOpen(ChildRoute.Channel(it)) },
                )
            }
        }
    }
}

@Composable
internal fun WatchActions(
    page: WatchPage,
    repository: ChildRepository,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var reaction by remember(page.video.id) { mutableStateOf(page.reaction) }
    var savingReaction by remember(page.video.id) { mutableStateOf(false) }
    var subscribed by remember(page.video.channelId) { mutableStateOf<Boolean?>(null) }
    var savingSubscription by remember(page.video.channelId) { mutableStateOf(false) }
    LaunchedEffect(page.video.channelId) {
        childCall { repository.subscriptions() }.onSuccess { channels ->
            subscribed = channels.any { it.id == page.video.channelId }
        }
    }
    val react: (Reaction) -> Unit = { clicked ->
        if (!savingReaction) {
            savingReaction = true
            val next = clicked.takeUnless { it == reaction }
            scope.launch {
                try {
                    childCall { repository.react(page.video.id, next) }
                        .onSuccess { reaction = next; onChanged() }
                        .onFailure { onNotice(it.childMessage()) }
                } finally {
                    savingReaction = false
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = reaction == Reaction.LIKE,
                onClick = { react(Reaction.LIKE) },
                label = { Text("Like") },
                enabled = !savingReaction,
            )
            FilterChip(
                selected = reaction == Reaction.DISLIKE,
                onClick = { react(Reaction.DISLIKE) },
                label = { Text("Not for me") },
                enabled = !savingReaction,
            )
            page.shareUrl?.let { url ->
                IconButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, url)
                    }
                    context.startActivity(Intent.createChooser(share, page.video.title))
                }) { Icon(Icons.Filled.Share, "Share video", tint = WatchCyan) }
            }
        }
        Button(
            onClick = {
                val next = subscribed != true
                savingSubscription = true
                scope.launch {
                    try {
                        childCall { repository.setSubscribed(page.video.channelId, next) }
                            .onSuccess { subscribed = next; onChanged() }
                            .onFailure { onNotice(it.childMessage()) }
                    } finally {
                        savingSubscription = false
                    }
                }
            },
            enabled = subscribed != null && !savingSubscription,
        ) { Text(if (subscribed == true) "Subscribed" else "Subscribe") }
    }
}
