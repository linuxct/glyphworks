package space.linuxct.glyphworks.audio

import android.app.Application
import android.app.NotificationManager
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.ScreenManager
import space.linuxct.glyphworks.core.SessionControl
import space.linuxct.glyphworks.key.KeyActionRouter
import space.linuxct.glyphworks.screens.ClockScreen
import space.linuxct.glyphworks.screens.PlaybackScreen
import space.linuxct.glyphworks.notifications.NotificationAccess

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidMediaControlTest {
    private val app = RuntimeEnvironment.getApplication()
    private val audio = shadowOf(app.getSystemService(AudioManager::class.java))
    private val control = AndroidMediaControl(app)

    private fun grantAccess(granted: Boolean) {
        shadowOf(app.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(NotificationAccess.component(app), granted)
    }

    private fun session(state: Int): MediaController {
        val controller = MediaSession(app, "test").controller
        shadowOf(controller).setPlaybackState(playback(state))
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).addController(controller)
        return controller
    }

    private fun playback(state: Int) = PlaybackState.Builder()
        .setState(state, 0, 1f)
        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
        .build()

    @Test fun `resolved Essential Key single controls Now Playing only while selected and opted in`() {
        grantAccess(true)
        val buffering = session(PlaybackState.STATE_BUFFERING)
        val player = session(PlaybackState.STATE_PLAYING)
        val h = TestHarness()
        val p = h.ports
        val ports = Ports(p.clock, p.random, p.battery, p.speed, p.spectrum, p.azimuth, p.shake,
            p.tilt, p.incline, p.light, p.connectivity, p.location, p.timer, p.design, mediaControl = control)
        val screens = ScreenManager(listOf(PlaybackScreen(), ClockScreen()), h.prefs, ports, h.scheduler, h.size) {}
        screens.selectScreen("playback")
        val router = KeyActionRouter(object : SessionControl { override fun onInteraction() = true }, screens, h.scheduler, h.prefs)
        screens.startSession()
        fun press(count: Int) {
            router.firstPress()
            router.execute(count)
        }
        press(1)
        assertEquals(0L, shadowOf(player.transportControls).lastPerformedAction)
        h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
        press(1)
        assertEquals(PlaybackState.ACTION_PAUSE, shadowOf(player.transportControls).lastPerformedAction)
        assertEquals(0L, shadowOf(buffering.transportControls).lastPerformedAction)
        shadowOf(buffering).setPlaybackState(playback(PlaybackState.STATE_STOPPED))
        shadowOf(player).setPlaybackState(playback(PlaybackState.STATE_PAUSED))
        press(1)
        assertEquals(PlaybackState.ACTION_PLAY, shadowOf(player.transportControls).lastPerformedAction)
        shadowOf(player).setPlaybackState(playback(PlaybackState.STATE_PLAYING))
        h.prefs.putBoolean(PrefKeys.MENU_MODE_ENABLED, false)
        press(2)
        assertEquals("clock", screens.currentScreen().id)
        press(1)
        assertEquals(PlaybackState.ACTION_PLAY, shadowOf(player.transportControls).lastPerformedAction)
        assertEquals(0, audio.dispatchedMediaKeyEvents.size)
    }

    @Test fun `pause a playing session rather than resume an older paused one`() {
        grantAccess(true)
        val old = session(PlaybackState.STATE_PAUSED)
        val active = session(PlaybackState.STATE_PLAYING)
        control.togglePlayPause()
        assertEquals(PlaybackState.ACTION_PAUSE, shadowOf(active.transportControls).lastPerformedAction)
        assertEquals(0L, shadowOf(old.transportControls).lastPerformedAction)
        assertEquals(0, audio.dispatchedMediaKeyEvents.size)
    }

    @Test fun `resume uses the latest session state and does not also send a media key`() {
        grantAccess(true)
        val player = session(PlaybackState.STATE_PLAYING)
        control.togglePlayPause()
        shadowOf(player).setPlaybackState(playback(PlaybackState.STATE_PAUSED))
        control.togglePlayPause()
        assertEquals(PlaybackState.ACTION_PLAY, shadowOf(player.transportControls).lastPerformedAction)
        assertEquals(0, audio.dispatchedMediaKeyEvents.size)
    }

    @Test fun `without listener access send a complete pause then play as audio changes`() {
        grantAccess(false)
        audio.setIsMusicActive(true)
        control.togglePlayPause()
        audio.setIsMusicActive(false)
        control.togglePlayPause()
        val events = audio.dispatchedMediaKeyEvents
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY), events.map { it.keyCode })
        for ((down, up) in events.chunked(2)) {
            assertEquals(KeyEvent.ACTION_DOWN, down.action)
            assertEquals(KeyEvent.ACTION_UP, up.action)
            assertEquals(0, down.repeatCount)
            assertEquals(down.downTime, up.downTime)
        }
    }

    @Test fun `revoking access drops the old controller and uses system keys`() {
        grantAccess(true)
        val player = session(PlaybackState.STATE_PAUSED)
        grantAccess(false)
        audio.setIsMusicActive(true)
        control.togglePlayPause()
        assertEquals(0L, shadowOf(player.transportControls).lastPerformedAction)
        assertEquals(KeyEvent.KEYCODE_MEDIA_PAUSE, audio.dispatchedMediaKeyEvents.first().keyCode)
    }
}
