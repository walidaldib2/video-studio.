package com.walid.videostudio

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Tracks for pictures, scene voices, texts, sounds and music against one time ruler. */
@OptIn(ExperimentalLayoutApi::class)
@UnstableApi
@Composable
fun Timeline(store: Store, project: Project, change: ((Project) -> Project) -> Unit, onClose: () -> Unit) {
    var playing by remember { mutableStateOf(false) }
    var timeMs by rememberSaveable { mutableLongStateOf(0L) }
    var selected by rememberSaveable { mutableStateOf("") }
    var zoom by rememberSaveable { mutableIntStateOf(56) }
    var message by remember { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val scope = rememberCoroutineScope()
    val total = project.totalMs
    val time = timeMs.coerceIn(0, maxOf(0, total - 1))
    if (playing) {
        Preview(project, time) { playing = false }
        return
    }
    BackHandler(onBack = onClose)
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.importSticker(uri) } }
                .onSuccess { path ->
                    val id = UUID.randomUUID().toString()
                    change { p -> p.copy(overlays = p.overlays + Overlay(id, path, timeMs.coerceIn(0, p.totalMs))) }
                    selected = id
                }
                .onFailure { message = "معرفتش أفتح الصورة" }
        }
    }
    val voice = rememberVoiceRecorder(store, { message = it }) { at, path, ms ->
        val id = UUID.randomUUID().toString()
        change { p ->
            val start = at.toLong().coerceIn(0, maxOf(0, p.totalMs - MIN_ITEM_MS))
            p.copy(clips = p.clips + Clip(id, path, start, minOf(ms, maxOf(MIN_ITEM_MS, p.totalMs - start)), ms))
        }
        selected = id
    }

    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.importAudio(uri) } }
                .onSuccess { (path, ms) ->
                    val id = UUID.randomUUID().toString()
                    change { p ->
                        val at = timeMs.coerceIn(0, maxOf(0, p.totalMs - MIN_ITEM_MS))
                        p.copy(clips = p.clips + Clip(id, path, at, minOf(ms, maxOf(MIN_ITEM_MS, p.totalMs - at)), ms))
                    }
                    selected = id
                }
                .onFailure { message = "معرفتش أقرأ ملف الصوت" }
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Picture at the playhead.
        val (index, local) = sceneAt(project.scenes, time)
        val scene = project.scenes.getOrNull(index)
        Box(Modifier.weight(1f).fillMaxWidth().wrapContentSize()
            .aspectRatio(project.width.toFloat() / project.height, matchHeightConstraintsFirst = project.aspect == 0)) {
            var shot by remember { mutableStateOf<Shot?>(null) }
            val look = listOf(scene?.copy(keys = emptyList(), videoStartMs = 0, videoMs = 0), project.scenes.getOrNull(index - 1), project.aspect, project.hd, project.filter,
                project.wordByWord, project.textSize, project.textPlace, project.textBox, project.effects, project.font, project.fontFile)
            LaunchedEffect(look) {
                if (scene != null) shot = runCatching { withContext(Dispatchers.IO) { loadShot(project, index) } }.getOrNull()
            }
            val atmosphere = remember(project.effects, project.aspect, project.hd) {
                if (project.effects == 1) Atmosphere(project.width, project.height) else null
            }
            val texts = remember(project.texts, project.overlays, project.aspect, project.hd, project.fontFile) { TextLayer(project) }
            val latestLocal by rememberUpdatedState(local)
            shot?.let { current -> if (scene != null) LiveVideo(scene, project, current) { latestLocal } }
            shot?.let { Stage(project, it, index, local, time, atmosphere, texts) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClose) { Text("رجوع") }
            Button({ playing = true }) { IconLabel(Icons.Rounded.PlayArrow, "تشغيل") }
            Text("%.1f / %.1f ث".format(time / 1000f, total / 1000f), Modifier.weight(1f).padding(horizontal = 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            UndoButtons()
            Spacer(Modifier.weight(1f))
            TextButton({ zoom = maxOf(24, zoom - 16) }) { Text("−") }
            TextButton({ zoom = minOf(136, zoom + 16) }) { Text("+") }
        }

        // Time runs left to right even though the app is right to left.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val density = LocalDensity.current
            val pxPerMs = with(density) { zoom.dp.toPx() } / 1000f
            fun width(ms: Long) = (ms * zoom / 1000f).dp
            val end = maxOf(total, project.texts.maxOfOrNull { it.startMs + it.durationMs } ?: 0, project.overlays.maxOfOrNull { it.startMs + it.durationMs } ?: 0)
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Ruler: tap or drag to move the playhead.
                Box(Modifier.width(width(end) + 48.dp).height(30.dp).background(Color(0xFF2A2620)).testTag("ruler")
                    .pointerInput(pxPerMs, total) {
                        detectTapGestures { timeMs = (it.x / pxPerMs).toLong().coerceIn(0, total) }
                    }
                    .pointerInput(pxPerMs, total) {
                        detectHorizontalDragGestures { pointer, _ ->
                            pointer.consume()
                            timeMs = (pointer.position.x / pxPerMs).toLong().coerceIn(0, total)
                        }
                    }) {
                    for (second in 0..(end / 1000).toInt() step (if (zoom < 48) 5 else 1)) {
                        Text("$second", Modifier.offset(x = width(second * 1000L)), fontSize = 10.sp)
                    }
                    Box(Modifier.offset(x = width(time)).width(3.dp).fillMaxHeight().background(Color.Red))
                }
                Track("صور", width(end)) {
                    var start = 0L
                    project.scenes.forEachIndexed { i, s ->
                        key(s.id) {
                        Block("scene-${s.id}", width(start), width(s.durationMs), "${i + 1} • %.1fث".format(s.durationMs / 1000f), Color(0xFF6B5524),
                            if (choosing) s.id in chosen else selected == s.id, {
                                if (choosing) chosen = if (s.id in chosen) chosen - s.id else chosen + s.id
                                else {
                                    selected = s.id
                                    timeMs = project.scenes.take(i).sumOf { it.durationMs }
                                }
                            },
                            // The end of a scene without a voice can be dragged to whole seconds.
                            onStart = if (s.video.isEmpty() || choosing) null else { ms ->
                                change { p -> p.copy(scenes = p.scenes.map { if (it.id == s.id) it.videoTrimmedStart(ms * it.speed / 100) else it }) }
                            },
                            onEnd = if (choosing) null else if (s.video.isNotEmpty()) { ms ->
                                change { p -> p.copy(scenes = p.scenes.map { if (it.id == s.id) it.videoStretched(ms * it.speed / 100) else it }) }
                            } else if (s.audio.isNotEmpty()) null else { ms ->
                                change { p ->
                                    p.copy(scenes = p.scenes.map {
                                        if (it.id == s.id) it.copy(seconds = (it.seconds + (ms / 1000).toInt()).coerceIn(1, 60)) else it
                                    })
                                }
                            }, step = if (s.video.isEmpty()) 1000 else 100, pxPerMs = pxPerMs, image = s.image,
                            onDrop = if (choosing) null else { shift ->
                                change { p ->
                                    val from = p.scenes.indexOfFirst { it.id == s.id }
                                    p.copy(scenes = p.scenes.moved(from, dropIndex(p.scenes, from, shift)))
                                }
                            })
                        }
                        start += s.durationMs
                    }
                }
                Track("كلام المشاهد", width(end)) {
                    var start = 0L
                    project.scenes.forEach { s ->
                        if (s.audio.isNotEmpty()) Block("voice-${s.id}", width(start), width(s.durationMs), s.text,
                            Color(0xFF24556B), selected == s.id, { selected = s.id }, pxPerMs = pxPerMs,
                            behind = { Wave(s.audio, s.audioStartMs, s.durationMs, "wave-${s.id}") })
                        start += s.durationMs
                    }
                }
                Track("صور ولوجو فوق", width(end)) {
                    project.overlays.forEach { o ->
                        fun edit(f: (Overlay) -> Overlay) =
                            change { p -> p.copy(overlays = p.overlays.map { if (it.id == o.id) f(it) else it }) }
                        Block("over-${o.id}", width(o.startMs), width(o.durationMs), "صورة", Color(0xFF2D5A6B),
                            selected == o.id, { selected = o.id; timeMs = o.startMs + minOf(500, o.durationMs / 2) },
                            onMove = { ms -> edit { it.movedBy(ms) } }, onEnd = { ms -> edit { it.stretched(ms) } },
                            pxPerMs = pxPerMs)
                    }
                }
                Track("نصوص", width(end)) {
                    project.texts.forEach { t ->
                        fun edit(f: (TextItem) -> TextItem) =
                            change { p -> p.copy(texts = p.texts.map { if (it.id == t.id) f(it) else it }) }
                        Block("text-${t.id}", width(t.startMs), width(t.durationMs), t.text, Color(0xFF5A2D6B),
                            selected == t.id, { selected = t.id; timeMs = t.startMs + minOf(500, t.durationMs / 2) },
                            onMove = { ms -> edit { it.movedBy(ms) } }, onEnd = { ms -> edit { it.stretched(ms) } },
                            pxPerMs = pxPerMs)
                    }
                }
                // Overlapping sounds get rows of their own.
                val rows = mutableListOf<MutableList<Clip>>()
                project.clips.sortedBy { it.startMs }.forEach { c ->
                    val row = rows.find { it.last().startMs + it.last().durationMs <= c.startMs }
                    if (row != null) row.add(c) else rows.add(mutableListOf(c))
                }
                rows.ifEmpty { listOf(emptyList<Clip>()) }.forEach { row ->
                    Track("أصوات", width(end)) {
                        row.forEach { c ->
                            fun edit(f: (Clip) -> Clip) =
                                change { p -> p.copy(clips = p.clips.map { if (it.id == c.id) f(it) else it }) }
                            Block("clip-${c.id}", width(c.startMs), width(c.durationMs), "♪", Color(0xFF2D6B45),
                                selected == c.id, { selected = c.id; timeMs = c.startMs },
                                onMove = { ms -> edit { it.movedBy(ms) } }, onStart = { ms -> edit { it.trimmedStart(ms) } },
                                onEnd = { ms -> edit { it.stretched(ms) } }, pxPerMs = pxPerMs,
                                behind = { Wave(c.path, c.trimMs, c.durationMs, "wave-${c.id}") })
                        }
                    }
                }
                Track("موسيقى الخلفية", width(end)) {
                    if (project.music.isNotEmpty()) Block("music", 0.dp, width(total), "موسيقى الخلفية",
                        Color(0xFF6B3A2D), false, {}, pxPerMs = pxPerMs,
                        behind = { Wave(project.music, 0, total, "wave-music", loop = true) })
                }
            }
        }

        // Tools for whatever is selected.
        Column(Modifier.fillMaxWidth().heightIn(max = 210.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    val id = UUID.randomUUID().toString()
                    change { p -> p.copy(texts = p.texts + TextItem(id, "اكتب هنا", time)) }
                    selected = id
                }) { Text("+ نص") }
                OutlinedButton({ pickSound.launch("audio/*") }) { IconLabel(Icons.Rounded.MusicNote, "+ صوت أو مؤثر") }
                OutlinedButton({ pickSticker.launch("image/*") }) { IconLabel(Icons.Rounded.Image, "+ صورة أو لوجو فوق") }
                FilterChip(choosing, {
                    choosing = !choosing
                    chosen = emptyList()
                }, { Text("تحديد كذا مشهد") },
                    leadingIcon = { Icon(Icons.Rounded.Checklist, null, Modifier.size(18.dp)) })
                // The recording is placed where the red line was when it started.
                OutlinedButton({ voice.toggle(voice.recordingFor.ifEmpty { time.toString() }) }) {
                    if (voice.recordingFor.isEmpty()) IconLabel(Icons.Rounded.Mic, "سجل عند الخط")
                    else IconLabel(Icons.Rounded.Stop, "إيقاف التسجيل")
                }
            }
            if (message.isNotEmpty()) Text(message)
            val over = project.overlays.find { it.id == selected }
            val text = project.texts.find { it.id == selected }
            val clip = project.clips.find { it.id == selected }
            val at = project.scenes.indexOfFirst { it.id == selected }
            if (choosing) {
                val ids = chosen.toSet()
                val picked = project.scenes.filter { it.id in ids }
                fun all(f: (Scene) -> Scene) = change { p -> p.copy(scenes = p.scenes.changed(ids, f)) }
                Text("دوس على المشاهد اللي عايزها. اخترت ${picked.size}")
                Row {
                    TextButton({ chosen = project.scenes.map { it.id } }) { Text("الكل") }
                    TextButton({ change { p -> p.copy(scenes = p.scenes.duplicated(ids) { UUID.randomUUID().toString() }) } },
                        enabled = picked.isNotEmpty()) { Text("انسخهم") }
                    TextButton({
                        change { p -> p.copy(scenes = p.scenes.without(ids)) }
                        chosen = emptyList()
                    }, enabled = picked.isNotEmpty() && picked.size < project.scenes.size) { Text("امسحهم") }
                }
                if (picked.isNotEmpty()) {
                    // A chip is marked only when all chosen scenes share it.
                    fun shared(value: (Scene) -> Int) = picked.map(value).distinct().singleOrNull() ?: -1
                    Text("الانتقال")
                    Chips(TRANSITION_NAMES, shared { it.transition }) { n -> all { it.copy(transition = n) } }
                    Text("الحركة")
                    Chips(listOf("تلقائي") + MOVE_NAMES.drop(1), shared { if (it.keys.isEmpty()) it.move + 1 else -1 }) { n ->
                        all { it.copy(move = n - 1, keys = emptyList()) }
                    }
                    if (picked.size > 1) OutlinedButton({ all { it.withColoursOf(picked.first()) } }) {
                        Text("ألوان أول مشهد مختار للباقي")
                    }
                }
            } else if (over != null) {
                fun edit(f: (Overlay) -> Overlay) =
                    change { p -> p.copy(overlays = p.overlays.map { if (it.id == over.id) f(it) else it }) }
                Text("الحجم")
                Slider(over.width, { v -> edit { it.copy(width = v) } }, valueRange = 0.1f..1f)
                Text("الشفافية")
                Slider(over.opacity, { v -> edit { it.copy(opacity = v) } }, valueRange = 0.1f..1f)
                Text("المكان: يمين وشمال")
                Slider(over.x, { v -> edit { it.copy(x = v) } }, valueRange = 0f..1f)
                Text("المكان: فوق وتحت")
                Slider(over.y, { v -> edit { it.copy(y = v) } }, valueRange = 0f..1f)
                Text("الظهور والاختفاء")
                Chips(ITEM_ANIM_NAMES, over.anim) { n -> edit { it.copy(anim = n) } }
                Row {
                    TextButton({ edit { it.copy(startMs = 0, durationMs = total) } }) { Text("طول الفيديو كله") }
                    TextButton({ change { p -> p.copy(overlays = p.overlays.filterNot { it.id == over.id }) } }) { Text("امسح") }
                }
            } else if (text != null) {
                fun edit(f: (TextItem) -> TextItem) =
                    change { p -> p.copy(texts = p.texts.map { if (it.id == text.id) f(it) else it }) }
                OutlinedTextField(text.text, { v -> edit { it.copy(text = v) } }, label = { Text("الكلام") },
                    modifier = Modifier.fillMaxWidth().testTag("item-text"))
                Text("الحجم")
                Chips(ITEM_SIZE_NAMES, text.size) { n -> edit { it.copy(size = n) } }
                Text("اللون")
                Chips(ITEM_COLOR_NAMES, text.color) { n -> edit { it.copy(color = n) } }
                Text("الخط")
                Chips(fontNames(project), text.font) { n -> edit { it.copy(font = n) } }
                Text("الظهور والاختفاء")
                Chips(ITEM_ANIM_NAMES, text.anim) { n -> edit { it.copy(anim = n) } }
                Text("المكان: يمين وشمال")
                Slider(text.x, { v -> edit { it.copy(x = v) } }, valueRange = 0.1f..0.9f)
                Text("المكان: فوق وتحت")
                Slider(text.y, { v -> edit { it.copy(y = v) } }, valueRange = 0.05f..0.95f)
                Row {
                    TextButton({
                        val copy = text.copy(id = UUID.randomUUID().toString(), startMs = text.startMs + text.durationMs)
                        change { p -> p.copy(texts = p.texts + copy) }
                        selected = copy.id
                    }) { Text("نسخة") }
                    TextButton({ change { p -> p.copy(texts = p.texts.filterNot { it.id == text.id }) } }) { Text("امسح النص") }
                }
            } else if (clip != null) {
                fun edit(f: (Clip) -> Clip) =
                    change { p -> p.copy(clips = p.clips.map { if (it.id == clip.id) f(it) else it }) }
                Text("مستوى الصوت")
                Chips(VOLUME_STEPS.map { "$it%" }, VOLUME_STEPS.indexOf(clip.volume)) { n -> edit { it.copy(volume = VOLUME_STEPS[n]) } }
                val fades = FADE_STEPS.map { "${it / 1000f} ث" }
                Text("دخول تدريجي")
                Chips(fades, FADE_STEPS.indexOf(clip.fadeInMs)) { n -> edit { it.copy(fadeInMs = FADE_STEPS[n]) } }
                Text("خروج تدريجي")
                Chips(fades, FADE_STEPS.indexOf(clip.fadeOutMs)) { n -> edit { it.copy(fadeOutMs = FADE_STEPS[n]) } }
                Row {
                    TextButton({
                        val halves = clip.splitAt(time, UUID.randomUUID().toString())
                        if (halves == null) message = "حط الخط الأحمر جوه الصوت الأول"
                        else change { p -> p.copy(clips = p.clips.flatMap { if (it.id == clip.id) halves.toList() else listOf(it) }) }
                    }) { Text("قص عند الخط الأحمر") }
                    TextButton({
                        val copy = clip.copy(id = UUID.randomUUID().toString(), startMs = clip.startMs + clip.durationMs)
                        change { p -> p.copy(clips = p.clips + copy) }
                        selected = copy.id
                    }) { Text("نسخة") }
                    TextButton({ change { p -> p.copy(clips = p.clips.filterNot { it.id == clip.id }) } }) { Text("امسح") }
                }
            } else if (at >= 0) {
                val s = project.scenes[at]
                fun edit(f: (Scene) -> Scene) =
                    change { p -> p.copy(scenes = p.scenes.map { if (it.id == s.id) f(it) else it }) }
                Text("مشهد ${at + 1}")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({ change { it.copy(scenes = it.scenes.moved(at, at - 1)) } }, enabled = at > 0) { Text("قدّمه") }
                    TextButton({ change { it.copy(scenes = it.scenes.moved(at, at + 1)) } },
                        enabled = at < project.scenes.lastIndex) { Text("أخّره") }
                    TextButton({
                        val halves = splitScene(s, UUID.randomUUID().toString())
                        if (halves == null) message = "المشهد أقصر من ثانيتين"
                        else change { p -> p.copy(scenes = p.scenes.flatMap { if (it.id == s.id) halves.toList() else listOf(it) }) }
                    }) { Text("قسّم") }
                    TextButton({
                        change { p ->
                            p.copy(scenes = p.scenes.flatMap {
                                if (it.id == s.id) listOf(it, it.copy(id = UUID.randomUUID().toString())) else listOf(it)
                            })
                        }
                    }) { Text("نسخة") }
                    TextButton({ change { p -> p.copy(scenes = p.scenes.filterNot { it.id == s.id }) } },
                        enabled = project.scenes.size > 1) { Text("امسح") }
                }
                if (s.video.isNotEmpty()) {
                    Text("صوت الفيديو (0 = مكتوم)")
                    Chips(VIDEO_VOLUMES.map { "$it%" }, VIDEO_VOLUMES.indexOf(s.videoVolume)) { n ->
                        edit { it.copy(videoVolume = VIDEO_VOLUMES[n]) }
                    }
                }
                if (s.video.isNotEmpty()) OutlinedButton({
                    val local = time - project.scenes.take(at).sumOf { it.durationMs }
                    if (freezeAt(s, local, "", "a", "b") == null) {
                        message = if (s.audio.isNotEmpty()) "شيل التسجيل من المشهد الأول"
                        else "حط الخط الأحمر جوه المقطع، بعيد عن طرفيه"
                    } else scope.launch {
                        runCatching { withContext(Dispatchers.IO) { store.stillFrom(s, local) } }
                            .onSuccess { still ->
                                val stillId = UUID.randomUUID().toString()
                                change { p ->
                                    p.copy(scenes = p.scenes.flatMap {
                                        if (it.id != s.id) listOf(it)
                                        else freezeAt(it, local, still, stillId, UUID.randomUUID().toString()) ?: listOf(it)
                                    })
                                }
                                selected = stillId
                                message = "اللقطة اتجمدت ثانيتين"
                            }
                            .onFailure { message = "معرفتش آخد اللقطة" }
                    }
                }) { IconLabel(Icons.Rounded.AcUnit, "جمّد اللقطة عند الخط") }
                AdjustTools(s, ::edit)
                Text("الحركة")
                Chips(listOf("تلقائي") + MOVE_NAMES.drop(1), if (s.keys.isEmpty()) s.move + 1 else -1) { n ->
                    edit { it.copy(move = n - 1, keys = emptyList()) }
                }
                if (s.keys.isEmpty()) {
                    OutlinedButton({ edit { it.copy(keys = listOf(Key(0f), Key(1f, zoom = 1.25f))) } }) { Text("حركة على مزاجي") }
                } else {
                    // Moving a slider changes the point at the red line, or makes one there.
                    val start = project.scenes.take(at).sumOf { it.durationMs }
                    val now = ((time - start).toFloat() / s.durationMs).coerceIn(0f, 1f)
                    val pose = poseAt(s.keys, now)
                    Text("نقاط الحركة (دوس على نقطة عشان تروحلها):")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        s.keys.forEach { k ->
                            FilterChip(kotlin.math.abs(k.at - now) < KEY_GAP,
                                { timeMs = start + (k.at * (s.durationMs - 1)).toLong() },
                                { Text("%.1f ث".format(k.at * s.durationMs / 1000f)) })
                        }
                    }
                    Text("تقريب")
                    Slider(pose.zoom, { v -> edit { it.withKey(now) { k -> k.copy(zoom = v) } } }, valueRange = 1f..2.5f,
                        modifier = Modifier.testTag("key-zoom"))
                    Text("تدوير")
                    Slider(pose.rot, { v -> edit { it.withKey(now) { k -> k.copy(rot = v) } } }, valueRange = -30f..30f)
                    Text("يمين وشمال (بعد التقريب)")
                    Slider(pose.x, { v -> edit { it.withKey(now) { k -> k.copy(x = v) } } }, valueRange = -1f..1f)
                    Text("فوق وتحت (بعد التقريب)")
                    Slider(pose.y, { v -> edit { it.withKey(now) { k -> k.copy(y = v) } } }, valueRange = -1f..1f)
                    Row {
                        TextButton({
                            edit { sc -> sc.copy(keys = sc.keys.filterNot { kotlin.math.abs(it.at - now) < KEY_GAP }) }
                        }) { Text("امسح النقطة دي") }
                        TextButton({ edit { it.copy(keys = emptyList()) } }) { Text("الغي حركتي") }
                    }
                }
                Text("الانتقال")
                Chips(TRANSITION_NAMES, s.transition) { n -> edit { it.copy(transition = n) } }
            } else {
                Text("دوس على أي حاجة في الخط الزمني عشان تعدلها. اسحبها عشان تحركها. المشهد: دوس مطوّل وبعدين اسحبه، واسحب طرفها الأبيض عشان تطولها أو تقصرها.")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(names: List<String>, selected: Int, pick: (Int) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { n, name -> FilterChip(selected == n, { pick(n) }, { Text(name) }) }
        }
    }
}

@Composable
private fun Track(name: String, width: androidx.compose.ui.unit.Dp, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.width(width + 48.dp).height(40.dp).background(Color(0xFF1C1915))) {
        Text(name, fontSize = 10.sp, color = Color.Gray)
        content()
    }
}

/** One item on a track. Only the selected item takes drags, so the others let the timeline scroll. */
@Composable
private fun BoxScope.Block(
    tag: String, x: androidx.compose.ui.unit.Dp, width: androidx.compose.ui.unit.Dp, label: String, color: Color,
    selected: Boolean, onTap: () -> Unit, onMove: ((Long) -> Unit)? = null, onStart: ((Long) -> Unit)? = null,
    onEnd: ((Long) -> Unit)? = null, step: Long = 10, pxPerMs: Float, image: String? = null,
    onDrop: ((Long) -> Unit)? = null, behind: @Composable () -> Unit = {}
) {
    // A long press picks the item up; it moves with the finger and settles when released.
    var carried by remember { mutableFloatStateOf(0f) }
    val drop by rememberUpdatedState(onDrop)
    val shift = with(LocalDensity.current) { carried.toDp() }
    Box(Modifier.offset(x = x + shift).zIndex(if (carried != 0f) 1f else 0f).width(width).fillMaxHeight()
        .padding(horizontal = 1.dp).background(color)
        .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent)
        .testTag(tag).clickable(onClick = onTap)
        .then(if (onDrop == null) Modifier else Modifier.pointerInput(pxPerMs) {
            detectDragGesturesAfterLongPress(
                onDragEnd = { drop?.invoke((carried / pxPerMs).toLong()); carried = 0f },
                onDragCancel = { carried = 0f }
            ) { pointer, amount -> pointer.consume(); carried += amount.x }
        })
        .then(if (selected && onMove != null) Modifier.dragTime(pxPerMs, step, onMove) else Modifier)
        .clipToBounds()) {
        if (image != null) {
            val thumbnail by produceState<android.graphics.Bitmap?>(null, image) {
                value = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(image, BitmapFactory.Options().apply { inSampleSize = 8 })
                }
            }
            thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        behind()
        Text(label, Modifier.align(Alignment.Center).padding(horizontal = 4.dp), fontSize = 11.sp, color = Color.White,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected && onStart != null) Box(Modifier.align(Alignment.CenterStart).width(16.dp).fillMaxHeight()
            .background(Color.White).testTag("start-$tag").dragTime(pxPerMs, step, onStart))
        if (selected && onEnd != null) Box(Modifier.align(Alignment.CenterEnd).width(16.dp).fillMaxHeight()
            .background(Color.White).testTag("end-$tag").dragTime(pxPerMs, step, onEnd))
    }
}

/** Turns a horizontal drag into whole steps of time, keeping the remainder for the next movement. */
@Composable
private fun Modifier.dragTime(pxPerMs: Float, step: Long, apply: (Long) -> Unit): Modifier {
    val latest by rememberUpdatedState(apply)
    return pointerInput(pxPerMs, step) {
        var rest = 0f
        detectHorizontalDragGestures(onDragStart = { rest = 0f }) { pointer, amount ->
            pointer.consume()
            rest += amount / pxPerMs
            val steps = (rest / step).toLong()
            if (steps != 0L) {
                rest -= steps * step
                latest(steps * step)
            }
        }
    }
}
