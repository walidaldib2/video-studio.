package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint

/** The overlay pictures and free texts visible at a moment, on a transparent layer. Null state is cached: it redraws only on change. */
class TextLayer(private val project: Project) {
    private var key: Pair<List<Pair<Overlay, Int>>, List<Pair<TextItem, Int>>>? = null
    private val pictures = mutableMapOf<String, Bitmap?>()
    private var bitmap: Bitmap? = null

    fun at(timeMs: Long): Bitmap {
        val visible = project.texts
            .filter { timeMs >= it.startMs && timeMs < it.startMs + it.durationMs && it.text.isNotBlank() }
            .map { it to step(it.anim, it.startMs, it.durationMs, timeMs) }
        val over = project.overlays
            .filter { timeMs >= it.startMs && timeMs < it.startMs + it.durationMs }
            .map { it to step(it.anim, it.startMs, it.durationMs, timeMs) }
        val now = over to visible
        bitmap?.let { if (now == key) return it }
        key = now
        return draw(over, visible).also { bitmap = it }
    }

    /** Ten steps of appearing at the start and disappearing at the end. */
    private fun step(anim: Int, startMs: Long, durationMs: Long, timeMs: Long): Int {
        if (anim == 0) return 10
        val edge = minOf(timeMs - startMs, startMs + durationMs - timeMs)
        return (edge / 30).toInt().coerceIn(1, 10)
    }

    private fun draw(over: List<Pair<Overlay, Int>>, visible: List<Pair<TextItem, Int>>): Bitmap {
        val width = project.width
        val height = project.height
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val unit = minOf(width, height) / 1080f
        // Pictures first, so texts stay readable on top of them.
        for ((item, step) in over) {
            val picture = pictures.getOrPut(item.image) { BitmapFactory.decodeFile(item.image) } ?: continue
            val appear = ease(step / 10f)
            val grow = if (item.anim == 3) 0.5f + 0.5f * appear else 1f
            val w = item.width * width * grow
            val h = w * picture.height / picture.width
            val cx = item.x * width
            val cy = item.y * height + if (item.anim == 2) (1 - appear) * 80 * unit else 0f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.alpha = (255 * appear * item.opacity).toInt()
            canvas.drawBitmap(picture, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), paint)
        }
        for ((item, step) in visible) {
            val appear = ease(step / 10f)
            val color = intArrayOf(Color.WHITE, Color.rgb(255, 209, 64), Color.rgb(235, 64, 52),
                Color.rgb(64, 200, 110), Color.rgb(70, 140, 255), Color.BLACK)[item.color.coerceIn(0, 5)]
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = floatArrayOf(44f, 64f, 92f, 132f)[item.size.coerceIn(0, 3)] * unit
                typeface = typefaceFor(item.font, project.fontFile)
            }
            val box = (width - 80 * unit).toInt()
            val layout = StaticLayout.Builder.obtain(item.text, 0, item.text.length, paint, box)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                .build()
            val rise = if (item.anim == 2) (1 - appear) * 80 * unit else 0f
            val grow = if (item.anim == 3) 0.5f + 0.5f * appear else 1f
            canvas.save()
            canvas.translate(item.x * width, item.y * height + rise)
            canvas.scale(grow, grow)
            canvas.translate(-box / 2f, -layout.height / 2f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = paint.textSize * 0.14f
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = if (item.color == 5) Color.WHITE else Color.BLACK
            paint.alpha = (255 * appear).toInt()
            layout.draw(canvas)
            paint.style = Paint.Style.FILL
            paint.color = color
            paint.alpha = (255 * appear).toInt()
            layout.draw(canvas)
            canvas.restore()
        }
        return result
    }
}
