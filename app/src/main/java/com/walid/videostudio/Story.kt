package com.walid.videostudio

/** Animated stories: the words that describe a scene, and how a pasted script becomes scenes. */
const val STORY = "قصة"
const val WALL_PLACE = "حيطة وسلم"
const val PICTURE_PLACE = "صورتك"
val PLACES = listOf(WALL_PLACE, "مكتب", "شارع", "مسرح", "طبيعة", "اجتماعات", PICTURE_PLACE)
val CAMERAS = listOf("ثابتة", "متابعة", "تقريب", "تبعيد", "يمين", "شمال", "هزة")
val EFFECTS = listOf("مطر", "نور", "تكسير", "شرار", "تراب", "ضلمة", "فلاش")
val PROPS = listOf("سلم", "مكتب", "كرسي", "باب", "صندوق", "كرة", "ورق", "كأس", "سهم", "حيطة", "هوة")
val COLOR_NAMES = listOf("أبيض", "أزرق", "أحمر", "أصفر", "أخضر", "بنفسجي", "رمادي")
val ACTIONS = listOf(
    "وقوف", "مشي", "جري", "قفز", "وقوع", "طلوع", "مسك السلم", "شد", "متعلق", "زق", "مساعدة",
    "تشجيع", "قعدة", "خضة", "إشارة", "كلام", "تسليم", "خناق", "شمسية", "موبايل"
)

/** from/to are places across the screen (0 left .. 100 right), or heights for climbing; start/end are parts of the scene. */
data class Actor(
    val name: String = "", val color: String = "أبيض", val action: String = "وقوف",
    val from: Int = 50, val to: Int = 50, val start: Int = 0, val end: Int = 100,
    /** Standing on top of the wall instead of on the floor. */
    val up: Boolean = false
)

data class Prop(val name: String, val x: Int = 50)

data class StorySpec(
    val place: String = WALL_PLACE, val camera: String = "ثابتة", val effects: List<String> = emptyList(),
    val props: List<Prop> = emptyList(), val actors: List<Actor> = emptyList(), val title: String = ""
)

data class StoryScene(val spec: StorySpec, val speech: String, val seconds: Int)

private fun clean(value: String) = value.replace(Regex("[|،,:\n]"), " ").trim()

fun encodeStory(spec: StorySpec): String = buildString {
    appendLine("المكان: ${spec.place}")
    appendLine("الكاميرا: ${spec.camera}")
    if (spec.effects.isNotEmpty()) appendLine("المؤثر: ${spec.effects.joinToString("، ")}")
    if (spec.props.isNotEmpty()) appendLine("الأشياء: ${spec.props.joinToString("، ") { "${it.name} ${it.x}" }}")
    spec.actors.forEach {
        appendLine("شخصية: ${clean(it.name).ifEmpty { "-" }}، ${it.color}، ${it.action}، ${it.from}، ${it.to}، ${it.start}، ${it.end}" +
            if (it.up) "، فوق" else "")
    }
    if (spec.title.isNotBlank()) appendLine("العنوان: ${spec.title.replace('\n', ' ')}")
}

/** Same letters whatever hamza, taa marbuta or alef maqsura the writer used. */
private fun plain(s: String) = s.trim().replace(Regex("[أإآ]"), "ا").replace('ة', 'ه').replace('ى', 'ي')
    .replace(Regex("[\u064B-\u0652ـ]"), "")

private fun latin(s: String) = s.map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.joinToString("")

private fun pick(list: List<String>, word: String): String? {
    val w = plain(word)
    return list.firstOrNull { plain(it) == w } ?: list.firstOrNull { w.startsWith(plain(it)) || w.removePrefix("ال") == plain(it) }
}

private val SAME_ACTION = listOf(
    "مسك السلم" to listOf("ماسك السلم", "يمسك السلم", "مسك"),
    "مشي" to listOf("يمشي", "ماشي", "بيمشي"), "جري" to listOf("يجري", "بيجري", "هرب"),
    "قفز" to listOf("نط", "ينط", "يقفز"), "وقوع" to listOf("يقع", "وقع", "بيقع", "سقوط", "يسقط"),
    "طلوع" to listOf("يطلع", "طالع", "بيطلع", "صعود", "يصعد"), "متعلق" to listOf("تعليق", "متعلقه"),
    "زق" to listOf("يزق", "دفع", "يدفع"), "مساعدة" to listOf("يساعد", "حضن"),
    "تشجيع" to listOf("يشجع", "فرح", "يفرح", "احتفال"), "قعدة" to listOf("قاعد", "يقعد", "جلوس"),
    "خضة" to listOf("مخضوض", "خوف", "خايف"), "إشارة" to listOf("يشاور", "شاور"),
    "كلام" to listOf("يتكلم", "بيتكلم"), "تسليم" to listOf("يسلم", "سلام"), "خناق" to listOf("يتخانق", "ضرب"),
    "وقوف" to listOf("واقف", "يقف")
)

private fun action(word: String): String? {
    val w = plain(word)
    ACTIONS.firstOrNull { plain(it) == w }?.let { return it }
    return SAME_ACTION.firstOrNull { (_, others) -> others.any { plain(it) == w } }?.first
}

private fun list(value: String) = value.split("،", ",", "+").map { it.trim() }.filter { it.isNotEmpty() }

private fun actor(value: String): Actor {
    var a = Actor()
    val numbers = mutableListOf<Int>()
    list(value).forEachIndexed { i, part ->
        val number = latin(part).removeSuffix("%").toIntOrNull()
        when {
            i == 0 -> a = a.copy(name = if (part == "-" || part == "بدون") "" else part)
            number != null -> numbers.add(number.coerceIn(0, 100))
            plain(part) == "فوق" -> a = a.copy(up = true)
            COLOR_NAMES.any { plain(it) == plain(part) } -> a = a.copy(color = COLOR_NAMES.first { plain(it) == plain(part) })
            action(part) != null -> a = a.copy(action = action(part)!!)
        }
    }
    val from = numbers.getOrElse(0) { a.from }
    return a.copy(from = from, to = numbers.getOrElse(1) { from }, start = numbers.getOrElse(2) { 0 },
        end = numbers.getOrElse(3) { 100 })
}

private fun prop(value: String): Prop? {
    val words = latin(value).split(" ").filter { it.isNotEmpty() }
    val x = words.lastOrNull()?.toIntOrNull()
    val name = pick(PROPS, (if (x == null) words else words.dropLast(1)).joinToString(" ")) ?: return null
    return Prop(name, x?.coerceIn(0, 100) ?: 50)
}

private val KEYS = listOf("مكان", "كاميرا", "مؤثر", "مؤثرات", "اشياء", "شخصيه", "كلام", "تعليق", "راوي", "عنوان", "مده")

private fun key(line: String): Pair<String, String>? {
    val colon = line.indexOfFirst { it == ':' || it == '：' }
    if (colon < 0) return null
    val name = plain(line.substring(0, colon).trim(' ', '*', '-', '#', '•')).removePrefix("ال")
    return if (name in KEYS) name to line.substring(colon + 1).trim(' ', '*') else null
}

/** The stored description of one scene back to its parts. */
fun decodeStory(story: String): StorySpec {
    var spec = StorySpec()
    for (line in story.lines()) {
        val (name, value) = key(line) ?: continue
        spec = when (name) {
            "مكان" -> spec.copy(place = pick(PLACES, value) ?: spec.place)
            "كاميرا" -> spec.copy(camera = pick(CAMERAS, value) ?: spec.camera)
            "مؤثر", "مؤثرات" -> spec.copy(effects = list(value).mapNotNull { pick(EFFECTS, it) }.distinct())
            "اشياء" -> spec.copy(props = list(value).mapNotNull(::prop))
            "شخصيه" -> spec.copy(actors = spec.actors + actor(value))
            "عنوان" -> spec.copy(title = value)
            else -> spec
        }
    }
    return spec
}

private val SCENE_LINE = Regex("^[\\s*#\\-]*(ال)?مشهد(\\s.*|[0-9٠-٩]*)?[:*\\s]*$")

/** Guesses the movement from a plain sentence, for scripts that only tell the story. */
private fun guess(line: String): String {
    // The word as written first: "وقع" starts with a real و.
    return plain(line).split(Regex("\\s+")).firstNotNullOfOrNull { w ->
        (action(w) ?: action(w.removePrefix("و").removePrefix("ف")))?.takeIf { it != "وقوف" }
    } ?: "كلام"
}

fun parseStory(script: String): List<StoryScene> {
    val lines = script.lines()
    if (lines.none { key(it) != null }) {
        return lines.map { it.trim(' ', '*', '-', '#', '•') }.filter { it.isNotEmpty() && !SCENE_LINE.matches(it) }
            .mapIndexed { i, line ->
                val place = listOf("مكتب", "شارع", "اجتماعات", "طبيعة")[i / 2 % 4]
                val move = guess(line)
                val moving = move == "مشي" || move == "جري"
                val actors = listOf(
                    Actor("", "أبيض", move, if (moving) 5 else 68, if (moving) 60 else 68),
                    Actor("", "أزرق", "وقوف", 22, 22)
                )
                StoryScene(StorySpec(place, if (i % 2 == 0) "تقريب" else "ثابتة", actors = actors), line, readingSeconds(line))
            }
    }
    val blocks = mutableListOf(mutableListOf<String>())
    for (line in lines) if (SCENE_LINE.matches(line)) blocks.add(mutableListOf()) else blocks.last().add(line)
    var place = WALL_PLACE
    return blocks.mapNotNull { block ->
        if (block.none { key(it) != null }) return@mapNotNull null
        var speech = ""
        var seconds = 0
        for (line in block) {
            val (name, value) = key(line) ?: continue
            if (name == "كلام" || name == "تعليق" || name == "راوي") speech = "$speech $value".trim()
            if (name == "مده") seconds = latin(value).filter { it.isDigit() }.toIntOrNull() ?: 0
        }
        val text = block.joinToString("\n")
        val spec = decodeStory(text)
        // A scene that names no place stays where the last one was.
        if (block.any { key(it)?.first == "مكان" }) place = spec.place
        StoryScene(
            spec.copy(place = place, actors = spec.actors.ifEmpty { listOf(Actor(action = "كلام")) }), speech,
            if (seconds > 0) seconds.coerceIn(2, 30) else maxOf(4, readingSeconds(speech))
        )
    }
}

/** Scenes of a new story video, all over the same dark stage picture. */
fun storyScenes(parsed: List<StoryScene>, stage: String, voiceMs: Long = 0, newId: () -> String): List<Scene> {
    val shares = if (voiceMs > 0) sharedSeconds(parsed.map { it.speech.length + 8 }, voiceMs) else null
    return parsed.mapIndexed { i, it ->
        val sfx = when {
            "تكسير" in it.spec.effects -> 2
            it.spec.actors.any { a -> a.action == "قفز" || a.action == "وقوع" } -> 1
            else -> 0
        }
        Scene(newId(), stage, it.speech, shares?.get(i) ?: it.seconds, move = 4,
            transition = if (i == 0) CUT else DISSOLVE, sfx = sfx, cartoon = true, icon = STORY,
            story = encodeStory(it.spec))
    }
}

val STORY_PROMPT = """
اكتب قصة قصيرة لفيديو رسم متحرك بشخصيات عصاية، من 5 إلى 8 مشاهد، بالشكل ده بالظبط ومن غير أي كلام زيادة:

مشهد 1
المكان: (${PLACES.dropLast(1).joinToString(" / ")})
الكاميرا: (${CAMERAS.joinToString(" / ")})
المؤثر: (${EFFECTS.joinToString(" / ")} أو سيبه فاضي)
الأشياء: (${PROPS.joinToString(" / ")}) ورقم مكانه من 0 لـ 100
شخصية: الاسم، اللون (${COLOR_NAMES.joinToString(" / ")})، الحركة (${ACTIONS.joinToString(" / ")})، من، إلى
الكلام: الجملة اللي هتتقال
المدة: 5

ملاحظات: سطر "شخصية" لكل شخصية. "من" و"إلى" أرقام من 0 (شمال) إلى 100 (يمين)، وفي "طلوع" و"متعلق" معناها الارتفاع. اكتب "فوق" في آخر سطر الشخصية لو واقفة فوق الحيطة. في آخر مشهد ضيف سطر "العنوان:" بالحكمة.
""".trim()

/** A ready story, to try the feature without writing anything. */
val DEMO_STORY = """
مشهد 1
المكان: حيطة وسلم
الكاميرا: متابعة
المؤثر: مطر
شخصية: أنت، أبيض، طلوع، 5، 40
شخصية: صاحب المصلحة، رمادي، مسك السلم
شخصية: الصاحب الجدع، أزرق، مسك السلم
الكلام: وانت طالع لفوق الكل بيمسكلك السلم
المدة: 5
مشهد 2
الكاميرا: هزة
المؤثر: مطر، تكسير
شخصية: أنت، أبيض، طلوع، 40، 55
شخصية: صاحب المصلحة، رمادي، شمسية، 25، 0
شخصية: الصاحب الجدع، أزرق، مسك السلم
الكلام: أول ما الدنيا تمطر صاحب المصلحة بيمشي
المدة: 5
مشهد 3
الكاميرا: تقريب
المؤثر: مطر
شخصية: الصاحب الجدع، أزرق، مسك السلم
شخصية: أنت، أبيض، طلوع، 55, 90
الكلام: والصاحب الجدع بيفضل ماسك لحد ما توصل
المدة: 5
مشهد 4
الكاميرا: تبعيد
المؤثر: نور
شخصية: أنت، أبيض، تشجيع، 60، 60، فوق
شخصية: صاحب المصلحة، رمادي، طلوع، 0، 45
شخصية: الصاحب الجدع، أزرق، إشارة، 15، 15
الكلام: ولما تنور الدنيا هتلاقي اللي مشي راجع
المدة: 5
مشهد 5
الكاميرا: ثابتة
المؤثر: نور
شخصية: أنت، أبيض، شد، 5، 5، فوق
شخصية: الصاحب الجدع، أزرق، متعلق، 10، 95
شخصية: صاحب المصلحة، رمادي، قعدة، 20، 20
الكلام: ارفع معاك اللي مسكلك السلم وقت الشدة
المدة: 5
مشهد 6
الكاميرا: تقريب
المؤثر: نور، شرار
شخصية: أنت، أبيض، تشجيع، 70، 70، فوق
شخصية: الصاحب الجدع، أزرق، تشجيع، 20، 20، فوق
شخصية: صاحب المصلحة، رمادي، قعدة، 20، 20
العنوان: تمسك باللي فضل جنبك وقت الشدة
المدة: 5
""".trim()
