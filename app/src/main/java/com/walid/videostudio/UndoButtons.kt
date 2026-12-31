package com.walid.videostudio

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

class Undo(val canUndo: Boolean, val canRedo: Boolean, val undo: () -> Unit, val redo: () -> Unit)

val LocalUndo = compositionLocalOf { Undo(false, false, {}, {}) }

@Composable
fun UndoButtons() {
    val undo = LocalUndo.current
    Row {
        IconButton(undo.undo, enabled = undo.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "تراجع") }
        IconButton(undo.redo, enabled = undo.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "إعادة") }
    }
}
