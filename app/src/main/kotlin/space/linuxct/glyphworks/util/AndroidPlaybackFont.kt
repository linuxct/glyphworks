package space.linuxct.glyphworks.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.ceil

/** Use Android's shaping, bidi and font fallback for names outside the pixel alphabet. */
internal fun systemPlaybackColumns(text: String, height: Int): IntArray {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = height.toFloat()
    }
    val width = ceil(Layout.getDesiredWidth(text, paint)).toInt().coerceAtLeast(1)
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setIncludePad(true).build()
    val ratio = height.toFloat() / layout.height
    val bitmap = Bitmap.createBitmap(ceil(width * ratio).toInt().coerceAtLeast(1), height, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.scale(ratio, ratio)
        layout.draw(canvas)
        val columns = IntArray(bitmap.width)
        val row = IntArray(bitmap.width)
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            for (x in row.indices) if (Color.alpha(row[x]) >= 64) columns[x] = columns[x] or (1 shl y)
        }
        return columns
    } finally {
        bitmap.recycle()
    }
}
