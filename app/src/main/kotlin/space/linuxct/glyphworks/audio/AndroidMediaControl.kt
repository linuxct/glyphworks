package space.linuxct.glyphworks.audio

import android.content.Context
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.KeyEvent
import space.linuxct.glyphworks.core.DebugLog
import space.linuxct.glyphworks.core.MediaControlPort
import space.linuxct.glyphworks.notifications.NotificationAccess

internal class AndroidMediaControl(private val context: Context) : MediaControlPort {
    private val audio = context.getSystemService(AudioManager::class.java)

    override fun togglePlayPause() {
        // Query on the press, not on every visualizer frame. Never send a second command
        // after targeting a player: a second toggle could undo the first one.
        if (NotificationAccess.isGranted(context)) {
            try {
                if (controlSession()) return
            } catch (_: SecurityException) {
                // Listener access can be revoked between checking it and requesting sessions.
                DebugLog.i("Media", "Session access revoked; using media keys")
            }
        }

        // PLAY_PAUSE goes through Android's headset gesture handler. Send the actual
        // transport key instead, including when the user hasn't granted listener access.
        val manager = audio ?: return
        val code = if (manager.isMusicActive) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0)
        manager.dispatchMediaKeyEvent(down)
        manager.dispatchMediaKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        DebugLog.i("Media", "Dispatched ${KeyEvent.keyCodeToString(code)}")
    }

    private fun controlSession(): Boolean {
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return false
        // Now Playing displays a playing session ahead of a buffering or connecting one.
        var starting: MediaController? = null
        var paused: MediaController? = null
        for (controller in manager.getActiveSessions(NotificationAccess.component(context))) {
            val state = controller.playbackState ?: continue
            when (state.state) {
                PlaybackState.STATE_PLAYING -> return pause(controller, state)
                PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> if (starting == null) starting = controller
                PlaybackState.STATE_PAUSED -> if (paused == null &&
                    state.actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE) != 0L
                ) paused = controller
            }
        }
        if (starting != null) return pause(starting, starting.playbackState ?: return false)
        // Don't start an old paused session over audio from an app without a controller.
        if (paused == null || audio?.isMusicActive == true) return false
        paused.transportControls.play()
        DebugLog.i("Media", "Requested play from paused session")
        return true
    }

    private fun pause(controller: MediaController, state: PlaybackState): Boolean {
        if (state.actions and (PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE) == 0L) return false
        controller.transportControls.pause()
        DebugLog.i("Media", "Requested pause from active session")
        return true
    }
}
