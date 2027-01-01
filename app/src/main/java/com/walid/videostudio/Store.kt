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
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
            List(array.length()) { i -> projectFrom(array.getJSONObject(i)) }
        }.getOrElse {
            // Keep the unreadable file instead of overwriting it on the next save.
            file.baseFile.copyTo(File(context.filesDir, "projects.bad.json"), overwrite = true)
            emptyList()
        }
    }

    private fun projectFrom(p: JSONObject): Project {
        val scenes = p.getJSONArray("scenes")
        return Project(p.getString("id"), p.getString("name"), List(scenes.length()) { j ->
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
                        s.optInt("videoVolume", 100), s.optInt("brightness"), s.optInt("contrast", 100),
                        s.optInt("saturation", 100), s.optBoolean("flip"), s.optInt("turn"), s.optInt("speed", 100),
                        s.optBoolean("cartoon"), s.optString("icon"), s.optInt("people", 1), s.optString("mood"),
                        s.optString("labels"), s.optBoolean("red"), s.optInt("warmth"), s.optString("story"))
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
                    }, p.optInt("font"), p.optString("fontFile"),
                    p.optJSONArray("overlays").objects().map {
                        Overlay(it.getString("id"), it.getString("image"), it.getLong("startMs"), it.getLong("durationMs"),
                            it.getDouble("x").toFloat(), it.getDouble("y").toFloat(), it.getDouble("width").toFloat(),
                            it.getDouble("opacity").toFloat(), it.getInt("anim"))
                    }, p.optString("brand"), p.optInt("transitionMs", 400))
    }

    private fun json(p: Project): JSONObject {
        val scenes = JSONArray()
            p.scenes.forEach {
                scenes.put(JSONObject().put("id", it.id).put("image", it.image).put("text", it.text).put("seconds", it.seconds)
                    .put("title", it.title).put("audio", it.audio).put("audioMs", it.audioMs)
                    .put("yellow", it.yellow).put("move", it.move).put("transition", it.transition)
                    .put("voiceVolume", it.voiceVolume).put("strength", it.strength)
                    .put("audioStartMs", it.audioStartMs).put("titleTime", it.titleTime).put("sfx", it.sfx)
                    .put("video", it.video).put("videoStartMs", it.videoStartMs).put("videoMs", it.videoMs)
                    .put("videoSourceMs", it.videoSourceMs).put("videoVolume", it.videoVolume)
                    .put("brightness", it.brightness).put("contrast", it.contrast).put("saturation", it.saturation)
                    .put("flip", it.flip).put("turn", it.turn).put("speed", it.speed)
                    .put("cartoon", it.cartoon).put("icon", it.icon).put("people", it.people).put("mood", it.mood)
                    .put("labels", it.labels).put("red", it.red).put("warmth", it.warmth).put("story", it.story)
                    .put("keys", JSONArray().apply {
                        it.keys.forEach { k ->
                            put(JSONObject().put("at", k.at.toDouble()).put("zoom", k.zoom.toDouble()).put("x", k.x.toDouble())
                                .put("y", k.y.toDouble()).put("rot", k.rot.toDouble()))
                        }
                    }))
            }
        return JSONObject().put("id", p.id).put("brand", p.brand).put("transitionMs", p.transitionMs).put("name", p.name).put("scenes", scenes).put("music", p.music)
                .put("aspect", p.aspect).put("hd", p.hd).put("filter", p.filter).put("wordByWord", p.wordByWord).put("musicVolume", p.musicVolume)
                .put("textSize", p.textSize).put("textPlace", p.textPlace).put("textBox", p.textBox).put("effects", p.effects).put("font", p.font).put("fontFile", p.fontFile)
                .put("overlays", JSONArray().apply {
                    p.overlays.forEach {
                        put(JSONObject().put("id", it.id).put("image", it.image).put("startMs", it.startMs)
                            .put("durationMs", it.durationMs).put("x", it.x.toDouble()).put("y", it.y.toDouble())
                            .put("width", it.width.toDouble()).put("opacity", it.opacity.toDouble()).put("anim", it.anim))
                    }
                })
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
                })
    }

    private fun Project.files(): List<String> =
        (scenes.flatMap { listOf(it.image, it.audio, it.video) } + music + fontFile + clips.map { it.path } + overlays.map { it.image })
            .filter { it.isNotEmpty() }.distinct()

    private fun Project.withFiles(map: (String) -> String): Project {
        fun path(p: String) = if (p.isEmpty()) p else map(p)
        return copy(scenes = scenes.map { it.copy(image = path(it.image), audio = path(it.audio), video = path(it.video)) },
            music = path(music), fontFile = path(fontFile), clips = clips.map { it.copy(path = path(it.path)) },
            overlays = overlays.map { it.copy(image = path(it.image)) })
    }

    /** Writes the project and every file it uses into one zip. */
    fun backup(project: Project, uri: Uri) {
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { raw ->
            ZipOutputStream(raw.buffered()).use { zip ->
                val names = project.files().withIndex().associate { (i, path) ->
                    path to "${File(path).parentFile!!.name}/$i"
                }
                zip.putNextEntry(ZipEntry("project.json"))
                zip.write(json(project.withFiles { names.getValue(it) }).toString().toByteArray())
                zip.closeEntry()
                names.forEach { (path, name) ->
                    zip.putNextEntry(ZipEntry(name))
                    File(path).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Reads a backup into a new project. File names inside the zip are never used as paths on the phone. */
    fun restore(uri: Uri): Project {
        val folders = listOf(images, sounds, videos, fonts).associateBy { it.name }
        val copied = mutableMapOf<String, File>()
        var saved: Project? = null
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { raw ->
                ZipInputStream(raw.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.name == "project.json") {
                            saved = projectFrom(JSONObject(String(zip.readBytes())))
                        } else {
                            val folder = folders[entry.name.substringBefore('/')] ?: continue
                            val extension = if (folder == images) ".jpg" else ""
                            val target = File(folder, UUID.randomUUID().toString() + extension)
                            copied[entry.name] = target
                            target.outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            }
            return checkNotNull(saved).withFiles { checkNotNull(copied[it]).absolutePath }
                .copy(id = UUID.randomUUID().toString())
        } catch (e: Exception) {
            copied.values.forEach { it.delete() }
            throw e
        }
    }

    fun save(projects: List<Project>) {
        io.execute { write(projects) }
    }

    private fun write(projects: List<Project>) {
        val array = JSONArray()
        projects.forEach { array.put(json(it)) }
        val out = file.startWrite()
        try {
            out.write(array.toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** The dark stage behind drawn scenes: black at the top, olive gold in the middle. */
    fun newStage(width: Int, height: Int): String {
        val target = File(images, "${UUID.randomUUID()}.jpg")
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bitmap).drawPaint(android.graphics.Paint().apply {
            isDither = true
            shader = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(),
                intArrayOf(0xFF100C04.toInt(), 0xFF2C210B.toInt(), 0xFF1F1808.toInt(), 0xFF040302.toInt(), 0xFF000000.toInt()),
                floatArrayOf(0f, 0.22f, 0.55f, 0.68f, 1f), android.graphics.Shader.TileMode.CLAMP)
        })
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return target.absolutePath
    }

    /** A dark stage curtain behind the two floors of the boss and leader story. */
    fun newCurtain(width: Int, height: Int): String {
        val target = File(images, "${UUID.randomUUID()}.jpg")
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val fold = width / 9f
        android.graphics.Canvas(bitmap).drawPaint(android.graphics.Paint().apply {
            isDither = true
            shader = android.graphics.LinearGradient(0f, 0f, fold / 2, 0f, 0xFF0C0C14.toInt(), 0xFF1C1C2C.toInt(),
                android.graphics.Shader.TileMode.MIRROR)
        })
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return target.absolutePath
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
        val used = projects.flatMap { p -> p.scenes.flatMap { listOf(it.image, it.audio, it.video) } + p.music + p.fontFile + p.clips.map { it.path } + p.overlays.map { it.image } }.toSet()
        listOf(images, sounds, fonts, videos).flatMap { it.listFiles()?.toList() ?: emptyList() }
            .filter { it.absolutePath !in used }.forEach { it.delete() }
    }

    fun newSpoken(): File = File(sounds, "${UUID.randomUUID()}.wav")

    fun newTune(): Pair<String, Long> {
        val file = File(sounds, "${UUID.randomUUID()}.wav")
        val tune = calmTune()
        writeWav(file, tune)
        return file.absolutePath to tune.size / 2 * 1000L / SAMPLE_RATE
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

    /** A picture to lay over the video. Saved as PNG so a logo keeps its transparent parts. */
    fun importSticker(uri: Uri): String {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > 1080) {
                val k = 1080f / largest
                decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val target = File(images, "${UUID.randomUUID()}.png")
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return target.absolutePath
    }

    /** Saves the picture a clip shows localMs into its scene, as it is in the file. */
    fun stillFrom(scene: Scene, localMs: Long): String {
        val target = File(images, "${UUID.randomUUID()}.jpg")
        val frame = VideoFrames(scene.video).use { it.at(scene.videoStartMs + localMs * scene.speed / 100) }
        target.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        frame.recycle()
        return target.absolutePath
    }
}
