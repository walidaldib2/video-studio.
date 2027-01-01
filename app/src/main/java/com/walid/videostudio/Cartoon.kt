package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val GOLD = Color.rgb(240, 186, 56)
private val BLUE = Color.rgb(86, 164, 255)
/** Where the people stand; the talk goes under this line. */
private const val GROUND = 622f

/**
 * The drawn layer of a cartoon scene: page name, drawing that draws itself, popping labels,
 * word-by-word talk and stick people. Laid out on a 576 x 1024 board, centred in the frame.
 */
class Cartoon(private val scene: Scene, private val project: Project) {
    private val buffers = arrayOfNulls<Bitmap>(2)
    private var next = 0
    private var shown = -1
    private val face = typefaceFor(project.font, project.fontFile)
    private val race by lazy { Race(face) }
    private val story by lazy { StoryDraw(face) }
    /** Blue for the unhappy scenes, gold for the rest. */
    private val accent = if (scene.mood == "زعلان" || scene.mood == "محتار") BLUE else GOLD
    private val words = scene.text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textAlign = Paint.Align.CENTER }

    fun at(progress: Float): Bitmap {
        val frame = (progress.coerceIn(0f, 1f) * scene.frames).toInt()
        if (frame == shown) return buffers[next]!!
        shown = frame
        next = 1 - next
        val bitmap = buffers[next]
            ?: Bitmap.createBitmap(project.width, project.height, Bitmap.Config.ARGB_8888).also { buffers[next] = it }
        bitmap.eraseColor(0)
        val canvas = Canvas(bitmap)
        val k = minOf(project.width / 576f, project.height / 1024f)
        canvas.translate((project.width - 576 * k) / 2, (project.height - 1024 * k) / 2)
        canvas.scale(k, k)
        val ms = frame * 1000f / FPS
        when {
            scene.icon == STORY -> story.draw(canvas, scene, project.brand, ms, scene.frames * 1000f / FPS)
            scene.icon.startsWith(RACE) -> race.draw(canvas, scene, project.brand, frame.toFloat() / scene.frames)
            scene.icon == END_ICON -> ending(canvas, ms)
            else -> scene(canvas, ms)
        }
        return bitmap
    }

    private fun scene(canvas: Canvas, ms: Float) {
        page(canvas)
        labels(canvas, ms)
        drawing(canvas, ms)
        talk(canvas, ms)
        canvas.drawLine(22f, GROUND, 554f, GROUND, stroke(Color.WHITE, 2.5f, 210))
        standing(canvas, 436f, -1, scene.mood, ms, true)
        standing(canvas, 130f, 1, if (scene.mood == "سعيد") "سعيد" else "عادي", ms, false)
    }

    /** The page name with its little ring, at the top. */
    private fun page(canvas: Canvas) {
        if (project.brand.isBlank()) return
        text(canvas, project.brand, 276f, 106f, 28f, Color.WHITE, 230, width = 300f)
        ink.textSize = 28f
        canvas.drawCircle(276f + minOf(ink.measureText(project.brand), 300f) / 2 + 18, 97f, 9f, stroke(Color.WHITE, 2.5f, 230))
    }

    /** A person on the ground line, a little smaller than it is drawn. */
    private fun standing(canvas: Canvas, x: Float, side: Int, mood: String, ms: Float, speaks: Boolean) {
        canvas.save()
        canvas.translate(x, GROUND)
        canvas.scale(0.74f, 0.74f)
        canvas.translate(-x, -880f)
        person(canvas, x, side, mood, ms, speaks)
        canvas.restore()
    }

    private fun ending(canvas: Canvas, ms: Float) {
        val ring = Path().apply { addCircle(288f, 318f, 48f, Path.Direction.CW) }
        trace(canvas, ring, ms / 700f, stroke(GOLD, 6f))
        pop(canvas, 288f, 420f, 0f, (ms - 200) / 350f) { text(canvas, project.brand, 0f, 25f, 78f, Color.WHITE, width = 500f) }
        trace(canvas, Path().apply { moveTo(202f, 468f); quadTo(288f, 458f, 374f, 466f) }, (ms - 500) / 500f, stroke(GOLD, 5f))
        pop(canvas, 288f, 515f, 0f, (ms - 800) / 350f) { pill(canvas, "تابعنا", 28f, filled = true, color = GOLD) }
        canvas.drawLine(22f, GROUND, 554f, GROUND, stroke(Color.WHITE, 2.5f, 210))
        pop(canvas, 288f, 680f, 0f, (ms - 1100) / 350f) { pill(canvas, "ابعته لحد محتاج يفهم", 24f, filled = false, color = Color.WHITE) }
        text(canvas, scene.title, 288f, 750f, 34f, Color.WHITE, alpha((ms - 1400) / 400f), width = 500f)
    }

    private fun alpha(k: Float) = (255 * k.coerceIn(0f, 1f)).toInt()

    private fun stroke(color: Int, width: Float, opacity: Int = 255) = line.also {
        it.color = color
        it.alpha = opacity
        it.strokeWidth = width
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, opacity: Int = 255, width: Float = 520f) {
        if (value.isBlank() || opacity <= 0) return
        ink.style = Paint.Style.FILL
        ink.color = color
        ink.alpha = opacity
        ink.textSize = size
        val wide = ink.measureText(value)
        if (wide > width) ink.textSize = size * width / wide
        canvas.drawText(value, x, y, ink)
    }

    /** Draws only the first part (0..1) of a path, so it looks hand drawn. */
    private fun trace(canvas: Canvas, path: Path, part: Float, paint: Paint) {
        if (part <= 0f) return
        if (part >= 1f) { canvas.drawPath(path, paint); return }
        val measure = PathMeasure(path, false)
        var total = 0f
        do total += measure.length while (measure.nextContour())
        var left = total * ease(part)
        measure.setPath(path, false)
        val piece = Path()
        do {
            if (left <= 0f) break
            measure.getSegment(0f, minOf(left, measure.length), piece, true)
            left -= measure.length
        } while (measure.nextContour())
        canvas.drawPath(piece, paint)
    }

    /** Appears with a small overshoot. */
    private fun pop(canvas: Canvas, x: Float, y: Float, tilt: Float, k: Float, draw: () -> Unit) {
        if (k <= 0f) return
        val t = minOf(k, 1f) - 1f
        val size = 1f + 2.7f * t * t * t + 1.7f * t * t
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(tilt)
        canvas.scale(size, size)
        draw()
        canvas.restore()
    }

    private fun pill(canvas: Canvas, value: String, size: Float, filled: Boolean, color: Int) {
        ink.textSize = size
        val half = minOf(ink.measureText(value), 420f) / 2 + 22
        val box = RectF(-half, -size * 0.9f, half, size * 0.9f)
        ink.style = Paint.Style.FILL
        ink.color = if (filled) color else Color.rgb(16, 13, 6)
        canvas.drawRoundRect(box, 14f, 14f, ink)
        canvas.drawRoundRect(box, 14f, 14f, stroke(color, 2.5f))
        text(canvas, value, 0f, size * 0.34f, size, if (filled) Color.rgb(35, 26, 0) else color, width = 420f)
    }

    private fun labels(canvas: Canvas, ms: Float) {
        val labels = scene.labels.split("|", "،", "/").map { it.trim() }.filter { it.isNotEmpty() }.take(2)
        labels.forEachIndexed { i, label ->
            pop(canvas, 288f, if (labels.size == 1) 310f else 262f + 56f * i, 0f, (ms - 300 - 600 * i) / 350f) {
                pill(canvas, label, 30f, filled = false, color = accent)
            }
        }
    }

    private fun drawing(canvas: Canvas, ms: Float) {
        if (scene.icon.isEmpty()) return
        val part = (ms - 100) / 900f
        canvas.save()
        canvas.translate(288f, 430f + 4f * sin(ms / 420f))
        canvas.scale(0.72f, 0.72f)
        if (scene.icon == "سؤال" || scene.icon.any(Char::isDigit)) {
            val value = if (scene.icon == "سؤال") "؟" else scene.icon
            ink.textSize = if (value.length <= 2) 190f else 100f
            val path = Path()
            ink.getTextPath(value, 0, value.length, 0f, ink.textSize * 0.35f, path)
            trace(canvas, path, part, stroke(accent, 6f))
            ink.style = Paint.Style.FILL
            ink.color = accent
            ink.alpha = alpha((part - 1f) * 3)
            if (ink.alpha > 0) canvas.drawPath(path, ink)
        } else {
            trace(canvas, icon(scene.icon, ms), part, stroke(accent, 7f))
            // A white inner part over the coloured outline.
            trace(canvas, inside(scene.icon), part - 0.4f, stroke(Color.WHITE, 5f))
        }
        canvas.restore()
    }

    private fun inside(name: String) = Path().apply {
        fun poly(vararg v: Float) {
            moveTo(v[0], v[1])
            for (i in 2 until v.size step 2) lineTo(v[i], v[i + 1])
        }
        when (name) {
            "كلمة حق" -> {
                poly(0f, -55f, 0f, 30f); poly(-25f, 30f, 25f, 30f); poly(-50f, -38f, 50f, -38f)
                for (x in floatArrayOf(-50f, 50f)) { poly(x - 20, 0f, x, -38f, x + 20, 0f); moveTo(x - 20, 0f); quadTo(x, 20f, x + 20, 0f) }
            }
            "مخ" -> {
                poly(0f, -62f, 0f, 60f)
                for (s in intArrayOf(-1, 1)) { moveTo(20f * s, -38f); quadTo(52f * s, -28f, 30f * s, -6f); moveTo(52f * s, 12f); quadTo(22f * s, 20f, 40f * s, 40f) }
            }
        }
    }

    /** Line drawings on a -100..100 square. */
    private fun icon(name: String, ms: Float): Path {
        val p = Path()
        fun poly(vararg v: Float) {
            p.moveTo(v[0], v[1])
            for (i in 2 until v.size step 2) p.lineTo(v[i], v[i + 1])
        }
        fun circle(x: Float, y: Float, r: Float) = p.addCircle(x, y, r, Path.Direction.CW)
        fun axes() = poly(-90f, -90f, -90f, 90f, 90f, 90f)
        when (name) {
            "سهم طالع" -> { axes(); poly(-72f, 60f, -35f, 15f, -2f, 38f, 75f, -62f); poly(42f, -62f, 75f, -62f, 75f, -28f) }
            "سهم واقف" -> { axes(); poly(-70f, 20f, -30f, 8f, 10f, 26f, 75f, 18f); poly(52f, -4f, 76f, 18f, 52f, 40f) }
            "أعمدة" -> {
                poly(-92f, 85f, 92f, 85f)
                for (i in 0..3) p.addRect(-78f + i * 42, 45f - i * 32, -50f + i * 42, 85f, Path.Direction.CW)
                poly(-70f, 15f, -20f, -25f, 15f, -20f, 70f, -82f)
            }
            "ميزان" -> {
                val tilt = 14f * sin(ms / 500f)
                poly(0f, -80f, 0f, 80f); poly(-45f, 80f, 45f, 80f); circle(0f, -84f, 7f)
                poly(-68f, -55f + tilt, 68f, -55f - tilt)
                for (side in intArrayOf(-1, 1)) {
                    val x = 68f * side
                    val y = -55f - tilt * side
                    poly(x - 30, y + 62, x, y, x + 30, y + 62)
                    p.moveTo(x - 32, y + 62); p.quadTo(x, y + 96, x + 32, y + 62); p.lineTo(x - 32, y + 62)
                }
            }
            "تقويم" -> {
                p.addRoundRect(RectF(-82f, -68f, 82f, 88f), 14f, 14f, Path.Direction.CW)
                poly(-82f, -30f, 82f, -30f); poly(-44f, -88f, -44f, -52f); poly(44f, -88f, 44f, -52f)
                for (row in 0..2) for (col in 0..3) circle(-54f + col * 36, -4f + row * 30, 4f)
                circle(18f, 26f, 17f)
            }
            "عين" -> {
                p.moveTo(-95f, 0f); p.quadTo(0f, -92f, 95f, 0f); p.quadTo(0f, 92f, -95f, 0f)
                val look = 8f * sin(ms / 600f)
                circle(look, 0f, 32f); circle(look, 0f, 12f)
            }
            "ساعة" -> return clock(ms)
            "ناس" -> for (x in floatArrayOf(-55f, 55f, 0f)) {
                val y = if (x == 0f) 0f else -25f
                circle(x, y - 30, 24f)
                p.moveTo(x - 36, y + 62); p.cubicTo(x - 36, y - 12, x + 36, y - 12, x + 36, y + 62)
            }
            "مبنى" -> {
                poly(-95f, 90f, 95f, 90f); poly(-60f, 90f, -60f, -85f, 30f, -85f, 30f, 90f); poly(30f, -30f, 75f, -30f, 75f, 90f)
                for (row in 0..3) for (col in 0..1) p.addRect(-42f + col * 36, -66f + row * 34, -24f + col * 36, -48f + row * 34, Path.Direction.CW)
                for (row in 0..2) p.addRect(44f, -10f + row * 32, 62f, 8f + row * 32, Path.Direction.CW)
            }
            "درع" -> {
                p.moveTo(0f, -90f); p.lineTo(72f, -62f); p.cubicTo(72f, 25f, 45f, 68f, 0f, 92f)
                p.cubicTo(-45f, 68f, -72f, 25f, -72f, -62f); p.close()
                poly(-32f, 0f, -8f, 26f, 36f, -26f)
            }
            "كلمة حق" -> {
                p.addRoundRect(RectF(-92f, -80f, 92f, 55f), 24f, 24f, Path.Direction.CW)
                poly(-40f, 55f, -55f, 92f, -5f, 55f)
            }
            "مخ" -> for (s in intArrayOf(-1, 1)) {
                p.moveTo(0f, -62f)
                p.cubicTo(30f * s, -95f, 85f * s, -65f, 70f * s, -30f)
                p.cubicTo(105f * s, -12f, 100f * s, 35f, 68f * s, 40f)
                p.cubicTo(70f * s, 80f, 20f * s, 88f, 0f, 60f)
            }
            "يافطة" -> {
                poly(0f, -92f, 0f, 88f); poly(-30f, 88f, 30f, 88f)
                poly(0f, -75f, -70f, -75f, -95f, -53f, -70f, -31f, 0f, -31f)
                poly(0f, -12f, 70f, -12f, 95f, 10f, 70f, 32f, 0f, 32f)
            }
            "قفل" -> {
                p.addRoundRect(RectF(-68f, -12f, 68f, 90f), 16f, 16f, Path.Direction.CW)
                p.moveTo(-40f, -12f); p.lineTo(-40f, -45f); p.cubicTo(-40f, -105f, 40f, -105f, 40f, -45f); p.lineTo(40f, -12f)
                circle(0f, 30f, 14f); poly(0f, 44f, 0f, 62f)
            }
            "ترابيزة" -> {
                val turn = 0.28f + 0.1f * sin(ms / 300f)
                poly(-75f, -75f * turn, 75f, 75f * turn)
                poly(-52f, -52f * turn, -62f, 55f); poly(52f, 52f * turn, 42f, 80f)
                p.moveTo(-70f, -45f); p.quadTo(0f, -112f, 72f, -40f); poly(48f, -45f, 72f, -40f, 72f, -66f)
            }
            "رسايل" -> {
                p.addRoundRect(RectF(-95f, -65f, 20f, 15f), 18f, 18f, Path.Direction.CW); poly(-70f, 15f, -78f, 44f, -45f, 15f)
                p.addRoundRect(RectF(-10f, -15f, 95f, 60f), 18f, 18f, Path.Direction.CW); poly(70f, 60f, 80f, 88f, 45f, 60f)
            }
            "تحذير" -> { poly(0f, -85f, 95f, 78f, -95f, 78f, 0f, -85f); poly(0f, -28f, 0f, 28f); circle(0f, 52f, 6f) }
            "قلب" -> {
                p.moveTo(0f, 80f)
                p.cubicTo(-120f, 0f, -75f, -95f, 0f, -38f)
                p.cubicTo(75f, -95f, 120f, 0f, 0f, 80f)
            }
            "صح" -> { circle(0f, 0f, 88f); poly(-42f, 2f, -12f, 34f, 46f, -30f) }
            "غلط" -> { circle(0f, 0f, 88f); poly(-35f, -35f, 35f, 35f); poly(35f, -35f, -35f, 35f) }
            "لمبة" -> {
                p.moveTo(-24f, 45f); p.cubicTo(-90f, 0f, -55f, -75f, 0f, -75f); p.cubicTo(55f, -75f, 90f, 0f, 24f, 45f); p.close()
                poly(-22f, 60f, 22f, 60f); poly(-18f, 75f, 18f, 75f); poly(-12f, 10f, 0f, -15f, 12f, 10f)
                poly(0f, -98f, 0f, -88f); poly(-82f, -62f, -68f, -52f); poly(82f, -62f, 68f, -52f)
            }
            "فلوس" -> {
                p.addRoundRect(RectF(-95f, -75f, 75f, 15f), 10f, 10f, Path.Direction.CW)
                circle(-10f, -30f, 24f)
                for (i in 0..2) p.addOval(RectF(10f, 70f - i * 22, 90f, 92f - i * 22), Path.Direction.CW)
            }
            "ورقة" -> {
                poly(-65f, -90f, 30f, -90f, 68f, -52f, 68f, 90f, -65f, 90f, -65f, -90f); poly(30f, -90f, 30f, -52f, 68f, -52f)
                for (i in 0..3) poly(-40f, -22f + i * 28, 42f, -22f + i * 28)
            }
            else -> {
                for (i in 0..10) {
                    val r = if (i % 2 == 0) 92f else 40f
                    val a = i * PI / 5 - PI / 2
                    val x = (r * cos(a)).toFloat()
                    val y = (r * sin(a)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
            }
        }
        return p
    }

    private fun clock(ms: Float) = Path().apply {
        addCircle(0f, 0f, 88f, Path.Direction.CW)
        for (i in 0 until 4) {
            val a = i * PI / 2
            moveTo((74 * cos(a)).toFloat(), (74 * sin(a)).toFloat())
            lineTo((86 * cos(a)).toFloat(), (86 * sin(a)).toFloat())
        }
        val a = ms / 700.0 - PI / 2
        moveTo((62 * cos(a)).toFloat(), (62 * sin(a)).toFloat())
        lineTo(0f, 0f)
        lineTo(34f, 12f)
    }

    /** How long the sentence is being said. */
    private val speechMs get() = maxOf(400f, scene.durationMs - 250f)

    /** Two lines at a time; the word being said is gold and underlined, the ones to come are dim. */
    private fun talk(canvas: Canvas, ms: Float) {
        if (words.isEmpty()) return
        val current = wordAt(words, ms / speechMs)
        ink.textSize = 44f
        ink.style = Paint.Style.FILL
        val space = 11f
        val lines = mutableListOf(mutableListOf<Int>())
        var used = 0f
        words.forEachIndexed { i, w ->
            val wide = ink.measureText(w)
            if (lines.last().isNotEmpty() && used + space + wide > 500f) { lines.add(mutableListOf()); used = 0f }
            used += wide + if (lines.last().isEmpty()) 0f else space
            lines.last().add(i)
        }
        val page = lines.indexOfFirst { current in it } / 2
        lines.drop(page * 2).take(2).forEachIndexed { row, ids ->
            ink.textSize = 44f
            val wide = ids.sumOf { ink.measureText(words[it]).toDouble() }.toFloat() + space * (ids.size - 1)
            val y = 712f + row * 62
            // Arabic reads from the right.
            var right = 288f + wide / 2
            ids.forEach { i ->
                ink.textSize = 44f
                val w = ink.measureText(words[i])
                val x = right - w / 2
                ink.style = Paint.Style.STROKE
                ink.strokeWidth = 6f
                ink.color = Color.BLACK
                ink.alpha = 170
                canvas.drawText(words[i], x, y, ink)
                val color = if (i == current) GOLD else Color.WHITE
                text(canvas, words[i], x, y, 44f, color, if (i > current) 95 else 255)
                right -= w + space
            }
        }
    }

    /** A stick person standing on the ground; `side` is where it looks (-1 left, 1 right). */
    private fun person(canvas: Canvas, x: Float, side: Int, mood: String, ms: Float, speaks: Boolean) {
        val white = stroke(Color.WHITE, 7f)
        val sway = sin(ms / 380f + x)
        val bob = 3f * sway
        val sad = mood == "زعلان"
        val neck = 764f + bob + if (sad) 6f else 0f
        val hip = 825f + bob * 0.4f
        val headX = x + side * (if (sad) 8f else 2f)
        val headY = neck - 31 + if (sad) 4f else 0f
        canvas.drawLine(x, hip, x - 22, 877f, white)
        canvas.drawLine(x, hip, x + 22, 877f, white)
        canvas.drawLine(x, neck, x, hip, white)
        canvas.drawCircle(headX, headY, 31f, white)

        fun arm(dir: Int, elbowX: Float, elbowY: Float, handX: Float, handY: Float) {
            val shoulder = neck + 12
            canvas.drawLine(x, shoulder, x + dir * elbowX, shoulder + elbowY, white)
            canvas.drawLine(x + dir * elbowX, shoulder + elbowY, x + dir * handX, shoulder + handY, white)
        }
        val rest = { dir: Int -> arm(dir, 22f, 26f + sway, 30f + 2 * sway, 52f) }
        when (mood) {
            "سعيد" -> { arm(1, 30f, -4f, 40f + 6 * sin(ms / 130f), -36f); arm(-1, 30f, -4f, 40f - 6 * sin(ms / 130f), -36f) }
            "زعلان" -> { arm(1, 12f, 30f, 14f, 60f); arm(-1, 12f, 30f, 14f, 60f) }
            "محتار" -> { arm(side, 36f, 8f, 27f, -34f + 3 * sway); rest(-side) }
            "بيشاور" -> { arm(side, 34f, 6f, 68f, -16f + 7 * sin(ms / 250f)); rest(-side) }
            else -> { rest(1); rest(-1) }
        }

        // The face: it blinks, shows the mood and moves its mouth while talking.
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        val eyes = headY - 6
        val blink = (ms + x * 7) % 2600 < 120
        for (dx in intArrayOf(-10, 10)) {
            val ex = headX + dx + side * 4
            if (blink) canvas.drawLine(ex - 4, eyes, ex + 4, eyes, stroke(Color.WHITE, 3f))
            else canvas.drawCircle(ex, eyes, 3.6f, ink)
            if (sad) canvas.drawLine(ex - 5, eyes - if (dx < 0) 7f else 12f, ex + 5, eyes - if (dx < 0) 12f else 7f, stroke(Color.WHITE, 3f))
        }
        val mx = headX + side * 4
        val my = headY + 12
        val mouth = stroke(Color.WHITE, 3.5f)
        if (speaks && words.isNotEmpty() && ms < speechMs && (ms / 130).toInt() % 2 == 0) {
            canvas.drawOval(mx - 7, my - 5, mx + 7, my + 6, ink)
        } else when (mood) {
            "سعيد", "بيشاور" -> canvas.drawArc(mx - 11, my - 12, mx + 11, my + 6, 25f, 130f, false, mouth)
            "زعلان" -> canvas.drawArc(mx - 11, my - 1, mx + 11, my + 17, 205f, 130f, false, mouth)
            else -> canvas.drawLine(mx - 8, my + 1, mx + 8, my - 2, mouth)
        }
    }
}
