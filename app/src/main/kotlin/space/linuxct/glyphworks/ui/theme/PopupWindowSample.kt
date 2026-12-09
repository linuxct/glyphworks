package space.linuxct.glyphworks.ui.theme

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect

/** A bounded copy of the *parent* surface. The popup display list never references a RenderNode
 * from another window. Only parent draws or changes in popup placement request a new sample. */
internal class PopupWindowSample(private val window: Window, private val popup: View, private val bleed: Int) : Runnable {
    class Frame(val bitmap: Bitmap, val area: IntRect) {
        val image = bitmap.asImageBitmap()
    }

    var frame by mutableStateOf<Frame?>(null)
        private set
    private val source = window.decorView
    private val xy = IntArray(2)
    private var spare: Bitmap? = null
    private var active = false
    private var posted = false
    private var copying = false
    private var dirty = true
    private var moved = false
    private var awaitingCommit = false
    private val frameCommitted = Runnable {
        awaitingCommit = false
        dirty = true
        schedule()
    }
    private val beforeDraw = ViewTreeObserver.OnPreDrawListener {
        // PixelCopy reads the last submitted buffer. Don't miss the final frame of a moving
        // parent by copying just before HWUI has submitted it.
        if (source.isHardwareAccelerated) {
            if (!awaitingCommit) {
                awaitingCommit = true
                source.viewTreeObserver.registerFrameCommitCallback(frameCommitted)
            }
        } else {
            frameCommitted.run()
        }
        true
    }

    fun start() {
        active = true
        source.viewTreeObserver.addOnPreDrawListener(beforeDraw)
        schedule()
    }

    fun stop() {
        active = false
        source.removeCallbacks(this)
        source.viewTreeObserver.let {
            if (it.isAlive) {
                it.removeOnPreDrawListener(beforeDraw)
                it.unregisterFrameCommitCallback(frameCommitted)
            }
        }
        // A copy can still complete, and HWUI can still hold the previous bitmap. Don't recycle.
        spare = null
        frame = null
    }

    fun placementChanged() {
        moved = true
        schedule()
    }

    private fun schedule() {
        if (active && !copying && !posted) posted = source.post(this)
    }

    private fun View.screenBounds(): IntRect {
        getLocationOnScreen(xy)
        return IntRect(xy[0], xy[1], xy[0] + width, xy[1] + height)
    }

    override fun run() {
        posted = false
        val handler = source.handler ?: return
        if (!active || !source.isAttachedToWindow || !popup.isAttachedToWindow) return
        val parent = source.screenBounds()
        // Window bounds stay fixed during Material's scale/fade. No buffer resize per spring frame.
        val target = popup.rootView.screenBounds()
        if (target.isEmpty) return
        val area = IntRect(target.left - bleed, target.top - bleed, target.right + bleed, target.bottom + bleed)
            .intersect(parent)
        moved = false
        if (area.isEmpty) {
            frame = null
            return
        }
        if (!dirty && area == frame?.area) return
        dirty = false
        source.getLocationInWindow(xy)
        val local = area.translate(IntOffset(xy[0], xy[1]) - parent.topLeft)
        // PixelCopy adds the window's surface (e.g. shadow) insets itself.
        val rect = Rect(local.left, local.top, local.right, local.bottom)
        val dest = spare?.takeIf { it.width == area.width && it.height == area.height }
            ?: Bitmap.createBitmap(area.width, area.height, Bitmap.Config.ARGB_8888)
        spare = null
        copying = true
        try {
            PixelCopy.request(window, rect, dest, { status ->
                copying = false
                if (active) {
                    if (status == PixelCopy.SUCCESS) {
                        spare = frame?.bitmap
                        frame = Frame(dest, area)
                    } else {
                        spare = dest
                    }
                    if (dirty || moved) schedule()
                }
            }, handler)
        } catch (_: IllegalArgumentException) {
            // An attached window can lose its backing surface during pause/dismiss. Try on its
            // next real draw, not on a timer, and never read some other window in its place.
            copying = false
            spare = dest
        }
    }
}
