package com.walid.videostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ExportTest {
    @Test fun exportsPlayableVideo() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scenes = listOf(Color.RED, Color.BLUE).mapIndexed { i, color ->
            val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(color)
                drawCircle(360f, 640f, 200f, Paint().apply { this.color = Color.YELLOW })
            }
            val file = File(context.filesDir, "test$i.jpg")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val voice = File(context.filesDir, "voice$i.wav")
            writeWav(voice, ShortArray(SAMPLE_RATE * 2 * 2) { n -> (8000 * kotlin.math.sin(n / 2 * 0.06)).toInt().toShort() })
            Scene("$i", file.absolutePath, "ترجمة عربي للتجربة", 2, "عنوان كبير", voice.absolutePath, 2000)
        }
        val project = Project("t", "ci-test", scenes, scenes[0].audio)
        val soundtrack = buildSoundtrack(context, project)
        val latch = CountDownLatch(1)
        var error: String? = null
        instrumentation.runOnMainSync {
            export(context, project, prepareImages(context, project), soundtrack) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)

        val meta = MediaMetadataRetriever()
        meta.setDataSource(File(context.cacheDir, "export.mp4").absolutePath)
        val duration = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("duration $duration", duration in 3500..4500)
        // No black screen: the corner of each scene must keep its colour.
        fun corner(timeUs: Long) = meta.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)!!.getPixel(20, 20)
        val first = corner(1_000_000)
        val second = corner(3_000_000)
        // Cross-dissolve: halfway through it both scenes are visible.
        val mixed = corner(2_200_000)
        assertTrue("mixed ${Integer.toHexString(mixed)}", Color.red(mixed) > 50 && Color.blue(mixed) > 50)
        assertTrue("first $first", Color.red(first) > 180 && Color.blue(first) < 80)
        assertTrue("second $second", Color.blue(second) > 180 && Color.red(second) < 80)
        // The subtitle band must contain bright text pixels.
        val frame = meta.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val white = (frame.height * 74 / 100 until frame.height * 86 / 100).sumOf { y ->
            (0 until frame.width step 2).count { x ->
                val c = frame.getPixel(x, y)
                Color.red(c) > 200 && Color.green(c) > 200 && Color.blue(c) > 200
            }
        }
        assertTrue("subtitle pixels $white", white > 50)
        meta.release()

        // The exported file must carry audible sound.
        val sound = decode(File(context.cacheDir, "export.mp4").absolutePath, SAMPLE_RATE * 2 * 4)
        assertTrue("audio length ${sound.size}", sound.size > SAMPLE_RATE * 2 * 3)
        val loudest = sound.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("loudest $loudest", loudest > 3000)
    }

    @Test fun exportsSquare720WithFilterAndWordCaptions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File(context.filesDir, "square.jpg")
        val bitmap = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val scenes = listOf(SLIDE, FADE, CUT).mapIndexed { i, t ->
            Scene("$i", file.absolutePath, "كلمة ورا كلمة", 1, transition = t)
        }
        val project = Project("s", "ci-square", scenes, aspect = 2, hd = false, filter = 3, wordByWord = true)
        val latch = CountDownLatch(1)
        var error: String? = null
        instrumentation.runOnMainSync {
            export(context, project, prepareImages(context, project), null) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        val meta = MediaMetadataRetriever()
        meta.setDataSource(File(context.cacheDir, "export.mp4").absolutePath)
        val frame = meta.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        assertTrue("size ${frame.width}x${frame.height}", frame.width == frame.height && frame.width <= 720)
        val corner = frame.getPixel(20, 20)
        assertTrue("grey ${Integer.toHexString(corner)}", kotlin.math.abs(Color.red(corner) - Color.blue(corner)) < 30)
        meta.release()
    }

    /** Scenes with odd voice lengths must not push later voices away from their pictures. */
    @Test fun voiceStaysInStepWithPictures() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scenes = (0 until 8).map { i ->
            val image = File(context.filesDir, "sync$i.jpg")
            val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(if (i == 7) Color.GREEN else Color.RED)
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val voice = File(context.filesDir, "sync$i.wav")
            // Silence everywhere except the last scene.
            val loud = if (i == 7) 9000 else 0
            writeWav(voice, ShortArray(SAMPLE_RATE * 2 * 1010 / 1000) { n -> (loud * kotlin.math.sin(n / 2 * 0.06)).toInt().toShort() })
            Scene("$i", image.absolutePath, audio = voice.absolutePath, audioMs = 1010, transition = CUT)
        }
        val project = Project("y", "ci-sync", scenes, hd = false, filter = 1)
        val images = prepareImages(context, project)
        val sound = buildSoundtrack(context, project)
        val latch = CountDownLatch(1)
        var error: String? = null
        instrumentation.runOnMainSync {
            export(context, project, images, sound) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        val expectedMs = scenes.take(7).sumOf { it.durationUs } / 1000
        val output = File(context.cacheDir, "export.mp4").absolutePath
        val samples = decode(output, SAMPLE_RATE * 2 * 12)
        val onsetMs = samples.indexOfFirst { kotlin.math.abs(it.toInt()) > 3000 } / 2 * 1000L / SAMPLE_RATE
        assertTrue("voice at $onsetMs, expected $expectedMs", kotlin.math.abs(onsetMs - expectedMs) < 120)
        val meta = MediaMetadataRetriever()
        meta.setDataSource(output)
        fun at(ms: Long) = meta.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!.getPixel(20, 20)
        assertTrue("before", Color.red(at(expectedMs - 100)) > 150)
        assertTrue("after", Color.green(at(expectedMs + 100)) > 150)
        meta.release()
    }

    /** The subtitle really moves, grows and gets its box. */
    @Test fun captionStyleChangesTheDrawnText() {
        val scene = Scene("a", "", "ترجمة للتجربة", 2)
        fun rows(p: Project): Pair<Int, Int> {
            val layer = Captions(scene, p).at(0.5f)
            var painted = 0
            var sum = 0L
            for (y in 0 until layer.height step 4) for (x in 0 until layer.width step 4) {
                if (Color.alpha(layer.getPixel(x, y)) > 100) { painted++; sum += y }
            }
            assertTrue("nothing drawn", painted > 0)
            return painted to (sum / painted * 100 / layer.height).toInt()
        }
        val base = Project("p", "n", listOf(scene))
        val normal = rows(base)
        assertTrue("bottom ${normal.second}", normal.second in 74..86)
        val middle = rows(base.copy(textPlace = 2))
        assertTrue("middle ${middle.second}", middle.second in 46..58)
        assertTrue("large", rows(base.copy(textSize = 2)).first > normal.first)
        assertTrue("box", rows(base.copy(textBox = true)).first > normal.first * 2)
    }

    /** The cinematic look must reach the exported file and keep moving. */
    @Test fun exportsCinematicLook() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File(context.filesDir, "look.jpg")
        val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(0, 0, 200)) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val project = Project("l", "ci-look", listOf(Scene("1", file.absolutePath, "", 2, "عنوان")), hd = false, effects = 1)
        val latch = CountDownLatch(1)
        var error: String? = null
        instrumentation.runOnMainSync {
            export(context, project, prepareImages(context, project), null) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        val meta = MediaMetadataRetriever()
        meta.setDataSource(File(context.cacheDir, "export.mp4").absolutePath)
        fun frame(ms: Long) = meta.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val early = frame(500)
        val late = frame(1500)
        // Dark edges, bright centre, and they cover the whole picture.
        val corner = Color.blue(early.getPixel(4, early.height - 5))
        val centre = Color.blue(early.getPixel(early.width / 2, early.height / 2))
        assertTrue("corner $corner centre $centre", centre > 150 && corner < centre - 70)
        val right = Color.blue(early.getPixel(early.width - 5, early.height - 5))
        assertTrue("right corner $right", right < centre - 70)
        var changed = 0
        for (y in early.height / 3 until early.height step 3) for (x in 0 until early.width step 3) {
            if (kotlin.math.abs(Color.red(early.getPixel(x, y)) - Color.red(late.getPixel(x, y))) > 40) changed++
        }
        assertTrue("moving dust $changed", changed > 20)
        meta.release()
    }

    /** A timeline text and a timeline sound appear only during their own time, across a scene cut. */
    @Test fun exportsTimelineTextAndSound() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File(context.filesDir, "tl.jpg")
        val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(0, 0, 200)) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val tone = File(context.filesDir, "tl.wav")
        writeWav(tone, ShortArray(SAMPLE_RATE * 2 * 3) { n -> (9000 * kotlin.math.sin(n / 2 * 0.06)).toInt().toShort() })
        val project = Project("tl", "ci-timeline",
            listOf("1", "2").map { Scene(it, file.absolutePath, "", 2, transition = CUT, move = 4) }, hd = false,
            texts = listOf(TextItem("t", "نص حر", 1500, 1500, y = 0.5f, size = 3, anim = 0)),
            clips = listOf(Clip("c", tone.absolutePath, 2000, 1000, 3000)))
        val latch = CountDownLatch(1)
        var error: String? = null
        val soundtrack = buildSoundtrack(context, project)
        instrumentation.runOnMainSync {
            export(context, project, prepareImages(context, project), soundtrack) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        val meta = MediaMetadataRetriever()
        meta.setDataSource(File(context.cacheDir, "export.mp4").absolutePath)
        fun white(ms: Long): Int {
            val f = meta.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            var count = 0
            for (y in f.height * 4 / 10 until f.height * 6 / 10 step 2) for (x in 0 until f.width step 2) {
                if (Color.red(f.getPixel(x, y)) > 200 && Color.green(f.getPixel(x, y)) > 200) count++
            }
            return count
        }
        assertTrue("before ${white(700)}", white(700) < 10)
        assertTrue("first scene ${white(1800)}", white(1800) > 50)
        assertTrue("second scene ${white(2600)}", white(2600) > 50)
        assertTrue("after ${white(3500)}", white(3500) < 10)
        meta.release()
        val sound = decode(File(context.cacheDir, "export.mp4").absolutePath, SAMPLE_RATE * 2 * 5)
        fun peak(fromMs: Int, toMs: Int) =
            (fromMs * SAMPLE_RATE / 500 until minOf(sound.size, toMs * SAMPLE_RATE / 500)).maxOf { kotlin.math.abs(sound[it].toInt()) }
        assertTrue("silent before ${peak(200, 1700)}", peak(200, 1700) < 500)
        assertTrue("clip ${peak(2200, 2800)}", peak(2200, 2800) > 5000)
        assertTrue("silent after ${peak(3300, 3800)}", peak(3300, 3800) < 500)
    }

    private fun quarters(context: android.content.Context, name: String, colors: List<Int>): String {
        val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        colors.forEachIndexed { i, c ->
            val x = (i % 2) * 360f
            val y = (i / 2) * 640f
            canvas.drawRect(x, y, x + 360f, y + 640f, Paint().apply { color = c })
        }
        val file = File(context.filesDir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return file.absolutePath
    }

    private fun exportNow(context: android.content.Context, project: Project): MediaMetadataRetriever {
        val latch = CountDownLatch(1)
        var error: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            export(context, project, prepareImages(context, project), null) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        return MediaMetadataRetriever().apply { setDataSource(File(context.cacheDir, "export.mp4").absolutePath) }
    }

    /** Share of sampled points whose colours differ clearly. */
    private fun difference(a: Bitmap, b: Bitmap): Float {
        var different = 0
        var all = 0
        for (y in 2 until a.height step 16) for (x in 2 until a.width step 16) {
            val p = a.getPixel(x, y)
            val q = b.getPixel(x * b.width / a.width, y * b.height / a.height)
            all++
            if (kotlin.math.abs(Color.red(p) - Color.red(q)) + kotlin.math.abs(Color.green(p) - Color.green(q)) +
                kotlin.math.abs(Color.blue(p) - Color.blue(q)) > 150) different++
        }
        return different.toFloat() / all
    }

    /** A turned, zoomed and moved picture must look in the file the way the screen drawing shows it. */
    @Test fun turnedPictureMatchesPreview() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = quarters(context, "q.jpg", listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE))
        val scene = Scene("1", image, "", 1, keys = listOf(Key(0f, zoom = 1.5f, x = 0.8f, y = -0.6f, rot = 20f)))
        val project = Project("r", "ci-turn", listOf(scene), hd = false)
        val expected = lastFrame(scene, 0, project)
        val meta = exportNow(context, project)
        val got = meta.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val wrong = difference(expected, got)
        assertTrue("different $wrong", wrong < 0.03f)
        meta.release()
    }

    /** Every new transition is, halfway through, the same picture the preview draws. */
    @Test fun transitionsMatchPreview() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val old = quarters(context, "o.jpg", listOf(Color.RED, Color.RED, Color.GREEN, Color.RED))
        val new = quarters(context, "n.jpg", listOf(Color.BLUE, Color.BLUE, Color.BLUE, Color.WHITE))
        val kinds = listOf(SLIDE_UP, WIPE, CIRCLE, ZOOM, SPIN)
        // Each pair is: the old picture, then the new one entering with a transition.
        val scenes = kinds.flatMapIndexed { i, kind ->
            listOf(Scene("o$i", old, "", 1, move = 4, transition = CUT), Scene("n$i", new, "", 1, move = 4, transition = kind))
        }
        val project = Project("x", "ci-transitions", scenes, hd = false)
        val meta = exportNow(context, project)
        kinds.forEachIndexed { i, kind ->
            val expected = sceneBitmap(scenes[i * 2 + 1], project)
            // Frame 6 of 30 in the new scene: 0.2 s into a 0.4 s transition.
            drawLeaving(Canvas(expected), lastFrame(scenes[i * 2], i * 2, project), kind, ease(0.5f))
            val got = meta.getFrameAtTime((i * 2 + 1) * 1_000_000L + 200_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            val wrong = difference(expected, got)
            assertTrue("transition $kind different $wrong", wrong < 0.06f)
        }
        meta.release()
    }

    /** Choosing Naskh must really change how the Arabic is drawn. */
    @Test fun naskhLooksDifferent() {
        val scene = Scene("a", "", "ترجمة عربي للتجربة", 2)
        val project = Project("p", "n", listOf(scene))
        val plain = Captions(scene, project).at(1f)
        val naskh = Captions(scene, project.copy(font = 1)).at(1f)
        assertTrue("same drawing", !plain.sameAs(naskh))
    }

    /** A real video file, trimmed, after a picture scene: right part, right colours, right sound, saved and reloaded. */
    @Test fun importsTrimsAndExportsVideo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun picture(name: String, color: Int): String {
            val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            val file = File(context.filesDir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            return file.absolutePath
        }
        // First make the input video: two seconds red, then two seconds blue, with a tone.
        val tone = File(context.filesDir, "v.wav")
        writeWav(tone, ShortArray(SAMPLE_RATE * 2 * 4) { n -> (9000 * kotlin.math.sin(n / 2 * 0.06)).toInt().toShort() })
        val source = Project("in", "ci-source", listOf(
            Scene("1", picture("r.jpg", Color.RED), "", 2, move = 4, transition = CUT),
            Scene("2", picture("b.jpg", Color.BLUE), "", 2, move = 4, transition = CUT)),
            hd = false, clips = listOf(Clip("c", tone.absolutePath, 0, 4000, 4000)))
        exportWithSound(context, source)
        val input = File(context.filesDir, "input.mp4")
        File(context.cacheDir, "export.mp4").copyTo(input, overwrite = true)

        val store = Store(context)
        val imported = store.importVideo(android.net.Uri.fromFile(input))
        assertTrue("source ${imported.videoSourceMs}", imported.videoSourceMs in 3700..4300)
        val clip = imported.copy(videoStartMs = 2200, videoMs = 1500, transition = CUT)
        val project = Project("out", "ci-video", listOf(
            Scene("g", picture("g.jpg", Color.GREEN), "", 1, move = 4), clip), hd = false)
        store.save(listOf(project))
        val loaded = store.load().single()
        assertTrue("saved", loaded == project)

        val meta = exportWithSound(context, loaded)
        val duration = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("duration $duration", duration in 2300..2700)
        fun pixel(ms: Long) = meta.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!.getPixel(300, 600)
        val first = pixel(500)
        val later = pixel(1600)
        assertTrue("picture ${Integer.toHexString(first)}", Color.green(first) > 180 && Color.blue(first) < 90)
        assertTrue("clip ${Integer.toHexString(later)}", Color.blue(later) > 180 && Color.red(later) < 90)
        meta.release()
        val sound = decode(File(context.cacheDir, "export.mp4").absolutePath, SAMPLE_RATE * 2 * 4)
        fun peak(fromMs: Int, toMs: Int) =
            (fromMs * SAMPLE_RATE / 500 until minOf(sound.size, toMs * SAMPLE_RATE / 500)).maxOf { kotlin.math.abs(sound[it].toInt()) }
        assertTrue("silent picture ${peak(200, 800)}", peak(200, 800) < 500)
        assertTrue("clip sound ${peak(1300, 2200)}", peak(1300, 2200) > 4000)
        assertNull(buildSoundtrack(context, loaded.copy(scenes = loaded.scenes.map { it.copy(videoVolume = 0) })))

        // A filter on a clip must look like the preview's filter.
        val grey = loaded.copy(scenes = listOf(clip), filter = 3)
        val filtered = exportWithSound(context, grey)
        val got = filtered.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!.getPixel(300, 600)
        val expected = VideoFrames(clip.video).use { frameBitmap(it.at(clip.videoStartMs + 500), grey, clip).getPixel(300, 600) }
        assertTrue("filter ${Integer.toHexString(got)} ${Integer.toHexString(expected)}",
            kotlin.math.abs(Color.red(got) - Color.red(expected)) < 25 && kotlin.math.abs(Color.blue(got) - Color.blue(expected)) < 25)
        filtered.release()
    }

    private fun exportWithSound(context: android.content.Context, project: Project): MediaMetadataRetriever {
        val latch = CountDownLatch(1)
        var error: String? = null
        val soundtrack = buildSoundtrack(context, project)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            export(context, project, prepareImages(context, project), soundtrack) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        return MediaMetadataRetriever().apply { setDataSource(File(context.cacheDir, "export.mp4").absolutePath) }
    }

    /** A flipped, turned, recoloured, double-speed clip: the file must match what the screen draws, and keep time. */
    @Test fun exportsAdjustedFastClip() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = quarters(context, "a.jpg", listOf(Color.rgb(160, 60, 60), Color.rgb(60, 160, 60),
            Color.rgb(60, 60, 160), Color.rgb(170, 170, 170)))
        val tone = File(context.filesDir, "a.wav")
        writeWav(tone, ShortArray(SAMPLE_RATE * 2 * 4) { n -> (9000 * kotlin.math.sin(n / 2 * 0.06)).toInt().toShort() })
        exportWithSound(context, Project("in", "ci-adjust-source", listOf(Scene("1", image, "", 4, move = 4)), hd = false,
            clips = listOf(Clip("c", tone.absolutePath, 0, 4000, 4000))))
        val input = File(context.filesDir, "adjust.mp4")
        File(context.cacheDir, "export.mp4").copyTo(input, overwrite = true)
        val clip = Store(context).importVideo(android.net.Uri.fromFile(input))
            .copy(speed = 200, flip = true, turn = 1, brightness = 10, contrast = 120, saturation = 60, transition = CUT)
        // A picture after the clip shows whether the clip really took only half its time.
        val after = Scene("after", quarters(context, "w.jpg", List(4) { Color.WHITE }), "", 1, move = 4, transition = CUT)
        val project = Project("out", "ci-adjust", listOf(clip, after), hd = false)
        val expected = VideoFrames(clip.video).use { frameBitmap(it.at(1000), project, clip) }
        val meta = exportWithSound(context, project)
        val duration = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("duration $duration", duration in 2700..3300)
        val got = meta.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val wrong = difference(expected, got)
        val a = expected.getPixel(100, 300)
        val b = got.getPixel(100, 300)
        assertTrue("different $wrong ${Integer.toHexString(a)} ${Integer.toHexString(b)}", wrong < 0.03f)
        assertTrue("colour ${Integer.toHexString(a)} ${Integer.toHexString(b)}", kotlin.math.abs(Color.red(a) - Color.red(b)) +
            kotlin.math.abs(Color.green(a) - Color.green(b)) + kotlin.math.abs(Color.blue(a) - Color.blue(b)) < 60)
        val next = meta.getFrameAtTime(2_500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!.getPixel(100, 300)
        assertTrue("next scene ${Integer.toHexString(next)}", Color.red(next) > 220 && Color.blue(next) > 220)
        meta.release()
    }

    @Test fun backupRestoresEverything() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = Store(context)
        // Files enter the app the way a person adds them, so they sit in the app's media folders.
        val picture = store.importImage(android.net.Uri.fromFile(File(quarters(context, "bk.jpg", List(4) { Color.RED }))))
        val wav = File(context.filesDir, "bk.wav")
        writeWav(wav, ShortArray(2000) { 100 })
        val tone = File(store.importAudio(android.net.Uri.fromFile(wav)).first)
        val project = Project("bk", "نسخة", listOf(Scene("1", picture, "كلام", 2, keys = listOf(Key(0f, 2f)))),
            music = tone.absolutePath, texts = listOf(TextItem("t", "عنوان", 0)),
            clips = listOf(Clip("c", tone.absolutePath, 0, 500, 500)))
        val zip = File(context.cacheDir, "backup.zip")
        store.backup(project, android.net.Uri.fromFile(zip))
        val pictureBytes = File(picture).readBytes()
        File(picture).delete()
        tone.delete()
        val restored = store.restore(android.net.Uri.fromFile(zip))
        assertTrue("new id", restored.id != project.id)
        assertTrue("picture", File(restored.scenes[0].image).readBytes().contentEquals(pictureBytes))
        assertTrue("sound", File(restored.music).length() == 4044L && restored.clips[0].path == restored.music)
        assertTrue("data", restored.scenes[0].keys == project.scenes[0].keys && restored.texts == project.texts)
    }

    /** A logo over the video keeps its transparent parts, shows only in its time, and survives saving. */
    @Test fun exportsOverlayPicture() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = Store(context)
        val logo = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(logo).drawCircle(100f, 100f, 90f, Paint().apply { color = Color.RED })
        val png = File(context.filesDir, "logo.png")
        png.outputStream().use { logo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val sticker = store.importSticker(android.net.Uri.fromFile(png))
        val scene = Scene("1", quarters(context, "ov.jpg", List(4) { Color.BLUE }), "", 3, move = 4)
        val project = Project("o", "ci-overlay", listOf(scene), hd = false,
            overlays = listOf(Overlay("l", sticker, 1000, 1000, x = 0.5f, y = 0.5f, width = 0.5f, anim = 0)))
        store.save(listOf(project))
        assertTrue("saved", store.load().single() == project)
        val meta = exportWithSound(context, project)
        fun frame(ms: Long) = meta.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val shown = frame(1500)
        val centre = shown.getPixel(360, 640)
        // Inside the logo's square but outside its circle: the video shows through.
        val corner = shown.getPixel(360 - 165, 640 - 165)
        assertTrue("logo ${Integer.toHexString(centre)}", Color.red(centre) > 200 && Color.blue(centre) < 80)
        assertTrue("clear ${Integer.toHexString(corner)}", Color.blue(corner) > 200 && Color.red(corner) < 80)
        for (ms in listOf(500L, 2500L)) assertTrue("gone at $ms", Color.red(frame(ms).getPixel(360, 640)) < 80)
        meta.release()
    }

    /** A drawn video: gold drawing, white stick people and talk that moves word by word. */
    @Test fun exportsDrawnScenes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val parsed = parseCartoon("مشهد 1\nالتعليق: الترقية مش بتيجي لوحدها خالص\nاللافتة: ترقية\nالرسمة: سهم طالع\nالشخصيات: 2")
        val empty = Project("c", "ci-cartoon", effects = 1, brand = "سهرة", hd = false)
        var n = 0
        val project = empty.copy(scenes = cartoonScenes(parsed, Store(context).newStage(empty.width, empty.height), "سهرة") { "${n++}" })
        val meta = exportNow(context, project)
        fun frame(us: Long) = meta.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!
        fun count(b: Bitmap, from: Int, to: Int, match: (Int) -> Boolean) =
            (b.height * from / 100 until b.height * to / 100 step 2).sumOf { y -> (0 until b.width step 2).count { match(b.getPixel(it, y)) } }
        val gold = { c: Int -> Color.red(c) > 170 && Color.green(c) > 130 && Color.blue(c) < 140 }
        val white = { c: Int -> Color.red(c) > 190 && Color.green(c) > 190 && Color.blue(c) > 190 }
        val early = frame(150_000)
        val later = frame(1_800_000)
        assertTrue("drawing grows ${count(early, 36, 49, gold)} ${count(later, 36, 49, gold)}",
            count(later, 36, 49, gold) > count(early, 36, 49, gold) + 60)
        assertTrue("people ${count(later, 48, 61, white)}", count(later, 48, 61, white) > 100)
        assertTrue("talk", count(later, 66, 80, white) > 30)
        assertTrue("frames move", difference(early, later) > 0.005f)
        // The closing card has its gold name.
        val end = frame(project.totalMs * 1000 - 500_000)
        assertTrue("end card ${count(end, 25, 35, gold)}", count(end, 25, 35, gold) > 100)
        meta.release()
        // For looking at: the same frames are kept with the test files.
        File(context.filesDir, "cartoon.png").outputStream().use { later.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** With or without an Arabic voice on the device, asking for speech must come back and never crash. */
    @Test fun speechComesBack() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val made = kotlinx.coroutines.runBlocking {
            speakArabic(context, mapOf("1" to "مرحبا")) { File(context.filesDir, "spoken.wav") }
        }
        android.util.Log.i("TestRunner", "speech: $made")
        made?.values?.forEach { assertTrue(it.second > 0) }
    }

    /** A red title paints red pixels near the top. */
    @Test fun drawsARedTitle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = quarters(context, "r.jpg", listOf(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK))
        val scene = Scene("1", image, title = "أوعى تفصل الكهرباء", red = true, move = 4)
        val frame = lastFrame(scene, 0, Project("r", "ci-red", listOf(scene), hd = false))
        val red = (0 until frame.height * 35 / 100 step 2).sumOf { y ->
            (0 until frame.width step 2).count { x ->
                val c = frame.getPixel(x, y)
                Color.red(c) > 180 && Color.green(c) < 110
            }
        }
        assertTrue("red $red", red > 50)
    }

    /** The boss and leader story: a red person upstairs, white people downstairs, all moving. */
    @Test fun exportsBossAndLeader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val empty = Project("race", "ci-race", hd = false)
        var n = 0
        val all = raceScenes(Store(context).newCurtain(empty.width, empty.height), "كن قائداً", "المدير", "القائد", "") { "${n++}" }
        // Every part draws from start to end without failing.
        all.indices.forEach { lastFrame(all[it], it, empty.copy(scenes = all)).recycle() }
        val meta = exportNow(context, empty.copy(scenes = listOf(all[1])))
        fun frame(us: Long) = meta.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!
        fun count(b: Bitmap, from: Int, to: Int, match: (Int) -> Boolean) =
            (b.height * from / 100 until b.height * to / 100 step 2).sumOf { y -> (0 until b.width step 2).count { match(b.getPixel(it, y)) } }
        val early = frame(1_000_000)
        val later = frame(4_000_000)
        assertTrue("boss", count(early, 27, 39) { Color.red(it) > 170 && Color.green(it) < 100 } > 30)
        assertTrue("team", count(early, 55, 68) { Color.red(it) > 190 && Color.green(it) > 190 } > 20)
        assertTrue("moves", difference(early, later) > 0.005f)
        meta.release()
    }

    /** The ready-made animated story, exported like the app does; the video lands in Movies/VideoStudio. */
    @Test fun exportsDemoStory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = Store(context)
        val empty = Project("story", "demo-story", brand = "مدير بالعربي", hd = false)
        var n = 0
        val scenes = storyScenes(parseStory(DEMO_STORY), store.newStage(empty.width, empty.height)) { "${n++}" }
        val project = empty.copy(scenes = scenes, music = store.newTune().first, musicVolume = 60)
        val soundtrack = buildSoundtrack(context, project)
        val latch = CountDownLatch(1)
        var error: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            export(context, project, prepareImages(context, project), soundtrack) { message, _ -> error = message; latch.countDown() }
        }
        assertTrue("export timed out", latch.await(5, TimeUnit.MINUTES))
        assertNull(error)
        val meta = MediaMetadataRetriever().apply { setDataSource(File(context.cacheDir, "export.mp4").absolutePath) }
        fun frame(us: Long) = meta.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val length = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("duration $length", length in 29_000..31_000)
        assertTrue("moves", difference(frame(1_000_000), frame(4_000_000)) > 0.01f)
        assertTrue("new scene", difference(frame(4_000_000), frame(18_000_000)) > 0.1f)
        meta.release()
        saveToGallery(context, File(context.cacheDir, "export.mp4"), "demo-story")
    }

    @Test fun drawsEveryReadyStory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val empty = Project("s2", "ci-stories", hd = false)
        var n = 0
        for (story in listOf(OFFICE_STORY, MEETING_STORY)) {
            val scenes = storyScenes(parseStory(story), Store(context).newStage(empty.width, empty.height)) { "${n++}" }
            scenes.indices.forEach { lastFrame(scenes[it], it, empty.copy(scenes = scenes)).recycle() }
        }
    }
}
