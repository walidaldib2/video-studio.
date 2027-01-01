package com.walid.videostudio

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@UnstableApi
@RunWith(AndroidJUnit4::class)
class UiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** If a test hangs, the log shows what the screen thread was busy with. */
    private var watch: Thread? = null

    @org.junit.Before fun watchTheScreenThread() {
        watch = Thread {
            try {
                Thread.sleep(90_000)
                repeat(3) {
                    val stack = android.os.Looper.getMainLooper().thread.stackTrace.joinToString("\n")
                    android.util.Log.e("TestRunner", "BUSY\n$stack")
                    Thread.sleep(700)
                }
            } catch (e: InterruptedException) {
                // The test finished in time.
            }
        }.also { it.start() }
    }

    @org.junit.After fun stopWatching() {
        watch?.interrupt()
    }

    private fun seed(): Store {
        val store = Store(context)
        val source = File(context.cacheDir, "ui.png")
        source.outputStream().use {
            Bitmap.createBitmap(300, 500, Bitmap.Config.ARGB_8888).apply { eraseColor(-65536) }
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val scenes = listOf("a", "b").map { Scene(it, store.importImage(Uri.fromFile(source)), "نص $it", 4) }
        store.save(listOf(Project("ui", "تجربة", scenes)))
        return store
    }

    private fun open() {
        ActivityScenario.launch(MainActivity::class.java)
        // Tap the title itself: the middle of the card can fall on its rename/delete buttons.
        compose.onNodeWithText("تجربة", useUnmergedTree = true).performClick()
        compose.onNodeWithText("+ صور").assertExists()
    }

    @Test fun splitsAndPreviews() {
        val store = seed()
        open()
        val list = compose.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("مشهد 1"))
        compose.onNodeWithText("مشهد 1").performClick()
        list.performScrollToNode(hasText("تقسيم"))
        compose.onNodeWithText("تقسيم").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(3, store.load().single().scenes.size)
        list.performScrollToNode(hasText("معاينة"))
        compose.onNodeWithText("معاينة").performClick()
        compose.onNodeWithText("إغلاق المعاينة").performClick()
        compose.onNodeWithText("تصدير الفيديو", substring = true).assertIsDisplayed()
    }

    @Test fun dragsSceneDown() {
        val store = seed()
        open()
        compose.onNode(hasScrollToNodeAction()).performScrollToIndex(1)
        compose.onNodeWithTag("drag-a", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("drag-a", useUnmergedTree = true).performTouchInput {
            down(center)
            advanceEventTime(1000)
            repeat(30) {
                moveBy(androidx.compose.ui.geometry.Offset(0f, height / 6f))
                advanceEventTime(32)
            }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("b", "a"), store.load().single().scenes.map { it.id })
    }

    @Test fun appliesTemplate() {
        val store = seed()
        open()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("قوالب"))
        compose.onNodeWithText("قوالب").performClick()
        compose.onNodeWithText("وثائقي").performScrollTo().performClick()
        compose.onNodeWithText("أيوه").performClick()
        compose.waitForIdle()
        val project = store.load().single()
        assertEquals(true, project.textBox)
        assertEquals(listOf(FADE, FADE), project.scenes.map { it.transition })
    }

    @Test fun addsEndCard() {
        val store = seed()
        open()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("الختام"))
        compose.onNodeWithText("الختام").performClick()
        compose.onNodeWithText("اسم صفحتك").performTextInput("صفحتي")
        compose.onNodeWithText("ضيف").performClick()
        compose.waitUntil(10_000) { store.load().single().scenes.size == 3 }
    }

    @Test fun addsAndStretchesTextOnTimeline() {
        val store = seed()
        open()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("الخط الزمني"))
        compose.onNodeWithText("الخط الزمني").performClick()
        compose.onNodeWithText("+ نص").performScrollTo().performClick()
        compose.waitForIdle()
        val before = store.load().single().texts.single()
        compose.onNodeWithTag("end-text-${before.id}", useUnmergedTree = true).performTouchInput {
            swipeRight(startX = centerX, endX = centerX + 120f, durationMillis = 400)
        }
        compose.waitForIdle()
        val after = store.load().single().texts.single()
        org.junit.Assert.assertTrue("${before.durationMs} -> ${after.durationMs}", after.durationMs > before.durationMs + 300)
        compose.onNodeWithText("رجوع").performClick()
        compose.onNodeWithText("+ صور").assertExists()
    }

    private fun openTimeline() {
        open()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("الخط الزمني"))
        compose.onNodeWithText("الخط الزمني").performClick()
    }

    @Test fun dragsSceneOnTimeline() {
        val store = seed()
        openTimeline()
        compose.onNodeWithTag("scene-a", useUnmergedTree = true).performTouchInput {
            down(center)
            advanceEventTime(1000)
            repeat(10) {
                moveBy(androidx.compose.ui.geometry.Offset(width / 10f, 0f))
                advanceEventTime(32)
            }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("b", "a"), store.load().single().scenes.map { it.id })
    }

    @Test fun recordsOnTimeline() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        val store = seed()
        openTimeline()
        compose.onNodeWithText("سجل عند الخط").performScrollTo().performClick()
        Thread.sleep(1500)
        compose.onNodeWithText("إيقاف التسجيل").performScrollTo().performClick()
        compose.waitUntil(10_000) { store.load().single().clips.size == 1 }
    }

    @Test fun undoesAndRedoesOnTimeline() {
        val store = seed()
        openTimeline()
        compose.onNodeWithText("+ نص").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("تراجع").performClick()
        compose.waitForIdle()
        assertEquals(0, store.load().single().texts.size)
        compose.onNodeWithContentDescription("إعادة").performClick()
        compose.waitForIdle()
        assertEquals(1, store.load().single().texts.size)
    }

    @Test fun copiesProjectFromMenu() {
        val store = seed()
        ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithTag("menu-ui").performClick()
        compose.onNodeWithText("نسخ المشروع").performClick()
        compose.waitForIdle()
        assertEquals(2, store.load().size)
    }

    /** The export must finish while the app is not on screen. */
    @Test fun exportsInTheBackground() {
        seed()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithText("تجربة", useUnmergedTree = true).performClick()
        compose.onNodeWithText("تصدير الفيديو", substring = true).performClick()
        compose.waitForIdle()
        org.junit.Assert.assertTrue(ExportJob.state.running)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME").close()
        val deadline = System.currentTimeMillis() + 180_000
        var state = ExportJob.state
        while (state.running && System.currentTimeMillis() < deadline) {
            Thread.sleep(500)
            instrumentation.runOnMainSync { state = ExportJob.state }
        }
        org.junit.Assert.assertNotNull("${state.running} ${state.progress} ${state.message}", state.saved)
    }

    @Test fun cancelsExport() {
        val store = seed()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java)
        val long = store.load().single().let { p -> p.copy(scenes = p.scenes.map { it.copy(seconds = 30) }) }
        instrumentation.runOnMainSync { ExportJob.start(context, long) }
        Thread.sleep(1500)
        instrumentation.runOnMainSync { ExportJob.cancel(context) }
        compose.waitUntil(10_000) { !ExportJob.state.running }
        org.junit.Assert.assertNull(ExportJob.state.saved)
        assertEquals("التصدير اتلغى", ExportJob.state.message)
    }

    @Test fun drawsSoundWaveOnTimeline() {
        val store = seed()
        val wav = java.io.File(context.filesDir, "wave.wav")
        writeWav(wav, ShortArray(SAMPLE_RATE * 2) { n -> (9000 * kotlin.math.sin(n / 2 * 0.06)).toInt().toShort() })
        store.save(store.load().map { it.copy(clips = listOf(Clip("w", wav.absolutePath, 0, 1000, 1000))) })
        openTimeline()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("wave-w", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun changesAllScenesTogether() {
        val store = seed()
        openTimeline()
        compose.onNodeWithText("تحديد كذا مشهد").performScrollTo().performClick()
        compose.onNodeWithText("الكل").performScrollTo().performClick()
        compose.onNodeWithText("دايرة").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(CIRCLE, CIRCLE), store.load().single().scenes.map { it.transition })
    }

    @Test fun scriptInEmptyProjectDrawsTheVideo() {
        val store = Store(context)
        store.save(listOf(Project("e", "فاضي")))
        ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithText("فاضي", useUnmergedTree = true).performClick()
        compose.onNodeWithText("سكريبت").performClick()
        compose.onNodeWithText("الصق السكريبت هنا").performTextInput("كلم المدير.")
        compose.onNodeWithText("اعمل الفيديو").performClick()
        compose.waitUntil(15_000) { store.load().single().scenes.isNotEmpty() }
        assertEquals(true, store.load().single().scenes.single().cartoon)
    }

    @Test fun pictureVideoNeedsPictures() {
        seed()
        ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithText("اعمل فيديو").performClick()
        compose.onNodeWithText("2. اختار الصور بالترتيب").assertExists()
        compose.onNodeWithText("اعمل الفيديو").assertIsNotEnabled()
    }

    @Test fun makesBossAndLeaderVideo() {
        val store = seed()
        ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithText("أنواع تانية").performClick()
        compose.onNodeWithText("مدير ولا قائد").performClick()
        compose.onNodeWithText("اعمل الفيديو").performClick()
        compose.waitUntil(20_000) { store.load().size == 2 }
        assertEquals(RACE_PARTS.size, store.load().last().scenes.size)
    }

    @Test fun makesDrawnVideoFromScript() {
        val store = seed()
        ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithText("فيديو رسم متحرك من سكريبت").performClick()
        compose.onNodeWithText("الصق السكريبت هنا").performTextInput("مرتبك قليل؟ كلم المدير.")
        compose.onNodeWithText("اعمل الفيديو").performClick()
        compose.waitUntil(15_000) { store.load().size == 2 }
        val made = store.load().last()
        assertEquals(2, made.scenes.size)
        assertEquals(true, made.scenes.all { it.cartoon })
        // The new video opens already playing.
        compose.onNodeWithText("إغلاق المعاينة").performClick()
        compose.onNodeWithText("+ صور").assertExists()
    }

    @Test fun makesAnimatedStoryAndShowsItsControls() {
        val store = seed()
        ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithText("قصة متحركة").performClick()
        compose.onNodeWithText("حط المثال الجاهز").performClick()
        compose.onNodeWithText("اعمل القصة").performClick()
        compose.waitUntil(15_000) { store.load().size == 2 }
        val made = store.load().last()
        assertEquals(6, made.scenes.size)
        assertEquals(true, made.scenes.all { it.icon == STORY })
        compose.onNodeWithText("إغلاق المعاينة").performClick()
        compose.onNodeWithText("+ صور").assertExists()
    }
}
