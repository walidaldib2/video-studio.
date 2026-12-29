package com.walid.videostudio

data class Scene(
    val id: String, val image: String, val text: String = "", val seconds: Int = 3,
    val title: String = "", val audio: String = "", val audioMs: Long = 0,
    val yellow: Boolean = false, val move: Int = AUTO_MOVE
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

const val AUTO_MOVE = -1
val MOVE_NAMES = listOf("تلقائي", "تقريب", "إبعاد", "يمين وشمال", "فوق وتحت", "ثابت")

fun frameFor(scene: Scene, index: Int, p: Float): Frame = when (scene.move) {
    AUTO_MOVE -> motion(index, p)
    4 -> Frame(1f, 0f, 0f)
    else -> motion(scene.move, p)
}

data class ScriptScene(val title: String, val text: String)

/** Reads ChatGPT's "مشهد N / التعليق: / العنوان:" format. Other lines are ignored. */
fun parseScript(script: String): List<ScriptScene> {
    val result = mutableListOf<ScriptScene>()
    var title = ""
    var text = ""
    var open = false
    fun close() {
        if (open && (title.isNotEmpty() || text.isNotEmpty())) result.add(ScriptScene(title, text))
        title = ""
        text = ""
    }
    for (raw in script.lines()) {
        val line = raw.replace("*", "").replace("#", "").trim().removePrefix("- ")
        val value = line.substringAfter(':', "").trim()
        when {
            line.startsWith("مشهد") || line.startsWith("المشهد") -> { close(); open = true }
            line.startsWith("التعليق") -> { open = true; text = value }
            line.startsWith("العنوان") -> { open = true; title = if (value == "لا") "" else value }
        }
    }
    close()
    return result
}
