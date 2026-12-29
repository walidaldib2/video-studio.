package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.hypot

/** The previous picture leaving at progress p (0..1). One drawing for both preview and export. */
fun drawLeaving(canvas: Canvas, picture: Bitmap, transition: Int, p: Float, width: Int = canvas.width, height: Int = canvas.height) {
    if (p >= 1f) return
    val w = width.toFloat()
    val h = height.toFloat()
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.save()
    when (transition) {
        DISSOLVE -> paint.alpha = (255 * (1 - p)).toInt()
        SLIDE -> canvas.translate(-p * w, 0f)
        SLIDE_UP -> canvas.translate(0f, -p * h)
        WIPE -> canvas.clipRect(0f, 0f, w * (1 - p), h)
        CIRCLE -> canvas.clipOutPath(Path().apply { addCircle(w / 2, h / 2, p * hypot(w, h) / 2, Path.Direction.CW) })
        ZOOM -> {
            canvas.scale(1 + p, 1 + p, w / 2, h / 2)
            paint.alpha = (255 * (1 - p)).toInt()
        }
        SPIN -> {
            canvas.rotate(120 * p, w / 2, h / 2)
            canvas.scale(1 - p, 1 - p, w / 2, h / 2)
        }
    }
    canvas.drawBitmap(picture, null, android.graphics.RectF(0f, 0f, w, h), paint)
    canvas.restore()
}
