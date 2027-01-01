package com.walid.videostudio

data class Scene(
    val id: String, val image: String, val text: String = "", val seconds: Int = 3,
    val title: String = "", val audio: String = "", val audioMs: Long = 0,
    val yellow: Boolean = false, val move: Int = AUTO_MOVE, val transition: Int = DISSOLVE,
    val voiceVolume: Int = 100, val strength: Int = 1,
    val audioStartMs: Long = 0, val titleTime: Int = 0, val sfx: Int = 0,
    /** Hand-made camera points. When present they replace the ready-made movement. */
    val keys: List<Key> = emptyList(),
    /** A video clip scene: videoMs of the file from videoStartMs. `image` is its first picture. */
    val video: String = "", val videoStartMs: Long = 0, val videoMs: Long = 0, val videoSourceMs: Long = 0,
    /** Level of the clip's own sound; 0 mutes it. */
    val videoVolume: Int = 100,
    /** Picture adjustments: brightness -50..50, contrast and saturation 50..150 (100 = unchanged). */
    val brightness: Int = 0, val contrast: Int = 100, val saturation: Int = 100,
    val flip: Boolean = false, val turn: Int = 0,
    /** Playing speed of a video clip in percent. */
    val speed: Int = 100,
    /** A drawn scene: the picture is only its stage, everything else is drawn. labels are split by "|". */
    val cartoon: Boolean = false, val icon: String = "", val people: Int = 1, val mood: String = "",
    val labels: String = "",
    /** The title's first word in red and the rest white. */
    val red: Boolean = false,
    /** Colour temperature -50 (cool) .. 50 (warm). */
    val warmth: Int = 0,
    /** An animated story scene (icon == STORY): the written lines that describe it. */
    val story: String = ""
) {
    /** A scene with a voice clip lasts as long as the clip, rounded up to a whole video frame. */
    val frames: Int get() {
        val ms = if (video.isNotEmpty()) videoMs * 100 / speed else if (audio.isNotEmpty() && audioMs > 0) audioMs else seconds * 1000L
        return ((ms * FPS + 999) / 1000).toInt()
    }
    val durationUs: Long get() = frames * 1_000_000L / FPS
    val durationMs: Long get() = durationUs / 1000
}
data class Project(val id: String, val name: String, val scenes: List<Scene> = emptyList(), val music: String = "",
    val aspect: Int = 0, val hd: Boolean = true, val filter: Int = 0, val wordByWord: Boolean = false,
    val musicVolume: Int = 60,
    val textSize: Int = 1, val textPlace: Int = 0, val textBox: Boolean = false,
    /** 1: gold light, dark edges, drifting dust and an animated title. */
    val effects: Int = 0,
    val texts: List<TextItem> = emptyList(), val clips: List<Clip> = emptyList(),
    /** Font of the titles and subtitles; fontFile is a font the person added from the phone. */
    val font: Int = 0, val fontFile: String = "",
    val overlays: List<Overlay> = emptyList(),
    /** Page name shown on drawn videos. */
    val brand: String = "",
    /** How long a transition between scenes takes. */
    val transitionMs: Int = 400
) {
    val totalMs: Long get() = scenes.sumOf { it.durationUs } / 1000
    val width: Int get() = intArrayOf(1080, 1920, 1080)[aspect] * (if (hd) 3 else 2) / 3
    val height: Int get() = intArrayOf(1920, 1080, 1080)[aspect] * (if (hd) 3 else 2) / 3
}

fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** Camera move at progress p (0..1). Offsets never exceed scale-1, so no black edges. */
data class Frame(val scale: Float, val dx: Float, val dy: Float, val rot: Float = 0f)

/** The picture at one moment (at = 0..1 of the scene). x and y are -1..1 of the room the zoom leaves; y is downwards. */
data class Key(val at: Float, val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f, val rot: Float = 0f)

fun poseAt(keys: List<Key>, p: Float): Key {
    val sorted = keys.sortedBy { it.at }
    val after = sorted.firstOrNull { it.at >= p } ?: return sorted.last().copy(at = p)
    val before = sorted.lastOrNull { it.at < p } ?: return after.copy(at = p)
    val k = ease((p - before.at) / (after.at - before.at))
    fun mix(a: Float, b: Float) = a + (b - a) * k
    return Key(p, mix(before.zoom, after.zoom), mix(before.x, after.x), mix(before.y, after.y), mix(before.rot, after.rot))
}

/** How much a turned picture must grow to still fill a frame of this shape (width / height). */
fun coverScale(degrees: Float, aspect: Float): Float {
    val r = Math.toRadians(degrees.toDouble())
    val c = kotlin.math.abs(kotlin.math.cos(r)).toFloat()
    val s = kotlin.math.abs(kotlin.math.sin(r)).toFloat()
    return c + s * maxOf(aspect, 1f / aspect)
}

/** Points closer together than this count as the same point. */
const val KEY_GAP = 0.04f

/** Changes the point at p, creating it from the current pose if there is none near. */
fun Scene.withKey(p: Float, change: (Key) -> Key): Scene {
    val near = keys.minByOrNull { kotlin.math.abs(it.at - p) }?.takeIf { kotlin.math.abs(it.at - p) < KEY_GAP }
    val old = near ?: poseAt(keys.ifEmpty { listOf(Key(0f)) }, p)
    return copy(keys = (keys.filterNot { it === near } + change(old)).sortedBy { it.at })
}

/** The points of one part of a split scene, stretched to the part's own 0..1. */
fun keysBetween(keys: List<Key>, from: Float, to: Float): List<Key> {
    if (keys.isEmpty()) return keys
    val inside = keys.filter { it.at > from && it.at < to }
    return (listOf(poseAt(keys, from)) + inside + poseAt(keys, to)).map { it.copy(at = (it.at - from) / (to - from)) }
}

fun motion(sceneIndex: Int, p: Float): Frame {
    val t = p.coerceIn(0f, 1f)
    return when (sceneIndex % 4) {
        0 -> Frame(1f + 0.10f * t, 0f, 0f)
        1 -> Frame(1.10f - 0.10f * t, 0f, 0f)
        2 -> Frame(1.10f, -0.08f + 0.16f * t, 0f)
        else -> Frame(1.10f, 0f, -0.08f + 0.16f * t)
    }
}

/** Adds `voice` into `mix` starting at sample `at`, clipping instead of wrapping around. */
fun mixInto(mix: ShortArray, voice: ShortArray, at: Int, gain: Float = 1f) {
    for (i in voice.indices) {
        val j = at + i
        if (j >= mix.size) break
        mix[j] = (mix[j] + (voice[i] * gain).toInt()).coerceIn(-32768, 32767).toShort()
    }
}

const val FPS = 30
val STRENGTH_NAMES = listOf("هادية", "عادية", "قوية")
val VOLUME_STEPS = listOf(25, 50, 75, 100, 150)

/** Slow start and slow stop, so a move never jerks and rests still when the transition begins. */
fun ease(p: Float): Float = p.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

const val AUTO_MOVE = -1
val MOVE_NAMES = listOf("تلقائي", "تقريب", "إبعاد", "يمين وشمال", "فوق وتحت", "ثابت")

fun frameFor(scene: Scene, index: Int, p: Float, aspect: Float = 9f / 16): Frame {
    if (scene.keys.isNotEmpty()) {
        val k = poseAt(scene.keys, p.coerceIn(0f, 1f))
        val zoom = maxOf(1f, k.zoom)
        // Offsets use only the room given by the zoom, so a turned picture never shows black corners.
        return Frame(zoom * coverScale(k.rot, aspect), k.x.coerceIn(-1f, 1f) * (zoom - 1f),
            -k.y.coerceIn(-1f, 1f) * (zoom - 1f), k.rot)
    }
    if (scene.move == 4) return Frame(1f, 0f, 0f)
    val f = motion(if (scene.move == AUTO_MOVE) index else scene.move, ease(p))
    // Scaling zoom and offset together keeps the edges covered.
    val k = floatArrayOf(0.6f, 1f, 1.8f)[scene.strength.coerceIn(0, 2)]
    return Frame(1f + (f.scale - 1f) * k, f.dx * k, f.dy * k)
}

/** Music level per sample pair: quieter while someone speaks, with soft ramps, fading out at the end. */
fun musicGains(spoken: BooleanArray, volume: Float, rate: Int): FloatArray {
    val out = FloatArray(spoken.size)
    val step = 1f / (rate * 0.3f)
    var duck = if (spoken.firstOrNull() == true) 0.25f else 1f
    for (i in spoken.indices) {
        val target = if (spoken[i]) 0.25f else 1f
        duck = if (duck < target) minOf(target, duck + step) else maxOf(target, duck - step)
        val ending = ((spoken.size - i) / (rate * 1.5f)).coerceAtMost(1f)
        out[i] = volume * duck * ending
    }
    return out
}

data class ScriptScene(val title: String, val text: String)

/** Reads ChatGPT's "مشهد N / التعليق: / العنوان:" format. Other lines are ignored. */
fun parseScript(script: String): List<ScriptScene> {
    val result = mutableListOf<ScriptScene>()
    var title = ""
    var text = ""
    var open = false
    fun close() {
        if (open && (title.isNotEmpty() || text.isNotEmpty())) result.add(ScriptScene(title, text))
        title = ""
        text = ""
    }
    for (raw in script.lines()) {
        val line = raw.replace("*", "").replace("#", "").trim().removePrefix("- ")
        val value = line.substringAfter(':', "").trim()
        when {
            line.startsWith("مشهد") || line.startsWith("المشهد") -> { close(); open = true }
            line.startsWith("التعليق") -> { open = true; text = value }
            line.startsWith("العنوان") -> { open = true; title = if (value == "لا") "" else value }
        }
    }
    close()
    return result
}

const val CUT = 0
const val FADE = 1
const val DISSOLVE = 2
const val SLIDE = 3
const val SLIDE_UP = 4
const val WIPE = 5
const val CIRCLE = 6
const val ZOOM = 7
const val SPIN = 8
val TRANSITION_NAMES = listOf("قطع", "إظلام", "تداخل", "انزلاق", "انزلاق لفوق", "مسح", "دايرة", "تكبير", "لفة")
val ASPECT_NAMES = listOf("9:16", "16:9", "1:1")
val FILTER_NAMES = listOf("بدون", "دافي", "بارد", "أبيض وأسود", "قديم")
const val TRANSITION_US = 400_000L
val TRANSITION_TIMES = listOf(200, 400, 700, 1000)
val TRANSITION_TIME_NAMES = listOf("سريع", "عادي", "بطيء", "بطيء جداً")

/** 3x3 colour matrix (rows are output R, G, B). Used by both preview and export. */
fun filterMatrix(filter: Int): FloatArray = when (filter) {
    1 -> floatArrayOf(1.10f, 0f, 0f, 0f, 1.00f, 0f, 0f, 0f, 0.85f)
    2 -> floatArrayOf(0.88f, 0f, 0f, 0f, 0.98f, 0f, 0f, 0f, 1.12f)
    3 -> floatArrayOf(0.30f, 0.59f, 0.11f, 0.30f, 0.59f, 0.11f, 0.30f, 0.59f, 0.11f)
    4 -> floatArrayOf(0.39f, 0.55f, 0.14f, 0.33f, 0.58f, 0.12f, 0.25f, 0.45f, 0.20f)
    else -> floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
}

/** Which word is being spoken, sharing the time by word length. */
fun wordAt(words: List<String>, progress: Float): Int {
    val total = words.sumOf { it.length + 1 }
    var sum = 0
    words.forEachIndexed { i, word ->
        sum += word.length + 1
        if (progress * total < sum) return i
    }
    return words.lastIndex
}

val TITLE_TIME_NAMES = listOf("المشهد كله", "أول ثانيتين", "بعد ثانية", "آخر ثانيتين")
val SFX_NAMES = listOf("بدون", "ووش", "ضربة", "فقاعة", "جرس")

fun titleVisible(scene: Scene, progress: Float): Boolean {
    val atMs = progress * scene.durationMs
    return when (scene.titleTime) {
        1 -> atMs < 2000
        2 -> atMs >= 1000
        3 -> atMs >= scene.durationMs - 2000
        else -> true
    }
}

/** Cuts a scene into two halves that keep playing the same voice. Null if it is under two seconds. */
fun splitScene(scene: Scene, newId: String): Pair<Scene, Scene>? {
    if (scene.durationMs < 2000) return null
    val words = scene.text.split(" ").filter { it.isNotEmpty() }
    val half = (words.size + 1) / 2
    var first = scene.copy(text = words.take(half).joinToString(" "))
    var second = scene.copy(id = newId, text = words.drop(half).joinToString(" "), transition = CUT, sfx = 0)
    // Split on a frame boundary so sound and video continue without a gap.
    val firstMs = (scene.frames / 2) * 1000L / FPS
    if (scene.audio.isNotEmpty()) {
        first = first.copy(audioMs = minOf(firstMs, scene.audioMs))
        second = if (scene.audioMs > firstMs) second.copy(audioStartMs = scene.audioStartMs + firstMs, audioMs = scene.audioMs - firstMs)
        else second.copy(audio = "", audioMs = 0, audioStartMs = 0)
    }
    if (scene.video.isNotEmpty()) {
        val part = firstMs * scene.speed / 100
        first = first.copy(videoMs = part)
        second = second.copy(videoStartMs = scene.videoStartMs + part, videoMs = scene.videoMs - part)
    } else if (scene.audio.isEmpty()) {
        first = first.copy(seconds = scene.seconds - scene.seconds / 2)
        second = second.copy(seconds = scene.seconds / 2)
    }
    val cut = first.frames.toFloat() / (first.frames + second.frames)
    return first.copy(keys = keysBetween(scene.keys, 0f, cut)) to second.copy(keys = keysBetween(scene.keys, cut, 1f))
}

val TEXT_SIZE_NAMES = listOf("صغير", "وسط", "كبير")
val TEXT_PLACE_NAMES = listOf("تحت", "أعلى شوية", "في النص")

/** A ready look. It changes motion, transitions, colours and text style, never the pictures, words or sound. */
data class Template(
    val name: String, val about: String, val filter: Int, val wordByWord: Boolean, val textSize: Int,
    val textPlace: Int, val textBox: Boolean, val move: Int, val strength: Int, val transition: Int,
    val yellow: Boolean, val musicVolume: Int
) {
    fun applyTo(p: Project): Project = p.copy(
        filter = filter, wordByWord = wordByWord, textSize = textSize, textPlace = textPlace, textBox = textBox,
        musicVolume = musicVolume, effects = 1,
        scenes = p.scenes.map { it.copy(move = move, strength = strength, transition = transition, yellow = yellow) }
    )
}

val TEMPLATES = listOf(
    Template("حكاية سينمائية", "حركة هادية، تداخل ناعم، عنوان ذهبي", 1, false, 1, 0, false, AUTO_MOVE, 1, DISSOLVE, true, 50),
    Template("تيك توك سريع", "كلام كبير كلمة كلمة، حركة قوية، انزلاق", 0, true, 2, 1, false, AUTO_MOVE, 2, SLIDE, true, 75),
    Template("وثائقي", "ألوان باردة، كلام بخلفية، إظلام بين المشاهد", 2, false, 0, 0, true, AUTO_MOVE, 0, FADE, false, 50),
    Template("ذكريات", "لون قديم، تقريب بطيء، تداخل", 4, false, 1, 0, true, 0, 0, DISSOLVE, false, 75),
    Template("شركة وخدمات", "هادي ومرتب، كلام بخلفية، مسح بين المشاهد", 0, false, 1, 0, true, AUTO_MOVE, 0, WIPE, false, 25),
    Template("إعلان", "حركة قوية، كلام كبير، تكبير بين المشاهد", 0, true, 2, 1, false, AUTO_MOVE, 2, ZOOM, true, 75),
    Template("أخبار وتقارير", "واضح وسريع، كلام تحت بخلفية، انزلاق", 0, false, 1, 0, true, AUTO_MOVE, 0, SLIDE, false, 25),
    Template("شرح وتعليم", "من غير تشتيت، كلام كبير بخلفية، تداخل", 0, false, 2, 0, true, AUTO_MOVE, 0, DISSOLVE, true, 25)
)

/** When the title first shows inside its scene. */
fun titleStartMs(scene: Scene): Long = when (scene.titleTime) {
    2 -> 1000
    3 -> maxOf(0, scene.durationMs - 2000)
    else -> 0
}

/** A free text on the timeline. x and y are the centre, as fractions of the picture. */
data class TextItem(
    val id: String, val text: String, val startMs: Long, val durationMs: Long = 3000,
    val x: Float = 0.5f, val y: Float = 0.4f, val size: Int = 1, val color: Int = 0, val anim: Int = 1,
    val font: Int = 0
)

/** A piece of an audio file on the timeline: it plays durationMs of the file, starting at trimMs. */
data class Clip(
    val id: String, val path: String, val startMs: Long, val durationMs: Long, val sourceMs: Long,
    val trimMs: Long = 0, val volume: Int = 100, val fadeInMs: Long = 0, val fadeOutMs: Long = 0
)

val ITEM_SIZE_NAMES = listOf("صغير", "وسط", "كبير", "ضخم")
val ITEM_COLOR_NAMES = listOf("أبيض", "ذهبي", "أحمر", "أخضر", "أزرق", "أسود")
val ITEM_ANIM_NAMES = listOf("من غير", "ظهور ناعم", "طلوع من تحت", "تكبير")
val FADE_STEPS = listOf(0L, 500L, 1000L, 2000L)
const val MIN_ITEM_MS = 200L

fun TextItem.movedBy(ms: Long) = copy(startMs = maxOf(0, startMs + ms))
fun TextItem.stretched(ms: Long) = copy(durationMs = maxOf(MIN_ITEM_MS, durationMs + ms))

fun Clip.movedBy(ms: Long) = copy(startMs = maxOf(0, startMs + ms))

/** Drags the end of a clip; it cannot run past the end of its file. */
fun Clip.stretched(ms: Long) = copy(durationMs = (durationMs + ms).coerceIn(MIN_ITEM_MS, maxOf(MIN_ITEM_MS, sourceMs - trimMs)))

/** Drags the start of a clip: the sound that remains stays at the same moment. */
fun Clip.trimmedStart(ms: Long): Clip {
    val d = ms.coerceIn(maxOf(-trimMs, -startMs), maxOf(0, durationMs - MIN_ITEM_MS))
    return copy(startMs = startMs + d, trimMs = trimMs + d, durationMs = durationMs - d)
}

/** Two halves that play exactly what the clip played. Null if the point is too close to an edge. */
fun Clip.splitAt(timeMs: Long, newId: String): Pair<Clip, Clip>? {
    val at = timeMs - startMs
    if (at < MIN_ITEM_MS || durationMs - at < MIN_ITEM_MS) return null
    return copy(durationMs = at, fadeOutMs = 0) to
        copy(id = newId, startMs = timeMs, trimMs = trimMs + at, durationMs = durationMs - at, fadeInMs = 0)
}

/** 0..1 for the fades of a clip, `atMs` after its start. */
fun Clip.fadeAt(atMs: Float): Float {
    var k = 1f
    if (fadeInMs > 0) k = minOf(k, atMs / fadeInMs)
    if (fadeOutMs > 0) k = minOf(k, (durationMs - atMs) / fadeOutMs)
    return k.coerceIn(0f, 1f)
}

/** Which scene is on screen at a time, and how far into it. */
fun sceneAt(scenes: List<Scene>, timeMs: Long): Pair<Int, Long> {
    var start = 0L
    scenes.forEachIndexed { i, s ->
        if (timeMs < start + s.durationMs || i == scenes.lastIndex) return i to (timeMs - start).coerceIn(0, s.durationMs)
        start += s.durationMs
    }
    return 0 to 0L
}

const val FILE_FONT = 2
fun fontNames(project: Project) = listOf("عادي", "نسخ") + if (project.fontFile.isEmpty()) emptyList() else listOf("خط من ملفك")

/** Where a scene dragged along the timeline lands: its middle, moved by shiftMs, picks the new place. */
fun dropIndex(scenes: List<Scene>, from: Int, shiftMs: Long): Int {
    if (from !in scenes.indices) return from
    val middle = scenes.take(from).sumOf { it.durationMs } + scenes[from].durationMs / 2 + shiftMs
    return sceneAt(scenes, maxOf(0, middle)).first
}

const val MIN_VIDEO_MS = 500L
val VIDEO_VOLUMES = listOf(0, 25, 50, 75, 100, 150)

/** Drags the end of a video clip; it cannot run past the end of the file. */
fun Scene.videoStretched(ms: Long): Scene =
    copy(videoMs = (videoMs + ms).coerceIn(MIN_VIDEO_MS, maxOf(MIN_VIDEO_MS, videoSourceMs - videoStartMs)))

/** Drags the start of a video clip; its end stays at the same moment of the file. */
fun Scene.videoTrimmedStart(ms: Long): Scene {
    val d = ms.coerceIn(-videoStartMs, maxOf(0, videoMs - MIN_VIDEO_MS))
    return copy(videoStartMs = videoStartMs + d, videoMs = videoMs - d)
}

val SPEEDS = listOf(50, 75, 100, 150, 200)
val TURN_NAMES = listOf("عادي", "ربع لليمين", "مقلوب", "ربع للشمال")

/** Saturation, then contrast around the middle, then brightness. 3 rows of r, g, b, offset (offset in 0..1). */
fun adjustMatrix(filter: Int, brightness: Int, contrast: Int, saturation: Int, warmth: Int = 0): FloatArray {
    val f = filterMatrix(filter)
    val s = saturation / 100f
    val c = contrast / 100f
    val offset = 0.5f * (1 - c) + brightness / 100f
    val grey = floatArrayOf(0.30f, 0.59f, 0.11f)
    val out = FloatArray(12)
    for (row in 0..2) {
        for (col in 0..2) {
            var v = 0f
            for (k in 0..2) v += (grey[k] * (1 - s) + if (row == k) s else 0f) * f[k * 3 + col]
            // Warm light is more red and less blue; cool light the other way.
            out[row * 4 + col] = v * c * (1 + warmth / 200f * (1 - row))
        }
        out[row * 4 + 3] = offset
    }
    return out
}

/** A picture or logo laid over the video. x and y are its centre; width is a share of the frame's width. */
data class Overlay(
    val id: String, val image: String, val startMs: Long, val durationMs: Long = 3000,
    val x: Float = 0.5f, val y: Float = 0.3f, val width: Float = 0.4f, val opacity: Float = 1f, val anim: Int = 1
)

fun Overlay.movedBy(ms: Long) = copy(startMs = maxOf(0, startMs + ms))
fun Overlay.stretched(ms: Long) = copy(durationMs = maxOf(MIN_ITEM_MS, durationMs + ms))

/**
 * Stops a clip at localMs: the clip up to there, a still picture of that moment, then the rest.
 * Null when too close to an edge, or when a voice is recorded on the scene.
 */
fun freezeAt(scene: Scene, localMs: Long, still: String, stillId: String, restId: String): List<Scene>? {
    if (scene.video.isEmpty() || scene.audio.isNotEmpty()) return null
    val before = localMs * scene.speed / 100
    if (before < MIN_VIDEO_MS || scene.videoMs - before < MIN_VIDEO_MS) return null
    val cut = before.toFloat() / scene.videoMs
    val first = scene.copy(videoMs = before, keys = keysBetween(scene.keys, 0f, cut))
    val pose = if (scene.keys.isEmpty()) emptyList() else listOf(poseAt(scene.keys, cut).copy(at = 0f))
    val frozen = Scene(stillId, still, seconds = 2, move = 4, transition = CUT, keys = pose, brightness = scene.brightness,
        contrast = scene.contrast, saturation = scene.saturation, flip = scene.flip, turn = scene.turn, warmth = scene.warmth)
    val rest = scene.copy(id = restId, videoStartMs = scene.videoStartMs + before, videoMs = scene.videoMs - before,
        transition = CUT, sfx = 0, title = "", text = "", keys = keysBetween(scene.keys, cut, 1f))
    return listOf(first, frozen, rest)
}

/** Changes every chosen scene. */
fun List<Scene>.changed(ids: Set<String>, change: (Scene) -> Scene) = map { if (it.id in ids) change(it) else it }

/** A copy of each chosen scene right after it. */
fun List<Scene>.duplicated(ids: Set<String>, newId: () -> String) =
    flatMap { if (it.id in ids) listOf(it, it.copy(id = newId())) else listOf(it) }

/** Removes the chosen scenes, unless that would leave nothing. */
fun List<Scene>.without(ids: Set<String>) = filterNot { it.id in ids }.ifEmpty { this }

/** The colours of one scene, given to another. */
fun Scene.withColoursOf(other: Scene) =
    copy(brightness = other.brightness, contrast = other.contrast, saturation = other.saturation, warmth = other.warmth)
