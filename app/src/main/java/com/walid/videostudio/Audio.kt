package com.walid.videostudio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.ByteArrayOutputStream
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

const val SAMPLE_RATE = 44100

/** Decodes any audio file to 44.1 kHz stereo PCM, stopping after `limit` samples. */
fun decode(path: String, limit: Int): ShortArray {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(path)
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        }
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val out = ShortArray(limit)
        var written = 0

        var position = 0.0 // next source frame to read, relative to the current chunk
        fun append(chunk: ShortArray) {
            val frames = chunk.size / channels
            val step = rate.toDouble() / SAMPLE_RATE
            while (position < frames && written + 1 < limit) {
                val i = position.toInt() * channels
                out[written++] = chunk[i]
                out[written++] = chunk[if (channels > 1) i + 1 else i]
                position += step
            }
            position -= frames
        }

        // WAV/PCM needs no decoder.
        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            val buffer = ByteBuffer.allocate(1 shl 16)
            while (written + 1 < limit) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                buffer.position(0).limit(size)
                val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                append(ShortArray(shorts.remaining()).also { shorts.get(it) })
                buffer.clear()
                extractor.advance()
            }
            return out.copyOf(written)
        }

        val decoder = MediaCodec.createDecoderByType(mime)
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var idle = 0
        while (!outputDone && written + 1 < limit) {
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = decoder.dequeueOutputBuffer(info, 10_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val actual = decoder.outputFormat
                rate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (actual.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    check(actual.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_16BIT) {
                        "صيغة الصوت غير مدعومة"
                    }
                }
            } else if (index >= 0) {
                idle = 0
                val buffer = decoder.getOutputBuffer(index)!!
                buffer.position(info.offset).limit(info.offset + info.size)
                val shorts = buffer.slice().order(ByteOrder.nativeOrder()).asShortBuffer()
                append(ShortArray(shorts.remaining()).also { shorts.get(it) })
                decoder.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            } else if (inputDone) {
                check(++idle < 500) { "تعذر فك ملف الصوت" }
            }
        }
        return out.copyOf(written)
    } finally {
        codec?.release()
        extractor.release()
    }
}

fun writeWav(file: File, samples: ShortArray) {
    val data = samples.size * 2
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(2).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 4)
        .putShort(4).putShort(16).put("data".toByteArray()).putInt(data)
    file.outputStream().buffered().use { out ->
        out.write(header.array())
        val chunk = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            chunk.putShort(s)
            if (!chunk.hasRemaining()) {
                out.write(chunk.array())
                chunk.clear()
            }
        }
        out.write(chunk.array(), 0, chunk.position())
    }
}

/** Faster or slower sound at the same pitch. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun changeSpeed(samples: ShortArray, speed: Float): ShortArray {
    if (speed == 1f) return samples
    val sonic = SonicAudioProcessor()
    sonic.setSpeed(speed)
    sonic.configure(AudioProcessor.AudioFormat(SAMPLE_RATE, 2, C.ENCODING_PCM_16BIT))
    sonic.flush()
    val out = ByteArrayOutputStream()
    fun drain() {
        while (true) {
            val buffer = sonic.output
            if (!buffer.hasRemaining()) break
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            out.write(bytes)
        }
    }
    val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
    input.asShortBuffer().put(samples)
    while (input.hasRemaining()) {
        sonic.queueInput(input)
        drain()
    }
    sonic.queueEndOfStream()
    while (!sonic.isEnded) drain()
    val result = ShortArray(out.size() / 2)
    ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer().get(result)
    return result
}

/** A video scene that is not muted and whose file has a sound track. */
private fun hasClipSound(scene: Scene): Boolean {
    if (scene.video.isEmpty() || scene.videoVolume == 0) return false
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(scene.video)
        (0 until extractor.trackCount).any {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        }
    } finally {
        extractor.release()
    }
}

/** Voice clips at their scene's start, music looped underneath. Null when there is no sound. */
/** `name` keeps an export's file apart from the one the preview writes. */
fun buildSoundtrack(context: Context, project: Project, name: String = "soundtrack.wav"): File? {
    if (project.music.isEmpty() && project.clips.isEmpty() && project.scenes.none { it.audio.isNotEmpty() || it.sfx != 0 || it.icon == STORY || hasClipSound(it) }) return null
    val perFrame = SAMPLE_RATE / FPS // exact, so sound and picture cannot drift apart
    val pairs = project.scenes.sumOf { it.frames } * perFrame
    val mix = ShortArray(pairs * 2)
    if (project.music.isNotEmpty()) {
        val music = decode(project.music, mix.size)
        check(music.isNotEmpty()) { "ملف الموسيقى فاضي" }
        val spoken = BooleanArray(pairs)
        var from = 0
        for (scene in project.scenes) {
            val to = from + scene.frames * perFrame
            if (scene.audio.isNotEmpty()) spoken.fill(true, from, to)
            from = to
        }
        val gains = musicGains(spoken, project.musicVolume / 100f, SAMPLE_RATE)
        for (i in mix.indices) mix[i] = (music[i % music.size] * gains[i / 2] * musicFade(i / 2, pairs)).toInt().coerceIn(-32768, 32767).toShort()
    }
    var start = 0
    for (scene in project.scenes) {
        val length = scene.frames * perFrame * 2
        if (scene.audio.isNotEmpty()) {
            val skip = (scene.audioStartMs * SAMPLE_RATE / 1000).toInt() * 2
            val voice = decode(scene.audio, skip + length)
            if (voice.size > skip) mixInto(mix, voice.copyOfRange(skip, voice.size), start, scene.voiceVolume / 100f)
        }
        if (hasClipSound(scene)) {
            val skip = (scene.videoStartMs * SAMPLE_RATE / 1000).toInt() * 2
            val wanted = (scene.videoMs * SAMPLE_RATE / 1000).toInt() * 2
            val sound = decode(scene.video, skip + wanted)
            if (sound.size > skip) {
                val part = changeSpeed(sound.copyOfRange(skip, sound.size), scene.speed / 100f)
                mixInto(mix, part.copyOf(minOf(part.size, length)), start, scene.videoVolume / 100f)
            }
        }
        if (scene.sfx != 0) mixInto(mix, soundEffect(scene.sfx), start)
        if (scene.icon == STORY) mixInto(mix, storySound(decodeStory(scene.story), scene.frames * perFrame), start)
        start += length
    }
    for (clip in project.clips) {
        val at = (clip.startMs * SAMPLE_RATE / 1000).toInt()
        if (at >= pairs) continue
        val skip = (clip.trimMs * SAMPLE_RATE / 1000).toInt() * 2
        val wanted = minOf((clip.durationMs * SAMPLE_RATE / 1000).toInt(), pairs - at) * 2
        val source = decode(clip.path, skip + wanted)
        if (source.size <= skip) continue
        val part = source.copyOfRange(skip, minOf(source.size, skip + wanted))
        for (i in part.indices) part[i] = (part[i] * clip.fadeAt((i / 2) * 1000f / SAMPLE_RATE)).toInt().toShort()
        mixInto(mix, part, at * 2, clip.volume / 100f)
    }
    return File(context.cacheDir, name).also { writeWav(it, mix) }
}

/** Short effects generated on the phone, so there are no files or licences. Stereo, interleaved. */
fun soundEffect(kind: Int): ShortArray {
    val seconds = floatArrayOf(0f, 0.6f, 0.7f, 0.15f, 1.2f)[kind]
    val frames = (SAMPLE_RATE * seconds).toInt()
    val random = java.util.Random(7)
    var phase = 0.0
    var smooth = 0.0
    val out = ShortArray(frames * 2)
    for (i in 0 until frames) {
        val t = i.toDouble() / SAMPLE_RATE
        val p = i.toDouble() / frames
        fun tone(hz: Double): Double {
            phase += 2 * Math.PI * hz / SAMPLE_RATE
            return kotlin.math.sin(phase)
        }
        val value = when (kind) {
            1 -> { // noise whose brightness rises and falls
                smooth += (random.nextDouble() * 2 - 1 - smooth) * (0.02 + 0.3 * kotlin.math.sin(Math.PI * p))
                smooth * kotlin.math.sin(Math.PI * p) * 1.6
            }
            2 -> tone(45 + 90 * kotlin.math.exp(-t * 12)) * kotlin.math.exp(-t * 6)
            3 -> tone(300 + 700 * p) * kotlin.math.sin(Math.PI * p)
            else -> (kotlin.math.sin(2 * Math.PI * 880 * t) + 0.5 * kotlin.math.sin(2 * Math.PI * 2200 * t)) /
                1.5 * kotlin.math.exp(-t * 3.5) * (1 - p)
        }
        val sample = (value.coerceIn(-1.0, 1.0) * 14000).toInt().toShort()
        out[i * 2] = sample
        out[i * 2 + 1] = sample
    }
    return out
}
