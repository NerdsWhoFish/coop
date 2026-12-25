package fish.nerdswhofish.coop.child.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSessionTest {
    private val calls = mutableListOf<String>()
    private val session = PlayerSession(
        load = { calls += "load" },
        changePlaybackActive = { calls += if (it) "resume" else "pause" },
        clear = { calls += "clear" },
    )

    @Test
    fun loadsOnlyOnceAcrossBackgroundAndTransientDetachments() {
        session.setActive(false)
        assertEquals(emptyList<String>(), calls)

        session.setActive(true)
        session.setActive(true)
        session.setActive(false)
        session.setActive(false)
        session.setActive(true)
        session.setActive(false)
        session.setActive(true)

        assertEquals(listOf("load", "resume", "pause", "resume", "pause", "resume"), calls)
    }

    @Test
    fun navigationOrRevocationClearsTheSessionPermanently() {
        session.setActive(true)
        session.close()
        session.close()
        session.setActive(false)
        session.setActive(true)

        assertEquals(listOf("load", "resume", "clear"), calls)
    }

    @Test
    fun removalBeforeForegroundNeverLoadsTheEmbed() {
        session.close()
        session.setActive(true)

        assertEquals(listOf("clear"), calls)
    }
}
