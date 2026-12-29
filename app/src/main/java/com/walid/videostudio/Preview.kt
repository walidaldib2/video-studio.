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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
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

private class Shot(val image: Bitmap, val captions: Captions, val leaving: Bitmap?)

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
                        val moving = scene.transition == DISSOLVE || scene.transition == SLIDE
                        Shot(
                            checkNotNull(BitmapFactory.decodeFile(scene.image, options)),
                            Captions(scene, project),
                            if (i > 0 && moving) lastFrame(project.scenes[i - 1], i - 1, project) else null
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
        Box(
            Modifier.weight(1f).fillMaxWidth().wrapContentSize()
                .aspectRatio(project.width.toFloat() / project.height, matchHeightConstraintsFirst = project.aspect == 0)
        ) {
            val current = shot
            if (current != null) Canvas(Modifier.fillMaxSize()) {
                val scene = project.scenes[index]
                val local = (timeMs - starts[index]).coerceIn(0, scene.durationMs)
                val frame = frameFor(scene, index, local.toFloat() / scene.durationMs)
                val next = project.scenes.getOrNull(index + 1)
                val light = brightness(scene, next, local * 1000, scene.durationMs * 1000)
                val m = filterMatrix(project.filter)
                val tint = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                    m[0], m[1], m[2], 0f, 0f, m[3], m[4], m[5], 0f, 0f, m[6], m[7], m[8], 0f, 0f, 0f, 0f, 0f, 1f, 0f
                )))
                val image = current.image
                val full = IntSize(size.width.toInt(), size.height.toInt())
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
                            colorFilter = tint
                        )
                    }
                    drawImage(current.captions.at(local.toFloat() / scene.durationMs).asImageBitmap(), dstSize = full)
                    val p = (local * 1000f / TRANSITION_US).coerceIn(0f, 1f)
                    val leaving = current.leaving
                    if (leaving != null && p < 1f) drawImage(
                        leaving.asImageBitmap(),
                        dstOffset = IntOffset(if (scene.transition == SLIDE) (-p * size.width).toInt() else 0, 0),
                        dstSize = full,
                        alpha = if (scene.transition == DISSOLVE) 1f - p else 1f
                    )
                    drawRect(Color.Black, alpha = 1f - light)
                }
            }
        }
        if (error.isNotEmpty()) Text(error, color = Color.White)
        else if (shot == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        LinearProgressIndicator(progress = { if (total > 0) timeMs.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
        Button(onClose, Modifier.fillMaxWidth()) { Text("إغلاق المعاينة") }
    }
}
