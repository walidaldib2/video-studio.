package com.walid.videostudio

import kotlin.math.PI
import kotlin.math.sin

/**
 * A calm backing tune made by the app itself, so it is free to publish: four soft chords
 * (A minor, F, C, G), four seconds each, fading at the joins so it loops without a click.
 */
fun calmTune(rate: Int = SAMPLE_RATE): ShortArray {
    val chords = arrayOf(
        doubleArrayOf(220.00, 261.63, 329.63), doubleArrayOf(174.61, 220.00, 261.63),
        doubleArrayOf(196.00, 261.63, 329.63), doubleArrayOf(196.00, 246.94, 293.66)
    )
    val length = rate * 4
    val out = ShortArray(length * chords.size * 2)
    chords.forEachIndexed { c, notes ->
        for (i in 0 until length) {
            val t = i.toDouble() / rate
            val soft = minOf(1.0, t / 0.6, (4.0 - t) / 0.6)
            var pad = 0.0
            notes.forEach { pad += sin(2 * PI * it * t) + 0.25 * sin(4 * PI * it * t) }
            // One quiet high note each second, taking the chord's notes in turn.
            val beat = t % 1.0
            val bell = sin(2 * PI * notes[t.toInt() % notes.size] * 2 * beat) * kotlin.math.exp(-beat * 4) * minOf(1.0, beat * 100)
            val value = ((pad / 4 + bell * 0.6) * soft * 7000).toInt().toShort()
            val at = (c * length + i) * 2
            out[at] = value
            out[at + 1] = value
        }
    }
    return out
}
