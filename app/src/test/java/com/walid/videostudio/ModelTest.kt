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

    @Test fun durationsAreWholeFrames() {
        val scene = Scene("s", "i", audio = "a", audioMs = 1010)
        assertEquals(31, scene.frames)
        assertEquals(1_033_333L, scene.durationUs)
        assertEquals(90, Scene("s", "i").frames)
    }

    @Test fun strongEasedMovesStayInsideTheImage() {
        for (move in -1..4) for (strength in 0..2) for (step in 0..10) {
            val f = frameFor(Scene("s", "i", move = move, strength = strength), 2, step / 10f)
            assertTrue(abs(f.dx) <= f.scale - 1f + 0.0001f && abs(f.dy) <= f.scale - 1f + 0.0001f)
        }
    }

    @Test fun musicDucksUnderSpeechAndFadesOut() {
        val spoken = BooleanArray(4000) { it >= 2000 }
        val gains = musicGains(spoken, 1f, 1000)
        assertEquals(1f, gains[100], 0.001f)
        assertEquals(0.25f * 1000 / 1500, gains[3000], 0.001f)
        assertTrue(gains.last() < 0.01f)
    }

    @Test fun splitKeepsTheVoiceContinuous() {
        val scene = Scene("a", "i", "one two three", audio = "v", audioMs = 4000)
        val (first, second) = splitScene(scene, "b")!!
        assertEquals("one two", first.text)
        assertEquals("three", second.text)
        assertEquals(scene.frames, first.frames + second.frames)
        assertEquals(first.audioMs, second.audioStartMs)
        assertEquals(null, splitScene(Scene("a", "i", seconds = 1), "b"))
    }

    @Test fun titleShowsOnlyInItsWindow() {
        val scene = Scene("a", "i", seconds = 5, titleTime = 1)
        assertTrue(titleVisible(scene, 0.1f))
        assertTrue(!titleVisible(scene, 0.9f))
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

    @Test fun templateKeepsContent() {
        val scene = Scene("a", "img", "text", 4, "title", "voice", 2500, voiceVolume = 75, sfx = 2)
        val before = Project("p", "n", listOf(scene), "music", aspect = 2)
        TEMPLATES.forEach { template ->
            val after = template.applyTo(before)
            val s = after.scenes.single()
            org.junit.Assert.assertEquals(scene, s.copy(move = scene.move, strength = scene.strength,
                transition = scene.transition, yellow = scene.yellow))
            org.junit.Assert.assertEquals("music", after.music)
            org.junit.Assert.assertEquals(2, after.aspect)
        }
    }

    @Test fun clipEditsKeepSoundInPlace() {
        val clip = Clip("c", "f", 1000, 4000, 6000, trimMs = 500)
        val cut = clip.trimmedStart(700)
        org.junit.Assert.assertEquals(listOf(1700L, 1200L, 3300L), listOf(cut.startMs, cut.trimMs, cut.durationMs))
        org.junit.Assert.assertEquals(500L, clip.trimmedStart(-5000).startMs)
        org.junit.Assert.assertEquals(5500L, clip.stretched(9000).durationMs)
        val (a, b) = clip.splitAt(2500, "d")!!
        org.junit.Assert.assertEquals(a.trimMs + a.durationMs, b.trimMs)
        org.junit.Assert.assertEquals(clip.durationMs, a.durationMs + b.durationMs)
        org.junit.Assert.assertNull(clip.splitAt(1050, "d"))
        org.junit.Assert.assertEquals(0.5f, clip.copy(fadeInMs = 1000).fadeAt(500f), 0.001f)
    }

    @Test fun findsSceneAtTime() {
        val scenes = listOf(Scene("a", "", seconds = 2), Scene("b", "", seconds = 3))
        org.junit.Assert.assertEquals(0 to 1999L, sceneAt(scenes, 1999))
        org.junit.Assert.assertEquals(1 to 0L, sceneAt(scenes, 2000))
        org.junit.Assert.assertEquals(1 to 3000L, sceneAt(scenes, 9000))
    }

    /** Every corner of the screen must land inside the picture, however it is turned and moved. */
    @Test fun turnedPictureCoversTheFrame() {
        for (aspect in listOf(9f / 16, 16f / 9, 1f)) for (rot in -30..30 step 5) for (zoom in listOf(1f, 1.3f, 2.5f))
            for (x in listOf(-1f, 0f, 1f)) for (y in listOf(-1f, 0f, 1f)) {
                val f = frameFor(Scene("a", "", keys = listOf(Key(0f, zoom, x, y, rot.toFloat()))), 0, 0.5f, aspect)
                val r = Math.toRadians(f.rot.toDouble())
                for (cx in listOf(-aspect, aspect)) for (cy in listOf(-1f, 1f)) {
                    // Undo the move, then the turn, then the scale.
                    val px = cx - f.dx * aspect
                    val py = cy + f.dy
                    val ux = (px * kotlin.math.cos(r) + py * kotlin.math.sin(r)) / f.scale
                    val uy = (-px * kotlin.math.sin(r) + py * kotlin.math.cos(r)) / f.scale
                    org.junit.Assert.assertTrue(kotlin.math.abs(ux) <= aspect + 0.001 && kotlin.math.abs(uy) <= 1.001)
                }
            }
    }

    @Test fun cameraPointsInterpolateAndSplit() {
        val scene = Scene("a", "", seconds = 4, keys = listOf(Key(0f), Key(1f, zoom = 2f)))
        org.junit.Assert.assertEquals(1.5f, poseAt(scene.keys, 0.5f).zoom, 0.001f)
        org.junit.Assert.assertEquals(3, scene.withKey(0.5f) { it.copy(rot = 10f) }.keys.size)
        org.junit.Assert.assertEquals(2, scene.withKey(0.99f) { it.copy(rot = 10f) }.keys.size)
        val (first, second) = splitScene(scene, "b")!!
        org.junit.Assert.assertEquals(first.keys.last().zoom, second.keys.first().zoom, 0.001f)
        org.junit.Assert.assertEquals(2f, second.keys.last().zoom, 0.001f)
    }

    @Test fun draggedSceneLandsWhereItsMiddleIs() {
        val scenes = listOf("a", "b", "c").map { Scene(it, "", seconds = 2) }
        org.junit.Assert.assertEquals(0, dropIndex(scenes, 0, 500))
        org.junit.Assert.assertEquals(1, dropIndex(scenes, 0, 1500))
        org.junit.Assert.assertEquals(2, dropIndex(scenes, 0, 90_000))
        org.junit.Assert.assertEquals(0, dropIndex(scenes, 2, -90_000))
    }

    @Test fun undoJoinsQuickChangesAndRedoes() {
        val history = History()
        val a = Project("p", "a")
        val b = a.copy(name = "b")
        val c = a.copy(name = "c")
        val d = a.copy(name = "d")
        history.record(a, b, 1000)
        history.record(b, c, 1200) // same gesture
        history.record(c, d, 5000)
        org.junit.Assert.assertEquals(c, history.undo(d))
        org.junit.Assert.assertEquals(a, history.undo(c))
        org.junit.Assert.assertNull(history.undo(a))
        org.junit.Assert.assertEquals(c, history.redo(a))
        history.record(c, b, 9000)
        org.junit.Assert.assertFalse(history.canRedo)
    }

    @Test fun videoSceneTrimsAndSplits() {
        val scene = Scene("v", "p", video = "f", videoStartMs = 1000, videoMs = 4000, videoSourceMs = 8000)
        org.junit.Assert.assertEquals(4000L, scene.durationMs)
        org.junit.Assert.assertEquals(7000L, scene.videoStretched(60_000).videoMs)
        org.junit.Assert.assertEquals(0L, scene.videoTrimmedStart(-9000).videoStartMs)
        org.junit.Assert.assertEquals(MIN_VIDEO_MS, scene.videoTrimmedStart(9000).videoMs)
        val (a, b) = splitScene(scene, "w")!!
        org.junit.Assert.assertEquals(a.videoStartMs + a.videoMs, b.videoStartMs)
        org.junit.Assert.assertEquals(4000L, a.videoMs + b.videoMs)
    }

    @Test fun speedChangesLengthAndSplit() {
        val scene = Scene("v", "p", video = "f", videoMs = 4000, videoSourceMs = 4000, speed = 200)
        org.junit.Assert.assertEquals(2000L, scene.durationMs)
        val (a, b) = splitScene(scene, "w")!!
        org.junit.Assert.assertEquals(2000L, a.videoMs)
        org.junit.Assert.assertEquals(2000L, b.videoStartMs)
        org.junit.Assert.assertEquals(8000L, scene.copy(speed = 50).durationMs)
    }

    @Test fun neutralAdjustmentChangesNothing() {
        val m = adjustMatrix(0, 0, 100, 100)
        org.junit.Assert.assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f), m, 0.001f)
    }

    @Test fun freezeKeepsEveryMomentOfTheClip() {
        val scene = Scene("v", "p", video = "f", videoMs = 4000, videoSourceMs = 4000, speed = 200)
        val (first, still, rest) = freezeAt(scene, 500, "s", "a", "b")!!
        org.junit.Assert.assertEquals(1000L, first.videoMs)
        org.junit.Assert.assertEquals("s", still.image)
        org.junit.Assert.assertEquals(1000L, rest.videoStartMs)
        org.junit.Assert.assertEquals(4000L, first.videoMs + rest.videoMs)
        org.junit.Assert.assertNull(freezeAt(scene, 100, "s", "a", "b"))
        org.junit.Assert.assertNull(freezeAt(scene.copy(audio = "x"), 500, "s", "a", "b"))
    }

    @Test fun wavePeaksFollowLoudness() {
        val step = (SAMPLE_RATE * WAVE_STEP_MS / 1000).toInt() * 2
        val samples = ShortArray(step * 2 + 10) { n -> if (n < step) 0 else if (n < step * 2) -16384 else 32767 }
        org.junit.Assert.assertArrayEquals(floatArrayOf(0f, 0.5f, 1f), peaks(samples), 0.001f)
    }

    @Test fun changesSeveralScenesAtOnce() {
        val scenes = listOf("a", "b", "c").map { Scene(it, "") }
        val ids = setOf("a", "c")
        org.junit.Assert.assertEquals(listOf(WIPE, DISSOLVE, WIPE), scenes.changed(ids) { it.copy(transition = WIPE) }.map { it.transition })
        var n = 0
        org.junit.Assert.assertEquals(listOf("a", "x1", "b", "c", "x2"), scenes.duplicated(ids) { "x${++n}" }.map { it.id })
        org.junit.Assert.assertEquals(listOf("b"), scenes.without(ids).map { it.id })
        org.junit.Assert.assertEquals(3, scenes.without(setOf("a", "b", "c")).size)
    }

    @Test fun readsDrawnScript() {
        val scenes = parseCartoon("""**مشهد 1**
التعليق: ليه مديرك مش شايف شغلك؟
اللافتة: المدير
الرسمة: ميزان
الشخصيات: 2
الإحساس: زعلان
مشهد 2
التعليق: الترقية مش بالوقت
اللافتة: لا
""")
        assertEquals(2, scenes.size)
        assertEquals(CartoonScene("ليه مديرك مش شايف شغلك؟", "المدير", "ميزان", 2, "زعلان"), scenes[0])
        assertEquals("سهم طالع", scenes[1].icon)
        assertEquals("", scenes[1].labels)
        assertEquals(1, scenes[1].people)
    }

    @Test fun plainTalkBecomesScenes() {
        val scenes = parseCartoon("مرتبك قليل؟ كلم المدير. وخلاص!")
        assertEquals(3, scenes.size)
        assertEquals("فلوس", scenes[0].icon)
        assertEquals("عين", scenes[1].icon)
        assertEquals("مرتبك", scenes[0].labels)
        val made = cartoonScenes(scenes, "stage", "صفحتي") { "x" }
        assertEquals(4, made.size)
        assertEquals(END_ICON, made.last().icon)
        assertEquals(2, readingSeconds("وخلاص"))
    }

    @Test fun dropsDrawingOrdersAndVariesDrawings() {
        val scenes = parseCartoon("""أخطر تحالف داخل الشركة.
ارسم مديراً يجلس خلف مكتبه.
تظهر شخصيات الموظفين في الخلفية.
المدير يمنح الموظف النفوذ.
المدير يراقب زملائه.
اختم المشهد بعبارة كبيرة:""")
        assertEquals(listOf("أخطر تحالف داخل الشركة", "المدير يمنح الموظف النفوذ", "المدير يراقب زملائه"), scenes.map { it.text })
        assertEquals(listOf(2, 2, 2), scenes.map { it.people })
        assertEquals("تحذير", scenes[0].icon)
        scenes.zipWithNext { a, b -> assertEquals(false, a.icon == b.icon) }
    }

    @Test fun readsSpokenLineOnItsOwnLine() {
        val scenes = parseCartoon("المشهد 1\nالوصف البصري: مدير في مكتبه\nالتعليق الصوتي:\n\"خلي بالك من شغلك\"\nالمشهد 2\nالراوي: وثق كل حاجة")
        assertEquals(listOf("خلي بالك من شغلك", "وثق كل حاجة"), scenes.map { it.text })
    }

    @Test fun buildsAVideoFromPicturesAndScript() {
        val script = "مشهد 1\nالتعليق: لو الموظف سرق الأضواء\nالعنوان: أوعى\nمشهد 2\nالتعليق: دي نقطة قوة في فريقك\nالعنوان: لا"
        var n = 0
        val scenes = pictureScenes(listOf("a", "b"), script, 10_000) { "${n++}" }
        assertEquals(listOf("أوعى", ""), scenes.map { it.title })
        assertEquals(10, scenes.sumOf { it.seconds })
        assertEquals("لو الموظف سرق الأضواء", scenes[0].text)
        // More lines than pictures: nothing is lost.
        val one = pictureScenes(listOf("a"), script, 0) { "x" }.single()
        assertEquals("لو الموظف سرق الأضواء، دي نقطة قوة في فريقك", one.text)
        // More pictures than lines: the rest stay silent.
        assertEquals("", pictureScenes(listOf("a", "b", "c"), script, 0) { "x" }[2].text)
    }

    @Test fun warmthAndTune() {
        val warm = adjustMatrix(0, 0, 100, 100, 50)
        assertEquals(1.25f, warm[0], 0.001f)
        assertEquals(1f, warm[5], 0.001f)
        assertEquals(0.75f, warm[10], 0.001f)
        val tune = calmTune(8000)
        assertEquals(16 * 8000 * 2, tune.size)
        // Audible, never clipping, and silent at the loop point.
        val loudest = tune.maxOf { kotlin.math.abs(it.toInt()) }
        assertEquals(true, loudest in 3000..20000)
        assertEquals(true, kotlin.math.abs(tune.first().toInt()) < 50 && kotlin.math.abs(tune.last().toInt()) < 200)
    }

    @Test fun readsTheReadyStory() {
        val scenes = parseStory(DEMO_STORY)
        assertEquals(6, scenes.size)
        assertEquals(3, scenes[0].spec.actors.size)
        assertEquals(Actor("أنت", "أبيض", "طلوع", 5, 40), scenes[0].spec.actors[0])
        assertEquals("مسك السلم", scenes[0].spec.actors[1].action)
        assertEquals("the place carries on", WALL_PLACE, scenes[1].spec.place)
        assertTrue(scenes[3].spec.actors[0].up)
        assertEquals("تمسك باللي فضل جنبك وقت الشدة", scenes[5].spec.title)
        scenes.forEach { assertEquals(it.spec, decodeStory(encodeStory(it.spec))) }
    }

    @Test fun readsAStoryWrittenAsPlainLines() {
        val scenes = parseStory("الموظف يجري على المكتب\nوالمدير وقع من على الكرسي")
        assertEquals(2, scenes.size)
        assertEquals("جري", scenes[0].spec.actors[0].action)
        assertEquals("وقوع", scenes[1].spec.actors[0].action)
    }

    @Test fun toleratesLooseWriting() {
        val spec = decodeStory("**المكان:** المكتب\nشخصية: سعيد, ازرق, يمشى, ٢٠%, ٨٠\nالأشياء: الكرسي ٣٠")
        assertEquals("مكتب", spec.place)
        assertEquals(Actor("سعيد", "أزرق", "مشي", 20, 80), spec.actors[0])
        assertEquals(listOf(Prop("كرسي", 30)), spec.props)
    }

    @Test fun storyScenesMakeTheirOwnNoises() {
        val frames = SAMPLE_RATE * 2
        fun loud(a: ShortArray, from: Double, to: Double) =
            (from * SAMPLE_RATE).toInt().until((to * SAMPLE_RATE).toInt()).maxOf { kotlin.math.abs(a[it * 2].toInt()) }
        val quiet = storySound(StorySpec(actors = listOf(Actor())), frames)
        assertEquals(frames * 2, quiet.size)
        assertEquals(0, loud(quiet, 0.0, 2.0))
        assertTrue(loud(storySound(StorySpec(effects = listOf("مطر")), frames), 0.5, 1.5) > 500)
        val fall = storySound(StorySpec(actors = listOf(Actor(action = "وقوع"))), frames)
        assertEquals(0, loud(fall, 0.0, 0.3))
        assertTrue(loud(fall, 1.9, 2.0) > 1000)
        assertEquals(0f, musicFade(0, frames), 0f)
        assertEquals(1f, musicFade(SAMPLE_RATE * 5, SAMPLE_RATE * 10), 0f)
    }

    @Test fun charactersSayThingsWithCommas() {
        val a = decodeStory("شخصية: المدير، أحمر، إشارة، 75، 75، يقول: تعالى، بسرعة").actors[0]
        assertEquals("تعالى، بسرعة", a.say)
        assertEquals("إشارة", a.action)
        assertEquals(a, decodeStory(encodeStory(StorySpec(actors = listOf(a)))).actors[0])
        for (story in listOf(OFFICE_STORY, MEETING_STORY)) {
            val scenes = parseStory(story)
            assertEquals(4, scenes.size)
            assertTrue(scenes.any { s -> s.spec.actors.any { it.say.isNotBlank() } })
            scenes.forEach { assertEquals(it.spec, decodeStory(encodeStory(it.spec))) }
        }
    }
}
