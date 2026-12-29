package com.walid.videostudio

data class Scene(
    val id: String, val image: String, val text: String = "", val seconds: Int = 3,
    val title: String = "", val audio: String = "", val audioMs: Long = 0
) {
    /** A scene with a voice clip lasts exactly as long as the clip. */
    val durationMs: Long get() = if (audio.isNotEmpty() && audioMs > 0) audioMs else seconds * 1000L
}
data class Project(val id: String, val name: String, val scenes: List<Scene> = emptyList(), val music: String = "")

fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** Camera move at progress p (0..1). Offsets never exceed scale-1, so no black edges. */
data class Frame(val scale: Float, val dx: Float, val dy: Float)

fun motion(sceneIndex: Int, p: Float): Frame {
    val t = p.coerceIn(0f, 1f)
    return when (sceneIndex % 4) {
        0 -> Frame(1f + 0.10f * t, 0f, 0f)
        1 -> Frame(1.10f - 0.10f * t, 0f, 0f)
        2 -> Frame(1.10f, -0.08f + 0.16f * t, 0f)
        else -> Frame(1.10f, 0f, -0.08f + 0.16f * t)
    }
}

/** Adds `voice` into `mix` starting at sample `at`, clipping instead of wrapping around. */
fun mixInto(mix: ShortArray, voice: ShortArray, at: Int, gain: Float = 1f) {
    for (i in voice.indices) {
        val j = at + i
        if (j >= mix.size) break
        mix[j] = (mix[j] + (voice[i] * gain).toInt()).coerceIn(-32768, 32767).toShort()
    }
}

/** Brightness for a fade in and out at both ends of a scene. */
fun fade(timeUs: Long, durationUs: Long, fadeUs: Long = 250_000): Float =
    (minOf(timeUs, durationUs - timeUs).toFloat() / fadeUs).coerceIn(0f, 1f)
