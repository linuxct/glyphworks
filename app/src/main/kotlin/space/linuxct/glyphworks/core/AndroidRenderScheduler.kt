package space.linuxct.glyphworks.core

import android.app.AlarmManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock

class AndroidRenderScheduler(private val alarms: AlarmManager) : RenderScheduler {

    private val thread = HandlerThread("compositor-worker").apply { start() }
    private val handler = Handler(thread.looper)
    private var ticker: Runnable? = null

    override fun setTicker(intervalMs: Long, tick: () -> Unit) {
        ticker?.let { handler.removeCallbacks(it) }
        val next = object : Runnable {
            override fun run() {
                if (ticker !== this) return
                tick()
                if (ticker === this) handler.postDelayed(this, intervalMs)
            }
        }
        ticker = next
        handler.post(next)
    }

    override fun clearTicker() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
    }

    override fun postDelayed(delayMs: Long, action: () -> Unit): Cancelable {
        val scheduled = Runnable { action() }
        handler.postDelayed(scheduled, delayMs)
        return object : Cancelable {
            override fun cancel() {
                handler.removeCallbacks(scheduled)
            }
        }
    }

    override fun postIdleDeadline(delayMs: Long, action: () -> Unit): Cancelable {
        // A Handler alone pauses during suspend, potentially leaving the LEDs on overnight.
        // Listener alarms don't need exact-alarm permission and don't restart a dead process.
        // Keep the Handler as a backstop: Android can drop listener alarms on lifecycle loss.
        val deadline = object : AlarmManager.OnAlarmListener, Runnable, Cancelable {
            var pending = true
            override fun onAlarm() = run()
            override fun run() {
                if (!pending) return
                cancel()
                action()
            }
            override fun cancel() {
                pending = false
                handler.removeCallbacks(this)
                alarms.cancel(this)
            }
        }
        handler.postDelayed(deadline, delayMs)
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs,
            "GlyphWorks idle", deadline, handler)
        return deadline
    }

    override fun run(action: () -> Unit) {
        if (Looper.myLooper() == thread.looper) action() else handler.post(action)
    }
}
