package fish.nerdswhofish.coop.child.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class YouTubeEmbedTest {
    private val embed = YouTubeEmbed.forApp("Abcdef12_-X", "fish.nerdswhofish.coop.child")

    @Test
    fun detectsWebViewsThatLackTheEmbedMicrotaskApi() {
        assertFalse(YouTubeEmbed.supportsWebView(null))
        assertFalse(YouTubeEmbed.supportsWebView("66.0.3359.158"))
        assertFalse(YouTubeEmbed.supportsWebView("70.0"))
        assertTrue(YouTubeEmbed.supportsWebView("71.0"))
        assertTrue(YouTubeEmbed.supportsWebView("138.0.7204.181"))
    }

    @Test
    fun usesInstalledPackageAsThePrivateEmbedReferrer() {
        assertEquals("https://fish.nerdswhofish.coop.child", embed.origin)
        assertEquals(
            "https://www.youtube-nocookie.com/embed/Abcdef12_-X",
            embed.url.substringBefore('?'),
        )
        val settings = URI(embed.url).rawQuery.split('&').associate {
            it.substringBefore('=') to it.substringAfter('=')
        }
        assertEquals("1", settings["autoplay"])
        assertEquals("1", settings["playsinline"])
        assertEquals("1", settings["enablejsapi"])
        assertEquals(embed.origin, settings["origin"])
        assertFalse(settings.containsKey("loop"))
        assertFalse(settings.containsKey("playlist"))

        val wrapper = embed.html()
        assertTrue(wrapper.contains("""referrerpolicy="strict-origin-when-cross-origin""""))
        assertTrue(wrapper.contains("""allow="autoplay; encrypted-media""""))
        assertTrue(wrapper.contains("frame-src https://www.youtube-nocookie.com/embed/Abcdef12_-X"))
        assertTrue(wrapper.contains("""event.source !== frame.contentWindow"""))
        assertFalse(wrapper.contains("https://www.youtube.com/iframe_api"))
    }

    @Test
    fun keepsYouTubeFailureReasonsSeparateFromNetworkAndPlaybackStates() {
        assertEquals(PlaybackState.PLAYER_IDENTITY_ERROR, PlaybackState.fromWebStatus("\"YOUTUBE_ERROR:153\""))
        assertEquals(PlaybackState.VIDEO_UNAVAILABLE, PlaybackState.fromWebStatus("\"YOUTUBE_ERROR:150\""))
        assertEquals(PlaybackState.UNSUPPORTED_MEDIA, PlaybackState.fromWebStatus("\"YOUTUBE_ERROR:5\""))
        assertEquals(PlaybackState.ERROR, PlaybackState.fromWebStatus("\"YOUTUBE_ERROR:999\""))
        assertEquals(PlaybackState.PLAYING, PlaybackState.fromWebStatus("\"PLAYING\""))
        assertEquals(null, PlaybackState.fromWebStatus("null"))
        assertTrue(PlaybackState.NETWORK_ERROR.failed)
        assertFalse(PlaybackState.PLAYING.failed)
    }

    @Test
    fun onlyServesTheLocalWrapperForItsExactGetRequest() {
        assertEquals("https://fish.nerdswhofish.coop.child/", embed.wrapperUrl)
        assertTrue(embed.isWrapperRequest("GET", embed.wrapperUrl))
        assertFalse(embed.isWrapperRequest("POST", embed.wrapperUrl))
        listOf(
            "data:text/html,<script></script>",
            "http://fish.nerdswhofish.coop.child/",
            "https://fish.nerdswhofish.coop.child:443/",
            "https://fish.nerdswhofish.coop.child/?redirect",
            "https://fish.nerdswhofish.coop.child/watch",
            "https://fish.nerdswhofish.coop.child.example.com/",
            embed.url,
        ).forEach { destination ->
            assertFalse(destination, embed.isWrapperRequest("GET", destination))
        }
    }

    @Test
    fun loopingUsesOnlyTheAlreadyAuthorizedVideo() {
        val short = YouTubeEmbed.forApp("Abcdef12_-X", "fish.nerdswhofish.coop.child", loop = true)
        val destination = URI(short.url)
        val settings = destination.rawQuery.split('&').associate {
            it.substringBefore('=') to it.substringAfter('=')
        }

        assertEquals("/embed/Abcdef12_-X", destination.path)
        assertEquals("Abcdef12_-X", settings["playlist"])
        assertEquals("1", settings["loop"])
        assertTrue(short.allowsSubframe(destination))
        assertFalse(short.allowsSubframe(URI("https://www.youtube-nocookie.com/embed/Zyxwvu98_-Q")))
    }

    @Test
    fun refusesUntrustedInputBeforeBuildingTheWrapper() {
        assertThrows(IllegalArgumentException::class.java) {
            YouTubeEmbed.forApp("bad\"><script", "fish.nerdswhofish.coop.child")
        }
        assertThrows(IllegalArgumentException::class.java) {
            YouTubeEmbed.forApp("Abcdef12_-X", "fish.nerdswhofish.coop.child/path")
        }
    }

    @Test
    fun confinesFrameNavigationToTheCurrentEmbed() {
        assertTrue(embed.allowsSubframe(URI(embed.url)))
        assertTrue(embed.allowsSubframe(URI("about:blank")))
        listOf(
            "https://www.youtube-nocookie.com/embed/Zyxwvu98_-Q",
            "https://www.youtube-nocookie.com/watch?v=Abcdef12_-X",
            "https://www.youtube-nocookie.com/embed/Abcdef12_-X/redirect",
            "https://www.youtube-nocookie.com.example.com/embed/Abcdef12_-X",
            "https://www.youtube-nocookie.com:444/embed/Abcdef12_-X",
            "https://account@www.youtube-nocookie.com/embed/Abcdef12_-X",
            "http://www.youtube-nocookie.com/embed/Abcdef12_-X",
            "file:///embed/Abcdef12_-X",
            "javascript:void(0)",
        ).forEach { destination ->
            assertFalse(destination, embed.allowsSubframe(URI(destination)))
        }
    }

    @Test
    fun routesOnlyCanonicalVideoLinksBackToTheApp() {
        listOf(
            "https://www.youtube.com/watch?v=Abcdef12_-X&t=20",
            "https://m.youtube.com/watch?v=Abcdef12_-X",
            "https://youtube.com/shorts/Abcdef12_-X?si=something",
            "https://youtu.be/Abcdef12_-X",
        ).forEach { destination ->
            assertEquals(destination, "Abcdef12_-X", YouTubeEmbed.videoLink(URI(destination)))
        }
        listOf(
            "https://www.youtube.com/watch?v=Abcdef12_-X&v=Zyxwvu98_-Q",
            "https://www.youtube.com/watch?v=abcdef",
            "https://www.youtube.com/shorts/Abcdef12_-X/other",
            "https://youtu.be/Abcdef12_-X/other",
            "https://www.youtube.com.example.com/watch?v=Abcdef12_-X",
            "https://www.youtube.com@other.example/watch?v=Abcdef12_-X",
            "http://www.youtube.com/watch?v=Abcdef12_-X",
            "intent://www.youtube.com/watch?v=Abcdef12_-X",
        ).forEach { destination ->
            assertNull(destination, YouTubeEmbed.videoLink(URI(destination)))
        }
    }
}
