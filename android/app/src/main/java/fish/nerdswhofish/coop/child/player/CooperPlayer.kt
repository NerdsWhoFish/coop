package fish.nerdswhofish.coop.child.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.net.URI

enum class PlaybackState {
    LOADING, READY, PLAYING, PAUSED, ENDED,
    ERROR, NETWORK_ERROR, PLAYER_IDENTITY_ERROR, VIDEO_UNAVAILABLE, UNSUPPORTED_MEDIA, UPDATE_REQUIRED;

    val failed: Boolean get() = when (this) {
        LOADING, READY, PLAYING, PAUSED, ENDED -> false
        else -> true
    }

    companion object {
        internal fun fromWebStatus(result: String): PlaybackState? {
            if (result.firstOrNull() != '"' || result.lastOrNull() != '"') return null
            val status = result.removeSurrounding("\"")
            if (status.startsWith("YOUTUBE_ERROR:")) {
                return when (status.substringAfter(':').toIntOrNull()) {
                    5 -> UNSUPPORTED_MEDIA
                    100, 101, 150 -> VIDEO_UNAVAILABLE
                    153 -> PLAYER_IDENTITY_ERROR
                    else -> ERROR
                }
            }
            return entries.firstOrNull { it.name == status }
        }
    }
}

@Composable
fun CooperPlayer(
    videoId: String,
    grant: Any?,
    modifier: Modifier = Modifier,
    loop: Boolean = false,
    onPlaybackState: (PlaybackState) -> Unit = {},
    onVideoLink: (String) -> Unit = {},
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reportState by rememberUpdatedState(onPlaybackState)
    val routeLink by rememberUpdatedState(onVideoLink)
    val webViewSupported = remember {
        YouTubeEmbed.supportsWebView(WebView.getCurrentWebViewPackage()?.versionName)
    }
    val initialState = when {
        !YouTubeEmbed.validVideoId(videoId) -> PlaybackState.ERROR
        !webViewSupported -> PlaybackState.UPDATE_REQUIRED
        else -> PlaybackState.LOADING
    }
    LaunchedEffect(videoId) {
        reportState(initialState)
    }
    if (initialState != PlaybackState.LOADING) return

    key(videoId, loop) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                CooperPlayerView(
                    context = context,
                    embed = YouTubeEmbed.forApp(videoId, context.packageName, loop),
                    reportState = { reportState(it) },
                    routeLink = { routeLink(it) },
                )
            },
            onRelease = { view -> view.release() },
            update = { view -> view.bind(lifecycle, grant) },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
private class CooperPlayerView(
    context: Context,
    private val embed: YouTubeEmbed,
    private val reportState: (PlaybackState) -> Unit,
    private val routeLink: (String) -> Unit,
) : FrameLayout(context) {
    private val webView = WebView(context)
    private val session = PlayerSession(::loadWrapper, ::changePlaybackActive, ::clear)
    private var lifecycle: Lifecycle? = null
    private val observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_PAUSE) playbackGranted = false
        updateActivity()
    }
    private var lastGrant: Any? = null
    private var playbackGranted = false
    private var foreground = false
    private var released = false
    private var rendererGone = false
    private var state = PlaybackState.LOADING
    private var revealAt = 0L
    private val wrapperUrl = embed.wrapperUrl
    private val wrapperBody = embed.html().toByteArray(Charsets.UTF_8)
    private val poll = Runnable { pollState() }

    init {
        addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        webView.setBackgroundColor(Color.BLACK)
        webView.isHorizontalScrollBarEnabled = false
        webView.isVerticalScrollBarEnabled = false
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (!released && url == wrapperUrl) syncPlaybackActive()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = parseUri(request.url.toString()) ?: return true
                if (!request.isForMainFrame && embed.allowsSubframe(target)) return false
                if (foreground && request.hasGesture()) {
                    YouTubeEmbed.videoLink(target)
                        ?.takeUnless { it == embed.videoId }
                        ?.let(routeLink)
                }
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!request.isForMainFrame) return null
                // Android 9 intercepts loadDataWithBaseURL as a data: navigation. Serve
                // the wrapper in place so WebView assigns the app's HTTPS origin, and
                // keep all other main-frame requests (including POST) off the network.
                if (embed.isWrapperRequest(request.method, request.url.toString())) {
                    return WebResourceResponse(
                        "text/html", "UTF-8", 200, "OK",
                        mapOf("Cache-Control" to "no-store"), wrapperBody.inputStream(),
                    )
                }
                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), null)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (isPlayerDocument(request)) publish(PlaybackState.NETWORK_ERROR)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (isPlayerDocument(request)) publish(PlaybackState.NETWORK_ERROR)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                rendererGone = true
                publish(PlaybackState.ERROR)
                release()
                return true
            }
        }
    }

    fun bind(owner: Lifecycle, grant: Any?) {
        if (released) return
        if (lifecycle !== owner) {
            lifecycle?.removeObserver(observer)
            lifecycle = owner
            owner.addObserver(observer)
        }
        // A grant from before ON_PAUSE cannot resume the player after a policy change.
        if (grant !== lastGrant) {
            lastGrant = grant
            playbackGranted = grant != null
        }
        updateActivity()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateActivity()
    }

    override fun onDetachedFromWindow() {
        session.setActive(false)
        super.onDetachedFromWindow()
    }

    fun release() {
        if (released) return
        released = true
        lifecycle?.removeObserver(observer)
        lifecycle = null
        session.close()
    }

    private fun updateActivity() {
        val resumed = lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
        session.setActive(resumed && isAttachedToWindow && playbackGranted)
    }

    private fun loadWrapper() {
        revealAt = SystemClock.uptimeMillis() + RevealTimeout
        webView.loadUrl(wrapperUrl)
    }

    private fun changePlaybackActive(value: Boolean) {
        foreground = value
        if (value) webView.onResume()
        syncPlaybackActive()
        removeCallbacks(poll)
        if (value) post(poll) else webView.onPause()
    }

    private fun syncPlaybackActive() {
        if (webView.url != wrapperUrl) return
        webView.evaluateJavascript(
            "window.cooperPlayback && window.cooperPlayback.setActive($foreground)",
            null,
        )
    }

    private fun pollState() {
        if (!foreground || released || state.failed) return
        if (webView.url == wrapperUrl) {
            webView.evaluateJavascript(
                "window.cooperPlayback && window.cooperPlayback.status()",
                ::reportPolledState,
            )
        }
        if (state == PlaybackState.LOADING && SystemClock.uptimeMillis() >= revealAt) {
            publish(PlaybackState.READY)
        }
        postDelayed(poll, PollInterval)
    }

    private fun reportPolledState(result: String) {
        if (!foreground || released || webView.url != wrapperUrl) return
        val next = PlaybackState.fromWebStatus(result)
        if (next != null && next != PlaybackState.LOADING) publish(next)
    }

    private fun publish(next: PlaybackState) {
        if (released || state == next || state.failed) return
        state = next
        if (next.failed) Log.w(LogTag, "operation=embed_playback outcome=${next.name}")
        reportState(next)
    }

    private fun clear() {
        foreground = false
        removeCallbacks(poll)
        if (!rendererGone) webView.stopLoading()
        removeView(webView)
        webView.destroy()
    }

    private fun parseUri(value: String): URI? = runCatching { URI(value) }.getOrNull()

    private fun isPlayerDocument(request: WebResourceRequest): Boolean =
        request.isForMainFrame || parseUri(request.url.toString())
            ?.takeIf { it.scheme == "https" }
            ?.let(embed::allowsSubframe) == true

    companion object {
        private const val LogTag = "CooperPlayer"
        private const val PollInterval = 300L
        private const val RevealTimeout = 10_000L
    }
}
