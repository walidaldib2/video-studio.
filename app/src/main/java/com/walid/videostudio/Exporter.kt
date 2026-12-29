package com.walid.videostudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File

@UnstableApi
private class CameraMove(private val index: Int, private val durationUs: Long) : MatrixTransformation {
    private var startUs = -1L
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        if (startUs < 0) startUs = presentationTimeUs
        val f = motion(index, (presentationTimeUs - startUs).toFloat() / durationUs)
        return Matrix().apply {
            postScale(f.scale, f.scale)
            postTranslate(f.dx, f.dy)
        }
    }
}

/** Must be called from the main thread. */
@UnstableApi
fun export(context: Context, project: Project, onDone: (String?) -> Unit): Transformer {
    val output = File(context.cacheDir, "export.mp4").apply { delete() }
    val items = project.scenes.mapIndexed { index, scene ->
        val durationMs = scene.seconds * 1000L
        val media = MediaItem.Builder()
            .setUri(Uri.fromFile(File(scene.image)))
            .setImageDurationMs(durationMs)
            .build()
        EditedMediaItem.Builder(media)
            .setDurationUs(durationMs * 1000)
            .setFrameRate(30)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(
                        Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                        CameraMove(index, durationMs * 1000)
                    )
                )
            )
            .build()
    }
    val transformer = Transformer.Builder(context)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                Thread {
                    val message = runCatching { saveToGallery(context, output, project.name) }
                        .fold({ null }, { it.message ?: "تعذر الحفظ" })
                    context.mainExecutor.execute { onDone(message) }
                }.start()
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                onDone(exportException.message ?: exportException.errorCodeName)
            }
        })
        .build()
    transformer.start(Composition.Builder(EditedMediaItemSequence(items)).build(), output.absolutePath)
    return transformer
}

private fun saveToGallery(context: Context, video: File, name: String) {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "${name.replace(Regex("[\\\\/:*?\"<>|]"), "_")}-${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VideoStudio")
    }
    val resolver = context.contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { out -> video.inputStream().use { it.copyTo(out) } }
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}
