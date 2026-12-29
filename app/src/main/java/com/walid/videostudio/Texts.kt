package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint

/** The free texts visible at a moment, on a transparent layer. Null state is cached: it redraws only on change. */
class TextLayer(private val project: Project) {
    private var key: List<Pair<TextItem, Int>>? = null
    private var bitmap: Bitmap? = null

    fun at(timeMs: Long): Bitmap {
        val visible = project.texts
            .filter { timeMs >= it.startMs && timeMs < it.startMs + it.durationMs && it.text.isNotBlank() }
            .map { it to step(it, timeMs) }
        bitmap?.let { if (visible == key) return it }
        key = visible
        return draw(visible).also { bitmap = it }
    }

    /** Ten steps of appearing at the start and disappearing at the end. */
    private fun step(item: TextItem, timeMs: Long): Int {
        if (item.anim == 0) return 10
        val edge = minOf(timeMs - item.startMs, item.startMs + item.durationMs - timeMs)
        return (edge / 30).toInt().coerceIn(1, 10)
    }

    private fun draw(visible: List<Pair<TextItem, Int>>): Bitmap {
        val width = project.width
        val height = project.height
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val unit = minOf(width, height) / 1080f
        for ((item, step) in visible) {
            val appear = ease(step / 10f)
            val color = intArrayOf(Color.WHITE, Color.rgb(255, 209, 64), Color.rgb(235, 64, 52),
                Color.rgb(64, 200, 110), Color.rgb(70, 140, 255), Color.BLACK)[item.color.coerceIn(0, 5)]
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = floatArrayOf(44f, 64f, 92f, 132f)[item.size.coerceIn(0, 3)] * unit
                typeface = Typeface.DEFAULT_BOLD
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
