package fish.nerdswhofish.coop.child.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.RequestStatus
import fish.nerdswhofish.coop.child.data.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun CooperWatchApp() {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) { ChildRepository.forApplication(context) }
    val session by repository.session.collectAsState()
    var launching by remember { mutableStateOf(true) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(repository, retry) {
        launching = true
        restoreError = null
        childCall { repository.restore() }.onFailure { restoreError = it.childMessage() }
        launching = false
    }
    WatchTheme {
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            val paired = session
            val error = restoreError
            when {
                launching -> LoadingPanel("Opening Cooper Watch…")
                paired != null -> key(paired.profile.id) { ChildLibrary(repository, paired) }
                error != null -> StatusPanel(
                    "Cooper Watch couldn't open",
                    error,
                    action = "Try again",
                    onAction = { retry += 1 },
                )
                else -> PairingScreen(
                    repository = repository,
                    deviceName = Build.MODEL.ifBlank { "Android device" },
                )
            }
        }
    }
}

private enum class ChildTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    SHORTS("Shorts", Icons.Filled.Bolt),
    SUBSCRIPTIONS("Subscriptions", Icons.Filled.Subscriptions),
    SEARCH("Search", Icons.Filled.Search),
}

internal sealed interface ChildRoute {
    data class Watch(val id: String) : ChildRoute
    data class Short(val id: String) : ChildRoute
    data class Channel(val id: String, val videoId: String? = null) : ChildRoute
    data class Search(val channelId: String, val channelTitle: String) : ChildRoute
    data object Requests : ChildRoute
}

internal fun videoRoute(video: Video, shortsEnabled: Boolean, locked: Boolean = video.locked == true): ChildRoute =
    when {
        locked -> ChildRoute.Channel(video.channelId, video.id)
        video.isShort && shortsEnabled -> ChildRoute.Short(video.id)
        else -> ChildRoute.Watch(video.id)
    }

@Composable
private fun ChildLibrary(repository: ChildRepository, session: ChildSession) {
    val profile = session.profile
    var tab by rememberSaveable { mutableStateOf(ChildTab.HOME) }
    var routes by remember { mutableStateOf(emptyList<ChildRoute>()) }
    var notice by remember { mutableStateOf<String?>(null) }
    var activityRevision by remember { mutableIntStateOf(0) }
    var requestStatuses by remember { mutableStateOf<Map<String, RequestStatus>?>(null) }
    val savedTabs = rememberSaveableStateHolder()
    val leases = remember(repository) { PlaybackLeases(repository::updatePlayback, repository::recordWatch) }
    val route = routes.lastOrNull()
    val foreground = rememberWatchForeground()
    val showNotice: (String) -> Unit = { notice = it }
    val back: () -> Unit = { routes = routes.dropLast(1) }
    val open: (ChildRoute) -> Unit = { next ->
        if (routes.lastOrNull() != next) routes = routes + next
    }
    val openVideo: (Video, Boolean) -> Unit = { video, locked ->
        open(videoRoute(video, profile.shortsEnabled, locked))
    }
    val openChannel: (String) -> Unit = { open(ChildRoute.Channel(it)) }
    val changed: () -> Unit = { activityRevision += 1 }

    LaunchedEffect(foreground) {
        if (!foreground) return@LaunchedEffect
        while (true) {
            childCall { repository.refreshProfile() }
            childCall { repository.requests() }.onSuccess { requests ->
                val statuses = requests.associate { it.id to it.status }
                if (requestStatuses?.let { it != statuses } == true) changed()
                requestStatuses = statuses
            }
            delay(30_000)
        }
    }
    LaunchedEffect(profile.shortsEnabled) {
        if (!profile.shortsEnabled) {
            if (tab == ChildTab.SHORTS) tab = ChildTab.HOME
            routes = routes.filterNot { it is ChildRoute.Short }
        }
    }
    BackHandler(enabled = route != null || tab != ChildTab.HOME) {
        if (route != null) back() else tab = ChildTab.HOME
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            if (route != null) {
                key(route) {
                    when (route) {
                        is ChildRoute.Watch -> WatchScreen(
                            route.id, repository, session, leases, back, open, changed, showNotice,
                        )
                        is ChildRoute.Short -> if (profile.shortsEnabled) {
                            SingleShortScreen(route.id, repository, session, leases, back, open, changed, showNotice)
                        }
                        is ChildRoute.Channel -> ChannelScreen(
                            route, repository, session, activityRevision, back, open, openVideo, changed, showNotice,
                        )
                        is ChildRoute.Search -> SearchScreen(
                            repository, session, route, activityRevision, back, openChannel, openVideo,
                        )
                        ChildRoute.Requests -> RequestsScreen(
                            repository, session, activityRevision, back, openChannel,
                        )
                    }
                }
            } else {
                savedTabs.SaveableStateProvider(tab.name) {
                    when (tab) {
                        ChildTab.HOME -> HomeScreen(
                            repository, session, activityRevision, openVideo, openChannel,
                            { open(ChildRoute.Requests) }, showNotice,
                        )
                        ChildTab.SHORTS -> if (profile.shortsEnabled) {
                            ShortsScreen(repository, session, leases, open, changed, showNotice)
                        }
                        ChildTab.SUBSCRIPTIONS -> SubscriptionsScreen(
                            repository, session, activityRevision, openChannel,
                        )
                        ChildTab.SEARCH -> SearchScreen(
                            repository, session, null, activityRevision, null, openChannel, openVideo,
                        )
                    }
                }
            }
        }
        if (route == null) {
            NavigationBar(containerColor = WatchPanel, windowInsets = WindowInsets(0, 0, 0, 0)) {
                ChildTab.entries.filter { it != ChildTab.SHORTS || profile.shortsEnabled }.forEach { destination ->
                    NavigationBarItem(
                        selected = tab == destination,
                        onClick = { tab = destination },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(destination.label, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }

    notice?.let { text ->
        AlertDialog(
            onDismissRequest = { notice = null },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("OK") } },
        )
    }
}

@Composable
internal fun rememberWatchForeground(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return state.isAtLeast(Lifecycle.State.STARTED)
}

internal suspend fun <T> childCall(operation: suspend () -> T): Result<T> = try {
    Result.success(operation())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (exception: Exception) {
    Result.failure(exception)
}

internal fun Throwable.childMessage(): String =
    (this as? ChildApiException)?.message ?: "Cooper Watch couldn't connect. Try again."
