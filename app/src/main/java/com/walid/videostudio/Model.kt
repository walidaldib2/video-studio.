package com.walid.videostudio

data class Scene(val id: String, val image: String, val text: String = "", val seconds: Int = 3)
data class Project(val id: String, val name: String, val scenes: List<Scene> = emptyList())

fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** Camera move at progress p (0..1). Offsets never exceed scale-1, so no black edges. */
data class Frame(val scale: Float, val dx: Float, val dy: Float)

fun motion(sceneIndex: Int, p: Float): Frame {
    val t = p.coerceIn(0f, 1f)
    return when (sceneIndex % 4) {
        0 -> Frame(1f + 0.15f * t, 0f, 0f)
        1 -> Frame(1.15f - 0.15f * t, 0f, 0f)
        2 -> Frame(1.15f, -0.12f + 0.24f * t, 0f)
        else -> Frame(1.15f, 0f, -0.12f + 0.24f * t)
    }
}
