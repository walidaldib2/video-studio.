package com.walid.videostudio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/** What a scene says out loud; silent scenes give an empty string. */
fun spokenLine(scene: Scene): String = scene.text.ifBlank { if (scene.cartoon) "" else scene.title }.trim()

/** Scenes that have words but no sound of their own yet. */
fun needsVoice(project: Project): List<Scene> =
    project.scenes.filter { it.audio.isEmpty() && it.video.isEmpty() && spokenLine(it).isNotEmpty() }

/**
 * Reads each line with the phone's own Arabic voice into a sound file. Free, and offline once the voice
 * is on the phone. Null when the phone has no Arabic voice; lines that fail are left out.
 */
suspend fun speakArabic(context: Context, lines: Map<String, String>, newFile: () -> File): Map<String, Pair<String, Long>>? {
    val ready = CompletableDeferred<Int>()
    val engine = TextToSpeech(context.applicationContext) { ready.complete(it) }
    try {
        if (withTimeoutOrNull(10_000) { ready.await() } != TextToSpeech.SUCCESS) return null
        if (engine.setLanguage(Locale("ar")) < TextToSpeech.LANG_AVAILABLE) return null
        var waiting = CompletableDeferred<Boolean>()
        var current = ""
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { if (id == current) waiting.complete(true) }
            @Deprecated("Needed by the base class")
            override fun onError(id: String) { if (id == current) waiting.complete(false) }
        })
        val made = mutableMapOf<String, Pair<String, Long>>()
        for ((key, line) in lines) {
            val file = newFile()
            waiting = CompletableDeferred()
            current = key
            val asked = engine.synthesizeToFile(line, null, file, key) == TextToSpeech.SUCCESS
            val done = asked && withTimeoutOrNull(30_000) { waiting.await() } == true
            val ms = if (done) lengthOf(file) else 0
            if (ms > 0) made[key] = file.absolutePath to ms else file.delete()
        }
        return made
    } finally {
        engine.shutdown()
    }
}

private fun lengthOf(file: File): Long {
    val meta = MediaMetadataRetriever()
    return try {
        meta.setDataSource(file.absolutePath)
        meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
    } catch (e: RuntimeException) {
        0
    } finally {
        meta.release()
    }
}
