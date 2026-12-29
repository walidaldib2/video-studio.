package com.walid.videostudio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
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

/** Voice clips at their scene's start, music looped underneath. Null when there is no sound. */
fun buildSoundtrack(context: Context, project: Project): File? {
    if (project.music.isEmpty() && project.scenes.none { it.audio.isNotEmpty() }) return null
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
        for (i in mix.indices) mix[i] = (music[i % music.size] * gains[i / 2]).toInt().coerceIn(-32768, 32767).toShort()
    }
    var start = 0
    for (scene in project.scenes) {
        val length = scene.frames * perFrame * 2
        if (scene.audio.isNotEmpty()) mixInto(mix, decode(scene.audio, length), start, scene.voiceVolume / 100f)
        start += length
    }
    return File(context.cacheDir, "soundtrack.wav").also { writeWav(it, mix) }
}
