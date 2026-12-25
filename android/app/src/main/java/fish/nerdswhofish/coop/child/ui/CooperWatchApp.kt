package fish.nerdswhofish.coop.child.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.ChildSession
import fish.nerdswhofish.coop.child.data.ChannelRequest
import fish.nerdswhofish.coop.child.data.ServerAddress
import fish.nerdswhofish.coop.child.data.Video
import fish.nerdswhofish.coop.child.notifications.ApprovalNotifications
import fish.nerdswhofish.coop.child.updates.AndroidRelease
import fish.nerdswhofish.coop.child.updates.AndroidReleaseClient
import fish.nerdswhofish.coop.child.updates.GitHubAndroidUpdates
import fish.nerdswhofish.coop.child.updates.ReleaseInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun CooperWatchApp() {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) { ChildRepository.forApplication(context) }
    val releases = remember(context) {
        val github = if (ReleaseInstaller.isOfficialInstall(context)) {
            GitHubAndroidUpdates(onCheck = { outcome ->
                Log.i("CoopUpdate", "operation=check_update source=github outcome=$outcome")
            })
        } else null
        AndroidReleaseClient(github = github)
    }
    val session by repository.session.collectAsState()
    var launching by remember { mutableStateOf(true) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var lastRetry by remember { mutableIntStateOf(0) }
    var update by remember { mutableStateOf<AndroidRelease?>(null) }
    var pendingServer by remember { mutableStateOf<ServerAddress?>(null) }
    val foreground = rememberWatchForeground()
    val reconnections = rememberWatchReconnection()

    LaunchedEffect(repository, foreground, retry, reconnections) {
        if (!foreground) return@LaunchedEffect
        val refresh = lastRetry != retry
        lastRetry = retry
        val server = pendingServer ?: childCall { repository.configuredServer() }.getOrNull()
        update = server?.let { releases.required(it, refreshGitHub = refresh) }
        if (update == null && session == null) {
            restoreError = null
            childCall { repository.restore() }.onFailure { restoreError = it.childMessage() }
        }
        launching = false
    }
    LaunchedEffect(session?.server) {
        if (session == null) ApprovalNotifications.clear(context)
    }
    WatchTheme {
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            val paired = session
            val error = restoreError
            val release = update
            when {
                launching -> LoadingPanel("Opening Cooper Watch…")
                release != null -> RequiredUpdateScreen(release) { retry += 1 }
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
                    beforePair = { server ->
                        update = releases.required(server)
                        pendingServer = server.takeIf { update != null }
                        update == null
                    },
                )
            }
        }
    }
}

private enum class ChildTab(val label: String, val icon: ImageVector, val compactLabel: String = label) {
    HOME("Home", Icons.Filled.Home),
    SHORTS("Shorts", Icons.Filled.Bolt),
    SUBSCRIPTIONS("Subscriptions", Icons.Filled.Subscriptions, "Subs"),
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
    var requestRevision by remember { mutableIntStateOf(0) }
    var requests by remember { mutableStateOf<List<ChannelRequest>>(emptyList()) }
    var loadedRequests by remember { mutableStateOf(false) }
    val globalSearch = remember { SearchState() }
    val scopedSearch = remember { mutableMapOf<ChildRoute.Search, SearchState>() }
    val savedTabs = rememberSaveableStateHolder()
    val leases = remember(repository) { PlaybackLeases(repository::updatePlayback, repository::recordWatch) }
    val route = routes.lastOrNull()
    val foreground = rememberWatchForeground()
    val approvalRevision by ApprovalNotifications.revision.collectAsState()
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
    val onRequested: (ChannelRequest) -> Unit = { request ->
        requests = listOf(request) + requests.filterNot { it.id == request.id }
        requestRevision += 1
        changed()
    }
    val configuration = LocalConfiguration.current
    val tablet = configuration.smallestScreenWidthDp >= 600
    val portrait = route is ChildRoute.Short || tab == ChildTab.SHORTS && route == null ||
        !tablet && route !is ChildRoute.Watch
    WatchOrientation(portrait)
    RegisterApprovalNotifications(foreground)

    LaunchedEffect(routes) {
        scopedSearch.keys.retainAll(routes.filterIsInstance<ChildRoute.Search>().toSet())
    }
    LaunchedEffect(foreground, approvalRevision, requestRevision) {
        if (!foreground) return@LaunchedEffect
        while (true) {
            childCall { repository.refreshProfile() }
            val revision = requestRevision
            childCall { repository.requests() }.onSuccess { refreshed ->
                if (revision != requestRevision) return@onSuccess
                if (loadedRequests && requests.associate { it.id to it.status } !=
                    refreshed.associate { it.id to it.status }
                ) changed()
                requests = refreshed
                loadedRequests = true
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
                            onRequested,
                        )
                        is ChildRoute.Search -> SearchScreen(
                            repository, session, route, scopedSearch.getOrPut(route) { SearchState() },
                            requests, back, openChannel, openVideo, onRequested, showNotice,
                            onClearScope = { routes = emptyList(); tab = ChildTab.SEARCH },
                        )
                        ChildRoute.Requests -> RequestsScreen(
                            repository, activityRevision, back,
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
                            repository, session, null, globalSearch, requests, null, openChannel, openVideo,
                            onRequested, showNotice,
                        )
                    }
                }
            }
        }
        if (route == null) {
            val fontScale = LocalDensity.current.fontScale
            val compact = configuration.screenWidthDp < 360 * fontScale
            NavigationBar(
                modifier = if (compact && fontScale <= 1f) Modifier.height(64.dp) else Modifier,
                containerColor = WatchPanel,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                ChildTab.entries.filter { it != ChildTab.SHORTS || profile.shortsEnabled }.forEach { destination ->
                    NavigationBarItem(
                        selected = tab == destination,
                        onClick = { tab = destination },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = {
                            Text(
                                if (compact) destination.compactLabel else destination.label,
                                modifier = Modifier.clearAndSetSemantics { contentDescription = destination.label },
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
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
private fun WatchOrientation(portrait: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity, portrait) {
        val previous = activity.requestedOrientation
        activity.requestedOrientation =
            if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_USER
        onDispose { activity.requestedOrientation = previous }
    }
}

@Composable
private fun RegisterApprovalNotifications(foreground: Boolean) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ApprovalNotifications.register(context)
    }
    LaunchedEffect(foreground) {
        if (!foreground || !ApprovalNotifications.configured(context)) return@LaunchedEffect
        ApprovalNotifications.prepare(context)
        if (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            ApprovalNotifications.register(context)
        } else {
            val preferences = context.getSharedPreferences("notifications", android.content.Context.MODE_PRIVATE)
            if (!preferences.getBoolean("asked_for_approvals", false)) {
                preferences.edit().putBoolean("asked_for_approvals", true).apply()
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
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
