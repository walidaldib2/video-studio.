package com.walid.videostudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.RectF
import android.text.SpannableString
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import androidx.media3.effect.OverlaySettings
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

/** Time since this scene's first frame. */
private class Clock {
    private var startUs = -1L
    fun since(timeUs: Long): Long {
        if (startUs < 0) startUs = timeUs
        return timeUs - startUs
    }
}

@UnstableApi
private class CameraMove(private val scene: Scene, private val index: Int, private val durationUs: Long) : MatrixTransformation {
    private val clock = Clock()
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val f = frameFor(scene, index, clock.since(presentationTimeUs).toFloat() / durationUs)
        return Matrix().apply {
            postScale(f.scale, f.scale)
            postTranslate(f.dx, f.dy)
        }
    }
}

@UnstableApi
private class ColorFilterEffect(private val m: FloatArray) : RgbMatrix {
    // Media3 wants a column-major 4x4 matrix.
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean) = floatArrayOf(
        m[0], m[3], m[6], 0f, m[1], m[4], m[7], 0f, m[2], m[5], m[8], 0f, 0f, 0f, 0f, 1f
    )
}

/** Fade from black on the way in, and to black when the next scene fades in. */
fun brightness(scene: Scene, next: Scene?, localUs: Long, durationUs: Long): Float {
    var k = 1f
    if (scene.transition == FADE) k = (localUs.toFloat() / TRANSITION_US).coerceIn(0f, 1f)
    if (next?.transition == FADE) k = minOf(k, ((durationUs - localUs).toFloat() / TRANSITION_US).coerceIn(0f, 1f))
    return k
}

@UnstableApi
private class Fade(private val scene: Scene, private val next: Scene?, private val durationUs: Long) : RgbMatrix {
    private val clock = Clock()
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val k = brightness(scene, next, clock.since(presentationTimeUs), durationUs)
        return floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
    }
}

/** Text layer for one scene; redraws only when the spoken word changes. */
class Captions(private val scene: Scene, private val project: Project) {
    private val words = scene.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
    private var shownWord = -2
    private var bitmap: Bitmap? = null

    fun at(progress: Float): Bitmap {
        val word = if (project.wordByWord && words.isNotEmpty()) wordAt(words, progress) else -1
        bitmap?.let { if (word == shownWord) return it }
        shownWord = word
        return textLayer(scene.title, words, word, scene.yellow, project.width, project.height).also { bitmap = it }
    }
}

@UnstableApi
private class CaptionOverlay(private val captions: Captions, private val durationUs: Long) : BitmapOverlay() {
    private val clock = Clock()
    override fun getBitmap(presentationTimeUs: Long): Bitmap =
        captions.at(clock.since(presentationTimeUs).toFloat() / durationUs)
}

/** The previous scene's last frame, dissolving or sliding away over the new one. */
@UnstableApi
private class Leaving(private val frame: Bitmap, private val transition: Int) : BitmapOverlay() {
    private val clock = Clock()
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        clock.since(presentationTimeUs)
        return frame
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val p = (clock.since(presentationTimeUs).toFloat() / TRANSITION_US).coerceIn(0f, 1f)
        val settings = OverlaySettings.Builder()
        if (p >= 1f) settings.setAlphaScale(0f)
        else if (transition == DISSOLVE) settings.setAlphaScale(1f - p)
        else settings.setBackgroundFrameAnchor(-p, 0f).setOverlayFrameAnchor(p, 0f)
        return settings.build()
    }
}

/** What a scene looks like at its end; the start of the next transition. */
fun lastFrame(scene: Scene, index: Int, project: Project): Bitmap {
    val image = checkNotNull(BitmapFactory.decodeFile(scene.image)) { "صورة مشهد ناقصة" }
    val w = project.width
    val h = project.height
    val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val f = frameFor(scene, index, 1f)
    val cover = maxOf(w.toFloat() / image.width, h.toFloat() / image.height)
    val m = filterMatrix(project.filter)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(floatArrayOf(
            m[0], m[1], m[2], 0f, 0f, m[3], m[4], m[5], 0f, 0f, m[6], m[7], m[8], 0f, 0f, 0f, 0f, 0f, 1f, 0f
        ))
    }
    canvas.save()
    canvas.translate(f.dx * w / 2, -f.dy * h / 2)
    canvas.scale(f.scale, f.scale, w / 2f, h / 2f)
    val left = (w - image.width * cover) / 2
    val top = (h - image.height * cover) / 2
    canvas.drawBitmap(image, null, RectF(left, top, left + image.width * cover, top + image.height * cover), paint)
    canvas.restore()
    canvas.drawBitmap(Captions(scene, project.copy(wordByWord = false)).at(1f), 0f, 0f, null)
    image.recycle()
    return result
}

/** Title near the top and subtitle near the bottom, on a transparent layer. */
private fun textLayer(title: String, words: List<String>, word: Int, yellow: Boolean, width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val unit = minOf(width, height) / 1080f
    val gold = Color.rgb(255, 209, 64)
    fun draw(text: CharSequence, size: Float, color: Int, centerY: Float) {
        if (text.isBlank()) return
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * unit
            this.color = color
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(10f * unit, 0f, 4f * unit, Color.BLACK)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, (width - 140 * unit).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .build()
        canvas.save()
        canvas.translate(70f * unit, centerY - layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
    }
    draw(title, 88f, if (yellow) gold else Color.WHITE, height * 0.19f)
    val caption = SpannableString(words.joinToString(" "))
    if (word >= 0) {
        // The spoken word is gold and the words still to come are hidden, so nothing shifts.
        val start = words.take(word).sumOf { it.length + 1 }
        val end = start + words[word].length
        caption.setSpan(ForegroundColorSpan(gold), start, end, 0)
        if (end < caption.length) caption.setSpan(HiddenSpan(), end, caption.length, 0)
    }
    draw(caption, 52f, Color.WHITE, height * 0.80f)
    return bitmap
}

private class HiddenSpan : CharacterStyle() {
    override fun updateDrawState(paint: TextPaint) {
        paint.color = Color.TRANSPARENT
        paint.clearShadowLayer()
    }
}

/** Must be called from the main thread. `soundtrack` comes from buildSoundtrack (or null for silence). */
@UnstableApi
fun export(context: Context, project: Project, soundtrack: File?, onDone: (String?, Uri?) -> Unit): Transformer {
    val output = File(context.cacheDir, "export.mp4").apply { delete() }
    val items = project.scenes.mapIndexed { index, scene ->
        val durationMs = scene.durationMs
        val durationUs = durationMs * 1000
        val media = MediaItem.Builder()
            .setUri(Uri.fromFile(File(scene.image)))
            .setImageDurationMs(durationMs)
            .build()
        val effects = buildList<Effect> {
            add(Presentation.createForWidthAndHeight(project.width, project.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
            add(CameraMove(scene, index, durationUs))
            if (project.filter != 0) add(ColorFilterEffect(filterMatrix(project.filter)))
            val overlays = mutableListOf<TextureOverlay>()
            if (scene.title.isNotBlank() || scene.text.isNotBlank()) {
                overlays.add(CaptionOverlay(Captions(scene, project), durationUs))
            }
            if (index > 0 && (scene.transition == DISSOLVE || scene.transition == SLIDE)) {
                overlays.add(Leaving(lastFrame(project.scenes[index - 1], index - 1, project), scene.transition))
            }
            if (overlays.isNotEmpty()) add(OverlayEffect(ImmutableList.copyOf(overlays)))
            add(Fade(scene, project.scenes.getOrNull(index + 1), durationUs))
        }
        EditedMediaItem.Builder(media)
            .setDurationUs(durationUs)
            .setFrameRate(30)
            .setEffects(Effects(emptyList(), effects))
            .build()
    }
    val transformer = Transformer.Builder(context)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                Thread {
                    val saved = runCatching { saveToGallery(context, output, project.name) }
                    context.mainExecutor.execute {
                        onDone(saved.exceptionOrNull()?.let { it.message ?: "تعذر الحفظ" }, saved.getOrNull())
                    }
                }.start()
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                onDone(exportException.message ?: exportException.errorCodeName, null)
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

private fun saveToGallery(context: Context, video: File, name: String): Uri {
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
    return uri
}
