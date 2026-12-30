package com.walid.videostudio

/** Earlier versions of the open project. Changes that follow each other quickly (a drag, typing) count as one. */
class History(private val joinMs: Long = 700, private val limit: Int = 100) {
    private val past = ArrayDeque<Project>()
    private val future = ArrayDeque<Project>()
    private var lastMs = Long.MIN_VALUE / 2

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(before: Project, after: Project, nowMs: Long) {
        if (before == after) return
        if (nowMs - lastMs >= joinMs || past.isEmpty()) {
            past.addLast(before)
            if (past.size > limit) past.removeFirst()
        }
        lastMs = nowMs
        future.clear()
    }

    fun undo(current: Project): Project? = past.removeLastOrNull()?.also {
        future.addLast(current)
        lastMs = Long.MIN_VALUE / 2
    }

    fun redo(current: Project): Project? = future.removeLastOrNull()?.also {
        past.addLast(current)
        lastMs = Long.MIN_VALUE / 2
    }
}
