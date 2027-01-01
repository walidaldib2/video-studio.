package com.walid.videostudio

val PICTURE_PROMPT = """اعمل فيديو قصير 40-50 ثانية بالعامية المصرية عن: [الموضوع]

أولاً اكتب السكريبت 12 مشهد بالشكل ده بالظبط:
مشهد 1
التعليق: (جملة قصيرة هتتقال)
العنوان: (كلمتين أو تلاتة كبار، أو لا)

وبعدين ارسم صورة لكل مشهد، واحدة واحدة، بالترتيب:
- طولية 9:16
- رسم سينمائي واقعي، خلفية غامقة، إضاءة دهبي من فوق
- نفس الشخصيات بنفس الوش واللبس في كل الصور
- من غير أي كتابة جوه الصورة
"""

/** The spoken lines of any script: the "مشهد" format, or plain talk with drawing orders dropped. */
private fun linesOf(script: String): List<ScriptScene> =
    parseScript(script).ifEmpty { parseCartoon(script).map { ScriptScene("", it.text) } }

/** Shares the lines between the pictures in order; extra lines join their neighbours. */
private fun shared(lines: List<ScriptScene>, pictures: Int): List<ScriptScene> = List(pictures) { i ->
    if (lines.size <= pictures) lines.getOrNull(i) ?: ScriptScene("", "")
    else {
        val mine = lines.subList(i * lines.size / pictures, (i + 1) * lines.size / pictures)
        ScriptScene(mine.firstOrNull { it.title.isNotEmpty() }?.title.orEmpty(), mine.joinToString("، ") { it.text })
    }
}

/** Splits a voice of voiceMs between scenes by how much each one says. */
fun sharedSeconds(weights: List<Int>, voiceMs: Long): List<Int> {
    val total = weights.sum().toFloat()
    val seconds = (voiceMs + 999) / 1000
    var said = 0
    var used = 0L
    return weights.mapIndexed { i, weight ->
        said += weight
        // Rounding the running total keeps the last scene ending with the voice.
        val end = if (i == weights.lastIndex) seconds else Math.round(seconds * (said / total)).toLong()
        (end - used).coerceAtLeast(1).toInt().also { used += it }
    }
}

/**
 * One scene per picture with its title and line. With a voice file of voiceMs the scenes share its length
 * by how much each one says; without it they last as long as reading takes.
 */
fun pictureScenes(images: List<String>, script: String, voiceMs: Long, newId: () -> String): List<Scene> {
    val lines = shared(linesOf(script), images.size)
    val shares = if (voiceMs > 0) sharedSeconds(lines.map { it.text.length + 8 }, voiceMs) else null
    return images.mapIndexed { i, image ->
        val length = shares?.get(i) ?: readingSeconds(lines[i].text)
        val title = lines[i].title
        Scene(newId(), image, lines[i].text, length, title = title,
            // Titles take turns: red, white, yellow.
            red = title.isNotEmpty() && i % 3 == 0, yellow = i % 3 == 2,
            sfx = if (title.isNotEmpty()) 1 else 0, transition = if (i == 0) CUT else DISSOLVE, strength = 1)
    }
}
