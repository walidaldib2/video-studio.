package com.walid.videostudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.media3.common.Effect
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.TextureOverlay
import com.google.common.collect.ImmutableList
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
private class CameraMove(private val scene: Scene, private val index: Int, private val durationUs: Long) : MatrixTransformation {
    private var startUs = -1L
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        if (startUs < 0) startUs = presentationTimeUs
        val f = frameFor(scene, index, (presentationTimeUs - startUs).toFloat() / durationUs)
        return Matrix().apply {
            postScale(f.scale, f.scale)
            postTranslate(f.dx, f.dy)
        }
    }
}

@UnstableApi
private class Fade(private val durationUs: Long) : RgbMatrix {
    private var startUs = -1L
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        if (startUs < 0) startUs = presentationTimeUs
        val k = fade(presentationTimeUs - startUs, durationUs)
        return floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
    }
}

/** Title near the top and subtitle near the bottom, on a transparent 1080x1920 layer. */
fun textLayer(title: String, caption: String, yellow: Boolean): Bitmap {
    val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    fun draw(text: String, size: Float, color: Int, centerY: Float) {
        if (text.isBlank()) return
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(10f, 0f, 4f, Color.BLACK)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 940)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .build()
        canvas.save()
        canvas.translate(70f, centerY - layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
    }
    draw(title, 88f, if (yellow) Color.rgb(255, 209, 64) else Color.WHITE, 360f)
    draw(caption, 52f, Color.WHITE, 1540f)
    return bitmap
}

/** Must be called from the main thread. `soundtrack` comes from buildSoundtrack (or null for silence). */
@UnstableApi
fun export(context: Context, project: Project, soundtrack: File?, onDone: (String?) -> Unit): Transformer {
    val output = File(context.cacheDir, "export.mp4").apply { delete() }
    val items = project.scenes.mapIndexed { index, scene ->
        val durationMs = scene.durationMs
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
                    buildList<Effect> {
                        add(Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                        add(CameraMove(scene, index, durationMs * 1000))
                        if (scene.title.isNotBlank() || scene.text.isNotBlank()) {
                            val overlay: TextureOverlay =
                                BitmapOverlay.createStaticBitmapOverlay(textLayer(scene.title, scene.text, scene.yellow))
                            add(OverlayEffect(ImmutableList.of(overlay)))
                        }
                        add(Fade(durationMs * 1000))
                    }
                )
            )
            .build()
    }
    val transformer = Transformer.Builder(context)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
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
    val sequences = mutableListOf(EditedMediaItemSequence(items))
    if (soundtrack != null) {
        val audio = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(soundtrack))).build()
        sequences.add(EditedMediaItemSequence(listOf(audio)))
    }
    transformer.start(Composition.Builder(sequences).build(), output.absolutePath)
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
