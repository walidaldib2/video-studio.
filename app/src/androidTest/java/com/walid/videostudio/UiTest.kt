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
        compose.onNodeWithText("تجربة —", substring = true, useUnmergedTree = true).performClick()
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
        list.performScrollToNode(hasText("▶ معاينة"))
        compose.onNodeWithText("▶ معاينة").performClick()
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
        val shell = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("logcat -d -s VSDRAG")
        val log = android.os.ParcelFileDescriptor.AutoCloseInputStream(shell).bufferedReader().readText()
        assertEquals(log.lines().filter { "VSDRAG" in it }.joinToString(" | ") { it.substringAfter("VSDRAG  : ").substringBefore(" items=") }, listOf("b", "a"), store.load().single().scenes.map { it.id })
    }
}
