package com.walid.videostudio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

private const val FLOOR = 880f
private const val WALL_X = 372f
private const val TOP = 330f

private data class P(val x: Float, val y: Float) {
    operator fun plus(o: P) = P(x + o.x, y + o.y)
    fun by(dx: Float, dy: Float) = P(x + dx, y + dy)
}

/** A point on the ladder, 0 at the floor and 1 at the top of the wall. */
private fun ladder(u: Float) = P(236 + 150 * u, 880 - 580 * u)

private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
)

private fun colorOf(name: String) = when (name) {
    "أزرق" -> Color.rgb(84, 140, 232)
    "أحمر" -> Color.rgb(218, 80, 74)
    "أصفر" -> Color.rgb(238, 188, 62)
    "أخضر" -> Color.rgb(80, 184, 122)
    "بنفسجي" -> Color.rgb(166, 110, 214)
    "رمادي" -> Color.rgb(140, 140, 186)
    else -> Color.rgb(238, 240, 248)
}

private fun smooth(k: Float) = k.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** A repeatable "random" number 0..1, so a frame always looks the same. */
private fun dice(n: Int): Float = (sin(n * 127.1 + 311.7) * 43758.5453).let { (it - floor(it)).toFloat() }

/**
 * Draws one story scene at a moment: place, things, jointed characters doing their actions,
 * weather and light, all seen through a moving camera; names, talk and title stay on the glass.
 * Laid out on a 576 x 1024 board.
 */
class StoryDraw(private val face: Typeface) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val specs = HashMap<String, StorySpec>()

    private class Moment(val a: Actor, val k: Float, val ms: Float) {
        val moving get() = k > 0f && k < 1f
        /** from..to at this moment, in percent. */
        val at get() = a.from + (a.to - a.from) * smooth(k)
    }

    fun draw(canvas: Canvas, scene: Scene, brand: String, ms: Float, total: Float) {
        val spec = specs.getOrPut(scene.story) { decodeStory(scene.story) }
        val p = (ms / total).coerceIn(0f, 1f)
        val cast = spec.actors.map { Moment(it, ((p * 100 - it.start) / maxOf(1, it.end - it.start)).coerceIn(0f, 1f), ms) }
        val warm = "نور" in spec.effects

        canvas.save()
        canvas.clipRect(0f, 0f, 576f, 1024f)
        val focus = cast.firstOrNull()?.let(::spot) ?: P(288f, 700f)
        var zoom = 1f
        var cx = 288f
        var cy = 512f
        when (spec.camera) {
            "متابعة" -> { zoom = 1.4f; cx = focus.x; cy = focus.y }
            "تقريب", "تبعيد" -> {
                val k = smooth(if (spec.camera == "تقريب") p else 1 - p)
                zoom = 1f + 0.35f * k; cx += (focus.x - cx) * k; cy += (focus.y - cy) * k
            }
            "يمين" -> { zoom = 1.25f; cx = 230f + 116f * p; cy = 620f }
            "شمال" -> { zoom = 1.25f; cx = 346f - 116f * p; cy = 620f }
            "هزة" -> zoom = 1.08f
        }
        cx = cx.coerceIn(288f / zoom, 576f - 288f / zoom)
        cy = cy.coerceIn(512f / zoom, 1024f - 512f / zoom)
        if (spec.camera == "هزة") {
            val hard = 14f * (1 - p * 0.7f)
            cx += sin(ms / 23f) * hard / zoom * 0.5f
            cy += sin(ms / 31f + 2) * hard / zoom * 0.5f
        }
        canvas.translate(288f - cx * zoom, 512f - cy * zoom)
        canvas.scale(zoom, zoom)
        fun onScreen(q: P) = P(288f + (q.x - cx) * zoom, 512f + (q.y - cy) * zoom)

        backdrop(canvas, spec.place, warm, ms)
        if (warm) rays(canvas, ms)
        props(canvas, spec, ms, p)
        val onLadder = spec.place == WALL_PLACE || spec.props.any { it.name == "سلم" }
        if (onLadder) ladderDraw(canvas, warm)
        rope(canvas, cast)

        cast.forEach { shadow(canvas, it) }
        var holders = 0
        val heads = cast.map { m ->
            val side = if (m.a.action == "مسك السلم") holders++ else 0
            figure(canvas, m, side, warm, cast) to m.a.name
        }
        particles(canvas, spec.effects, ms)
        canvas.restore()

        if ("مطر" in spec.effects) rain(canvas, ms)
        // Lightning, together with the thunder.
        if ("مطر" in spec.effects && "تكسير" in spec.effects && (ms < 90 || ms in 160f..230f)) {
            canvas.drawColor(Color.argb(150, 220, 230, 255))
        }
        vignette(canvas)
        if ("ضلمة" in spec.effects) {
            val c = onScreen(focus)
            fill.shader = RadialGradient(c.x, c.y, 430f, intArrayOf(0, 0, Color.argb(215, 0, 0, 0)),
                floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 576f, 1024f, fill)
            fill.shader = null
        }
        // Names follow their owners and keep one size whatever the camera does.
        heads.forEachIndexed { i, (head, name) ->
            val s = onScreen(head)
            if (s.x !in -40f..616f || s.y !in 40f..900f) return@forEachIndexed
            var top = s.y - 30 * zoom
            if (name.isNotBlank()) {
                outlined(canvas, name, s.x.coerceIn(70f, 506f), top, 23f, Color.WHITE)
                top -= 28
            }
            val a = cast[i].a
            val since = ms - a.start / 100f * total
            if (a.say.isNotBlank() && since >= 0 && (a.end >= 100 || ms <= a.end / 100f * total)) {
                bubble(canvas, a.say, s.x, top, smooth(since / 200f))
            }
        }
        if (brand.isNotBlank()) outlined(canvas, brand, 288f, 70f, 28f, Color.WHITE, 0.85f, 320f)
        if (spec.title.isNotBlank()) title(canvas, spec.title, ms) else talk(canvas, scene, ms, total)
        if ("فلاش" in spec.effects && ms < 450) {
            canvas.drawColor(Color.argb((230 * (1 - ms / 450)).toInt(), 255, 255, 255))
        }
    }

    /** A soft patch on the floor, smaller the higher its owner jumps. */
    private fun shadow(canvas: Canvas, m: Moment) {
        if (m.a.action in listOf("طلوع", "متعلق")) return
        val up = m.a.up
        val x = when {
            m.a.action == "مسك السلم" -> return
            m.a.action == "شد" -> 430 + m.at * 0.6f
            up -> 400 + m.at * 1.5f
            else -> 50 + m.at * 4.76f
        }
        val y = if (up) TOP - 18 else FLOOR + 4
        val lift = if (m.a.action == "قفز") abs(sin(m.k * PI.toFloat() * 2)) else 0f
        val half = 36f * (1 - lift * 0.45f)
        fill.color = Color.argb((95 * (1 - lift * 0.5f)).toInt(), 0, 0, 0)
        canvas.drawOval(x - half, y - 7, x + half, y + 7, fill)
    }

    /** Darker corners, so the eye stays in the middle. */
    private fun vignette(canvas: Canvas) {
        fill.shader = RadialGradient(288f, 470f, 700f, intArrayOf(0, 0, Color.argb(150, 0, 0, 0)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 576f, 1024f, fill)
        fill.shader = null
    }

    // ---------------------------------------------------------------- places

    private fun rect(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, round: Float = 0f) {
        fill.color = color
        canvas.drawRoundRect(l, t, r, b, round, round, fill)
    }

    private fun poly(canvas: Canvas, color: Int, vararg xy: Float) {
        path.rewind()
        path.moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) path.lineTo(xy[i], xy[i + 1])
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
    }

    private fun stroke(canvas: Canvas, a: P, b: P, color: Int, width: Float) {
        line.color = color
        line.strokeWidth = width
        canvas.drawLine(a.x, a.y, b.x, b.y, line)
    }

    private fun circle(canvas: Canvas, c: P, r: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(c.x, c.y, r, fill)
    }

    private fun gradient(canvas: Canvas, top: Int, bottom: Int) {
        fill.shader = LinearGradient(0f, 0f, 0f, 1024f, top, bottom, Shader.TileMode.CLAMP)
        fill.color = Color.BLACK
        canvas.drawRect(-60f, -60f, 636f, 1084f, fill)
        fill.shader = null
    }

    private fun backdrop(canvas: Canvas, place: String, warm: Boolean, ms: Float) {
        if (place == PICTURE_PLACE) return
        fun tone(cold: Int, light: Int) = if (warm) light else cold
        val sky = tone(Color.rgb(28, 32, 52), Color.rgb(202, 142, 74))
        val low = tone(Color.rgb(10, 11, 20), Color.rgb(46, 30, 24))
        val floorColor = tone(Color.rgb(38, 40, 56), Color.rgb(100, 72, 52))
        gradient(canvas, sky, low)
        when (place) {
            "مكتب", "اجتماعات" -> {
                rect(canvas, -60f, 220f, 636f, FLOOR, tone(Color.rgb(34, 38, 60), Color.rgb(148, 108, 78)))
                for (x in listOf(40f, 356f)) {
                    rect(canvas, x, 300f, x + 180, 520f, tone(Color.rgb(70, 110, 170), Color.rgb(255, 214, 140)), 8f)
                    stroke(canvas, P(x + 90, 300f), P(x + 90, 520f), low, 7f)
                    stroke(canvas, P(x, 410f), P(x + 180, 410f), low, 7f)
                }
                if (place == "اجتماعات") {
                    rect(canvas, 196f, 560f, 380f, 700f, Color.rgb(232, 235, 242), 6f)
                    for ((i, h) in listOf(34f, 62f, 96f).withIndex()) rect(canvas, 226f + i * 48, 678 - h, 258f + i * 48, 678f, colorOf("أزرق"))
                }
            }
            "شارع" -> {
                for (i in 0 until 7) {
                    val x = -30f + i * 92
                    val top = 470 + dice(i) * 190
                    rect(canvas, x, top, x + 80, FLOOR, tone(Color.rgb(30, 34, 54), Color.rgb(132, 92, 70)))
                    for (r in 0 until 6) for (c in 0 until 3) {
                        val y = top + 22 + r * 42
                        if (y < FLOOR - 40 && dice(i * 31 + r * 7 + c) > 0.45f) {
                            rect(canvas, x + 12 + c * 22, y, x + 24 + c * 22, y + 20, Color.argb(190, 255, 210, 120))
                        }
                    }
                }
            }
            "مسرح" -> {
                for (i in 0 until 12) rect(canvas, -30f + i * 54, -60f, -4f + i * 54, FLOOR,
                    tone(Color.rgb(74, 20, 30), Color.rgb(150, 44, 40)), 13f)
                fill.shader = RadialGradient(288f, 760f, 330f, Color.argb(110, 255, 232, 180), 0, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 300f, 576f, 1024f, fill)
                fill.shader = null
            }
            "طبيعة" -> {
                circle(canvas, P(450f, 250f), 52f, tone(Color.rgb(214, 220, 238), Color.rgb(255, 226, 150)))
                for (i in 0 until 4) {
                    val x = ((i * 190 + ms / 60f) % 760) - 90
                    val y = 180f + dice(i + 9) * 170
                    for (b in 0 until 3) circle(canvas, P(x + b * 30, y - if (b == 1) 14f else 0f), 28f, Color.argb(70, 255, 255, 255))
                }
                circle(canvas, P(80f, 1090f), 360f, tone(Color.rgb(30, 60, 52), Color.rgb(86, 128, 66)))
                circle(canvas, P(500f, 1130f), 380f, tone(Color.rgb(24, 50, 46), Color.rgb(68, 110, 58)))
            }
            else -> {
                val stone = tone(Color.rgb(46, 48, 66), Color.rgb(134, 98, 68))
                val seam = mix(stone, Color.BLACK, 0.35f)
                poly(canvas, stone, WALL_X, TOP, 636f, TOP - 24, 636f, 1084f, WALL_X, 1084f)
                poly(canvas, mix(stone, Color.WHITE, 0.22f), WALL_X, TOP, 636f, TOP - 24, 636f, TOP - 56, WALL_X + 30, TOP - 26)
                var row = 0
                var y = TOP
                while (y < 1060) {
                    stroke(canvas, P(WALL_X, y), P(636f, y - 8), seam, 2.5f)
                    var x = WALL_X + if (row % 2 == 0) 70f else 30f
                    while (x < 600) { stroke(canvas, P(x, y), P(x, y + 40), seam, 2.5f); x += 80 }
                    y += 44; row++
                }
            }
        }
        val right = if (place == WALL_PLACE) WALL_X else 636f
        val rise = if (place == WALL_PLACE) 18f else 0f
        poly(canvas, floorColor, -60f, FLOOR + rise + 6, right, FLOOR - rise, right, 1084f, -60f, 1084f)
        stroke(canvas, P(-60f, FLOOR + rise + 6), P(right, FLOOR - rise), mix(floorColor, Color.WHITE, 0.22f), 3f)
    }

    private fun rays(canvas: Canvas, ms: Float) {
        for (i in 0 until 7) {
            val x = 40f + i * 88 + sin(ms / 900f + i) * 16
            poly(canvas, Color.argb(20 + (dice(i) * 22).toInt(), 255, 226, 160), 500f, -80f, 530f, -80f, x - 40, 1040f, x - 130, 1040f)
        }
    }

    private fun ladderDraw(canvas: Canvas, warm: Boolean) {
        poly(canvas, if (warm) Color.rgb(112, 86, 64) else Color.rgb(72, 74, 94), 214f, 884f, 238f, 838f, 298f, 836f, 318f, 880f)
        val wood = Color.rgb(214, 168, 98)
        val dark = mix(wood, Color.BLACK, 0.6f)
        fun bar(a: P, b: P, w: Float, c: Int) { stroke(canvas, a, b, dark, w + 3); stroke(canvas, a, b, c, w) }
        for (i in 1..16) bar(ladder(i / 17f), ladder(i / 17f).by(34f, 0f), 6f, mix(wood, Color.BLACK, 0.15f))
        bar(ladder(0f), ladder(1f), 8f, wood)
        bar(ladder(0f).by(34f, 0f), ladder(1f).by(34f, 0f), 8f, wood)
    }

    /** A rope from the top of the wall to whoever hangs on it. */
    private fun rope(canvas: Canvas, cast: List<Moment>) {
        if (cast.none { it.a.action == "متعلق" || it.a.action == "شد" }) return
        val low = cast.firstOrNull { it.a.action == "متعلق" }?.let { spot(it).y } ?: 700f
        stroke(canvas, P(392f, TOP - 14), P(348f, maxOf(low, TOP + 60)), Color.rgb(176, 140, 90), 6f)
    }

    // ---------------------------------------------------------------- things

    private fun props(canvas: Canvas, spec: StorySpec, ms: Float, p: Float) {
        val wood = Color.rgb(150, 104, 66)
        for (prop in spec.props) {
            val x = 50f + prop.x * 4.76f
            when (prop.name) {
                "مكتب" -> {
                    rect(canvas, x - 70, FLOOR - 90, x + 70, FLOOR - 74, wood, 4f)
                    rect(canvas, x - 60, FLOOR - 74, x - 46, FLOOR, mix(wood, Color.BLACK, 0.3f))
                    rect(canvas, x + 46, FLOOR - 74, x + 60, FLOOR, mix(wood, Color.BLACK, 0.3f))
                    rect(canvas, x - 22, FLOOR - 138, x + 30, FLOOR - 94, Color.rgb(20, 24, 36), 4f)
                    rect(canvas, x - 16, FLOOR - 132, x + 24, FLOOR - 100, Color.rgb(110, 190, 255), 2f)
                }
                "كرسي" -> {
                    rect(canvas, x - 28, FLOOR - 62, x + 28, FLOOR - 50, wood, 4f)
                    rect(canvas, x - 30, FLOOR - 140, x - 18, FLOOR, mix(wood, Color.BLACK, 0.2f), 4f)
                    rect(canvas, x + 18, FLOOR - 52, x + 28, FLOOR, mix(wood, Color.BLACK, 0.2f))
                }
                "باب" -> {
                    rect(canvas, x - 62, FLOOR - 232, x + 62, FLOOR, mix(wood, Color.BLACK, 0.5f), 8f)
                    rect(canvas, x - 52, FLOOR - 222, x + 52, FLOOR, wood, 5f)
                    circle(canvas, P(x + 32, FLOOR - 108), 8f, colorOf("أصفر"))
                }
                "صندوق" -> {
                    rect(canvas, x - 40, FLOOR - 76, x + 40, FLOOR, wood, 6f)
                    stroke(canvas, P(x - 34, FLOOR - 70), P(x + 34, FLOOR - 6), mix(wood, Color.BLACK, 0.35f), 7f)
                    stroke(canvas, P(x + 34, FLOOR - 70), P(x - 34, FLOOR - 6), mix(wood, Color.BLACK, 0.35f), 7f)
                }
                "كرة" -> {
                    val bounce = abs(sin(ms / 260f)) * 90
                    circle(canvas, P(x, FLOOR - 28 - bounce), 28f, colorOf("أحمر"))
                    circle(canvas, P(x - 9, FLOOR - 37 - bounce), 8f, Color.argb(150, 255, 255, 255))
                }
                "ورق" -> for (i in 0 until 14) {
                    val t = (ms / 1700f + dice(i)) % 1f
                    canvas.save()
                    canvas.translate(x + (dice(i + 40) - 0.5f) * 220 + sin(t * 7 + i) * 22, 420 + t * 450)
                    canvas.rotate(t * 260 + i * 40)
                    rect(canvas, -11f, -15f, 11f, 15f, Color.rgb(236, 238, 244), 2f)
                    stroke(canvas, P(-6f, -6f), P(6f, -6f), Color.GRAY, 2f)
                    stroke(canvas, P(-6f, 2f), P(6f, 2f), Color.GRAY, 2f)
                    canvas.restore()
                }
                "كأس" -> {
                    val gold = colorOf("أصفر")
                    rect(canvas, x - 34, FLOOR - 16, x + 34, FLOOR, mix(gold, Color.BLACK, 0.45f), 3f)
                    rect(canvas, x - 8, FLOOR - 52, x + 8, FLOOR - 14, gold)
                    poly(canvas, gold, x - 38, FLOOR - 124, x + 38, FLOOR - 124, x + 20, FLOOR - 56, x - 20, FLOOR - 56)
                }
                "سهم" -> {
                    val k = smooth(p * 1.5f)
                    val a = P(x - 90, 660f)
                    val b = P(x - 90 + 180 * k, 660 - 210 * k)
                    stroke(canvas, a, b, colorOf("أخضر"), 16f)
                    poly(canvas, colorOf("أخضر"), b.x + 30, b.y - 35, b.x - 22, b.y - 24, b.x + 20, b.y + 14)
                }
                "حيطة" -> for (r in 0 until 5) for (c in 0 until 2) {
                    val left = x - 44 + c * 44 + if (r % 2 == 0) 0f else 12f
                    rect(canvas, left, FLOOR - 36f * (r + 1), left + 40, FLOOR - 36f * r - 4, Color.rgb(166, 82, 60), 3f)
                }
                "هوة" -> {
                    poly(canvas, Color.BLACK, x - 62, FLOOR - 8, x + 62, FLOOR - 8, x + 44, 1084f, x - 44, 1084f)
                    stroke(canvas, P(x - 62, FLOOR - 6), P(x - 40, FLOOR + 40), Color.rgb(90, 92, 110), 5f)
                    stroke(canvas, P(x + 62, FLOOR - 6), P(x + 40, FLOOR + 40), Color.rgb(90, 92, 110), 5f)
                }
            }
        }
    }

    // ---------------------------------------------------------------- people

    /** Where a character is, for the camera and the light. */
    private fun spot(m: Moment): P = when (m.a.action) {
        "طلوع" -> ladder(m.at / 125f).by(0f, -70f)
        "متعلق" -> P(346f, 860 - m.at * 4.6f)
        "مسك السلم" -> P(250f, 780f)
        else -> if (m.a.up) P(400 + m.at * 1.5f, TOP - 80) else P(50 + m.at * 4.76f, 780f)
    }

    /** Where the middle joint of a two-part limb goes, and where its end can reach. */
    private fun joint(a: P, to: P, l1: Float, l2: Float, bend: Float): Pair<P, P> {
        val dx = to.x - a.x
        val dy = to.y - a.y
        val d = hypot(dx, dy).coerceIn(abs(l1 - l2) + 0.1f, l1 + l2 - 0.1f)
        val base = atan2(dy, dx)
        val turn = acos(((l1 * l1 + d * d - l2 * l2) / (2 * l1 * d)).coerceIn(-1f, 1f))
        return P(a.x + l1 * cos(base + turn * bend), a.y + l1 * sin(base + turn * bend)) to
            P(a.x + d * cos(base), a.y + d * sin(base))
    }

    /** One thick tapered part with a dark rim and a shaded side. */
    private fun bone(canvas: Canvas, a: P, b: P, w1: Float, w2: Float, color: Int) {
        val angle = atan2(b.y - a.y, b.x - a.x)
        val nx = -sin(angle)
        val ny = cos(angle)
        val rim = mix(color, Color.BLACK, 0.6f)
        fun shape(grow: Float, paint: Int) {
            circle(canvas, a, w1 / 2 + grow, paint)
            circle(canvas, b, w2 / 2 + grow, paint)
            val h1 = w1 / 2 + grow
            val h2 = w2 / 2 + grow
            poly(canvas, paint, a.x + nx * h1, a.y + ny * h1, b.x + nx * h2, b.y + ny * h2,
                b.x - nx * h2, b.y - ny * h2, a.x - nx * h1, a.y - ny * h1)
        }
        shape(1.6f, rim)
        shape(0f, color)
        val s = if (nx < 0) 1f else -1f
        poly(canvas, mix(color, Color.BLACK, 0.2f), a.x, a.y, b.x, b.y,
            b.x - nx * s * w2 / 2, b.y - ny * s * w2 / 2, a.x - nx * s * w1 / 2, a.y - ny * s * w1 / 2)
    }

    /** The block head, with a top and a side to give it depth. */
    private fun head(canvas: Canvas, c: P, size: Float, color: Int, f: Float) {
        val h = size / 2
        val side = -7 * f
        val back = c.x - h * f
        poly(canvas, mix(color, Color.BLACK, 0.35f), back, c.y - h, back + side, c.y - h - 5, back + side, c.y + h - 6, back, c.y + h)
        poly(canvas, mix(color, Color.WHITE, 0.4f), c.x - h, c.y - h, c.x - h + side, c.y - h - 5, c.x + h + side, c.y - h - 5, c.x + h, c.y - h)
        rect(canvas, c.x - h - 1.6f, c.y - h - 1.6f, c.x + h + 1.6f, c.y + h + 1.6f, mix(color, Color.BLACK, 0.6f), 7f)
        rect(canvas, c.x - h, c.y - h, c.x + h, c.y + h, color, 5f)
    }

    /** Draws a character in the middle of its action and returns where its head is. */
    private fun figure(canvas: Canvas, m: Moment, holder: Int, warm: Boolean, cast: List<Moment>): P {
        val a = m.a
        var action = a.action
        var color = colorOf(a.color)
        if (warm) color = mix(color, Color.rgb(255, 214, 140), 0.14f)
        // Someone who has arrived stops walking.
        if ((action == "مشي" || action == "جري") && !m.moving && a.from != a.to) action = "وقوف"
        val t = m.ms / 1000f
        val beat = sin(t * 2 * PI.toFloat())
        val up = a.up
        val ground = if (up) TOP - 20 else FLOOR
        var x = if (up) 400 + m.at * 1.5f else 50 + m.at * 4.76f
        val s = if (up) 0.78f else 0.95f
        // Characters face where they go; those standing still face the middle of the cast.
        val middle = cast.filter { it.a.up == up }.map { it.at }.average().toFloat()
        var f = when {
            a.to > a.from && action != "طلوع" && action != "متعلق" -> 1f
            a.to < a.from && action != "طلوع" && action != "متعلق" -> -1f
            up -> -1f
            cast.size > 1 && abs(m.at - middle) > 2 -> if (m.at < middle) 1f else -1f
            else -> if (m.at <= 55) 1f else -1f
        }
        var y = ground
        var lean = 0f
        var turn = 0f
        var nod = 0f

        when (action) {
            "طلوع" -> return climber(canvas, color, m)
            "متعلق" -> return hanger(canvas, color, m)
            "مسك السلم" -> {
                f = if (holder % 2 == 0) 1f else -1f
                x = if (f > 0) 170f - holder / 2 * 60 else 338f
                y = FLOOR
            }
            "شد" -> { f = -1f; x = 430 + m.at * 0.6f }
            "قفز" -> y -= abs(sin(m.k * PI.toFloat() * 2)) * 120
            "وقوع" -> {
                val k = m.k * m.k
                turn = -90 * k * f
                // Falling off the wall goes all the way down to the floor.
                if (up) { y = ground + (FLOOR - ground) * k; x -= 90 * k }
            }
            "تشجيع" -> y -= abs(sin(t * 7)) * 16
            "خضة" -> x += sin(t * 40) * 3
        }

        val hipY = when (action) {
            "قعدة" -> y - 26 * s
            "وقوع" -> y - 74 * s
            "شد", "مسك السلم", "زق" -> y - 64 * s
            else -> y - 74 * s
        }
        var hip = P(x, hipY)
        fun at(dx: Float, dy: Float) = P(x + dx * s * f, y + dy * s)
        var lf = at(-16f, 0f)
        var rf = at(16f, 0f)
        var lh: P? = null
        var rh: P? = null
        val walking = action == "مشي" || action == "جري" || action == "زق" || action == "شمسية" && a.from != a.to && m.moving
        val step = t * (if (action == "جري") 2.4f else 1.4f) * 2 * PI.toFloat()
        if (walking) {
            val k = if (action == "جري") 1.5f else 1f
            lf = at(sin(step) * 30 * k, -maxOf(0f, cos(step)) * 15 * k)
            rf = at(-sin(step) * 30 * k, -maxOf(0f, -cos(step)) * 15 * k)
            hip = hip.by(0f, -abs(cos(step)) * 4)
        }
        lean = when (action) {
            "مشي" -> 0.08f; "جري" -> 0.3f; "زق" -> 0.45f; "شد" -> -0.35f; "مسك السلم" -> 0.3f
            "مساعدة" -> 0.4f; "خضة" -> -0.25f; "خناق" -> 0.22f + beat * 0.08f; "موبايل" -> 0.1f; else -> 0f
        }
        val neck = hip.by(sin(lean) * 58 * s * f, -cos(lean) * 58 * s)
        val sh = neck.by(0f, 8 * s)
        fun arm(dx: Float, dy: Float) = sh.by(dx * s * f, dy * s)
        val breathe = sin(t * 3) * 2
        lh = arm(-18f, 56f + breathe); rh = arm(18f, 56f + breathe)
        when (action) {
            "مشي", "زق" -> { lh = arm(-sin(step) * 30, 52f); rh = arm(sin(step) * 30, 52f) }
            "جري" -> { lh = arm(-sin(step) * 42, 34f); rh = arm(sin(step) * 42, 34f) }
            "قفز", "تشجيع" -> { lh = arm(-34f, -42f - beat * 5); rh = arm(34f, -42f + beat * 5) }
            "وقوع" -> { lh = arm(-40f, -30f); rh = arm(40f, -10f) }
            "شد" -> { lh = arm(46f, 22f + sin(t * 6) * 8); rh = arm(32f, 30f + sin(t * 6) * 8) }
            "مساعدة" -> { rh = arm(56f, 28f); lh = arm(44f, 40f) }
            "قعدة" -> { lf = at(40f, 0f); rf = at(58f, 0f); lh = arm(22f, 46f); rh = arm(34f, 42f); nod = 6f }
            "خضة" -> { lh = arm(12f, -34f); rh = arm(36f, -24f) }
            "إشارة" -> { rh = arm(58f, -26f + breathe) }
            "كلام" -> { rh = arm(38f, 14f + sin(t * 5) * 16); lh = arm(-14f, 52f) }
            "تسليم" -> { rh = arm(56f, 16f + sin(t * 9) * 6) }
            "خناق" -> {
                rh = arm(30 + maxOf(0f, beat) * 30, 4f); lh = arm(30 + maxOf(0f, -beat) * 30, 10f)
                lf = at(-26f, 0f); rf = at(24f, 0f)
            }
            "شمسية" -> { rh = arm(22f, -6f) }
            "موبايل" -> { rh = arm(28f, 20f); lh = arm(20f, 28f); nod = 7f }
        }
        if (action == "زق") { lh = arm(52f, 14f); rh = arm(56f, 4f) }
        if (action == "مسك السلم") {
            lf = at(-34f, 2f); rf = at(24f, 0f)
            val right = if (f > 0) 0f else 34f
            lh = ladder(0.17f).by(right, 0f); rh = ladder(0.21f).by(right, 0f)
        }

        canvas.save()
        canvas.rotate(turn, x, y)
        // A soft glow keeps the white hero easy to spot in the dark.
        if (a.color == "أبيض" && !warm) {
            fill.shader = RadialGradient(x, y - 80 * s, 110f, Color.argb(55, 220, 230, 255), 0, Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y - 80 * s, 110f, fill)
            fill.shader = null
        }
        val headAt = body(canvas, hip, neck, lf, rf, lh!!, rh!!, s, f, color, lean, nod)
        when (action) {
            "شمسية" -> {
                val top = headAt.by(0f, -46 * s)
                stroke(canvas, rh!!, top, Color.rgb(60, 64, 80), 5f)
                fill.color = Color.rgb(104, 106, 150)
                canvas.drawArc(RectF(top.x - 60, top.y - 22, top.x + 60, top.y + 34), 180f, 180f, true, fill)
            }
            "موبايل" -> {
                val h = rh!!
                rect(canvas, h.x - 8, h.y - 18, h.x + 8, h.y + 6, Color.rgb(190, 230, 255), 3f)
            }
        }
        canvas.restore()
        return if (turn == 0f) headAt else P(x - sin(-turn * PI.toFloat() / 180) * 130, y - 30)
    }

    private fun body(
        canvas: Canvas, hip: P, neck: P, lf: P, rf: P, lh: P, rh: P, s: Float, f: Float, color: Int, lean: Float, nod: Float
    ): P {
        val back = mix(color, Color.rgb(0, 0, 20), 0.25f)
        val sh = neck.by(0f, 8 * s)
        fun leg(foot: P, c: Int) {
            val (knee, end) = joint(hip, foot, 40 * s, 40 * s, -f)
            bone(canvas, hip, knee, 19 * s, 15 * s, c)
            bone(canvas, knee, end, 15 * s, 12 * s, c)
            bone(canvas, end, end.by(13 * s * f, 0f), 11 * s, 9 * s, c)
        }
        fun arm(hand: P, c: Int) {
            val (elbow, end) = joint(sh, hand, 31 * s, 31 * s, f)
            bone(canvas, sh, elbow, 15 * s, 12 * s, c)
            bone(canvas, elbow, end, 12 * s, 10 * s, c)
        }
        leg(lf, back)
        arm(lh, back)
        bone(canvas, hip, neck, 26 * s, 36 * s, color)
        leg(rf, color)
        val headAt = neck.by(sin(lean) * 22 * s * f + nod * s * f, -22 * s + nod * s)
        head(canvas, headAt, 33 * s, color, f)
        arm(rh, color)
        return headAt
    }

    private fun climber(canvas: Canvas, color: Int, m: Moment): P {
        val u = m.at / 125f
        val s = 0.9f
        val p = ladder(u)
        // Hands and feet swap rungs only while the height is changing.
        val swing = if (m.moving && m.a.from != m.a.to) sin(m.ms / 130f) * 0.035f else 0f
        val lf = ladder(u - 0.07f + swing).by(6f, 0f)
        val rf = ladder(u - 0.02f - swing).by(14f, 0f)
        val lh = ladder(u + 0.14f - swing).by(4f, 0f)
        val rh = ladder(u + 0.17f + swing).by(20f, 0f)
        val hip = p.by(-8f, -40f)
        val lean = 0.38f
        val neck = hip.by(sin(lean) * 58 * s, -cos(lean) * 58 * s)
        return body(canvas, hip, neck, lf, rf, lh, rh, s, 1f, color, lean, 0f)
    }

    private fun hanger(canvas: Canvas, color: Int, m: Moment): P {
        val s = 0.85f
        val low = 860 - m.at * 4.6f
        val kick = sin(m.ms / 160f) * 14
        val x = 392f - 44 * ((low - TOP) / (700f - TOP)).coerceIn(0f, 1f)
        val hand = P(x, low - 120)
        val hip = P(x - 8 + kick * 0.3f, low - 30)
        val neck = P(x - 6, low - 82)
        return body(canvas, hip, neck, P(hip.x - 24 + kick, low + 26), P(hip.x + 20 - kick, low + 22),
            hand, hand.by(2f, 16f), s, 1f, color, 0f, 0f)
    }

    // ---------------------------------------------------------------- air and glass

    private fun particles(canvas: Canvas, effects: List<String>, ms: Float) {
        if ("تكسير" in effects) for (i in 0 until 46) {
            val t = ms / 1000f - dice(i) * 0.5f
            if (t < 0) continue
            val vx = (dice(i + 100) - 0.5f) * 520
            val vy = -260 - dice(i + 200) * 420
            val y = minOf(FLOOR - 4 + dice(i + 300) * 24, 760 + vy * t + 900 * t * t)
            // Pieces stop sliding once they are on the floor.
            val x = 260 + vx * minOf(t, 0.9f)
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(i * 47 + minOf(t, 0.9f) * 500)
            rect(canvas, -10f, -3f, 10f, 3f, if (i % 3 == 0) Color.rgb(188, 150, 100) else Color.rgb(150, 152, 172), 2f)
            canvas.restore()
        }
        if ("شرار" in effects) for (i in 0 until 40) {
            val t = (ms / 1400f + dice(i)) % 1f
            val x = dice(i + 7) * 576 + sin(t * 9 + i) * 18
            val y = 900 - t * 720
            circle(canvas, P(x, y), 2f + dice(i + 3) * 3, Color.argb((255 * (1 - t)).toInt(), 255, 196, 80))
        }
        if ("تراب" in effects) for (i in 0 until 22) {
            val t = (ms / 2200f + dice(i)) % 1f
            circle(canvas, P(dice(i + 11) * 620 - 20 + t * 60, FLOOR - 6 - t * 70), 14 + t * 30,
                Color.argb((70 * (1 - t)).toInt(), 190, 176, 160))
        }
    }

    private fun rain(canvas: Canvas, ms: Float) {
        // Little splashes along the floor.
        for (i in 0 until 26) {
            val t = (ms / 260f + dice(i + 60)) % 1f
            val x = dice(i + 70) * 576
            line.color = Color.argb((110 * (1 - t)).toInt(), 200, 215, 255)
            line.strokeWidth = 1.5f
            canvas.drawArc(x - 3 - t * 9, FLOOR + 2 + dice(i) * 40 - 2 - t * 3, x + 3 + t * 9, FLOOR + 2 + dice(i) * 40 + 2 + t * 3,
                180f, 180f, false, line)
        }
        for (i in 0 until 190) {
            val speed = 900 + dice(i) * 500
            val y = (dice(i + 500) * 1100 + ms / 1000f * speed) % 1100 - 40
            val x = (dice(i + 900) * 900 - ms / 1000f * speed * 0.28f).mod(700f) - 60
            val long = 16 + dice(i + 50) * 20
            stroke(canvas, P(x, y), P(x - long * 0.28f, y + long), Color.argb(45 + (dice(i + 5) * 70).toInt(), 200, 215, 255), 1.6f)
        }
    }

    private fun outlined(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, opacity: Float = 1f, width: Float = 520f) {
        ink.textSize = size
        val wide = ink.measureText(value)
        if (wide > width) ink.textSize = size * width / wide
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = ink.textSize / 7
        ink.color = Color.BLACK
        ink.alpha = (200 * opacity).toInt()
        canvas.drawText(value, x, y, ink)
        ink.style = Paint.Style.FILL
        ink.color = color
        ink.alpha = (255 * opacity).toInt()
        canvas.drawText(value, x, y, ink)
    }

    private fun rows(words: List<String>, size: Float, width: Float): List<List<Int>> {
        ink.textSize = size
        val rows = mutableListOf(mutableListOf<Int>())
        var used = 0f
        words.forEachIndexed { i, w ->
            val wide = ink.measureText(w)
            if (rows.last().isNotEmpty() && used + 11 + wide > width) { rows.add(mutableListOf()); used = 0f }
            used += wide + if (rows.last().isEmpty()) 0f else 11f
            rows.last().add(i)
        }
        return rows
    }

    /** A speech bubble whose tail ends at (x, bottom). */
    private fun bubble(canvas: Canvas, say: String, x: Float, bottom: Float, k: Float) {
        val words = say.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || k <= 0f) return
        val rows = rows(words, 25f, 250f).take(3)
        ink.textSize = 25f
        val texts = rows.map { ids -> ids.joinToString(" ") { words[it] } }
        val wide = texts.maxOf { ink.measureText(it) }.coerceAtMost(270f) + 34
        val cx = x.coerceIn(wide / 2 + 10, 566 - wide / 2)
        val high = rows.size * 34f + 20
        val top = maxOf(100f, bottom - 14 - high)
        canvas.save()
        canvas.scale(k, k, x, top + high + 14)
        val white = Color.rgb(250, 250, 252)
        poly(canvas, white, x.coerceIn(cx - wide / 2 + 20, cx + wide / 2 - 20) - 11, top + high - 2,
            x.coerceIn(cx - wide / 2 + 20, cx + wide / 2 - 20) + 11, top + high - 2, x, top + high + 14)
        rect(canvas, cx - wide / 2, top, cx + wide / 2, top + high, white, 18f)
        ink.style = Paint.Style.FILL
        ink.color = Color.rgb(20, 22, 34)
        texts.forEachIndexed { i, t ->
            ink.textSize = 25f
            val w = ink.measureText(t)
            if (w > wide - 30) ink.textSize = 25f * (wide - 30) / w
            canvas.drawText(t, cx, top + 35 + i * 34, ink)
        }
        canvas.restore()
    }

    /** Two lines under the floor; the word being said is gold. */
    private fun talk(canvas: Canvas, scene: Scene, ms: Float, total: Float) {
        val words = scene.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return
        val current = wordAt(words, ms / maxOf(400f, total - 250))
        val rows = rows(words, 40f, 500f)
        val page = rows.indexOfFirst { current in it } / 2
        rows.drop(page * 2).take(2).forEachIndexed { row, ids ->
            ink.textSize = 40f
            var right = 288f + (ids.sumOf { ink.measureText(words[it]).toDouble() }.toFloat() + 11 * (ids.size - 1)) / 2
            ids.forEach { i ->
                ink.textSize = 40f
                val w = ink.measureText(words[i])
                outlined(canvas, words[i], right - w / 2, 940f + row * 56, 40f,
                    if (i == current) colorOf("أصفر") else Color.WHITE, if (i > current) 0.55f else 1f)
                right -= w + 11
            }
        }
    }

    /** The closing sentence: big lines that arrive one by one, the last in gold. */
    private fun title(canvas: Canvas, title: String, ms: Float) {
        val words = title.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val rows = rows(words, 52f, 420f)
        rows.forEachIndexed { i, ids ->
            val k = smooth((ms - 400 - i * 600) / 350f)
            if (k <= 0f) return@forEachIndexed
            outlined(canvas, ids.joinToString(" ") { words[it] }, 288f, 500f + i * 76 + (1 - k) * 24, 52f,
                if (i == rows.lastIndex) colorOf("أصفر") else Color.WHITE, k)
        }
    }
}
