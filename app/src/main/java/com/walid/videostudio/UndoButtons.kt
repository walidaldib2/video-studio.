package com.walid.videostudio

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

class Undo(val canUndo: Boolean, val canRedo: Boolean, val undo: () -> Unit, val redo: () -> Unit)

val LocalUndo = compositionLocalOf { Undo(false, false, {}, {}) }

@Composable
fun UndoButtons() {
    val undo = LocalUndo.current
    Row {
        TextButton(undo.undo, enabled = undo.canUndo) { Text("↶ تراجع") }
        TextButton(undo.redo, enabled = undo.canRedo) { Text("↷ إعادة") }
    }
}
