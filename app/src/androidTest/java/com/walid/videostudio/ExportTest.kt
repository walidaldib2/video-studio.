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
            export(context, project, soundtrack) { message, _ -> error = message; latch.countDown() }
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
            export(context, project, null) { message, _ -> error = message; latch.countDown() }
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
}
