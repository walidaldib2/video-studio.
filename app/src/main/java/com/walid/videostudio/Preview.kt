package com.walid.videostudio

import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Shot(val image: Bitmap, val captions: Captions, val leaving: Bitmap?) {
    /** The current frame of a video scene. */
    var live by mutableStateOf<Bitmap?>(null)
}

/** Everything needed to draw one scene. Heavy: call off the main thread. */
@UnstableApi
fun loadShot(project: Project, i: Int): Shot {
    val scene = project.scenes[i]
    val moving = scene.transition >= DISSOLVE
    return Shot(sceneBitmap(scene, project), Captions(scene, project),
        if (i > 0 && moving) lastFrame(project.scenes[i - 1], i - 1, project) else null)
}

/** Plays the project on screen with the same camera moves, text, fades and sound as the export. */
@UnstableApi
@Composable
fun Preview(project: Project, startMs: Long = 0, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var index by remember { mutableIntStateOf(0) }
    var shot by remember { mutableStateOf<Shot?>(null) }
    var timeMs by remember { mutableLongStateOf(startMs) }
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
                    shot = withContext(Dispatchers.IO) { loadShot(project, i) }
                    loaded = i
                    index = i
                }
                if (begin == 0L) {
                    player?.seekTo(timeMs, MediaPlayer.SEEK_CLOSEST)
                    player?.start()
                    begin = withFrameMillis { it } - timeMs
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
            val atmosphere = remember(project) { if (project.effects == 1) Atmosphere(project.width, project.height) else null }
            val texts = remember(project) { TextLayer(project) }
            shot?.let { current ->
                project.scenes.getOrNull(index)?.let { LiveVideo(it, project, current) { timeMs - starts[index] } }
            }
            shot?.let { Stage(project, it, index, (timeMs - starts[index]), timeMs, atmosphere, texts) }
        }
        if (error.isNotEmpty()) Text(error, color = Color.White)
        else if (shot == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        LinearProgressIndicator(progress = { if (total > 0) timeMs.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
        Button(onClose, Modifier.fillMaxWidth()) { Text("إغلاق المعاينة") }
    }
}

/** One frame of the video, drawn the same way for the preview and the timeline. */
@UnstableApi
@Composable
fun Stage(project: Project, shot: Shot, index: Int, localMs: Long, timeMs: Long, atmosphere: Atmosphere?, texts: TextLayer) {
    Canvas(Modifier.fillMaxSize()) {
        val scene = project.scenes.getOrNull(index) ?: return@Canvas
        val local = localMs.coerceIn(0, scene.durationMs)
        val frame = frameFor(scene, index, local.toFloat() / scene.durationMs, project.width.toFloat() / project.height)
        val next = project.scenes.getOrNull(index + 1)
        val light = brightness(scene, next, local * 1000, scene.durationMs * 1000, project.transitionMs * 1000L)
        val full = IntSize(size.width.toInt(), size.height.toInt())
        clipRect {
            withTransform({
                translate(frame.dx * size.width / 2, -frame.dy * size.height / 2)
                rotate(frame.rot, center)
                scale(frame.scale, frame.scale, center)
            }) {
                drawImage((shot.live ?: shot.image).asImageBitmap(), dstSize = full)
            }
            drawImage(shot.captions.at(local.toFloat() / scene.durationMs).asImageBitmap(), dstSize = full)
            val p = ease(local.toFloat() / project.transitionMs)
            val leaving = shot.leaving
            if (leaving != null && p < 1f) drawIntoCanvas { canvas ->
                // Same drawing as the export, scaled to the size on screen.
                val native = canvas.nativeCanvas
                native.save()
                native.scale(size.width / leaving.width, size.height / leaving.height)
                native.clipRect(0, 0, leaving.width, leaving.height)
                drawLeaving(native, leaving, scene.transition, p, leaving.width, leaving.height)
                native.restore()
            }
            if (project.texts.isNotEmpty() || project.overlays.isNotEmpty()) drawImage(texts.at(timeMs).asImageBitmap(), dstSize = full)
            atmosphere?.let { drawImage(it.at(timeMs / 1000f).asImageBitmap(), dstSize = full) }
            drawRect(Color.Black, alpha = 1f - light)
        }
    }
}
