package space.linuxct.glyphworks.audio

import android.app.Application
import android.media.AudioManager
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidMediaControlTest {
    @Test fun `one request sends one complete non-repeating system play pause key press`() {
        val app = RuntimeEnvironment.getApplication()
        val audio = checkNotNull(app.getSystemService(AudioManager::class.java))
        AndroidMediaControl(app).togglePlayPause()

        val events = shadowOf(audio).dispatchedMediaKeyEvents
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), events.map { it.action })
        for (event in events) {
            assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, event.keyCode)
            assertEquals(0, event.repeatCount)
            assertEquals(events.first().downTime, event.downTime)
        }
    }
}
