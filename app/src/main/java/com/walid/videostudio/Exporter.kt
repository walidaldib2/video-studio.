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
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import androidx.media3.effect.OverlaySettings
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.media3.common.Effect
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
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
private class CameraMove(private val scene: Scene, private val index: Int, private val durationUs: Long, private val aspect: Float) : MatrixTransformation {
    private val clock = Clock()
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val f = frameFor(scene, index, clock.since(presentationTimeUs).toFloat() / durationUs, aspect)
        return Matrix().apply {
            postScale(f.scale, f.scale)
            // Turn in real proportions; y points up here, so the angle is reversed.
            postScale(aspect, 1f)
            postRotate(-f.rot)
            postScale(1f / aspect, 1f)
            postTranslate(f.dx, f.dy)
        }
    }
}

/** Fade from black on the way in, and to black when the next scene fades in. */
fun brightness(scene: Scene, next: Scene?, localUs: Long, durationUs: Long, fadeUs: Long = TRANSITION_US): Float {
    var k = 1f
    if (scene.transition == FADE) k = (localUs.toFloat() / fadeUs).coerceIn(0f, 1f)
    if (next?.transition == FADE) k = minOf(k, ((durationUs - localUs).toFloat() / fadeUs).coerceIn(0f, 1f))
    return k
}

@UnstableApi
private class Fade(private val scene: Scene, private val next: Scene?, private val durationUs: Long,
                   private val fadeUs: Long) : RgbMatrix {
    private val clock = Clock()
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val k = brightness(scene, next, clock.since(presentationTimeUs), durationUs, fadeUs)
        return floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
    }
}

/** Text layer for one scene; redraws only when the spoken word changes. */
class Captions(private val scene: Scene, private val project: Project) {
    private val words = scene.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
    private var shownWord = -2
    private var shownTitle = false
    private var bitmap: Bitmap? = null
    private var shownStep = -1

    private var cartoon: Cartoon? = null
    fun at(progress: Float): Bitmap {
        if (scene.cartoon) return (cartoon ?: Cartoon(scene, project).also { cartoon = it }).at(progress)
        val word = if (project.wordByWord && words.isNotEmpty()) wordAt(words, progress) else -1
        val showTitle = titleVisible(scene, progress)
        // The title fades and grows in over half a second, in ten steps.
        val step = if (project.effects == 1 && showTitle && scene.title.isNotBlank())
            ((progress * scene.durationMs - titleStartMs(scene)) / 50f).toInt().coerceIn(0, 10) else 10
        bitmap?.let { if (word == shownWord && showTitle == shownTitle && step == shownStep) return it }
        shownStep = step
        shownWord = word
        shownTitle = showTitle
        val title = if (showTitle) scene.title else ""
        return textLayer(title, words, word, scene.yellow, scene.red, project, ease(step / 10f)).also { bitmap = it }
    }
}

// Overlays create their bitmaps only while their scene renders, and drop them afterwards.
@UnstableApi
private class CaptionOverlay(private val scene: Scene, private val project: Project) : BitmapOverlay() {
    private val clock = Clock()
    private var captions: Captions? = null
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val current = captions ?: Captions(scene, project).also { captions = it }
        return current.at(clock.since(presentationTimeUs).toFloat() / scene.durationUs)
    }

    override fun release() {
        super.release()
        captions = null
    }
}

@UnstableApi
private class FreeTexts(private val project: Project, private val startUs: Long) : BitmapOverlay() {
    private val clock = Clock()
    private var layer: TextLayer? = null
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val current = layer ?: TextLayer(project).also { layer = it }
        return current.at((startUs + clock.since(presentationTimeUs)) / 1000)
    }

    override fun release() {
        super.release()
        layer = null
    }
}

/** Light and dust above everything, timed from the start of the whole video so it never jumps. */
@UnstableApi
private class Dust(private val project: Project, private val startUs: Long) : BitmapOverlay() {
    private val clock = Clock()
    private var atmosphere: Atmosphere? = null
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val current = atmosphere ?: Atmosphere(project.width, project.height).also { atmosphere = it }
        return current.at((startUs + clock.since(presentationTimeUs)) / 1_000_000f)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        OverlaySettings.Builder().setScale(2f, 2f).build()

    override fun release() {
        super.release()
        atmosphere = null
    }
}

/** The previous scene's last frame leaving over the new one. */
@UnstableApi
private class Leaving(private val make: () -> Bitmap, private val transition: Int, private val lengthUs: Long) : BitmapOverlay() {
    private val clock = Clock()
    private var frame: Bitmap? = null
    private var buffers: List<Bitmap> = emptyList()
    private var next = 0
    private var done = false

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val p = ease(clock.since(presentationTimeUs).toFloat() / lengthUs)
        val source = frame ?: make().also { frame = it }
        if (buffers.isEmpty()) buffers = List(2) { Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888) }
        // Once finished, keep returning the same empty picture.
        if (done) return buffers[next]
        next = 1 - next
        done = p >= 1f
        buffers[next].eraseColor(0)
        drawLeaving(Canvas(buffers[next]), source, transition, p)
        return buffers[next]
    }

    override fun release() {
        super.release()
        frame = null
        buffers = emptyList()
    }
}

/** The scene image cropped to the output shape with the filter applied, so preview and export match. */
fun sceneBitmap(scene: Scene, project: Project): Bitmap =
    frameBitmap(checkNotNull(BitmapFactory.decodeFile(scene.image)) { "صورة مشهد ناقصة أو تالفة" }, project, scene)

/** Crops a picture to the output shape with the filter. Recycles the source. */
fun frameBitmap(source: Bitmap, project: Project, scene: Scene): Bitmap {
    var image = source
    if (scene.flip || scene.turn != 0) {
        val turned = Matrix().apply {
            postScale(if (scene.flip) -1f else 1f, 1f)
            postRotate(90f * scene.turn)
        }
        image = Bitmap.createBitmap(source, 0, 0, source.width, source.height, turned, true)
        if (image !== source) source.recycle()
    }
    val w = project.width
    val h = project.height
    val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cover = maxOf(w.toFloat() / image.width, h.toFloat() / image.height)
    val m = adjustMatrix(project.filter, scene.brightness, scene.contrast, scene.saturation, scene.warmth)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(floatArrayOf(
            m[0], m[1], m[2], 0f, m[3] * 255, m[4], m[5], m[6], 0f, m[7] * 255, m[8], m[9], m[10], 0f, m[11] * 255,
            0f, 0f, 0f, 1f, 0f
        ))
    }
    val left = (w - image.width * cover) / 2
    val top = (h - image.height * cover) / 2
    Canvas(result).drawBitmap(image, null, RectF(left, top, left + image.width * cover, top + image.height * cover), paint)
    image.recycle()
    return result
}

/** What a scene looks like at its end; the start of the next transition. */
fun lastFrame(scene: Scene, index: Int, project: Project): Bitmap {
    val image = if (scene.video.isEmpty()) sceneBitmap(scene, project)
    else VideoFrames(scene.video).use { frameBitmap(it.at(scene.videoStartMs + (scene.durationMs - 34) * scene.speed / 100), project, scene) }
    val w = project.width
    val h = project.height
    val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val f = frameFor(scene, index, 1f, w.toFloat() / h)
    canvas.save()
    canvas.translate(f.dx * w / 2, -f.dy * h / 2)
    canvas.rotate(f.rot, w / 2f, h / 2f)
    canvas.scale(f.scale, f.scale, w / 2f, h / 2f)
    canvas.drawBitmap(image, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
    canvas.drawBitmap(Captions(scene, project.copy(wordByWord = false)).at(1f), 0f, 0f, null)
    image.recycle()
    return result
}

/** Writes the prepared images. Heavy work: call off the main thread. */
fun prepareImages(context: Context, project: Project): List<File> {
    val folder = File(context.cacheDir, "frames").apply { deleteRecursively(); mkdirs() }
    return project.scenes.mapIndexed { index, scene ->
        val bitmap = sceneBitmap(scene, project)
        val file = File(folder, "$index.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        file
    }
}

/** Title near the top and subtitle near the bottom, on a transparent layer. */
private fun textLayer(title: String, words: List<String>, word: Int, yellow: Boolean, red: Boolean, project: Project,
                      appear: Float): Bitmap {
    val width = project.width
    val height = project.height
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val unit = minOf(width, height) / 1080f
    val gold = Color.rgb(255, 209, 64)
    fun draw(text: CharSequence, size: Float, color: Int, centerY: Float, box: Boolean = false, alpha: Float = 1f) {
        if (text.isBlank()) return
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * unit
            typeface = typefaceFor(project.font, project.fontFile)
        }
        fun build(content: CharSequence) =
            StaticLayout.Builder.obtain(content, 0, content.length, paint, (width - 140 * unit).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                .build()
        // Long sentences shrink until they fit in three lines.
        var layout = build(text)
        while (layout.lineCount > 3 && paint.textSize > 30 * unit) {
            paint.textSize *= 0.9f
            layout = build(text)
        }
        val top = (centerY - layout.height / 2f).coerceIn(0f, maxOf(0f, height - layout.height - 24 * unit))
        canvas.save()
        canvas.translate(70f * unit, top)
        if (box) {
            val widest = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
            val pad = 24 * unit
            val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(170, 0, 0, 0) }
            canvas.drawRoundRect((layout.width - widest) / 2 - pad, -pad / 2, (layout.width + widest) / 2 + pad,
                layout.height + pad / 2, pad, pad, shade)
        }
        // Dark outline first, so text stays readable on bright pictures.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = paint.textSize * 0.14f
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Color.BLACK
        paint.alpha = (255 * alpha).toInt()
        build(text.toString().let { plain -> SpannableString(plain).also { copy ->
            (text as? Spanned)?.getSpans(0, text.length, HiddenSpan::class.java)?.forEach {
                copy.setSpan(it, text.getSpanStart(it), text.getSpanEnd(it), 0)
            }
        } }).draw(canvas)
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (255 * alpha).toInt()
        layout.draw(canvas)
        canvas.restore()
    }
    // A red title shows its first word red on its own line, the rest white under it.
    val alarm = Color.argb((255 * appear).toInt(), 232, 62, 68)
    val shownTitle: CharSequence = if (!red || title.isBlank()) title else {
        val first = title.trim().substringBefore(' ')
        val rest = title.trim().substringAfter(' ', "")
        SpannableString(if (rest.isEmpty()) first else "$first\n$rest").apply {
            setSpan(ForegroundColorSpan(alarm), 0, first.length, 0)
        }
    }
    draw(shownTitle, 88f, if (yellow) gold else Color.WHITE, height * (0.19f + 0.03f * (1 - appear)), alpha = appear)
    val caption = SpannableString(words.joinToString(" "))
    if (word >= 0) {
        // The spoken word is gold and the words still to come are hidden, so nothing shifts.
        val start = words.take(word).sumOf { it.length + 1 }
        val end = start + words[word].length
        caption.setSpan(ForegroundColorSpan(gold), start, end, 0)
        if (end < caption.length) caption.setSpan(HiddenSpan(), end, caption.length, 0)
    }
    val size = floatArrayOf(42f, 52f, 66f)[project.textSize.coerceIn(0, 2)]
    val place = floatArrayOf(0.80f, 0.68f, 0.52f)[project.textPlace.coerceIn(0, 2)]
    draw(caption, size, Color.WHITE, height * place, project.textBox)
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
fun export(context: Context, project: Project, images: List<File>, soundtrack: File?, onDone: (String?, Uri?) -> Unit): Transformer {
    val output = File(context.cacheDir, "export.mp4").apply { delete() }
    val items = project.scenes.mapIndexed { index, scene ->
        val durationUs = scene.durationUs
        val video = scene.video.isNotEmpty()
        val media = if (video) MediaItem.Builder()
            .setUri(Uri.fromFile(File(scene.video)))
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(scene.videoStartMs)
                .setEndPositionMs(scene.videoStartMs + scene.videoMs)
                .build())
            .build()
        else MediaItem.Builder()
            .setUri(Uri.fromFile(images[index]))
            .setImageDurationMs((durationUs + 999) / 1000)
            .build()
        val effects = buildList<Effect> {
            if (video) {
                if (scene.speed != 100) add(SpeedChangeEffect(scene.speed / 100f))
                if (scene.flip || scene.turn != 0) add(ScaleAndRotateTransformation.Builder()
                    .setScale(if (scene.flip) -1f else 1f, 1f)
                    // Counted counterclockwise here.
                    .setRotationDegrees((360f - 90f * scene.turn) % 360f)
                    .build())
            }
            add(Presentation.createForWidthAndHeight(project.width, project.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
            if (video) {
                add(FrameDropEffect.createDefaultFrameDropEffect(FPS.toFloat()))
                // Picture scenes have the filter baked in; clips get it here.
                if (project.filter != 0 || scene.brightness != 0 || scene.contrast != 100 || scene.saturation != 100 || scene.warmth != 0) {
                    add(colorEffect(adjustMatrix(project.filter, scene.brightness, scene.contrast, scene.saturation, scene.warmth)))
                }
            }
            add(CameraMove(scene, index, durationUs, project.width.toFloat() / project.height))
            val overlays = mutableListOf<TextureOverlay>()
            if (scene.cartoon || scene.title.isNotBlank() || scene.text.isNotBlank()) {
                overlays.add(CaptionOverlay(scene, project))
            }
            if (index > 0 && scene.transition >= DISSOLVE) {
                overlays.add(Leaving({ lastFrame(project.scenes[index - 1], index - 1, project) }, scene.transition, project.transitionMs * 1000L))
            }
            if (project.effects == 1) overlays.add(Dust(project, project.scenes.take(index).sumOf { it.durationUs }))
            val startUs = project.scenes.take(index).sumOf { it.durationUs }
            val spans = project.texts.map { it.startMs to it.durationMs } + project.overlays.map { it.startMs to it.durationMs }
            if (spans.any { (from, length) -> from * 1000 < startUs + durationUs && (from + length) * 1000 > startUs }) {
                overlays.add(FreeTexts(project, startUs))
            }
            if (overlays.isNotEmpty()) add(OverlayEffect(ImmutableList.copyOf(overlays)))
            add(Fade(scene, project.scenes.getOrNull(index + 1), durationUs, project.transitionMs * 1000L))
        }
        val item = EditedMediaItem.Builder(media)
        // A clip's sound goes through the soundtrack, where its level is set.
        if (video) item.setRemoveAudio(true) else item.setDurationUs(durationUs).setFrameRate(FPS)
        item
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
    val composition = Composition.Builder(sequences)
    if (project.scenes.any { it.video.isNotEmpty() }) {
        composition.setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    }
    transformer.start(composition.build(), output.absolutePath)
    return transformer
}

@UnstableApi
private fun colorEffect(m: FloatArray): RgbMatrix {
    // OpenGL order: one column after another; the last column is the offset.
    val gl = floatArrayOf(m[0], m[4], m[8], 0f, m[1], m[5], m[9], 0f, m[2], m[6], m[10], 0f, m[3], m[7], m[11], 1f)
    return RgbMatrix { _, _ -> gl }
}

internal fun saveToGallery(context: Context, video: File, name: String): Uri {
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
