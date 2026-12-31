package com.walid.videostudio

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One dark look for every screen, menu and dialog, with light text for contrast. */
@Composable
fun StudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFFFC94D), onPrimary = Color(0xFF231A00),
            primaryContainer = Color(0xFF4A3A0E), onPrimaryContainer = Color(0xFFFFE3A3),
            secondaryContainer = Color(0xFF4A3A0E), onSecondaryContainer = Color(0xFFFFE3A3),
            background = Color(0xFF0E0F13), onBackground = Color(0xFFF4F4F6),
            surface = Color(0xFF0E0F13), onSurface = Color(0xFFF4F4F6),
            surfaceVariant = Color(0xFF23262F), onSurfaceVariant = Color(0xFFC7C9D3),
            surfaceContainerLowest = Color(0xFF0E0F13), surfaceContainerLow = Color(0xFF15171D),
            surfaceContainer = Color(0xFF1B1D25), surfaceContainerHigh = Color(0xFF1F222B),
            surfaceContainerHighest = Color(0xFF1B1D25),
            outline = Color(0xFF6E7280), outlineVariant = Color(0xFF363A46)
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)
        ),
        content = content
    )
}

/** An icon with its name under it. All tools share this size. */
@Composable
fun RowScope.Tool(icon: ImageVector, name: String, enabled: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f).height(68.dp)) {
        Column(Modifier.fillMaxSize().alpha(if (enabled) 1f else 0.35f).padding(horizontal = 2.dp),
            Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

/** The inside of a button: icon, gap, words. */
@Composable
fun IconLabel(icon: ImageVector, name: String) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(name)
}

/** A small chip with an icon, for the actions of one item. */
@Composable
fun Action(icon: ImageVector, name: String, enabled: Boolean = true, onClick: () -> Unit) {
    AssistChip(onClick, { Text(name) }, enabled = enabled, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })
}

/** A still of how a scene ends up looking, made small. Null while it is drawn or if a file is missing. */
@UnstableApi
@Composable
fun sceneStill(project: Project, index: Int, width: Int): Bitmap? {
    val scene = project.scenes.getOrNull(index)
    val still by produceState<Bitmap?>(null, scene, project.aspect, project.filter, project.brand, project.font,
        project.fontFile, project.textSize, project.textPlace, project.textBox, width) {
        value = if (scene == null) null else withContext(Dispatchers.IO) {
            runCatching {
                val full = lastFrame(scene, index, project.copy(hd = false))
                val small = Bitmap.createScaledBitmap(full, width, width * full.height / full.width, true)
                if (small !== full) full.recycle()
                small
            }.getOrNull()
        }
    }
    return still
}
