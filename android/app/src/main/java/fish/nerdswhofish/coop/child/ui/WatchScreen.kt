package fish.nerdswhofish.coop.child.ui

import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
    val fullscreen = page != null && (requestedFullscreen ?: landscape)

    BackHandler(enabled = fullscreen) { requestedFullscreen = false }
    if (fullscreen) FullscreenSystemBars()
    LaunchedEffect(videoId, reload) {
        failure = null
        childCall { repository.watch(videoId) }
            .onSuccess { page = it }
            .onFailure { failure = it }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().then(if (fullscreen) Modifier.background(Color.Black) else Modifier),
    ) {
        val current = page
        val error = failure
        val toolbarSize = 48.dp
        if (current == null) {
            Box(Modifier.fillMaxSize().padding(top = toolbarSize), contentAlignment = Alignment.Center) {
                if (error == null) LoadingPanel("Opening video…")
                else UnavailableVideo(videoId, error, repository, onOpen, onNotice, onRetry = { reload += 1 })
            }
        } else {
            val availableHeight = (maxHeight - toolbarSize).coerceAtLeast(0.dp)
            val inlineWidth = if (landscape) {
                (maxWidth * 0.55f).coerceIn(200.dp.coerceAtMost(maxWidth), 690.dp)
            } else maxWidth.coerceAtMost(690.dp)
            val inlineHeight = (inlineWidth * 9 / 16).coerceAtLeast(200.dp).coerceAtMost(availableHeight)
            val playerModifier = when {
                fullscreen && landscape -> Modifier.align(Alignment.TopStart)
                    .width((maxWidth - toolbarSize).coerceAtLeast(0.dp)).fillMaxHeight()
                fullscreen -> Modifier.align(Alignment.TopCenter).fillMaxWidth().height(availableHeight)
                landscape -> Modifier.align(Alignment.TopStart).padding(top = toolbarSize)
                    .width(inlineWidth).height(inlineHeight)
                else -> Modifier.align(Alignment.TopCenter).padding(top = toolbarSize)
                    .width(inlineWidth).height(inlineHeight)
            }
            // Moving the player within this layout preserves its WebView and lease.
            PlayerSurface(
                current.video, session, leases,
                modifier = playerModifier,
                onVideoLink = { if (it != videoId) onOpen(ChildRoute.Watch(it)) },
            )
            if (!fullscreen) {
                val detailsModifier = if (landscape) {
                    Modifier.align(Alignment.TopEnd).padding(top = toolbarSize)
                        .width(maxWidth - inlineWidth).fillMaxHeight()
                } else {
                    Modifier.align(Alignment.TopCenter).padding(top = toolbarSize + inlineHeight).fillMaxHeight()
                }
                WatchDetails(current, repository, session, onOpen, onChanged, onNotice, detailsModifier)
            }
        }

        if (fullscreen) {
            IconButton(
                modifier = Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.BottomCenter),
                onClick = { requestedFullscreen = false },
            ) {
                Icon(Icons.Filled.FullscreenExit, "Exit fullscreen and browse", tint = WatchCyan)
            }
        } else {
            Row(
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 900.dp).fillMaxWidth()
                    .height(toolbarSize).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = WatchCyan)
                }
                Text(
                    "Watch",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (current != null) {
                    IconButton(onClick = { requestedFullscreen = true }) {
                        Icon(Icons.Filled.Fullscreen, "Fullscreen", tint = WatchCyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenSystemBars() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val controller = WindowCompat.getInsetsController(window, view)
        val behavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.systemBarsBehavior = behavior
            controller.show(WindowInsetsCompat.Type.systemBars())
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
    loop: Boolean = false,
    onBlocked: () -> Unit = {},
) {
    var playerState by remember(video.id) { mutableStateOf(PlaybackState.LOADING) }
    var blocked by remember(video.id) { mutableStateOf<PlaybackStop?>(null) }
    var grant by remember(video.id) { mutableStateOf<Any?>(null) }
    val watchTime = remember(video.id) { WatchTime() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val playerFailed = playerState.failed
    val canWatch by rememberUpdatedState(grant != null && blocked == null && !playerFailed)
    val reportBlocked by rememberUpdatedState(onBlocked)
    LaunchedEffect(lifecycle, video.id, blocked, playerFailed) {
        if (blocked == null && !playerFailed) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                leases.maintain(
                    video.id,
                    watchTime,
                    onGranted = { granted -> grant = if (granted) Any() else null },
                    onStopped = {
                        blocked = it
                        if (it == PlaybackStop.Blocked) reportBlocked()
                    },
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
                "Browser update needed",
                "Update Android System WebView and Chrome in Google Play, then reopen Cooper Watch.",
                modifier = Modifier.verticalScroll(rememberScrollState()),
                compact = true,
            )
        } else if (playerFailed) {
            val detail = when (playerState) {
                PlaybackState.NETWORK_ERROR -> "This device couldn’t reach YouTube’s player. Check Wi-Fi or ask a grown-up to check the network filter."
                PlaybackState.PLAYER_IDENTITY_ERROR -> "YouTube rejected the player configuration (153)."
                PlaybackState.VIDEO_UNAVAILABLE -> "YouTube doesn’t allow this video to play here. Try another video."
                PlaybackState.UNSUPPORTED_MEDIA -> "This device’s browser couldn’t play the video (5). Check for a WebView update."
                else -> "Try again or choose another video."
            }
            StatusPanel(
                "Couldn't play this video",
                detail,
                modifier = Modifier.verticalScroll(rememberScrollState()),
                action = "Try again".takeUnless { playerState == PlaybackState.VIDEO_UNAVAILABLE },
                onAction = { playerState = PlaybackState.LOADING },
                compact = true,
            )
        } else {
            CooperPlayer(
                videoId = video.id,
                grant = grant,
                modifier = Modifier.fillMaxSize(),
                loop = loop,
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
            item { DiscoveryHeading("Explore next") }
            items(discoveries, key = { "discover:${it.video.id}" }) { discovery ->
                DiscoveryCard(
                    discovery, session,
                    { video, locked -> onOpen(videoRoute(video, session.profile.shortsEnabled, locked)) },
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
    showSubscription: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var reaction by remember(page.video.id) { mutableStateOf(page.reaction) }
    var savingReaction by remember(page.video.id) { mutableStateOf(false) }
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
        if (showSubscription) SubscriptionAction(page.video.channelId, repository, onChanged, onNotice)
    }
}

@Composable
private fun SubscriptionAction(
    channelId: String,
    repository: ChildRepository,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var subscribed by remember(channelId) { mutableStateOf<Boolean?>(null) }
    var saving by remember(channelId) { mutableStateOf(false) }
    LaunchedEffect(channelId) {
        childCall { repository.subscriptions() }.onSuccess { channels ->
            subscribed = channels.any { it.id == channelId }
        }
    }
    Button(
        onClick = {
            val next = subscribed != true
            saving = true
            scope.launch {
                try {
                    childCall { repository.setSubscribed(channelId, next) }
                        .onSuccess { subscribed = next; onChanged() }
                        .onFailure { onNotice(it.childMessage()) }
                } finally {
                    saving = false
                }
            }
        },
        enabled = subscribed != null && !saving,
    ) { Text(if (subscribed == true) "Subscribed" else "Subscribe") }
}
