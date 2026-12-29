package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Shot(val image: Bitmap, val text: Bitmap)

/** Plays the project on screen with the same camera moves, text, fades and sound as the export. */
@UnstableApi
@Composable
fun Preview(project: Project, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var index by remember { mutableIntStateOf(0) }
    var shot by remember { mutableStateOf<Shot?>(null) }
    var timeMs by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf("") }
    val starts = remember(project) { project.scenes.runningFold(0L) { sum, s -> sum + s.durationMs } }
    val total = starts.last()

    LaunchedEffect(project) {
        var player: MediaPlayer? = null
        try {
            val sound = withContext(Dispatchers.IO) { buildSoundtrack(context.applicationContext, project) }
            if (sound != null) player = MediaPlayer().apply { setDataSource(sound.absolutePath); prepare() }
            var loaded = -1
            var begin = 0L
            while (timeMs < total) {
                val i = (starts.indexOfLast { it <= timeMs }).coerceIn(0, project.scenes.lastIndex)
                if (i != loaded) {
                    val scene = project.scenes[i]
                    shot = withContext(Dispatchers.IO) {
                        val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                        Shot(
                            checkNotNull(BitmapFactory.decodeFile(scene.image, options)),
                            textLayer(scene.title, scene.text, scene.yellow)
                        )
                    }
                    loaded = i
                    index = i
                }
                if (begin == 0L) {
                    player?.start()
                    begin = withFrameMillis { it }
                }
                val now = withFrameMillis { it }
                timeMs = if (player?.isPlaying == true) player.currentPosition.toLong() else now - begin
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "تعذر تشغيل المعاينة: ${e.message}"
        } finally {
            player?.release()
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.weight(1f).aspectRatio(9f / 16f)) {
            val current = shot
            if (current != null) Canvas(Modifier.fillMaxSize()) {
                val scene = project.scenes[index]
                val local = (timeMs - starts[index]).coerceIn(0, scene.durationMs)
                val frame = frameFor(scene, index, local.toFloat() / scene.durationMs)
                val alpha = fade(local * 1000, scene.durationMs * 1000)
                val image = current.image
                // Same centre crop as the export.
                val cover = maxOf(size.width / image.width, size.height / image.height)
                val w = image.width * cover
                val h = image.height * cover
                clipRect {
                    withTransform({
                        translate(frame.dx * size.width / 2, -frame.dy * size.height / 2)
                        scale(frame.scale, frame.scale, center)
                    }) {
                        drawImage(
                            image.asImageBitmap(),
                            dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                            dstSize = IntSize(w.toInt(), h.toInt()),
                            alpha = alpha
                        )
                    }
                    drawImage(
                        current.text.asImageBitmap(),
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        alpha = alpha
                    )
                }
            }
        }
        if (error.isNotEmpty()) Text(error, color = Color.White)
        else if (shot == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        LinearProgressIndicator(progress = { if (total > 0) timeMs.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
        Button(onClose, Modifier.fillMaxWidth()) { Text("إغلاق المعاينة") }
    }
}
