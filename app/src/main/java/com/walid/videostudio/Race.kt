package com.walid.videostudio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The "boss or leader" story: the same trouble on two floors, handled two ways. */
const val RACE = "سباق:"

/** The parts of the story in order, with the seconds each one is drawn for. */
val RACE_PARTS = listOf("جري" to 4, "هوة" to 7, "صخور" to 6, "حيطة" to 7, "كرة" to 6, "باب" to 7)

fun raceScenes(stage: String, caption: String, boss: String, leader: String, brand: String, newId: () -> String): List<Scene> {
    val scenes = RACE_PARTS.mapIndexed { i, (part, seconds) ->
        Scene(newId(), stage, seconds = seconds, title = caption, move = 4, transition = if (i == 0) CUT else DISSOLVE,
            sfx = when (part) { "صخور", "كرة" -> 2; "باب" -> 4; else -> 0 }, cartoon = true, icon = RACE + part,
            labels = "$boss|$leader")
    }
    if (brand.isBlank()) return scenes
    return scenes + Scene(newId(), stage, seconds = 4, title = "تابعنا للمزيد", move = 4, transition = DISSOLVE,
        cartoon = true, icon = END_ICON)
}

private const val TOP = 390f
private const val LOW = 690f
private val PALE = Color.rgb(245, 245, 250)
private val GREY = Color.rgb(160, 162, 178)
private val RED = Color.rgb(226, 45, 75)
private val WALL = Color.rgb(38, 39, 50)

private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
private fun sine(a: Float) = sin(a.toDouble()).toFloat()
private fun cosine(a: Float) = cos(a.toDouble()).toFloat()
private fun rad(degrees: Float) = (degrees * PI / 180).toFloat()

/** Draws on the 576 x 1024 board of [Cartoon]. */
class Race(private val face: Typeface) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; textAlign = Paint.Align.CENTER }
    private lateinit var canvas: Canvas
    private var bossName = ""
    private var leaderName = ""

    fun draw(target: Canvas, scene: Scene, brand: String, progress: Float) {
        canvas = target
        val names = scene.labels.split("|")
        bossName = names.getOrElse(0) { "" }
        leaderName = names.getOrElse(1) { "" }
        val name = scene.icon.removePrefix(RACE)
        val length = (RACE_PARTS.firstOrNull { it.first == name }?.second ?: 4).toFloat()
        val t = progress * length
        when (name) {
            "هوة" -> gap(t, length)
            "صخور" -> rocks(t, length)
            "حيطة" -> wall(t, length)
            "كرة" -> ball(t, length)
            "باب" -> door(t, length)
            else -> run(t, length)
        }
        words(brand, 288f, 170f, 24f, Color.argb(150, 255, 255, 255))
        words(scene.title, 288f, 810f, 40f, Color.WHITE)
    }

    private fun words(value: String, x: Float, y: Float, size: Float, color: Int) {
        if (value.isBlank()) return
        paint.style = Paint.Style.FILL
        paint.typeface = face
        paint.textSize = size
        val wide = paint.measureText(value)
        if (wide > 540f) paint.textSize = size * 540f / wide
        paint.color = color
        canvas.drawText(value, x, y, paint)
    }

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
        canvas.drawLine(x0, y0, x1, y1, paint)
    }

    private fun dot(x: Float, y: Float, r: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x, y, r, paint)
    }

    private fun box(x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawRect(x0, y0, x1, y1, paint)
    }

    private fun platform(x0: Float, x1: Float, y: Float) {
        box(x0, y, x1, y + 150, WALL)
        box(x0, y, x1, y + 14, Color.rgb(92, 94, 110))
        var x = x0 + 40
        while (x < x1) { line(x, y + 2, x - 6, y + 13, Color.rgb(60, 62, 76), 2f); x += 48 }
    }

    /**
     * A jointed stick person whose lowest foot stands at `ground`. Angles are degrees from straight down,
     * positive towards where the person faces. Returns the head's centre.
     */
    private fun person(x: Float, ground: Float, color: Int, pose: String, phase: Float = 0f, facing: Int = 1): Pair<Float, Float> {
        val sw = sine(phase)
        var lean = 0f
        var legs = floatArrayOf(8f, 4f, -8f, -4f)
        var arms = floatArrayOf(14f, 22f, -14f, -6f)
        var lift = 0f
        when (pose) {
            "run" -> {
                lean = 14f
                val a = 30 + 25 * max(0f, cosine(phase))
                val b = 30 + 25 * max(0f, -cosine(phase))
                legs = floatArrayOf(40 * sw, 40 * sw - a, -40 * sw, -40 * sw - b)
                arms = floatArrayOf(-45 * sw, -45 * sw + 70, 45 * sw, 45 * sw + 70)
                lift = abs(cosine(phase)) * 4
            }
            "push" -> { lean = 38f; legs = floatArrayOf(20 + 8 * sw, -10f, -38f, -45f); arms = floatArrayOf(78f, 92f, 68f, 88f) }
            "up" -> { arms = floatArrayOf(135f, 168f, -135f, -168f); legs = floatArrayOf(16f, 6f, -16f, -6f) }
            "point" -> { lean = 8f; arms = floatArrayOf(92 + 8 * sw, 94 + 8 * sw, -20f, 30f); legs = floatArrayOf(14f, 6f, -14f, -6f) }
            "cower" -> { lean = 45f; legs = floatArrayOf(55f, -25f, 20f, -60f); arms = floatArrayOf(150f, 200f, 140f, 190f) }
            "jump" -> { lean = 18f; legs = floatArrayOf(65f, -10f, -35f, -85f); arms = floatArrayOf(130f, 150f, -60f, -30f) }
            "sit" -> { lean = 25f; legs = floatArrayOf(85f, 5f, 75f, -5f); arms = floatArrayOf(20f, 60f, 10f, 40f) }
            "cheer" -> {
                arms = floatArrayOf(140 + 20 * sw, 165 + 20 * sw, -140 - 20 * sw, -165 - 20 * sw)
                lift = abs(sw) * 10
            }
        }
        fun drop(i: Int) = (cosine(rad(legs[i])) + cosine(rad(legs[i + 1]))) * 20
        val hipY = ground - max(drop(0), drop(2)) - lift
        val neckX = x + facing * sine(rad(lean)) * 30
        val neckY = hipY - cosine(rad(lean)) * 30
        fun limb(fromX: Float, fromY: Float, a: Float, b: Float, length: Float, width: Float) {
            val mx = fromX + facing * sine(rad(a)) * length
            val my = fromY + cosine(rad(a)) * length
            line(fromX, fromY, mx, my, color, width)
            line(mx, my, mx + facing * sine(rad(b)) * length, my + cosine(rad(b)) * length, color, width)
        }
        limb(x, hipY, legs[0], legs[1], 20f, 6f)
        limb(x, hipY, legs[2], legs[3], 20f, 6f)
        line(x, hipY, neckX, neckY, color, 7f)
        limb(neckX, neckY, arms[0], arms[1], 17f, 5f)
        limb(neckX, neckY, arms[2], arms[3], 17f, 5f)
        val headX = neckX + facing * sine(rad(lean)) * 13
        val headY = neckY - cosine(rad(lean)) * 13
        dot(headX, headY, 11f, color)
        return headX to headY
    }

    private fun boss(x: Float, ground: Float, pose: String, phase: Float = 0f, facing: Int = 1) {
        val (hx, hy) = person(x, ground, RED, pose, phase, facing)
        words(bossName, hx, hy - 22, 18f, RED)
    }

    private fun leader(x: Float, ground: Float, pose: String, phase: Float = 0f) {
        val (hx, hy) = person(x, ground, PALE, pose, phase)
        words(leaderName, hx, hy - 22, 18f, PALE)
    }

    private fun rock(x: Float, y: Float, r: Float, turn: Float) {
        val path = Path()
        for (i in 0 until 6) {
            val size = r * (0.8f + 0.25f * ((i * 37) % 3) / 2)
            val a = rad(turn + i * 60)
            if (i == 0) path.moveTo(x + size * cosine(a), y + size * sine(a)) else path.lineTo(x + size * cosine(a), y + size * sine(a))
        }
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(128, 128, 142)
        canvas.drawPath(path, paint)
    }

    private fun run(t: Float, length: Float) {
        platform(-20f, 600f, TOP); platform(-20f, 600f, LOW)
        val k = t / length
        for (i in 0..2) person(mix(-60f, 330f, k) + i * 62, TOP, GREY, "run", t * 10 + i)
        boss(mix(-130f, 260f, k), TOP, if (t % 2 > 1.4f) "point" else "run", t * 10)
        for (i in 0..2) person(mix(-130f, 260f, k) + i * 62, LOW, GREY, "run", t * 10 + i)
        leader(mix(50f, 440f, k), LOW, "run", t * 10 + 2)
    }

    private fun gap(t: Float, length: Float) {
        val g0 = 262f
        val g1 = 350f
        for (y in floatArrayOf(TOP, LOW)) { platform(-20f, g0, y); platform(g1, 600f, y) }
        // Upstairs the boss sends a worker who falls, then jumps over alone.
        val go = part(t, 0.6f, 2f)
        val fall = part(t, 2f, 3f)
        if (fall < 1) person(mix(160f, g0 + 25, go) + fall * 20, TOP + fall * fall * 330, GREY, if (fall == 0f) "run" else "up", t * 10)
        for (i in 0..1) person(60f + i * 50, TOP, GREY, if (t > 2.2f) "cower" else "stand")
        val jump = part(t, 3.4f, 4.3f)
        val x = (if (t < 3.4f) mix(205f, g0 - 10, part(t, 3f, 3.4f)) else mix(g0 - 10, g1 + 40, jump)) + part(t, 4.3f, length) * 260
        val pose = if (jump > 0 && jump < 1) "jump" else if (t > 4.3f) "run" else "point"
        boss(x, TOP - sine(jump * PI.toFloat()) * 80, pose, t * 10)
        // Downstairs the leader becomes the bridge and the team walks over.
        val down = part(t, 0.8f, 1.4f)
        val up = part(t, length - 1.8f, length - 1.2f)
        for (i in 0..2) {
            val start = 1.5f + i * 0.8f
            val k = part(t, start, start + 2)
            val p = if (k > 0 && k < 1) "run" else if (k >= 1 && t > length - 1.2f) "cheer" else "stand"
            person(mix(200f - i * 55, 540f - i * 55, k), LOW, GREY, p, t * 10 + i)
        }
        when {
            down < 1 -> leader(mix(215f, g0 - 10, down), LOW, if (down > 0.3f) "push" else "stand")
            up <= 0 -> {
                line(g0 - 12, LOW + 2, g1, LOW + 2, PALE, 8f)
                dot(g1 + 12, LOW, 11f, PALE)
                line(g0 - 10, LOW + 2, g0 - 18, LOW + 14, PALE, 6f)
                line(g1 - 8, LOW + 2, g1 + 2, LOW + 16, PALE, 6f)
                words(leaderName, (g0 + g1) / 2, LOW + 36, 18f, PALE)
            }
            else -> leader(mix(g1 + 20, g1 + 40, up), LOW, "cheer", t * 8)
        }
    }

    private fun rocks(t: Float, length: Float) {
        platform(-20f, 600f, TOP); platform(-20f, 600f, LOW)
        // The boss stays behind his people while the rocks hit them.
        for (i in 0..2) person(250f + i * 75, TOP, GREY, if (t > 1.2f + i * 0.9f) "sit" else "cower")
        boss(150 - part(t, 3.5f, length) * 30, TOP, if (t < 3) "point" else "cower", t * 6)
        for (i in 0..2) {
            val hit = 1.2f + i * 0.9f
            val k = part(t, hit - 0.7f, hit)
            if (k > 0 && k < 1) rock(250f + i * 75, mix(150f, TOP - 60, k * k), 17f, t * 200)
            else if (k >= 1 && t < hit + 0.8f) rock(250f + i * 75 + (t - hit) * 60, TOP - 60 + (t - hit) * 75, 14f, t * 200)
        }
        // The leader holds a roof up while the team passes.
        val hold = part(t, 0.3f, 0.9f)
        for (i in 0..2) {
            val start = 1.2f + i * 0.8f
            val k = part(t, start, start + 2.4f)
            val p = if (k > 0 && k < 1) "run" else if (t > length - 1.2f && k >= 1) "cheer" else "stand"
            person(mix(70f - i * 5, 540f - i * 60, k) - (1 - k) * i * 45, LOW, GREY, p, t * 10 + i)
        }
        if (hold > 0) box(185f, LOW - 100, 395f, LOW - 88, Color.rgb(150, 150, 165))
        leader(290f, LOW, if (hold > 0) "up" else "run", t * 9)
        for (i in 0..3) {
            val start = 1f + i * 0.75f
            val k = part(t, start, start + 0.6f)
            val x = 215f + i * 52
            if (k > 0 && k < 1) rock(x, mix(430f, LOW - 112, k * k), 15f, t * 200)
            else if (k >= 1 && t < start + 1.1f)
                rock(x + (t - start - 0.6f) * 120 * (if (i > 1) 1 else -1), LOW - 112 + (t - start - 0.6f) * 200, 12f, t * 200)
        }
    }

    private fun wall(t: Float, length: Float) {
        val h = 95f
        for (y in floatArrayOf(TOP, LOW)) {
            platform(-20f, 330f, y)
            platform(330f, 600f, y - h)
            box(330f, y - h + 14, 600f, y + 150, WALL)
        }
        // The boss climbs on a worker's back and leaves them all.
        val a = part(t, 0.5f, 1.6f)
        val b = part(t, 2.2f, 3f)
        person(300f, TOP, GREY, "cower")
        for (i in 0..1) person(120f + i * 55, TOP, GREY, if (t > 3.4f) "sit" else "stand")
        var x: Float
        val y: Float
        val pose: String
        if (b <= 0) {
            x = mix(200f, 298f, a); y = TOP - part(t, 1.3f, 1.7f) * 42; pose = if (a < 1) "run" else "point"
        } else {
            x = mix(298f, 360f, b); y = mix(TOP - 42, TOP - h, b) - sine(b * PI.toFloat()) * 30; pose = if (b < 1) "jump" else "run"
        }
        x += part(t, 3.2f, length) * 250
        boss(x, y, pose, t * 10)
        // The leader lifts each one, then they pull him up.
        val pulled = part(t, 5f, 5.8f)
        for (i in 0..2) {
            val s = 0.8f + i * 1.3f
            val walk = part(t, s - 0.7f, s)
            val rise = part(t, s, s + 0.6f)
            val on = part(t, s + 0.6f, s + 1.2f)
            var px: Float
            val py: Float
            var p: String
            if (rise <= 0) {
                px = mix(200f - i * 60, 285f, walk); py = LOW; p = if (walk > 0 && walk < 1) "run" else "stand"
            } else {
                px = mix(285f, 355f, rise); py = mix(LOW, LOW - h, rise) - sine(rise * PI.toFloat()) * 35
                p = if (rise < 1) "jump" else "run"
            }
            px += on * (215 - i * 65)
            if (on >= 1) p = if (i == 2 && pulled > 0 && pulled < 1) "push" else if (t > 5.8f) "cheer" else "stand"
            person(px, py, GREY, p, t * 10 + i)
        }
        leader(mix(312f, 362f, pulled), LOW - pulled * h, if (pulled < 1 && t > 0.6f) "up" else "cheer", t * 9)
    }

    private fun boulder(x: Float, y: Float, turn: Float) {
        dot(x, y, 58f, Color.rgb(105, 106, 122))
        for (i in 0..4) {
            val a = rad(turn + i * 72)
            dot(x + 32 * cosine(a), y + 32 * sine(a), 7f + i, Color.rgb(80, 81, 96))
        }
    }

    private fun ball(t: Float, length: Float) {
        platform(-20f, 600f, TOP); platform(-20f, 600f, LOW)
        // Upstairs the rock rolls in and the boss runs first.
        val rolling = mix(680f, -90f, part(t, 1f, 4.6f))
        boulder(rolling, TOP - 58, -t * 220)
        for (i in 0..2) {
            val x = 200f + i * 70
            person(x, TOP, GREY, if (rolling < x + 55) "sit" else if (t > 1.2f) "cower" else "stand")
        }
        val flee = part(t, 1.2f, 3.2f)
        boss(mix(420f, -60f, flee), TOP, if (flee > 0) "run" else "point", t * 13, -1)
        // Downstairs everyone pushes it back together.
        val come = part(t, 1f, 2.4f)
        val back = part(t, 3.2f, length - 0.6f)
        val at = mix(680f, 395f, come) + back * back * 330
        boulder(at, LOW - 58, (if (come < 1) -t * 220 else 0f) + back * 500)
        val meet = part(t, 1.4f, 2.6f)
        val pushing = meet >= 1 && back < 0.6f
        val pose = if (pushing) "push" else if (back >= 0.6f) "cheer" else if (meet > 0) "run" else "stand"
        for (i in 0..2) {
            val x = if (back <= 0) mix(70f + i * 40, 295f - i * 48, meet) else minOf(at - 100 - i * 48, 460f - i * 60)
            person(x, LOW, GREY, pose, t * 8 + i)
        }
        val x = if (back <= 0) mix(200f, 338f, meet) else minOf(at - 62, 500f)
        leader(x, LOW, if (pose == "stand") "run" else pose, t * 8)
    }

    private fun door(t: Float, length: Float) {
        platform(-20f, 600f, TOP); platform(-20f, 600f, LOW)
        fun frame(y: Float, open: Float, lamp: Int) {
            box(420f, y - 135, 505f, y, Color.rgb(70, 72, 88))
            box(430f, y - 125, 495f, y, Color.rgb(30, 31, 40))
            if (open > 0) box(430f, y - 125, 430 + 65 * open, y, Color.rgb(255, 232, 170))
            dot(463f, y - 150, 7f, lamp)
        }
        val open = part(t, 2.2f, 3f)
        frame(TOP, 0f, RED)
        frame(LOW, open, if (open > 0) Color.rgb(120, 220, 140) else RED)
        // The boss arrives alone and cannot open his door.
        val came = part(t, 0.3f, 2.2f)
        boss(mix(-40f, 390f, came), TOP, if (came < 1) "run" else if (t < 4) "push" else "sit", t * 10)
        for (i in 0..2) {
            val walk = part(t, 0.4f + i * 0.2f, 2.2f + i * 0.2f)
            val enter = part(t, 3f + i * 0.55f, 4f + i * 0.55f)
            val x = mix(mix(-80f - i * 50, 300f - i * 70, walk), 462f, enter)
            val moving = (walk > 0 && walk < 1) || (enter > 0 && enter < 1)
            if (enter < 1) person(x, LOW, GREY, if (moving) "run" else "stand", t * 10 + i)
        }
        val arrive = part(t, 0.3f, 2f)
        val leave = part(t, length - 1.2f, length - 0.4f)
        if (leave < 1) leader(mix(mix(0f, 398f, arrive), 462f, leave), LOW,
            if ((arrive > 0 && arrive < 1) || leave > 0) "run" else if (t < length - 1.2f) "point" else "cheer", t * 10)
    }
}
