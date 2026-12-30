package com.walid.videostudio

import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

const val WAVE_STEP_MS = 50L

/** The loudest sample of every WAVE_STEP_MS of 44.1 kHz stereo sound, 0..1. */
fun peaks(samples: ShortArray): FloatArray {
    val step = (SAMPLE_RATE * WAVE_STEP_MS / 1000).toInt() * 2
    return FloatArray((samples.size + step - 1) / step) { i ->
        var top = 0
        for (n in i * step until minOf(samples.size, (i + 1) * step)) top = maxOf(top, kotlin.math.abs(samples[n].toInt()))
        minOf(1f, top / 32767f)
    }
}

private val cache = LruCache<String, FloatArray>(40)
// One file at a time: decoding takes memory.
private val decoding = Mutex()

/** Reads at most five minutes of a file. Null when it has no readable sound. */
suspend fun waveOf(path: String): FloatArray? = cache.get(path) ?: decoding.withLock {
    cache.get(path) ?: withContext(Dispatchers.IO) {
        runCatching { peaks(decode(path, SAMPLE_RATE * 2 * 300)) }.getOrNull()
    }?.also { cache.put(path, it) }
}

/** Draws the part of a file that plays in a block: lengthMs of it from fromMs, repeating if asked. */
@Composable
fun Wave(path: String, fromMs: Long, lengthMs: Long, tag: String, loop: Boolean = false) {
    val wave by produceState<FloatArray?>(null, path) { value = waveOf(path) }
    val data = wave ?: return
    if (data.isEmpty() || lengthMs <= 0) return
    Canvas(Modifier.fillMaxSize().testTag(tag)) {
        var x = 0f
        while (x < size.width) {
            var i = ((fromMs + (x / size.width * lengthMs).toLong()) / WAVE_STEP_MS).toInt()
            if (loop) i %= data.size
            if (i in data.indices) {
                val half = maxOf(1f, data[i] * size.height / 2)
                drawLine(Color.White.copy(alpha = 0.55f), Offset(x, size.height / 2 - half), Offset(x, size.height / 2 + half), 2f)
            }
            x += 4f
        }
    }
}
