package com.walid.videostudio

/** One scene of a drawn video, as written in the script. */
data class CartoonScene(val text: String, val labels: String, val icon: String, val people: Int, val mood: String)

val ICON_NAMES = listOf("سهم طالع", "سهم واقف", "أعمدة", "ميزان", "سؤال", "تقويم", "عين", "ساعة", "قلب", "صح", "غلط", "لمبة", "فلوس", "نجمة", "ورقة")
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
    "سهم طالع" to "ترقيه زياده يزيد نجاح تنجح تطور يكبر",
    "سهم واقف" to "واقف مكانك تاخرت",
    "ميزان" to "ظلم عدل يقيم تقييم حقك",
    "عين" to "مدير شايف يشوف تشوف ملاحظ",
    "فلوس" to "فلوس مرتب قبض علاوه جنيه",
    "ساعه" to "وقت ساعه متاخر بدري",
    "تقويم" to "ميعاد يوم اسبوع شهر سنه",
    "لمبه" to "فكره الحل نصيحه",
    "ورقه" to "تقرير ورقه اكتب قايمه",
    "غلط" to "غلط ممنوع بلاش مشكله",
    "صح" to "صح اعمل خطوه",
    "قلب" to "حب قلب راحه",
    "أعمدة" to "ارقام نتايج شغلك انجاز",
    "سؤال" to "سؤال مين ازاي ليه هل"
)

/** A drawing that suits the words; scenes with no clue take turns. */
fun iconFor(text: String, index: Int): String {
    val words = plain(text).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val bare = words + words.map { it.removePrefix("و").removePrefix("ال") } + words.map { it.removePrefix("ال") } +
        words.map { it.removeSuffix("ك") }
    return ICON_WORDS.firstOrNull { (_, keys) -> keys.split(" ").any { plain(it) in bare } }
        ?.let { (name, _) -> ICON_NAMES.first { plain(it) == plain(name) } }
        ?: listOf("لمبة", "نجمة", "عين", "ورقة")[index % 4]
}

private fun moodFor(text: String): String {
    val t = plain(text)
    return when {
        listOf("زعلان", "ظلم", "تعبان", "محدش", "مشكله").any { it in t } -> "زعلان"
        listOf("ليه", "ازاي", "محتار", "؟").any { it in t } -> "محتار"
        listOf("مبروك", "فرحان", "نجاح", "ترقيه").any { it in t } -> "سعيد"
        else -> "بيشاور"
    }
}

/**
 * Reads "مشهد N / التعليق: / اللافتة: / الرسمة: / الشخصيات: / الإحساس:".
 * A script without any "التعليق:" is plain talk: every sentence becomes a scene.
 */
fun parseCartoon(script: String): List<CartoonScene> {
    val lines = script.lines().map { it.replace("*", "").replace("#", "").trim().removePrefix("- ") }
    val blocks = mutableListOf<MutableMap<String, String>>()
    if (lines.any { it.startsWith("التعليق") }) {
        var block = mutableMapOf<String, String>()
        fun close() {
            if (!block["التعليق"].isNullOrEmpty() || !block["اللافتة"].isNullOrEmpty()) blocks.add(block)
            block = mutableMapOf()
        }
        for (line in lines) {
            if (line.startsWith("مشهد") || line.startsWith("المشهد")) { close(); continue }
            val key = listOf("التعليق", "اللافتة", "الرسمة", "الشخصيات", "الإحساس").firstOrNull { line.startsWith(it) } ?: continue
            if (key == "التعليق" && !block["التعليق"].isNullOrEmpty()) close()
            val value = line.substringAfter(':', "").trim()
            block[key] = if (value == "لا") "" else value
        }
        close()
    } else {
        lines.joinToString("\n").split(Regex("[.!\n]+|(?<=[؟?])")).map { it.trim() }.filter { it.isNotEmpty() }
            .forEach { blocks.add(mutableMapOf("التعليق" to it)) }
    }
    return blocks.mapIndexed { i, b ->
        val text = b["التعليق"].orEmpty()
        val asked = b["الرسمة"].orEmpty()
        val icon = ICON_NAMES.firstOrNull { plain(it) == plain(asked) }
            ?: asked.takeIf { it.any(Char::isDigit) && it.length <= 8 }
            ?: iconFor("$asked $text", i)
        val people = if (b["الشخصيات"].orEmpty().any { it == '2' || it == '٢' }) 2 else 1
        val mood = MOOD_NAMES.firstOrNull { plain(it) == plain(b["الإحساس"].orEmpty()) } ?: moodFor(text)
        CartoonScene(text, b["اللافتة"].orEmpty(), icon, people, mood)
    }
}

/** Time to read a sentence aloud, for scenes without a recorded voice. */
fun readingSeconds(text: String): Int =
    ((text.split(Regex("\\s+")).count { it.isNotEmpty() } * 450 + 999) / 1000).coerceIn(2, 30)

/** The scenes of a new drawn video, all on the same stage picture, with a closing card if the page has a name. */
fun cartoonScenes(parsed: List<CartoonScene>, stage: String, brand: String, newId: () -> String): List<Scene> {
    val scenes = parsed.map {
        Scene(newId(), stage, it.text, readingSeconds(it.text), move = 4, transition = DISSOLVE,
            cartoon = true, icon = it.icon, people = it.people, mood = it.mood, labels = it.labels)
    }
    if (brand.isBlank()) return scenes
    return scenes + Scene(newId(), stage, "", 4, title = "كل يوم فيديو جديد", move = 4, transition = DISSOLVE,
        cartoon = true, icon = END_ICON)
}
