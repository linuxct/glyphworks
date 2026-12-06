package space.linuxct.glyphworks.notifications

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import space.linuxct.glyphworks.core.Cancelable
import space.linuxct.glyphworks.core.MediaState
import space.linuxct.glyphworks.core.PlaybackConnection
import space.linuxct.glyphworks.core.PlaybackPort
import space.linuxct.glyphworks.core.playbackText
import space.linuxct.glyphworks.core.trackField
import space.linuxct.glyphworks.core.trackText

/** Session access requires BOTH a connected notification listener and an active hardware toy.
 * All binder subscription changes are serialized with the listener-service lifecycle on main. */
internal object AndroidPlayback : PlaybackPort {
    private val main = Handler(Looper.getMainLooper())
    private val connection = PlaybackConnection<GlyphNotificationListenerService> { service, show ->
        service.getSystemService(MediaSessionManager::class.java)?.let { manager ->
            Sessions(service, manager, show).apply { start() }
        }
    }

    fun connected(service: GlyphNotificationListenerService) = connection.connected(service)
    fun disconnected(service: GlyphNotificationListenerService) = connection.disconnected(service)

    override fun observe(onText: (String) -> Unit): Cancelable {
        // Both tasks run on main in enqueue order, even if the toy closes before subscribe runs.
        var subscription: Cancelable? = null
        main.post { subscription = connection.observe(onText) }
        return object : Cancelable {
            override fun cancel() {
                main.post { subscription?.cancel() }
            }
        }
    }

    private class Sessions(
        private val context: Context,
        private val manager: MediaSessionManager,
        private val show: (String) -> Unit,
    ) : MediaSessionManager.OnActiveSessionsChangedListener, Cancelable {
        private var closed = false
        private val controllers = linkedMapOf<MediaController, MediaController.Callback>()

        fun start() {
            val component = NotificationAccess.component(context)
            try {
                manager.addOnActiveSessionsChangedListener(this, component, main)
                onActiveSessionsChanged(manager.getActiveSessions(component))
            } catch (_: SecurityException) {
                // Revocation can race the service disconnection callback.
                cancel()
                show(MediaState.UNKNOWN.label)
            }
        }

        override fun onActiveSessionsChanged(active: List<MediaController>?) {
            if (closed) return
            clearControllers()
            if (active == null || !NotificationAccess.isGranted(context)) {
                show(MediaState.UNKNOWN.label)
                return
            }
            for (controller in active) {
                val callback = object : MediaController.Callback() {
                    private fun changed() {
                        if (controllers[controller] === this) publish()
                    }
                    override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
                    override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
                    override fun onSessionDestroyed() {
                        if (controllers[controller] !== this) return
                        controllers.remove(controller)
                        controller.unregisterCallback(this)
                        publish()
                    }
                }
                controllers[controller] = callback
                controller.registerCallback(callback, main)
            }
            publish()
        }

        private fun publish() {
            if (closed) return
            if (!NotificationAccess.isGranted(context)) {
                clearControllers()
                show(MediaState.UNKNOWN.label)
                return
            }
            show(playbackText(controllers.keys, { controller ->
                when (controller.playbackState?.state) {
                    PlaybackState.STATE_PLAYING -> MediaState.PLAYING
                    PlaybackState.STATE_BUFFERING -> MediaState.BUFFERING
                    PlaybackState.STATE_CONNECTING -> MediaState.CONNECTING
                    PlaybackState.STATE_PAUSED -> MediaState.PAUSED
                    PlaybackState.STATE_STOPPED -> MediaState.STOPPED
                    else -> MediaState.UNKNOWN
                }
            }) { controller ->
                val metadata = controller.metadata
                val title = trackField(metadata?.getText(MediaMetadata.METADATA_KEY_TITLE))
                    ?: trackField(metadata?.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
                trackText(title, trackField(metadata?.getText(MediaMetadata.METADATA_KEY_ARTIST)))
            })
        }

        private fun clearControllers() {
            for ((controller, callback) in controllers) controller.unregisterCallback(callback)
            controllers.clear()
        }

        override fun cancel() {
            if (closed) return
            closed = true
            manager.removeOnActiveSessionsChangedListener(this)
            clearControllers()
        }
    }
}
