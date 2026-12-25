package fish.nerdswhofish.coop.child.player

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

internal class YouTubeEmbed private constructor(val videoId: String, val origin: String, loop: Boolean) {
    private val embedPath = "/embed/$videoId"
    val wrapperUrl = "$origin/"
    val url = "$playerOrigin$embedPath?autoplay=1&playsinline=1&enablejsapi=1&rel=0&fs=0&origin=$origin" +
        if (loop) "&loop=1&playlist=$videoId" else ""

    fun isWrapperRequest(method: String, destination: String): Boolean =
        method == "GET" && destination == wrapperUrl

    fun allowsSubframe(destination: URI): Boolean =
        destination.toString() == "about:blank" ||
            (destination.isSecure() && destination.host == playerHost && destination.rawPath == embedPath)

    fun html(): String = """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; base-uri 'none'; form-action 'none';
          frame-src $playerOrigin$embedPath; style-src 'nonce-coop'; script-src 'nonce-coop'">
        <style nonce="coop">
          html, body { margin: 0; height: 100%; background: #000; overflow: hidden; }
          body { display: flex; flex-direction: column; }
          iframe { flex: 1; min-height: 200px; width: 100%; border: 0; }
          button { flex: 0 0 44px; color: white; background: #262626; border: 0; font: 600 16px sans-serif; }
          @media (max-height: 243px) { #sound { display: none; } }
        </style>
        </head>
        <body>
        <iframe id="player" title="YouTube video player" data-src="${url.replace("&", "&amp;")}"
          referrerpolicy="strict-origin-when-cross-origin" allow="autoplay; encrypted-media"
          sandbox="allow-scripts allow-same-origin allow-presentation"></iframe>
        <button id="sound" type="button" hidden>Tap for sound</button>
        <script nonce="coop">
        (() => {
          const playerOrigin = '$playerOrigin';
          const frame = document.getElementById('player');
          const sound = document.getElementById('sound');
          // YouTube's embed calls queueMicrotask even in the script it serves to older WebViews.
          const supported = typeof window.queueMicrotask === 'function';
          let ready = false;
          let failed = false;
          let hasPlayed = false;
          let subscriptionsSent = false;
          let state = -1;
          let reported = supported ? 'LOADING' : 'UPDATE_REQUIRED';
          let nativeActive = false;
          let active = false;
          let resumeOnActive = false;
          let handshake;
          let fallbackTimer;
          let mutedForAutoplay = false;

          // Coop's browser and iOS players use the same iframe protocol. Loading the
          // separate IFrame API script would require the main YouTube host in the child allowlist.
          const send = (event, func, args) => frame.contentWindow.postMessage(
            JSON.stringify({ event, func, args: args || [], id: 'coop', channel: 'widget' }),
            playerOrigin
          );
          const command = (func, args) => send('command', func, args);
          const hello = () => send('listening');

          const reveal = () => {
            if (reported === 'LOADING') reported = 'READY';
          };
          const tryMutedAutoplay = () => {
            if (!active || !ready || failed || hasPlayed || mutedForAutoplay ||
                (state !== -1 && state !== 2 && state !== 5)) return;
            mutedForAutoplay = true;
            command('mute');
            command('playVideo');
            sound.hidden = false;
            reveal();
          };
          const scheduleFallback = () => {
            clearTimeout(fallbackTimer);
            fallbackTimer = setTimeout(tryMutedAutoplay, 1500);
          };
          const stateChanged = next => {
            if (![0, 1, 2, 3, 5, -1].includes(next)) return;
            state = next;
            if (next === 0) reported = 'ENDED';
            if (next === 1) {
              hasPlayed = true;
              clearTimeout(fallbackTimer);
              reported = 'PLAYING';
            }
            if (next === 2) reported = 'PAUSED';
            if (!active && next === 1) command('pauseVideo');
          };
          const fail = (reason, removeFrame = false) => {
            clearTimeout(fallbackTimer);
            clearInterval(handshake);
            failed = true;
            reported = reason;
            sound.hidden = true;
            if (removeFrame) frame.remove();
          };

          const syncActivity = () => {
            const next = nativeActive && document.visibilityState !== 'hidden';
            if (!supported || next === active || failed) return;
            active = next;
            if (!active) {
              clearTimeout(fallbackTimer);
              resumeOnActive = state !== 0 && state !== 2;
              if (ready) command('pauseVideo');
            } else if (!frame.hasAttribute('src')) {
              handshake = setInterval(hello, 300);
              setTimeout(() => clearInterval(handshake), 10000);
              frame.src = frame.dataset.src;
            } else if (resumeOnActive && ready) {
              command('playVideo');
              if (state === -1 || state === 5) scheduleFallback();
            }
          };
          window.cooperPlayback = {
            status: () => reported,
            setActive: value => {
              nativeActive = value;
              syncActivity();
            }
          };
          document.addEventListener('visibilitychange', syncActivity);

          sound.addEventListener('click', () => {
            command('unMute');
            sound.hidden = true;
          });
          window.addEventListener('message', event => {
            if (event.origin !== playerOrigin || event.source !== frame.contentWindow ||
                failed) return;
            let data;
            try { data = typeof event.data === 'string' ? JSON.parse(event.data) : event.data; }
            catch (_) { return; }
            if (!data) return;
            if (data.event === 'onError') {
              fail(Number.isInteger(data.info) ? 'YOUTUBE_ERROR:' + data.info : 'ERROR');
              return;
            }
            if (data.event === 'onReady' || data.event === 'initialDelivery') {
              if (!ready) {
                ready = true;
                clearInterval(handshake);
                if (active) scheduleFallback();
                else command('pauseVideo');
              }
              if (!subscriptionsSent) {
                subscriptionsSent = true;
                ['onStateChange', 'onError', 'onAutoplayBlocked'].forEach(name =>
                  command('addEventListener', [name]));
              }
            }
            if (data.event === 'onStateChange') stateChanged(data.info);
            if (data.event === 'onAutoplayBlocked') tryMutedAutoplay();
            if (data.event === 'infoDelivery' || data.event === 'initialDelivery') {
              const info = data.info;
              if (!info) return;
              const currentVideo = info.videoData && info.videoData.video_id;
              if (currentVideo && currentVideo !== '$videoId') {
                // Related videos can change inside the iframe without a WebView navigation.
                command('stopVideo');
                fail('ERROR', true);
                return;
              }
              stateChanged(info.playerState);
              if (info.videoLoadedFraction > 0) reveal();
            }
          });
          frame.addEventListener('load', hello);
        })();
        </script>
        </body>
        </html>
    """.trimIndent()

    companion object {
        private const val playerHost = "www.youtube-nocookie.com"
        private const val playerOrigin = "https://$playerHost"
        private val idPattern = Regex("[A-Za-z0-9_-]{11}")
        private val packagePattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
        private val directHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com")

        fun validVideoId(candidate: String) = idPattern.matches(candidate)

        fun supportsWebView(versionName: String?): Boolean {
            if (versionName == null) return false
            val major = versionName.substringBefore('.').toIntOrNull()
            // WebView 71 introduced queueMicrotask. The wrapper also probes the available API.
            return major == null || major >= 71
        }

        fun forApp(videoId: String, applicationId: String, loop: Boolean = false): YouTubeEmbed {
            require(validVideoId(videoId))
            require(packagePattern.matches(applicationId))
            return YouTubeEmbed(videoId, "https://${applicationId.lowercase(Locale.ROOT)}", loop)
        }

        fun videoLink(destination: URI): String? {
            if (!destination.isSecure()) return null
            val segments = destination.rawPath.orEmpty().split('/')
            val candidate = when (destination.host.lowercase(Locale.ROOT)) {
                "youtu.be" -> segments.takeIf { it.size == 2 }?.get(1)
                in directHosts -> when {
                    destination.rawPath == "/watch" -> destination.rawQuery.orEmpty()
                        .split('&')
                        .filter { it.startsWith("v=") }
                        .singleOrNull()
                        ?.substringAfter('=')
                        ?.let { URLDecoder.decode(it, "UTF-8") }
                    segments.size == 3 && segments[1] == "shorts" -> segments[2]
                    else -> null
                }
                else -> null
            }
            return candidate?.takeIf(::validVideoId)
        }

        private fun URI.isSecure() = scheme == "https" && host != null &&
            rawUserInfo == null && (port == -1 || port == 443)
    }
}
