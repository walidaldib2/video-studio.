package com.walid.videostudio

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import java.io.Closeable

/** Reads single pictures out of a video file. */
class VideoFrames(path: String) : Closeable {
    private val meta = MediaMetadataRetriever().apply { setDataSource(path) }

    @Synchronized
    fun at(ms: Long): Bitmap = checkNotNull(
        meta.getFrameAtTime(maxOf(0, ms) * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: meta.getFrameAtTime(maxOf(0, ms) * 1000)
    ) { "مقطع فيديو ناقص أو تالف" }

    @Synchronized
    override fun close() = meta.release()
}

/**
 * Keeps the shot's picture on the clip's frame at localMs. Frames are decoded one at a time and late
 * ones are skipped, so on screen the clip can look choppy; the export is not affected.
 */
@Composable
fun LiveVideo(scene: Scene, project: Project, shot: Shot, localMs: () -> Long) {
    val time by rememberUpdatedState(localMs)
    val current by rememberUpdatedState(scene)
    LaunchedEffect(scene.video, shot) {
        if (scene.video.isEmpty()) return@LaunchedEffect
        var frames: VideoFrames? = null
        try {
            frames = withContext(Dispatchers.IO) { VideoFrames(scene.video) }
            snapshotFlow { current to time() }.conflate().collect { (now, local) ->
                val at = now.videoStartMs + local * now.speed / 100
                shot.live = withContext(Dispatchers.IO) { frameBitmap(frames.at(at), project, now) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // The first picture stays on screen.
        } finally {
            frames?.close()
        }
    }
}
