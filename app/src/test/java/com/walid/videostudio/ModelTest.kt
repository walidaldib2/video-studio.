package com.walid.videostudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ModelTest {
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
