package com.walid.videostudio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The noises of a story scene, made on the phone from what happens in it: rain, thunder, steps,
 * ladder knocks, jumps, falls, breaking and a chime. Stereo, interleaved, exactly `frames` pairs long.
 */
fun storySound(spec: StorySpec, frames: Int): ShortArray {
    val mix = FloatArray(frames)
    val seconds = frames.toDouble() / SAMPLE_RATE
    val random = java.util.Random(11)
    fun noise() = random.nextDouble() * 2 - 1

    /** Adds a sound of `length` seconds at `at`; `wave` gets the time since its start. */
    fun add(at: Double, length: Double, volume: Double, wave: (Double) -> Double) {
        val from = (at * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val to = minOf(frames, from + (length * SAMPLE_RATE).toInt())
        for (i in from until to) mix[i] += (wave((i - from).toDouble() / SAMPLE_RATE) * volume).toFloat()
    }
    /** Noise with the harshness taken off: the smaller the keep, the deeper it sounds. */
    fun soft(keep: Double): (Double) -> Double {
        var last = 0.0
        return { last += (noise() - last) * keep; last }
    }
    fun step(at: Double) { val n = soft(0.12); add(at, 0.09, 0.5) { n(it) * exp(-it * 45) * 2.5 } }
    fun knock(at: Double) = add(at, 0.07, 0.16) { sin(2 * PI * 420 * it) * exp(-it * 60) + noise() * exp(-it * 200) * 0.4 }
    fun thud(at: Double) { val n = soft(0.05); add(at, 0.45, 0.6) { sin(2 * PI * (50 + 70 * exp(-it * 14)) * it) * exp(-it * 9) + n(it) * exp(-it * 14) } }
    fun whoosh(at: Double) { val n = soft(0.18); add(at, 0.4, 0.45) { n(it) * sin(PI * it / 0.4) * 1.8 } }
    fun chime(at: Double) = add(at, 1.2, 0.22) { (sin(2 * PI * 880 * it) + 0.5 * sin(2 * PI * 1320 * it)) / 1.5 * exp(-it * 3.5) }

    if ("مطر" in spec.effects) {
        val body = soft(0.35)
        add(0.0, seconds, 0.11) { t -> (body(t) * 1.4 + noise() * 0.18) * minOf(1.0, t / 0.25, (seconds - t) / 0.25) }
        // Drops close by.
        var t = 0.1
        while (t < seconds) { add(t, 0.012, 0.1) { sin(2 * PI * 2600 * it) * exp(-it * 500) }; t += 0.05 + random.nextDouble() * 0.16 }
    }
    if ("تكسير" in spec.effects) {
        thud(0.15)
        repeat(14) { knock(0.2 + random.nextDouble() * 0.9) }
        if ("مطر" in spec.effects) {
            val roll = soft(0.015)
            add(0.0, minOf(2.4, seconds), 0.9) { roll(it) * 4 * exp(-it * 1.4) * minOf(1.0, it / 0.04) }
        }
    }
    for (a in spec.actors) {
        val from = a.start / 100.0 * seconds
        val to = maxOf(a.start + 1, a.end) / 100.0 * seconds
        val travels = a.from != a.to
        // The little pop of a speech bubble.
        if (a.say.isNotBlank()) add(from, 0.1, 0.25) { sin(2 * PI * (500 + 2600 * it) * it) * exp(-it * 35) }
        when (a.action) {
            "مشي", "زق", "جري" -> if (travels) {
                var t = from + 0.1
                while (t < to) { step(t); t += if (a.action == "جري") 0.21 else 0.36 }
            }
            "طلوع" -> if (travels) { var t = from + 0.15; while (t < to) { knock(t); t += 0.41 } }
            "قفز" -> { whoosh(from); thud(from + (to - from) / 2); thud(to - 0.02) }
            "وقوع" -> { whoosh(from + (to - from) * 0.3); thud(to - 0.05) }
            "تشجيع" -> chime(from + 0.1)
        }
    }
    if (spec.title.isNotBlank()) chime(0.4)

    val out = ShortArray(frames * 2)
    for (i in 0 until frames) {
        val sample = (mix[i].coerceIn(-1f, 1f) * 15000).toInt().toShort()
        out[i * 2] = sample
        out[i * 2 + 1] = sample
    }
    return out
}

/** Music that comes in over the first second and leaves over the last one and a half. */
fun musicFade(pair: Int, pairs: Int): Float =
    minOf(1f, pair / (SAMPLE_RATE * 1f), (pairs - pair) / (SAMPLE_RATE * 1.5f)).coerceAtLeast(0f)
