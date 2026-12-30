package com.walid.videostudio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class Store(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "projects.json"))
    private val images = File(context.filesDir, "images").apply { mkdirs() }
    private val sounds = File(context.filesDir, "audio").apply { mkdirs() }
    private val fonts = File(context.filesDir, "fonts").apply { mkdirs() }
    private val videos = File(context.filesDir, "videos").apply { mkdirs() }

    // One shared thread: writes stay in order and off the UI thread; reads wait for pending writes.
    private companion object { val io = Executors.newSingleThreadExecutor() }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { getJSONObject(it) }

    fun load(): List<Project> = io.submit<List<Project>> { read() }.get()

    private fun read(): List<Project> {
        if (!file.baseFile.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(String(file.readFully()))
            List(array.length()) { i ->
                val p = array.getJSONObject(i)
                val scenes = p.getJSONArray("scenes")
                Project(p.getString("id"), p.getString("name"), List(scenes.length()) { j ->
                    val s = scenes.getJSONObject(j)
                    Scene(s.getString("id"), s.getString("image"), s.getString("text"), s.getInt("seconds"),
                        s.optString("title"), s.optString("audio"), s.optLong("audioMs"),
                        s.optBoolean("yellow"), s.optInt("move", AUTO_MOVE), s.optInt("transition", DISSOLVE),
                        s.optInt("voiceVolume", 100), s.optInt("strength", 1),
                        s.optLong("audioStartMs"), s.optInt("titleTime"), s.optInt("sfx"),
                        s.optJSONArray("keys").objects().map {
                            Key(it.getDouble("at").toFloat(), it.getDouble("zoom").toFloat(), it.getDouble("x").toFloat(),
                                it.getDouble("y").toFloat(), it.getDouble("rot").toFloat())
                        }, s.optString("video"), s.optLong("videoStartMs"), s.optLong("videoMs"), s.optLong("videoSourceMs"),
                        s.optInt("videoVolume", 100))
                }, p.optString("music"), p.optInt("aspect"), p.optBoolean("hd", true),
                    p.optInt("filter"), p.optBoolean("wordByWord"), p.optInt("musicVolume", 60),
                    p.optInt("textSize", 1), p.optInt("textPlace"), p.optBoolean("textBox"), p.optInt("effects"),
                    p.optJSONArray("texts").objects().map {
                        TextItem(it.getString("id"), it.getString("text"), it.getLong("startMs"), it.getLong("durationMs"),
                            it.optDouble("x", 0.5).toFloat(), it.optDouble("y", 0.4).toFloat(),
                            it.optInt("size", 1), it.optInt("color"), it.optInt("anim", 1), it.optInt("font"))
                    },
                    p.optJSONArray("clips").objects().map {
                        Clip(it.getString("id"), it.getString("path"), it.getLong("startMs"), it.getLong("durationMs"),
                            it.getLong("sourceMs"), it.optLong("trimMs"), it.optInt("volume", 100),
                            it.optLong("fadeInMs"), it.optLong("fadeOutMs"))
                    }, p.optInt("font"), p.optString("fontFile"))
            }
        }.getOrElse {
            // Keep the unreadable file instead of overwriting it on the next save.
            file.baseFile.copyTo(File(context.filesDir, "projects.bad.json"), overwrite = true)
            emptyList()
        }
    }

    fun save(projects: List<Project>) {
        io.execute { write(projects) }
    }

    private fun write(projects: List<Project>) {
        val array = JSONArray()
        projects.forEach { p ->
            val scenes = JSONArray()
            p.scenes.forEach {
                scenes.put(JSONObject().put("id", it.id).put("image", it.image).put("text", it.text).put("seconds", it.seconds)
                    .put("title", it.title).put("audio", it.audio).put("audioMs", it.audioMs)
                    .put("yellow", it.yellow).put("move", it.move).put("transition", it.transition)
                    .put("voiceVolume", it.voiceVolume).put("strength", it.strength)
                    .put("audioStartMs", it.audioStartMs).put("titleTime", it.titleTime).put("sfx", it.sfx)
                    .put("video", it.video).put("videoStartMs", it.videoStartMs).put("videoMs", it.videoMs)
                    .put("videoSourceMs", it.videoSourceMs).put("videoVolume", it.videoVolume)
                    .put("keys", JSONArray().apply {
                        it.keys.forEach { k ->
                            put(JSONObject().put("at", k.at.toDouble()).put("zoom", k.zoom.toDouble()).put("x", k.x.toDouble())
                                .put("y", k.y.toDouble()).put("rot", k.rot.toDouble()))
                        }
                    }))
            }
            array.put(JSONObject().put("id", p.id).put("name", p.name).put("scenes", scenes).put("music", p.music)
                .put("aspect", p.aspect).put("hd", p.hd).put("filter", p.filter).put("wordByWord", p.wordByWord).put("musicVolume", p.musicVolume)
                .put("textSize", p.textSize).put("textPlace", p.textPlace).put("textBox", p.textBox).put("effects", p.effects).put("font", p.font).put("fontFile", p.fontFile)
                .put("texts", JSONArray().apply {
                    p.texts.forEach {
                        put(JSONObject().put("id", it.id).put("text", it.text).put("startMs", it.startMs)
                            .put("durationMs", it.durationMs).put("x", it.x.toDouble()).put("y", it.y.toDouble())
                            .put("size", it.size).put("color", it.color).put("anim", it.anim).put("font", it.font))
                    }
                })
                .put("clips", JSONArray().apply {
                    p.clips.forEach {
                        put(JSONObject().put("id", it.id).put("path", it.path).put("startMs", it.startMs)
                            .put("durationMs", it.durationMs).put("sourceMs", it.sourceMs).put("trimMs", it.trimMs)
                            .put("volume", it.volume).put("fadeInMs", it.fadeInMs).put("fadeOutMs", it.fadeOutMs))
                    }
                }))
        }
        val out = file.startWrite()
        try {
            out.write(array.toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** Draws a closing card as an ordinary scene picture. */
    fun newEndCard(title: String, line: String, project: Project): String {
        val target = File(images, "${UUID.randomUUID()}.jpg")
        val bitmap = endCard(title, line, project.width, project.height, typefaceFor(project.font, project.fontFile))
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return target.absolutePath
    }

    /** Removes images no project uses. Skipped if the projects file was ever unreadable. */
    fun deleteUnusedImages(projects: List<Project>) {
        if (!file.baseFile.exists() || File(context.filesDir, "projects.bad.json").exists()) return
        val used = projects.flatMap { p -> p.scenes.flatMap { listOf(it.image, it.audio, it.video) } + p.music + p.fontFile + p.clips.map { it.path } }.toSet()
        listOf(images, sounds, fonts, videos).flatMap { it.listFiles()?.toList() ?: emptyList() }
            .filter { it.absolutePath !in used }.forEach { it.delete() }
    }

    fun newRecording(): File = File(sounds, "${UUID.randomUUID()}.m4a")

    /** Copies a picked video into app storage and makes a scene of all of it. */
    fun importVideo(uri: Uri): Scene {
        val target = File(videos, UUID.randomUUID().toString())
        val meta = MediaMetadataRetriever()
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            meta.setDataSource(target.absolutePath)
            val ms = checkNotNull(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
            check(ms >= MIN_VIDEO_MS)
            val first = checkNotNull(meta.getFrameAtTime(0))
            val poster = File(images, "${UUID.randomUUID()}.jpg")
            poster.outputStream().use { first.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            return Scene(UUID.randomUUID().toString(), poster.absolutePath, move = 4,
                video = target.absolutePath, videoMs = ms, videoSourceMs = ms)
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            meta.release()
        }
    }

    /** Copies a picked font file. Fails if the phone cannot read it as a font. */
    fun importFont(uri: Uri): String {
        val target = File(fonts, UUID.randomUUID().toString())
        checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            target.outputStream().use { input.copyTo(it) }
        }
        if (runCatching { android.graphics.Typeface.Builder(target).build() }.getOrNull() == null) {
            target.delete()
            error("not a font")
        }
        return target.absolutePath
    }

    /** Copies a picked audio file and returns its path and length. Fails if it has no readable length. */
    fun importAudio(uri: Uri): Pair<String, Long> {
        val target = File(sounds, UUID.randomUUID().toString())
        checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            target.outputStream().use { input.copyTo(it) }
        }
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(target.absolutePath)
            val ms = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
            check(ms > 0)
            return target.absolutePath to ms
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            meta.release()
        }
    }

    /** Copies a picked image into app storage, scaled down to protect memory. */
    fun importImage(uri: Uri): String {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > 2160) {
                val k = 2160f / largest
                decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val target = File(images, "${UUID.randomUUID()}.jpg")
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
        return target.absolutePath
    }
}
