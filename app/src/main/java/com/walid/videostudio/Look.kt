package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import kotlin.math.hypot
import kotlin.math.sin

private fun frac(x: Float) = x - kotlin.math.floor(x)

/** Dark edges, a warm light from above and drifting gold dust. The same picture is used by preview and export. */
class Atmosphere(width: Int, height: Int) {
    // Half size is enough for soft light and keeps memory low.
    private val w = width / 2
    private val h = height / 2
    private val buffers = Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
    private var next = 0
    private val vignette = Paint().apply {
        shader = RadialGradient(w / 2f, h / 2f, hypot(w / 2f, h / 2f),
            intArrayOf(0, 0, Color.argb(190, 0, 0, 0)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    private val light = Paint().apply {
        shader = RadialGradient(w / 2f, 0f, h * 0.6f, Color.argb(70, 255, 190, 80), 0, Shader.TileMode.CLAMP)
    }
    private val dust = Paint(Paint.ANTI_ALIAS_FLAG)

    fun at(seconds: Float): Bitmap {
        // Alternating between two bitmaps makes sure the video effect sees each new frame.
        val bitmap = buffers[next]
        next = 1 - next
        bitmap.eraseColor(0)
        val canvas = Canvas(bitmap)
        canvas.drawPaint(vignette)
        canvas.drawPaint(light)
        val unit = minOf(w, h) / 540f
        for (i in 1..40) {
            val x = frac(i * 0.618f + 0.015f * sin(seconds + i))
            val y = frac(i * 0.371f - seconds * (0.015f + 0.03f * frac(i * 0.137f)))
            val size = (1.2f + 2.8f * frac(i * 0.293f)) * unit
            val glow = 0.5f + 0.5f * sin(seconds * 2f + i)
            dust.color = Color.argb((35 * glow).toInt(), 255, 200, 90)
            canvas.drawCircle(x * w, y * h, size * 3, dust)
            dust.color = Color.argb((80 + 150 * glow).toInt(), 255, 220, 130)
            canvas.drawCircle(x * w, y * h, size, dust)
        }
        return bitmap
    }
}

fun endCard(title: String, line: String, width: Int, height: Int, face: Typeface = Typeface.DEFAULT_BOLD): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(12, 9, 6), PorterDuff.Mode.SRC)
    canvas.drawPaint(Paint().apply {
        shader = RadialGradient(width / 2f, height / 2f, minOf(width, height) * 0.75f,
            Color.rgb(72, 48, 14), Color.rgb(12, 9, 6), Shader.TileMode.CLAMP)
    })
    val unit = minOf(width, height) / 1080f
    fun layout(text: String, size: Float, color: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * unit
            typeface = face
            this.color = color
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, (width - 160 * unit).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .build()
    }
    fun draw(text: StaticLayout, top: Float) {
        canvas.save()
        canvas.translate(80 * unit, top)
        text.draw(canvas)
        canvas.restore()
    }
    val gold = Color.rgb(255, 209, 64)
    val big = layout(title, 110f, gold)
    val small = layout(line, 56f, Color.WHITE)
    draw(big, height / 2f - big.height - 30 * unit)
    canvas.drawRect(width / 2f - 130 * unit, height / 2f, width / 2f + 130 * unit, height / 2f + 6 * unit,
        Paint().apply { color = gold })
    draw(small, height / 2f + 40 * unit)
    return bitmap
}
