package fish.nerdswhofish.coop.child.player

internal class PlayerSession(
    private val load: () -> Unit,
    private val changePlaybackActive: (Boolean) -> Unit,
    private val clear: () -> Unit,
) {
    private var loaded = false
    private var active = false
    private var closed = false

    fun setActive(value: Boolean) {
        if (closed || active == value) return
        active = value
        if (value && !loaded) {
            loaded = true
            load()
        }
        changePlaybackActive(value)
    }

    fun close() {
        if (closed) return
        closed = true
        clear()
    }
}
