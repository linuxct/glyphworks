package space.linuxct.glyphworks.audio

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import space.linuxct.glyphworks.core.MediaControlPort

/** Let Android choose the media session, just as it does for a headset play/pause button. */
internal class AndroidMediaControl(context: Context) : MediaControlPort {
    private val audio = context.getSystemService(AudioManager::class.java)

    override fun togglePlayPause() {
        val manager = audio ?: return
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
        manager.dispatchMediaKeyEvent(down)
        manager.dispatchMediaKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
    }
}
