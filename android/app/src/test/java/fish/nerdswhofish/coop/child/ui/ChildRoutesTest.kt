package fish.nerdswhofish.coop.child.ui

import fish.nerdswhofish.coop.child.data.Video
import org.junit.Assert.assertEquals
import org.junit.Test

class ChildRoutesTest {
    private val video = Video(id = "a-video", channelId = "a-channel", title = "A video", isShort = false)

    @Test
    fun `locked videos go to the requestable channel with the original video`() {
        val locked = video.copy(isShort = true, locked = true)

        assertEquals(ChildRoute.Channel("a-channel", "a-video"), videoRoute(locked, shortsEnabled = true))
        assertEquals(ChildRoute.Channel("a-channel", "a-video"), videoRoute(video, shortsEnabled = false, locked = true))
    }

    @Test
    fun `approved videos select the available playback surface`() {
        assertEquals(ChildRoute.Watch("a-video"), videoRoute(video, shortsEnabled = true))
        assertEquals(ChildRoute.Short("a-video"), videoRoute(video.copy(isShort = true), shortsEnabled = true))
        assertEquals(ChildRoute.Watch("a-video"), videoRoute(video.copy(isShort = true), shortsEnabled = false))
    }
}
