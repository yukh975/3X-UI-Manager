package net.yukh.xui.ui.screen.settings

/** KeyEvent.downTime and SystemClock.uptimeMillis use the same clock.
 * A dream normally consumes the down event itself. Its repeats/up may reach the app.
 * Never discard a fresh press just because the TV woke recently. */
internal class WakeKeys {
    var dreaming = false
        private set
    private var through = -1L
    private var awaitingFirstPress = false
    fun start() {
        dreaming = true
        awaitingFirstPress = true
    }
    fun stop(now: Long) {
        if (dreaming) through = now
        dreaming = false
    }
    fun consume(downTime: Long, freshDown: Boolean): Boolean {
        if (dreaming || downTime <= through) return true
        if (awaitingFirstPress && !freshDown) return true
        awaitingFirstPress = false
        return false
    }
}
