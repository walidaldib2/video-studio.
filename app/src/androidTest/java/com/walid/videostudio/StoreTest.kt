package com.walid.videostudio

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StoreTest {
    @Test fun importsSavesReopensAndCleans() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File(context.cacheDir, "pick.png")
        source.outputStream().use {
            Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val store = Store(context)
        val kept = store.importImage(Uri.fromFile(source))
        val unused = store.importImage(Uri.fromFile(source))
        val project = Project("p", "مشروع", listOf(Scene("s", kept, "نص عربي", 5)))
        store.save(listOf(project))

        val reopened = Store(context).load()
        assertEquals(listOf(project), reopened)
        store.deleteUnusedImages(reopened)
        assertTrue(File(kept).exists())
        assertFalse(File(unused).exists())
    }
}
