package com.walid.videostudio

/** One scene of a drawn video, as written in the script. */
data class CartoonScene(val text: String, val labels: String, val icon: String, val people: Int, val mood: String)

val ICON_NAMES = listOf("سهم طالع", "سهم واقف", "أعمدة", "ميزان", "سؤال", "تقويم", "عين", "ساعة", "قلب", "صح", "غلط", "لمبة", "فلوس", "نجمة", "ورقة", "ناس", "مبنى", "درع", "تحذير",
    "كلمة حق", "مخ", "يافطة", "قفل", "ترابيزة", "رسايل")
val MOOD_NAMES = listOf("عادي", "سعيد", "زعلان", "محتار", "بيشاور")
const val END_ICON = "ختام"

val CARTOON_PROMPT = """اكتب سكريبت فيديو قصير 40-50 ثانية بالعامية المصرية عن: [الموضوع]
ابدأ بخطاف قوي، بعده المشكلة، ثم الحل، وخاتمة.
قسمه لحوالي 12 مشهد قصير بالشكل ده بالظبط من غير أي كلام زيادة:

مشهد 1
التعليق: (جملة قصيرة هتتقال)
اللافتة: (كلمة أو اتنين، أو لا)
الرسمة: (واحدة من: ${ICON_NAMES.joinToString("، ")}، أو رقم)
الشخصيات: (1 أو 2)
الإحساس: (${MOOD_NAMES.joinToString("، ")})
"""

/** Arabic letters written in different ways, made one, so words can be compared. */
private fun plain(s: String) = s.filterNot { it in '\u064B'..'\u0652' || it == 'ـ' }
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')

private val ICON_WORDS = listOf(
    "سهم طالع" to "ترقيه زياده يزيد نجاح تنجح تطور يكبر مستقبل",
    "سهم واقف" to "واقف مكانك تاخرت تدمير تخسر",
    "تحذير" to "اخطر خطر احذر مكائد المكائد فخ لعبه ضحيه ضحيتها يشوه تشويه",
    "درع" to "يحمي تحمي حمايه احمي دليل توثيق يوثق وثق",
    "ناس" to "تحالف زملاء زملائه زميل فريق موظفين الموظفين",
    "ميزان" to "ظلم مظلوم عدل يقيم تقييم حقك",
    "عين" to "مدير مديرا شايف يشوف تشوف ملاحظ يراقب",
    "فلوس" to "فلوس مرتب قبض علاوه جنيه",
    "ساعه" to "وقت ساعه متاخر بدري",
    "تقويم" to "ميعاد يوم اسبوع شهر سنه",
    "لمبه" to "فكره الحل نصيحه ذكي افهم",
    "ورقه" to "تقرير تقارير ورقه اوراق ملفات اكتب قايمه",
    "مبنى" to "شركه مكتب مكتبه",
    "غلط" to "غلط ممنوع بلاش مشكله",
    "صح" to "صح اعمل خطوه",
    "قلب" to "حب قلب راحه",
    "ترابيزة" to "ترابيزه يقلبوا",
    "كلمة حق" to "حق حقك بحقك اعتراف اعترافهم",
    "قفل" to "صعب يعترف مستحيل",
    "يافطة" to "مصلحه مصلحته مصلحتهم يختار بيختار",
    "مخ" to "عقل عقله تفكير الانسان",
    "رسايل" to "نقاش نقاشات شرح شرحت تشرح",
    "أعمدة" to "ارقام نتايج شغلك عمله انجاز مجتهد",
    "سؤال" to "سؤال مين ازاي ليه هل كيف"
)

/** The words of a sentence that point at a drawing, each with that drawing's name. */
private fun clues(text: String): List<Pair<String, String>> =
    text.split(Regex("[^\\p{L}\\p{M}]+")).filter { it.isNotEmpty() }.flatMap { word ->
        val w = plain(word)
        val forms = listOf(w, w.removePrefix("و"), w.removePrefix("ال"), w.removePrefix("و").removePrefix("ال"), w.removeSuffix("ك"))
        ICON_WORDS.filter { (_, keys) -> keys.split(" ").any { plain(it) in forms } }
            .map { (name, _) -> word to ICON_NAMES.first { plain(it) == plain(name) } }
    }

/** A drawing that suits the words, not the one just shown; scenes with no clue take turns. */
fun iconFor(text: String, index: Int, previous: String = ""): String {
    val found = clues(text).map { it.second }
    // The order of ICON_WORDS says which clue matters most.
    val ranked = ICON_WORDS.map { (name, _) -> ICON_NAMES.first { plain(it) == plain(name) } }.filter { it in found }
    ranked.firstOrNull { it != previous }?.let { return it }
    val spare = listOf("لمبة", "ناس", "ورقة", "نجمة", "مبنى", "سؤال")
    return spare[index % spare.size].takeIf { it != previous } ?: spare[(index + 1) % spare.size]
}

private fun moodFor(text: String): String {
    val t = plain(text)
    return when {
        listOf("زعلان", "ظلم", "مظلوم", "تعبان", "محدش", "مشكله", "ضحي", "تدمير").any { it in t } -> "زعلان"
        listOf("ليه", "ازاي", "محتار", "؟").any { it in t } -> "محتار"
        listOf("مبروك", "فرحان", "نجاح", "ترقيه", "الذكي").any { it in t } -> "سعيد"
        else -> "بيشاور"
    }
}

/** Orders meant for whoever draws the video, not words to be said. */
private val DIRECTIONS = listOf("ارسم", "اختم", "اعرض", "اظهر", "تظهر", "يظهر", "نرى", "مشهد", "المشهد", "الوصف", "وصف",
    "الصوره", "الخلفيه", "الكاميرا", "لقطه", "انتقال", "المده", "الموسيقي", "العنوان")

private fun isDirection(sentence: String): Boolean {
    val words = plain(sentence).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
    val first = words.firstOrNull() ?: return true
    return DIRECTIONS.any { plain(it) == first.removePrefix("و") } || (first == "ثم" && words.getOrNull(1) in listOf("يظهر", "تظهر"))
}

private val SPEECH = listOf("التعليق", "الراوي", "الكلام", "النص", "الحوار")
private val KEYS = SPEECH + listOf("اللافتة", "الرسمة", "الشخصيات", "الإحساس")

/**
 * Reads "مشهد N / التعليق: / اللافتة: / الرسمة: / الشخصيات: / الإحساس:". The value may be on the next line.
 * A script without any spoken-line label is plain talk: every sentence becomes a scene, drawing orders dropped.
 */
fun parseCartoon(script: String): List<CartoonScene> {
    val lines = script.lines().map { it.replace("*", "").replace("#", "").trim().removePrefix("- ") }
    fun keyOf(line: String) = if (':' !in line) KEYS.firstOrNull { line == it }
    else KEYS.firstOrNull { line.substringBefore(':').trim().startsWith(it) }
    fun unquoted(s: String) = s.trim().trim('"', '«', '»', '“', '”').trim()
    val blocks = mutableListOf<MutableMap<String, String>>()
    val labelled = lines.any { keyOf(it) in SPEECH }
    if (labelled) {
        var block = mutableMapOf<String, String>()
        var waiting: String? = null
        fun close() {
            if (!block["التعليق"].isNullOrEmpty() || !block["اللافتة"].isNullOrEmpty()) blocks.add(block)
            block = mutableMapOf()
        }
        for (line in lines) {
            if (line.isEmpty()) continue
            if (line.startsWith("مشهد") || line.startsWith("المشهد")) { close(); waiting = null; continue }
            val found = keyOf(line)
            val key = if (found in SPEECH) "التعليق" else found
            if (key == null) {
                val into = waiting
                // Any other "name:" line, such as a picture description, ends what we were waiting for.
                if (into != null && ':' !in line) block[into] = unquoted("${block[into].orEmpty()} $line")
                else waiting = null
                continue
            }
            if (key == "التعليق" && !block["التعليق"].isNullOrEmpty()) close()
            val value = unquoted(line.substringAfter(':', ""))
            block[key] = if (value == "لا") "" else value
            waiting = if (value.isEmpty()) key else null
        }
        close()
    } else {
        lines.joinToString("\n").split(Regex("[.!\n]+|(?<=[؟?])")).map(::unquoted)
            .filter { it.isNotEmpty() && !isDirection(it) && !it.endsWith(":") }
            .forEach { blocks.add(mutableMapOf("التعليق" to it)) }
    }
    var previous = ""
    return blocks.mapIndexed { i, b ->
        val text = b["التعليق"].orEmpty()
        val asked = b["الرسمة"].orEmpty()
        val icon = ICON_NAMES.firstOrNull { plain(it) == plain(asked) }
            ?: asked.takeIf { it.any(Char::isDigit) && it.length <= 8 }
            ?: iconFor("$asked $text", i, previous)
        previous = icon
        val count = b["الشخصيات"].orEmpty()
        // Two people when two sides are spoken of.
        val two = if (count.isNotEmpty()) count.any { it == '2' || it == '٢' }
        else plain(text).let { t -> "تحالف" in t || "زملا" in t || ("مدير" in t && "موظف" in t) }
        val mood = MOOD_NAMES.firstOrNull { plain(it) == plain(b["الإحساس"].orEmpty()) } ?: moodFor(text)
        // Plain talk gets a label from its own strongest word, on every other scene.
        val labels = b["اللافتة"] ?: if (i % 2 == 0) clues(text).firstOrNull()?.first?.removePrefix("و").orEmpty() else ""
        CartoonScene(text, labels, icon, if (two) 2 else 1, mood)
    }
}

/** Time to read a sentence aloud, for scenes without a recorded voice. */
fun readingSeconds(text: String): Int =
    ((text.split(Regex("\\s+")).count { it.isNotEmpty() } * 450 + 999) / 1000).coerceIn(2, 30)

/** The scenes of a new drawn video, all on the same stage picture, with a closing card if the page has a name. */
fun cartoonScenes(parsed: List<CartoonScene>, stage: String, brand: String, voiceMs: Long = 0, newId: () -> String): List<Scene> {
    val shares = if (voiceMs > 0) sharedSeconds(parsed.map { it.text.length + 8 }, voiceMs) else null
    val scenes = parsed.mapIndexed { i, it ->
        Scene(newId(), stage, it.text, shares?.get(i) ?: readingSeconds(it.text), move = 4, transition = DISSOLVE,
            cartoon = true, icon = it.icon, people = it.people, mood = it.mood, labels = it.labels)
    }
    if (brand.isBlank()) return scenes
    return scenes + Scene(newId(), stage, "", 4, title = "كل يوم فيديو جديد", move = 4, transition = DISSOLVE,
        cartoon = true, icon = END_ICON)
}
