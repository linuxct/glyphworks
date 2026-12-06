package space.linuxct.glyphworks.core

import org.junit.Assert.*
import org.junit.Test

class PlaybackTest {
    @Test fun `only the highest priority playing session supplies its own metadata`() {
        data class Session(val state: MediaState, val title: String?)
        val first = Session(MediaState.PLAYING, null)
        val second = Session(MediaState.PLAYING, "Background track")
        val paused = Session(MediaState.PAUSED, "Yesterday")
        val read = mutableListOf<Session>()
        fun text(vararg sessions: Session) = playbackText(sessions.asList(), Session::state) {
            read += it
            trackText(it.title, null)
        }
        assertEquals("Playing", text(paused, first, second))
        assertEquals(listOf(first), read)
        read.clear()
        assertEquals("Background track", text(paused, second, first))
        assertEquals(listOf(second), read)
        read.clear()
        val stopped = Session(MediaState.STOPPED, "Stale")
        assertEquals("Paused", text(stopped, paused))
        assertEquals("Stopped", text(stopped))
        assertEquals("Buffering", text(paused, Session(MediaState.BUFFERING, "Not playing yet")))
        assertEquals("Nothing playing", text())
        assertEquals("Unavailable", text(Session(MediaState.UNKNOWN, "No state")))
        assertTrue("Never read stale session metadata", read.isEmpty())
    }

    @Test fun `partial or oversized metadata preserves the available fields`() {
        fun label(title: String?, artist: String?) = trackText(trackField(title), trackField(artist))
        assertEquals("First light - Renée", label("  First\nlight  ", "Renée"))
        assertEquals("By Renée", label(" \t", "Renée"))
        assertEquals("First light", label("First light", null))
        assertEquals("Playing", label(null, "  "))
        val beforeLimit = "A".repeat(159) + "🎵"
        assertEquals("$beforeLimit - Y", label(beforeLimit, "Y"))
        assertEquals("$beforeLimit... - Y", label(beforeLimit + "Z", "Y"))
    }

    @Test fun `disconnection clears the title and regrant observes only while selected`() {
        val events = mutableListOf<String>()
        val grantA = Any()
        val grantB = Any()
        val access = PlaybackConnection<Any> { service, show ->
            val track = if (service === grantA) "First" else "New track"
            events += "read $track"
            show(track)
            object : Cancelable { override fun cancel() { events += "close $track" } }
        }
        val subscription = access.observe { events += "display $it" }
        access.connected(grantA)
        access.disconnected(grantA)
        access.connected(grantB)
        access.disconnected(grantA) // Old service is destroyed after the replacement has bound.
        subscription.cancel()
        access.disconnected(grantB)
        access.connected(grantA) // Grant alone must not request any media metadata.
        assertEquals(listOf("display Unavailable", "read First", "display First", "close First",
            "display Unavailable", "read New track", "display New track", "close New track"), events)
    }
}
