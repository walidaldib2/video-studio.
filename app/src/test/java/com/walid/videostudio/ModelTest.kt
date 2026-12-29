package com.walid.videostudio

import org.junit.Assert.assertEquals

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ModelTest {
    @Test fun mixesWithoutWrapping() {
        val mix = shortArrayOf(30000, 0, 0)
        mixInto(mix, shortArrayOf(10000, 100), 0)
        assertEquals(listOf<Short>(32767, 100, 0), mix.toList())
    }

    @Test fun readsChatGptScript() {
        val script = "**مشهد 1**\nالتعليق: لو الموظف سرق الأضواء\nالعنوان: لا\nالصورة: stage\n\nمشهد 2\nالتعليق: أوعى\nالعنوان: خد بالك"
        assertEquals(
            listOf(ScriptScene("", "لو الموظف سرق الأضواء"), ScriptScene("خد بالك", "أوعى")),
            parseScript(script)
        )
        assertEquals(emptyList<ScriptScene>(), parseScript("كلام عادي"))
    }

    @Test fun sharesTimeBetweenWords() {
        val words = listOf("ab", "abcdef")
        assertEquals(0, wordAt(words, 0f))
        assertEquals(1, wordAt(words, 0.5f))
        assertEquals(1, wordAt(words, 1f))
    }

    @Test fun sizesFollowAspectAndQuality() {
        assertEquals(1080 to 1920, Project("p", "n").let { it.width to it.height })
        assertEquals(720 to 720, Project("p", "n", aspect = 2, hd = false).let { it.width to it.height })
    }

    @Test fun movesScenes() {
        assertEquals(listOf(2, 1, 3), listOf(1, 2, 3).moved(1, 0))
        assertEquals(listOf(1, 2, 3), listOf(1, 2, 3).moved(0, -1))
    }

    @Test fun cameraNeverShowsBlackEdges() {
        for (i in 0..3) for (step in 0..10) {
            val f = motion(i, step / 10f)
            assertTrue(abs(f.dx) <= f.scale - 1f + 0.0001f)
            assertTrue(abs(f.dy) <= f.scale - 1f + 0.0001f)
        }
    }
}
