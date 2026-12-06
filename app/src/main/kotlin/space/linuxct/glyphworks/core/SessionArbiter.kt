package space.linuxct.glyphworks.core

interface SessionControl {
    /** Render thread. Wakes or extends the session; false means this press is wake-only. */
    fun onInteraction(): Boolean
}

interface MatrixLease {
    fun pushFrame(frame: IntArray)
    fun release(immediate: Boolean = false)
}

/** Ownership, deadlines and lease changes are serialized with screen activation on the render thread. */
class SessionArbiter(
    private val isSupported: Boolean,
    private val acquire: (onFirstFrame: () -> Unit) -> MatrixLease,
    private val scheduler: RenderScheduler,
    private val screenManager: ScreenManager,
    private val prefs: Prefs,
    private val onSessionChanged: (running: Boolean) -> Unit = {},
) : SessionControl {
    private enum class Owner { NONE, TOY, DIRECT, PREVIEW }

    private var owner = Owner.NONE

    @Volatile
    private var bound = false
    val toyBound: Boolean get() = bound

    private var timeoutSeconds = readTimeout()
    // A cold start (unlock, accessibility reconnect, alarm) isn't a carousel selection.
    private var sleeping = timeoutSeconds > 0
    private var deadline: Cancelable? = null
    private var displayed = false
    private var previewActive = false
    private var lease: MatrixLease? = null
    private var stopAlarm: (() -> Unit)? = null
    private var sessionId = 0L

    fun setToyBound(bound: Boolean) = scheduler.run {
        if (bound == toyBound) return@run
        this.bound = bound
        // When another system toy is selected, don't fall straight back to DIRECT.
        sleeping = !bound && timeoutSeconds > 0
        recompute(resetDeadline = true)
    }

    fun setPreviewActive(active: Boolean) = scheduler.run {
        if (active == previewActive) return@run
        previewActive = active
        // Enter preview before starting a sleeping session, and stop that session
        // before leaving preview. Neither edge should briefly flash the old toy.
        if (active) screenManager.beginLivePreview()
        recompute(resetDeadline = true)
        if (!active) screenManager.endLivePreview()
    }

    fun onTimeoutChanged() = scheduler.run {
        val wasManuallyOff = timeoutSeconds == PrefKeys.TOY_MANUALLY_OFF
        timeoutSeconds = readTimeout()
        if (wasManuallyOff || timeoutSeconds == 0) sleeping = false
        recompute(resetDeadline = true)
    }

    /** Passive lifecycle notification. Never wakes a timed-out toy or extends its deadline. */
    fun revive() = scheduler.run { recompute() }

    override fun onInteraction(): Boolean {
        if (timeoutSeconds == PrefKeys.TOY_MANUALLY_OFF) return false
        val alreadyRunning = owner != Owner.NONE
        sleeping = false
        recompute(resetDeadline = true)
        return alreadyRunning
    }

    fun pushFrame(frame: IntArray) {
        lease?.pushFrame(frame)
    }

    /** Serialize the alarm's independent lease with switching the matrix off or selecting a toy. */
    fun showAlarmIfIdle(durationMs: Long, show: () -> MatrixLease, finished: () -> Unit) = scheduler.run {
        if (owner != Owner.NONE || timeoutSeconds == PrefKeys.TOY_MANUALLY_OFF || stopAlarm != null) {
            finished()
            return@run
        }
        val alarm = show()
        val expiry = scheduler.postDelayed(durationMs) { stopAlarm?.invoke() }
        stopAlarm = {
            stopAlarm = null
            expiry.cancel()
            alarm.release(immediate = true)
            finished()
        }
    }

    private fun readTimeout() = PrefKeys.toyTimeout(prefs)

    private fun armTimeout() {
        deadline?.cancel()
        deadline = null
        if (timeoutSeconds <= 0 || owner == Owner.NONE || previewActive) return
        val idleMs = timeoutSeconds * 1000L
        // Give a cold SDK connection a chance to deliver its first frame, but never
        // leave a dead connection, compositor and sensors running indefinitely.
        deadline = scheduler.postIdleDeadline(if (displayed) idleMs else maxOf(idleMs, CONNECT_WINDOW_MS)) {
            deadline = null
            sleeping = true
            recompute()
        }
    }

    private fun masterOn() = prefs.getBoolean(PrefKeys.MASTER_TOGGLE, PrefKeys.MASTER_TOGGLE_DEF)

    private fun recompute(resetDeadline: Boolean = false) {
        val newOwner = when {
            timeoutSeconds == PrefKeys.TOY_MANUALLY_OFF -> Owner.NONE
            previewActive -> Owner.PREVIEW
            sleeping -> Owner.NONE
            toyBound -> Owner.TOY
            masterOn() && isSupported -> Owner.DIRECT
            else -> Owner.NONE
        }
        if (newOwner != Owner.NONE || timeoutSeconds == PrefKeys.TOY_MANUALLY_OFF) stopAlarm?.invoke()
        if (newOwner == owner) {
            if (resetDeadline) armTimeout()
            return
        }
        val wasRunning = owner != Owner.NONE
        val shouldRun = newOwner != Owner.NONE
        DebugLog.i(C, "owner $owner -> $newOwner (bound=$toyBound sleeping=$sleeping)")
        owner = newOwner
        if (shouldRun && !wasRunning) {
            val id = ++sessionId
            displayed = false
            lease = acquire {
                scheduler.run {
                    if (lease != null && id == sessionId) {
                        displayed = true
                        armTimeout()
                    }
                }
            }
            screenManager.startSession()
            onSessionChanged(true)
        } else if (!shouldRun && wasRunning) {
            screenManager.stopSession()
            lease?.release(immediate = timeoutSeconds != 0)
            lease = null
            onSessionChanged(false)
        }
        armTimeout()
    }

    private companion object {
        const val C = "Arbiter"
        const val CONNECT_WINDOW_MS = 30_000L
    }
}
