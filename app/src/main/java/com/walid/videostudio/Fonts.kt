package com.walid.videostudio

import android.graphics.Typeface

/** 0 the phone's bold font, 1 Naskh, 2 a font file the person added. */
fun typefaceFor(font: Int, file: String): Typeface = when (font) {
    1 -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
    FILE_FONT -> runCatching { Typeface.createFromFile(file) }.getOrDefault(Typeface.DEFAULT_BOLD)
    else -> Typeface.DEFAULT_BOLD
}
