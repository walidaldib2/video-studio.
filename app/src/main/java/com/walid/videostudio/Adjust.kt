package com.walid.videostudio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Colour, direction and (for clips) speed of one scene. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdjustTools(scene: Scene, edit: ((Scene) -> Scene) -> Unit) {
    Text("الإضاءة")
    Slider(scene.brightness.toFloat(), { v -> edit { it.copy(brightness = v.toInt()) } }, valueRange = -50f..50f)
    Text("التباين")
    Slider(scene.contrast.toFloat(), { v -> edit { it.copy(contrast = v.toInt()) } }, valueRange = 50f..150f)
    Text("تشبع الألوان")
    Slider(scene.saturation.toFloat(), { v -> edit { it.copy(saturation = v.toInt()) } }, valueRange = 0f..200f)
    Text("حرارة اللون (بارد ← → دافي)")
    Slider(scene.warmth.toFloat(), { v -> edit { it.copy(warmth = v.toInt()) } }, valueRange = -50f..50f)
    Text("اتجاه الصورة")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TURN_NAMES.forEachIndexed { n, name -> FilterChip(scene.turn == n, { edit { it.copy(turn = n) } }, { Text(name) }) }
        FilterChip(scene.flip, { edit { it.copy(flip = !it.flip) } }, { Text("مراية") })
    }
    if (scene.video.isNotEmpty()) {
        Text("سرعة الفيديو")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SPEEDS.forEach { s -> FilterChip(scene.speed == s, { edit { it.copy(speed = s) } }, { Text("${s / 100f}x") }) }
        }
    }
    TextButton({ edit { it.copy(brightness = 0, contrast = 100, saturation = 100, warmth = 0, flip = false, turn = 0, speed = 100) } },
        modifier = Modifier) { Text("رجّع الأصل") }
}
