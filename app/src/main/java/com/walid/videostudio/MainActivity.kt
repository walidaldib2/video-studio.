package com.walid.videostudio

import androidx.compose.foundation.horizontalScroll
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val SCRIPT_PROMPT = """اكتب سكريبت فيديو تيك توك مدته 45-50 ثانية بالعامية المصرية عن: [الموضوع]
ابدأ بخطاف قوي، بعده المشكلة، ثم الحل، وخاتمة.
قسمه لحوالي 15 مشهد بالشكل ده بالظبط:

مشهد 1
التعليق: (الجملة اللي هتتقال)
العنوان: (عنوان كبير قصير، أو لا)
الصورة: (وصف المشهد بالإنجليزي)
"""

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        if (savedInstanceState == null && !ExportJob.state.running) store.deleteUnusedImages(store.load())
        setContent {
            StudioTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.safeDrawingPadding()) { App(store) }
                    }
                }
            }
        }
    }

    @Composable
    private fun App(store: Store) {
        var projects by remember { mutableStateOf(store.load()) }
        var openId by rememberSaveable { mutableStateOf<String?>(null) }
        // A video that was just made from pictures opens already playing.
        var playId by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        var note by remember { mutableStateOf("") }
        fun update(next: List<Project>) {
            projects = next
            store.save(next)
        }
        val open = projects.find { it.id == openId }
        if (open == null) {
            ProjectList(projects, onOpen = { openId = it }, onCreate = { name ->
                val p = Project(UUID.randomUUID().toString(), name, effects = 1)
                update(projects + p)
                openId = p.id
            }, onCartoon = { brand, script, voice ->
                scope.launch {
                    note = "بيرسم الفيديو..."
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val parsed = parseCartoon(script)
                            check(parsed.isNotEmpty())
                            val empty = Project(UUID.randomUUID().toString(), brand.ifEmpty { parsed.first().text.take(30) },
                                brand = brand)
                            val sound = voice?.let { store.importAudio(it) }
                            empty.copy(
                                scenes = cartoonScenes(parsed, store.newStage(empty.width, empty.height), brand, sound?.second ?: 0) {
                                    UUID.randomUUID().toString()
                                },
                                clips = listOfNotNull(sound?.let { (path, ms) -> Clip(UUID.randomUUID().toString(), path, 0, ms, ms) }),
                                music = if (sound == null) store.newTune().first else "", musicVolume = 60
                            )
                        }
                    }.onSuccess { update(projects + it); playId = it.id; openId = it.id; note = "" }
                        .onFailure { note = "معرفتش أقرا السكريبت أو الصوت" }
                }
            }, onStory = { brand, script, voice ->
                scope.launch {
                    note = "بيرسم القصة..."
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val parsed = parseStory(script)
                            check(parsed.isNotEmpty())
                            val empty = Project(UUID.randomUUID().toString(), brand.ifEmpty { "قصة متحركة" }, brand = brand)
                            val sound = voice?.let { store.importAudio(it) }
                            empty.copy(
                                scenes = storyScenes(parsed, store.newStage(empty.width, empty.height), sound?.second ?: 0) {
                                    UUID.randomUUID().toString()
                                },
                                clips = listOfNotNull(sound?.let { (path, ms) -> Clip(UUID.randomUUID().toString(), path, 0, ms, ms) }),
                                music = store.newTune().first, musicVolume = if (sound != null) 30 else 60
                            )
                        }
                    }.onSuccess { update(projects + it); playId = it.id; openId = it.id; note = "" }
                        .onFailure { note = "معرفتش أقرا السكريبت أو الصوت" }
                }
            }, onRace = { caption, boss, leader, brand ->
                scope.launch {
                    note = "بيرسم الفيديو..."
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val empty = Project(UUID.randomUUID().toString(), caption.ifBlank { "$leader و$boss" }, brand = brand)
                            val tune = store.newTune().first
                            empty.copy(music = tune, musicVolume = 75, scenes = raceScenes(
                                store.newCurtain(empty.width, empty.height), caption, boss, leader, brand
                            ) { UUID.randomUUID().toString() })
                        }
                    }.onSuccess { update(projects + it); openId = it.id; note = "" }
                        .onFailure { note = "معرفتش أعمل الفيديو: اتأكد إن فيه مساحة" }
                }
            }, onPictures = { uris, voice, brand, script ->
                scope.launch {
                    note = "بيعمل الفيديو..."
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val images = uris.map { store.importImage(it) }
                            val sound = voice?.let { store.importAudio(it) }
                            var made = Project(UUID.randomUUID().toString(), brand.ifEmpty { "فيديو جديد" },
                                effects = 1, textSize = 0, brand = brand)
                            made = made.copy(music = store.newTune().first, musicVolume = if (sound != null) 30 else 75)
                            val scenes = pictureScenes(images, script, sound?.second ?: 0) { UUID.randomUUID().toString() }
                            made = made.copy(scenes = scenes, clips = listOfNotNull(sound?.let { (path, ms) ->
                                Clip(UUID.randomUUID().toString(), path, 0, ms, ms)
                            }))
                            if (brand.isEmpty()) made else made.copy(scenes = made.scenes +
                                Scene(UUID.randomUUID().toString(), store.newEndCard(brand, "تابعنا للمزيد", made),
                                    move = 0, strength = 0, transition = FADE))
                        }
                    }.onSuccess { update(projects + it); playId = it.id; openId = it.id; note = "" }
                        .onFailure { note = "معرفتش أفتح الصور أو الصوت" }
                }
            }, onRename = { id, name ->
                update(projects.map { if (it.id == id) it.copy(name = name) else it })
            }, onDelete = { id -> update(projects.filterNot { it.id == id }) },
                // The copy shares the media files; they are kept while any project uses them.
                onCopy = { p -> update(projects + p.copy(id = UUID.randomUUID().toString(), name = "${p.name} (نسخة)")) },
                onBackup = { p, uri ->
                    scope.launch {
                        note = "بيحفظ النسخة الاحتياطية..."
                        note = runCatching { withContext(Dispatchers.IO) { store.backup(p, uri) } }
                            .fold({ "النسخة الاحتياطية اتحفظت" }, { "معرفتش أحفظ النسخة: اتأكد إن فيه مساحة" })
                    }
                },
                onRestore = { uri ->
                    scope.launch {
                        note = "بيرجّع المشروع..."
                        runCatching { withContext(Dispatchers.IO) { store.restore(uri) } }
                            .onSuccess { update(projects + it); note = "المشروع رجع: ${it.name}" }
                            .onFailure { note = "الملف ده مش نسخة احتياطية سليمة" }
                    }
                }, note = note)
        } else {
            BackHandler { openId = null }
            val history = remember(open.id) { History() }
            fun replace(next: Project) = update(projects.map { if (it.id == next.id) next else it })
            fun current() = projects.first { it.id == open.id }
            CompositionLocalProvider(LocalUndo provides Undo(history.canUndo, history.canRedo,
                { history.undo(current())?.let(::replace) }, { history.redo(current())?.let(::replace) })) {
                Editor(store, open, playId == open.id, onPlaying = { playId = null }, onBack = { openId = null }) { change ->
                    val before = current()
                    val after = change(before)
                    history.record(before, after, SystemClock.uptimeMillis())
                    replace(after)
                }
            }
        }
    }

    @Composable
    private fun ProjectList(projects: List<Project>, onOpen: (String) -> Unit, onCreate: (String) -> Unit,
                            onCartoon: (String, String, Uri?) -> Unit,
                            onPictures: (List<Uri>, Uri?, String, String) -> Unit,
                            onStory: (String, String, Uri?) -> Unit,
                            onRace: (String, String, String, String) -> Unit,
                            onRename: (String, String) -> Unit, onDelete: (String) -> Unit, onCopy: (Project) -> Unit,
                            onBackup: (Project, Uri) -> Unit, onRestore: (Uri) -> Unit, note: String) {
        var name by rememberSaveable { mutableStateOf("") }
        var deleting by remember { mutableStateOf<Project?>(null) }
        var renaming by remember { mutableStateOf<Project?>(null) }
        var newName by remember { mutableStateOf("") }
        var saving by rememberSaveable { mutableStateOf("") }
        val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            val project = projects.find { it.id == saving }
            if (uri != null && project != null) onBackup(project, uri)
        }
        val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) onRestore(uri)
        }
        deleting?.let { p ->
            Confirm("مسح مشروع ${p.name}؟", onNo = { deleting = null }) { onDelete(p.id); deleting = null }
        }
        renaming?.let { p ->
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text("تغيير اسم المشروع") },
                text = { OutlinedTextField(newName, { newName = it }) },
                confirmButton = {
                    TextButton({ onRename(p.id, newName.trim()); renaming = null }, enabled = newName.isNotBlank()) { Text("حفظ") }
                },
                dismissButton = { TextButton({ renaming = null }) { Text("إلغاء") } }
            )
        }
        var drawing by rememberSaveable { mutableStateOf(false) }
        var telling by rememberSaveable { mutableStateOf(false) }
        if (telling) StoryDialog(onDismiss = { telling = false }) { brand, script, voice -> telling = false; onStory(brand, script, voice) }
        if (drawing) CartoonDialog(onDismiss = { drawing = false }) { brand, script, voice -> drawing = false; onCartoon(brand, script, voice) }
        var creating by rememberSaveable { mutableStateOf(false) }
        var picturing by rememberSaveable { mutableStateOf(false) }
        var racing by rememberSaveable { mutableStateOf(false) }
        var more by rememberSaveable { mutableStateOf(false) }
        if (racing) RaceDialog(onDismiss = { racing = false }) { caption, boss, leader, brand ->
            racing = false
            onRace(caption, boss, leader, brand)
        }
        if (picturing) PictureDialog(onDismiss = { picturing = false }) { uris, voice, brand, script ->
            picturing = false
            onPictures(uris, voice, brand, script)
        }
        if (creating) AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("مشروع جديد") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("اسم المشروع") }, singleLine = true) },
            confirmButton = {
                Button({ creating = false; onCreate(name.trim()); name = "" }, enabled = name.isNotBlank()) { Text("إنشاء") }
            },
            dismissButton = { TextButton({ creating = false }) { Text("إلغاء") } }
        )
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("VIDEO STUDIO", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                IconButton({ openBackup.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                    Icon(Icons.Rounded.Restore, "استرجاع مشروع من نسخة احتياطية")
                }
            }
            // One obvious way in; the other kinds of video stay out of the way until asked for.
            Button({ picturing = true }, Modifier.fillMaxWidth().height(72.dp), shape = MaterialTheme.shapes.large) {
                Icon(Icons.Rounded.AutoAwesome, null)
                Spacer(Modifier.width(10.dp))
                Text("اعمل فيديو", style = MaterialTheme.typography.titleLarge)
            }
            Button({ telling = true }, Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large) {
                IconLabel(Icons.Rounded.DirectionsRun, "قصة متحركة")
            }
            FilledTonalButton({ drawing = true }, Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large) {
                IconLabel(Icons.Rounded.Draw, "فيديو رسم متحرك من سكريبت")
            }
            TextButton({ more = !more }, Modifier.align(Alignment.CenterHorizontally)) {
                IconLabel(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, "أنواع تانية")
            }
            if (more) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ racing = true }, Modifier.weight(1f), shape = MaterialTheme.shapes.medium) {
                        IconLabel(Icons.Rounded.DirectionsRun, "مدير ولا قائد")
                    }
                    OutlinedButton({ creating = true }, Modifier.weight(1f), shape = MaterialTheme.shapes.medium) {
                        IconLabel(Icons.Rounded.Add, "مشروع جديد")
                    }
                }
            }
            if (note.isNotEmpty()) Text(note)
            Text(if (projects.isEmpty()) "لسه مفيش مشاريع. ابدأ من فوق." else "مشاريعي",
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(projects.asReversed(), key = { it.id }) { p ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(p.id) }) {
                        var menu by remember { mutableStateOf(false) }
                        val poster = sceneStill(p, 0, 270)
                        Box(Modifier.fillMaxWidth().aspectRatio(0.8f).background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center) {
                            if (poster != null) Image(poster.asImageBitmap(), null, Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop)
                            else Icon(Icons.Rounded.Movie, null, Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(start = 12.dp, top = 6.dp, bottom = 8.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text("${p.scenes.size} مشهد • ${"%.0f".format(p.totalMs / 1000f)} ث",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton({ menu = true }, Modifier.testTag("menu-${p.id}")) {
                                    Icon(Icons.Rounded.MoreVert, "خيارات المشروع")
                                }
                                DropdownMenu(menu, { menu = false }) {
                                    @Composable
                                    fun choice(icon: ImageVector, words: String, run: () -> Unit) = DropdownMenuItem(
                                        { Text(words) }, { menu = false; run() }, leadingIcon = { Icon(icon, null) })
                                    choice(Icons.Rounded.Edit, "تغيير الاسم") { newName = p.name; renaming = p }
                                    choice(Icons.Rounded.ContentCopy, "نسخ المشروع") { onCopy(p) }
                                    choice(Icons.Rounded.SaveAlt, "نسخة احتياطية") {
                                        saving = p.id; createBackup.launch("${p.name}.zip")
                                    }
                                    choice(Icons.Rounded.Delete, "مسح") { deleting = p }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Editor(store: Store, project: Project, playNow: Boolean, onPlaying: () -> Unit, onBack: () -> Unit,
                       change: ((Project) -> Project) -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var preparing by remember { mutableStateOf(false) }
        val job = ExportJob.state
        // Editing waits while pictures are being added or an export is running.
        val busy = preparing || job.running
        val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            ExportJob.start(context.applicationContext, project)
        }
        var message by remember { mutableStateOf("") }
        var settings by rememberSaveable { mutableStateOf(false) }
        var replacing by rememberSaveable { mutableStateOf("") }
        var deletingScene by remember { mutableStateOf<String?>(null) }
        deletingScene?.let { id ->
            Confirm("حذف المشهد؟", onNo = { deletingScene = null }) {
                change { p -> p.copy(scenes = p.scenes.filterNot { it.id == id }) }
                deletingScene = null
            }
        }

        var previewing by remember { mutableStateOf(playNow) }
        LaunchedEffect(Unit) { onPlaying() }
        var timeline by rememberSaveable { mutableStateOf(false) }
        var templates by remember { mutableStateOf(false) }
        var chosen by remember { mutableStateOf<Template?>(null) }
        var ending by remember { mutableStateOf(false) }
        var endTitle by rememberSaveable { mutableStateOf("") }
        var endLine by rememberSaveable { mutableStateOf("تابعنا للمزيد") }
        var scripting by remember { mutableStateOf(false) }
        var drawingHere by rememberSaveable { mutableStateOf(false) }
        var script by rememberSaveable { mutableStateOf("") }
        var expanded by rememberSaveable { mutableStateOf("") }
        val clipboard = LocalClipboardManager.current
        if (timeline && project.scenes.isNotEmpty()) {
            Timeline(store, project, change) { timeline = false }
            return
        }
        if (previewing) {
            Preview(project) { previewing = false }
            return
        }
        if (templates) AlertDialog(
            onDismissRequest = { templates = false },
            title = { Text("قوالب جاهزة") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TEMPLATES.forEach { t ->
                        OutlinedButton({ chosen = t; templates = false }, Modifier.fillMaxWidth()) {
                            Column {
                                Text(t.name, style = MaterialTheme.typography.titleMedium)
                                Text(t.about, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ templates = false }) { Text("إغلاق") } }
        )
        chosen?.let { t ->
            Confirm("تطبق قالب ${t.name}؟ هيغير الحركة والانتقال والألوان وشكل الكلام. الصور والكلام والصوت زي ما هم.",
                onNo = { chosen = null }) { change { t.applyTo(it) }; chosen = null }
        }
        if (ending) AlertDialog(
            onDismissRequest = { ending = false },
            title = { Text("كارت الختام") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(endTitle, { endTitle = it }, label = { Text("اسم صفحتك") })
                    OutlinedTextField(endLine, { endLine = it }, label = { Text("سطر تحته") })
                }
            },
            confirmButton = {
                TextButton({
                    ending = false
                    scope.launch {
                        val image = withContext(Dispatchers.IO) {
                            store.newEndCard(endTitle.trim(), endLine.trim(), project)
                        }
                        change { p ->
                            p.copy(scenes = p.scenes + Scene(UUID.randomUUID().toString(), image,
                                move = 0, strength = 0, transition = FADE))
                        }
                        message = "كارت الختام اتضاف في الآخر"
                    }
                }, enabled = endTitle.isNotBlank()) { Text("ضيف") }
            },
            dismissButton = { TextButton({ ending = false }) { Text("إلغاء") } }
        )
        val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) scope.launch {
                runCatching { withContext(Dispatchers.IO) { store.importFont(uri) } }
                    .onSuccess { path ->
                        change { it.copy(font = FILE_FONT, fontFile = path) }
                        message = "الخط اتضاف"
                    }
                    .onFailure { message = "الملف ده مش خط" }
            }
        }
        if (settings) AlertDialog(
            onDismissRequest = { settings = false },
            title = { Text("إعدادات الفيديو") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("المقاس")
                    Choices(ASPECT_NAMES, project.aspect) { n -> change { it.copy(aspect = n) } }
                    Text("الجودة")
                    Choices(listOf("720p", "1080p"), if (project.hd) 1 else 0) { n -> change { it.copy(hd = n == 1) } }
                    Text("اللمسة السينمائية (إضاءة وذرات دهبي وعنوان متحرك)")
                    Choices(listOf("من غير", "شغالة"), project.effects) { n -> change { it.copy(effects = n) } }
                    Text("سرعة الانتقال بين المشاهد")
                    Choices(TRANSITION_TIME_NAMES, TRANSITION_TIMES.indexOf(project.transitionMs)) { n ->
                        change { it.copy(transitionMs = TRANSITION_TIMES[n]) }
                    }
                    Text("الفلتر")
                    Choices(FILTER_NAMES, project.filter) { n -> change { it.copy(filter = n) } }
                    Text("مستوى الموسيقى (بتوطى لوحدها وقت الكلام)")
                    Choices(VOLUME_STEPS.map { "$it%" }, VOLUME_STEPS.indexOf(project.musicVolume)) { n ->
                        change { it.copy(musicVolume = VOLUME_STEPS[n]) }
                    }
                    Text("الترجمة")
                    Choices(listOf("جملة كاملة", "كلمة كلمة"), if (project.wordByWord) 1 else 0) { n ->
                        change { it.copy(wordByWord = n == 1) }
                    }
                    Text("خط العنوان والترجمة")
                    Choices(fontNames(project), project.font) { n -> change { it.copy(font = n) } }
                    TextButton({ pickFont.launch("*/*") }) { Text("هات خط من الموبايل (ملف ttf)") }
                    if (message.isNotEmpty()) Text(message)
                    Text("حجم الترجمة")
                    Choices(TEXT_SIZE_NAMES, project.textSize) { n -> change { it.copy(textSize = n) } }
                    Text("مكان الترجمة")
                    Choices(TEXT_PLACE_NAMES, project.textPlace) { n -> change { it.copy(textPlace = n) } }
                    Text("خلفية ورا الترجمة")
                    Choices(listOf("من غير", "بخلفية"), if (project.textBox) 1 else 0) { n -> change { it.copy(textBox = n == 1) } }
                }
            },
            confirmButton = { TextButton({ settings = false }) { Text("تم") } }
        )
        // An empty project has no pictures to give the script to, so the script draws the video.
        if (drawingHere) CartoonDialog(onDismiss = { drawingHere = false }) { brand, text, voice ->
            drawingHere = false
            scope.launch {
                preparing = true
                val made = withContext(Dispatchers.IO) {
                    runCatching {
                        val parsed = parseCartoon(text)
                        check(parsed.isNotEmpty())
                        val sound = voice?.let { store.importAudio(it) }
                        cartoonScenes(parsed, store.newStage(project.width, project.height), brand, sound?.second ?: 0) {
                            UUID.randomUUID().toString()
                        } to sound?.let { (path, ms) -> Clip(UUID.randomUUID().toString(), path, 0, ms, ms) }
                    }.getOrNull()
                }
                if (made == null) message = "معرفتش أقرا السكريبت"
                else change { it.copy(scenes = made.first, brand = brand, clips = it.clips + listOfNotNull(made.second)) }
                preparing = false
            }
        }
        if (scripting) AlertDialog(
            onDismissRequest = { scripting = false },
            title = { Text("سكريبت ChatGPT") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ضيف الصور الأول، وبعدين الصق السكريبت. كل مشهد هياخد عنوانه وترجمته بالترتيب.")
                    TextButton({ clipboard.setText(AnnotatedString(SCRIPT_PROMPT)) }) { Text("انسخ الطلب لـ ChatGPT") }
                    OutlinedTextField(script, { script = it }, label = { Text("الصق الرد هنا") },
                        modifier = Modifier.fillMaxWidth().height(180.dp))
                }
            },
            confirmButton = {
                TextButton({
                    val parsed = parseScript(script)
                    message = when {
                        parsed.isEmpty() -> "ملقتش مشاهد. استخدم الطلب الجاهز لـ ChatGPT."
                        parsed.size != project.scenes.size -> "السكريبت ${parsed.size} مشهد والصور ${project.scenes.size}"
                        else -> "اتوزع على ${parsed.size} مشهد"
                    }
                    change { p ->
                        p.copy(scenes = p.scenes.mapIndexed { i, scene ->
                            parsed.getOrNull(i)?.let { scene.copy(title = it.title, text = it.text) } ?: scene
                        })
                    }
                    scripting = false
                }) { Text("وزّع على المشاهد") }
            },
            dismissButton = { TextButton({ scripting = false }) { Text("إلغاء") } }
        )

        val voice = rememberVoiceRecorder(store, { message = it }) { id, path, ms ->
            change { p ->
                p.copy(scenes = p.scenes.map { if (it.id == id) it.copy(audio = path, audioMs = ms, audioStartMs = 0) else it })
            }
        }
        val recordingFor = voice.recordingFor

        // Block leaving the editor while a long operation runs.
        BackHandler(enabled = preparing) {}


        val addImages = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { uris ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            scope.launch {
                preparing = true
                val scenes = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        runCatching { Scene(UUID.randomUUID().toString(), store.importImage(uri)) }.getOrNull()
                    }
                }
                change { it.copy(scenes = it.scenes + scenes) }
                if (scenes.size < uris.size) message = "تعذر فتح ${uris.size - scenes.size} صورة"
                preparing = false
            }
        }
        val addVideos = rememberLauncherForActivityResult(PickMultipleVisualMedia(20)) { uris ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            scope.launch {
                preparing = true
                message = "بيضيف الفيديو..."
                val scenes = withContext(Dispatchers.IO) { uris.mapNotNull { uri -> runCatching { store.importVideo(uri) }.getOrNull() } }
                change { it.copy(scenes = it.scenes + scenes) }
                message = if (scenes.size < uris.size) "تعذر فتح ${uris.size - scenes.size} فيديو" else ""
                preparing = false
            }
        }
        val replaceImage = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            val id = replacing
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                preparing = true
                val path = withContext(Dispatchers.IO) { runCatching { store.importImage(uri) }.getOrNull() }
                if (path == null) message = "تعذر فتح الصورة"
                else change { p -> p.copy(scenes = p.scenes.map { if (it.id == id) it.copy(image = path) else it }) }
                preparing = false
            }
        }
        val imagesOnly = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        var audioFor by rememberSaveable { mutableStateOf("") }
        // An empty audioFor means the pick is the project's background music.
        val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            val id = audioFor
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                preparing = true
                val picked = withContext(Dispatchers.IO) { runCatching { store.importAudio(uri) }.getOrNull() }
                if (picked == null) message = "تعذر فتح ملف الصوت"
                else change { p ->
                    if (id.isEmpty()) p.copy(music = picked.first)
                    else p.copy(scenes = p.scenes.map {
                        if (it.id == id) it.copy(audio = picked.first, audioMs = picked.second, audioStartMs = 0) else it
                    })
                }
                preparing = false
            }
        }

        fun setScene(id: String, edit: (Scene) -> Scene) =
            change { p -> p.copy(scenes = p.scenes.map { if (it.id == id) edit(it) else it }) }

        val listState = rememberLazyListState()
        var dragging by remember { mutableStateOf("") }
        var dragY by remember { mutableFloatStateOf(0f) }
        val latest by rememberUpdatedState(project)
        val gap = with(LocalDensity.current) { 8.dp.toPx() }
        // Swaps once past the midpoint, gap included, so a swap is not undone by the next movement.
        // The order as of the last swap: several touch events can arrive before the screen redraws.
        var order by remember { mutableStateOf(emptyList<Scene>()) }
        fun dragBy(id: String, delta: Float) {
            dragY += delta
            val from = order.indexOfFirst { it.id == id }
            val to = if (dragY > 0) from + 1 else from - 1
            val visible = listState.layoutInfo.visibleItemsInfo
            val neighbour = order.getOrNull(to)
            // A neighbour that is off screen is assumed to be as tall as the dragged card.
            val other = visible.find { it.key == neighbour?.id }?.size ?: visible.find { it.key == id }?.size
            if (neighbour != null && other != null && kotlin.math.abs(dragY) > (other + gap) / 2f) {
                // Keep the scroll position: LazyColumn would otherwise follow the first visible card.
                listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                order = order.moved(from, to)
                change { it.copy(scenes = it.scenes.moved(from, to)) }
                dragY -= if (to > from) other + gap else -(other + gap)
            }
            val item = visible.find { it.key == id } ?: return
            val edge = item.offset + dragY
            if (edge < 0 && delta < 0 || edge + item.size > listState.layoutInfo.viewportEndOffset && delta > 0) {
                dragY += listState.dispatchRawDelta(delta)
            }
        }
        // The header scrolls with the scenes; the top bar, status and export stay pinned.
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack, enabled = !preparing) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "للمشاريع") }
                Column(Modifier.weight(1f)) {
                    Text(project.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${project.scenes.size} مشهد • ${"%.0f".format(project.scenes.sumOf { it.durationMs } / 1000f)} ثانية",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                UndoButtons()
            }
            val tall = (LocalConfiguration.current.screenHeightDp * 0.4f).dp
            LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "header") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val has = project.scenes.isNotEmpty() && !busy
                    // A large picture of the chosen scene; tapping it plays the video.
                    Box(Modifier.fillMaxWidth().height(tall).background(Color.Black, MaterialTheme.shapes.medium)
                        .clickable(enabled = has) { previewing = true }, contentAlignment = Alignment.Center) {
                        val shown = project.scenes.indexOfFirst { it.id == expanded }.coerceAtLeast(0)
                        val still = sceneStill(project, shown, 540)
                        if (still != null) Image(still.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp),
                            contentScale = ContentScale.Fit)
                        if (project.scenes.isEmpty()) Text("ابدأ من «+ صور» أو «+ فيديو»", color = Color.White)
                        else Surface(Modifier.align(Alignment.BottomCenter).padding(10.dp), shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.primary) {
                            Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconLabel(Icons.Rounded.PlayArrow, "معاينة")
                            }
                        }
                    }
                    ToolRow {
                        Tool(Icons.Rounded.AddPhotoAlternate, "+ صور", !busy) { addImages.launch(imagesOnly) }
                        Tool(Icons.Rounded.VideoCall, "+ فيديو", !busy) { addVideos.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }
                        Tool(Icons.Rounded.MusicNote, if (project.music.isEmpty()) "موسيقى" else "غيّر الموسيقى", !busy) { audioFor = ""; pickAudio.launch("audio/*") }
                        Tool(Icons.Rounded.ViewTimeline, "الخط الزمني", has) { timeline = true }
                    }
                    ToolRow {
                        Tool(Icons.Rounded.AutoAwesome, "قوالب", has) { templates = true }
                        Tool(Icons.Rounded.Description, "سكريبت", !busy) {
                            if (project.scenes.isEmpty()) drawingHere = true else scripting = true
                        }
                        Tool(Icons.Rounded.Flag, "الختام", has) { ending = true }
                        Tool(Icons.Rounded.Settings, "إعدادات", !busy) { settings = true }
                    }
                    // A project with its own recorded track already has a voice.
                    if (project.clips.isEmpty() && needsVoice(project).isNotEmpty()) OutlinedButton({
                        scope.launch {
                            preparing = true
                            message = "بيقرا الكلام..."
                            val lines = needsVoice(project).associate { it.id to spokenLine(it) }
                            val made = runCatching { speakArabic(context, lines, store::newSpoken) }.getOrNull()
                            if (!made.isNullOrEmpty()) change { p ->
                                p.copy(scenes = p.scenes.map { s ->
                                    made[s.id]?.let { (path, ms) -> s.copy(audio = path, audioMs = ms, audioStartMs = 0) } ?: s
                                })
                            }
                            message = if (made.isNullOrEmpty())
                                "معرفتش أعمل الصوت. من إعدادات الموبايل افتح «تحويل النص إلى كلام» ونزّل العربي."
                            else "اتعمل صوت لـ ${made.size} مشهد"
                            preparing = false
                        }
                    }, Modifier.fillMaxWidth(), enabled = !busy) { IconLabel(Icons.Rounded.RecordVoiceOver, "اقرا الكلام بصوت عربي") }
                    if (project.music.isEmpty() && project.scenes.isNotEmpty()) OutlinedButton({
                        scope.launch {
                            preparing = true
                            runCatching { withContext(Dispatchers.IO) { store.newTune() } }
                                .onSuccess { (path, _) -> change { it.copy(music = path) }; message = "الموسيقى اتضافت" }
                                .onFailure { message = "معرفتش أعمل الموسيقى: اتأكد إن فيه مساحة" }
                            preparing = false
                        }
                    }, Modifier.fillMaxWidth(), enabled = !busy) { IconLabel(Icons.Rounded.LibraryMusic, "موسيقى هادية من التطبيق") }
                    if (project.music.isNotEmpty()) TextButton({ change { it.copy(music = "") } }, enabled = !busy) { Text("إزالة الموسيقى") }
                    }
                }
                itemsIndexed(project.scenes, key = { _, s -> s.id }) { i, scene ->
                    val isOpen = expanded == scene.id
                    Card(
                        Modifier.fillMaxWidth().zIndex(if (dragging == scene.id) 1f else 0f)
                            .graphicsLayer { translationY = if (dragging == scene.id) dragY else 0f }
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier.fillMaxWidth().clickable { expanded = if (isOpen) "" else scene.id },
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (scene.cartoon) Box(Modifier.width(56.dp).height(96.dp)) {
                                    sceneStill(project, i, 160)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                } else Thumbnail(scene.image)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("مشهد ${i + 1}", color = MaterialTheme.colorScheme.primary)
                                    Text(scene.title.ifBlank { scene.text.ifBlank { "اضغط للتعديل" } }, maxLines = 2)
                                    Text(
                                        "${"%.1f".format(scene.durationMs / 1000f)} ث" +
                                            (if (scene.audio.isNotEmpty()) " • صوت" else "") +
                                            " • ${MOVE_NAMES[scene.move + 1]}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                                    Icon(
                                        Icons.Rounded.DragHandle, "اسحب للترتيب",
                                        Modifier.testTag("drag-${scene.id}").padding(8.dp).size(32.dp)
                                            .pointerInput(scene.id, busy) {
                                                if (!busy) detectDragGesturesAfterLongPress(
                                                    onDragStart = { order = latest.scenes; dragging = scene.id; dragY = 0f },
                                                    onDragEnd = { dragging = ""; dragY = 0f },
                                                    onDragCancel = { dragging = ""; dragY = 0f }
                                                ) { pointer, amount -> pointer.consume(); dragBy(scene.id, amount.y) }
                                            }
                                    )
                                }
                            }
                            if (isOpen) SceneTools(
                                scene, i, project.scenes.lastIndex, busy,
                                edit = { f -> setScene(scene.id, f) },
                                onUp = { change { it.copy(scenes = it.scenes.moved(i, i - 1)) } },
                                onDown = { change { it.copy(scenes = it.scenes.moved(i, i + 1)) } },
                                onSplit = {
                                    val parts = splitScene(scene, UUID.randomUUID().toString())
                                    if (parts == null) message = "المشهد أقصر من ثانيتين"
                                    else change { p -> p.copy(scenes = p.scenes.toMutableList().apply {
                                        set(i, parts.first)
                                        add(i + 1, parts.second)
                                    }) }
                                },
                                onDuplicate = {
                                    change { p -> p.copy(scenes = p.scenes.toMutableList().apply {
                                        add(i + 1, scene.copy(id = UUID.randomUUID().toString()))
                                    }) }
                                },
                                onImage = { replacing = scene.id; replaceImage.launch(imagesOnly) },
                                onAudio = { audioFor = scene.id; pickAudio.launch("audio/*") },
                                recording = recordingFor == scene.id,
                                onRecord = { voice.toggle(scene.id) },
                                onDelete = { deletingScene = scene.id }
                            )
                        }
                    }
                }
            }
            if (preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (job.running) {
                Text("جاري التصدير ${job.progress}% — تقدر تخرج من التطبيق")
                LinearProgressIndicator(progress = { job.progress / 100f }, modifier = Modifier.fillMaxWidth())
                TextButton({ ExportJob.cancel(context) }) { Text("إلغاء التصدير") }
            }
            if (job.projectId == project.id && job.message.isNotEmpty()) Text(job.message)
            if (message.isNotEmpty()) Text(message)

            Button(
                onClick = {
                    message = ""
                    // The export starts either way; the permission only shows its progress outside the app.
                    if (Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else ExportJob.start(context.applicationContext, project)
                },
                enabled = !busy && project.scenes.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("تصدير الفيديو ${ASPECT_NAMES[project.aspect]} • ${if (project.hd) "1080p" else "720p"}") }
            job.saved?.takeIf { job.projectId == project.id }?.let { uri ->
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(send, "مشاركة الفيديو"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("مشاركة الفيديو") }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun SceneTools(
        scene: Scene, i: Int, last: Int, busy: Boolean, edit: ((Scene) -> Scene) -> Unit,
        onUp: () -> Unit, onDown: () -> Unit, onSplit: () -> Unit, onDuplicate: () -> Unit,
        onImage: () -> Unit, onAudio: () -> Unit, recording: Boolean, onRecord: () -> Unit, onDelete: () -> Unit
    ) {
        if (scene.icon == STORY) {
            StoryTools(scene, busy, edit)
        } else if (scene.icon.startsWith(RACE)) {
            val names = scene.labels.split("|")
            OutlinedTextField(names.getOrElse(0) { "" }, { v -> edit { it.copy(labels = "${v.replace("|", "")}|${names.getOrElse(1) { "" }}") } },
                label = { Text("اسم اللي فوق") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(names.getOrElse(1) { "" }, { v -> edit { it.copy(labels = "${names.getOrElse(0) { "" }}|${v.replace("|", "")}") } },
                label = { Text("اسم اللي تحت") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
        } else if (scene.cartoon && scene.icon != END_ICON) {
            OutlinedTextField(
                scene.labels, { v -> edit { it.copy(labels = v) } },
                label = { Text("اللافتة") }, enabled = !busy, modifier = Modifier.fillMaxWidth()
            )
            Text("الرسمة")
            Choices(ICON_NAMES, ICON_NAMES.indexOf(scene.icon)) { n -> edit { it.copy(icon = ICON_NAMES[n]) } }
            Text("الشخصيات")
            Choices(listOf("واحد", "اتنين"), scene.people - 1) { n -> edit { it.copy(people = n + 1) } }
            Text("الإحساس")
            Choices(MOOD_NAMES, MOOD_NAMES.indexOf(scene.mood)) { n -> edit { it.copy(mood = MOOD_NAMES[n]) } }
        }
        OutlinedTextField(
            scene.title, { v -> edit { it.copy(title = v) } },
            label = { Text(if (scene.icon.startsWith(RACE)) "الجملة اللي تحت" else if (scene.cartoon) "جملة الختام" else "العنوان الكبير") },
            enabled = !busy, modifier = Modifier.fillMaxWidth()
        )
        if (!scene.cartoon) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!scene.yellow && !scene.red, { edit { it.copy(yellow = false, red = false) } }, { Text("أبيض") }, enabled = !busy)
            FilterChip(scene.yellow && !scene.red, { edit { it.copy(yellow = true, red = false) } }, { Text("أصفر") }, enabled = !busy)
            FilterChip(scene.red, { edit { it.copy(yellow = false, red = true) } }, { Text("أحمر") }, enabled = !busy)
        }
        OutlinedTextField(
            scene.text, { v -> edit { it.copy(text = v) } },
            label = { Text("الترجمة تحت") }, enabled = !busy, modifier = Modifier.fillMaxWidth()
        )
        Text("ظهور العنوان")
        Choices(TITLE_TIME_NAMES, scene.titleTime) { n -> edit { it.copy(titleTime = n) } }
        Text("مؤثر صوتي مع دخول المشهد")
        Choices(SFX_NAMES, scene.sfx) { n -> edit { it.copy(sfx = n) } }
        Text("حركة الكاميرا")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MOVE_NAMES.forEachIndexed { n, label ->
                FilterChip(scene.keys.isEmpty() && scene.move == n - 1, { edit { it.copy(move = n - 1, keys = emptyList()) } }, { Text(label) }, enabled = !busy)
            }
        }
        Text("قوة الحركة")
        Choices(STRENGTH_NAMES, scene.strength) { n -> edit { it.copy(strength = n) } }
        if (scene.audio.isNotEmpty()) {
            Text("مستوى صوتك في المشهد")
            Choices(VOLUME_STEPS.map { "$it%" }, VOLUME_STEPS.indexOf(scene.voiceVolume)) { n ->
                edit { it.copy(voiceVolume = VOLUME_STEPS[n]) }
            }
        }
        if (i > 0) {
            Text("دخول المشهد")
            Choices(TRANSITION_NAMES, scene.transition) { n -> edit { it.copy(transition = n) } }
        }
        Button(onRecord, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            IconLabel(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, if (recording) "إيقاف التسجيل" else "سجل صوتك")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onAudio, enabled = !busy) { Text(if (scene.audio.isEmpty()) "ملف صوت من الموبايل" else "تغيير الصوت") }
            if (scene.audio.isNotEmpty()) TextButton({ edit { it.copy(audio = "", audioMs = 0, audioStartMs = 0) } }, enabled = !busy) { Text("إزالة الصوت") }
        }
        if (scene.video.isNotEmpty()) {
            val source = scene.videoSourceMs.toFloat()
            Text("بداية المقطع: %.1f ث".format(scene.videoStartMs / 1000f))
            Slider(scene.videoStartMs.toFloat(), { v -> edit { it.videoTrimmedStart(v.toLong() - it.videoStartMs) } },
                valueRange = 0f..maxOf(1f, source), enabled = !busy)
            Text("طول المقطع: %.1f ث".format(scene.videoMs / 1000f))
            Slider(scene.videoMs.toFloat(), { v -> edit { it.videoStretched(v.toLong() - it.videoMs) } },
                valueRange = 0f..maxOf(1f, source), enabled = !busy)
            Text("صوت الفيديو (0 = مكتوم)")
            Choices(VIDEO_VOLUMES.map { "$it%" }, VIDEO_VOLUMES.indexOf(scene.videoVolume)) { n ->
                edit { it.copy(videoVolume = VIDEO_VOLUMES[n]) }
            }
        }
        var adjusting by rememberSaveable { mutableStateOf(false) }
        TextButton({ adjusting = !adjusting }) { IconLabel(Icons.Rounded.Tune, if (adjusting) "اقفل الألوان والاتجاه" else "الألوان والاتجاه والسرعة") }
        if (adjusting) AdjustTools(scene, edit)
        if (scene.audio.isEmpty() && scene.video.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("المدة")
            TextButton({ edit { it.copy(seconds = (it.seconds - 1).coerceAtLeast(1)) } }, enabled = !busy) { Text("−") }
            Text("${scene.seconds} ث")
            TextButton({ edit { it.copy(seconds = (it.seconds + 1).coerceAtMost(30)) } }, enabled = !busy) { Text("+") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(Icons.Rounded.ArrowUpward, "لفوق", !busy && i > 0, onUp)
            Action(Icons.Rounded.ArrowDownward, "لتحت", !busy && i < last, onDown)
            Action(Icons.Rounded.ContentCut, "تقسيم", !busy && scene.durationMs >= 2000, onSplit)
            Action(Icons.Rounded.ContentCopy, "تكرار", !busy, onDuplicate)
            if (scene.video.isEmpty()) Action(Icons.Rounded.Image, "تغيير الصورة", !busy, onImage)
            Action(Icons.Rounded.Delete, "حذف", !busy, onDelete)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Choices(names: List<String>, selected: Int, pick: (Int) -> Unit) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { n, name -> FilterChip(selected == n, { pick(n) }, { Text(name) }) }
        }
    }

    @Composable
    private fun PictureDialog(onDismiss: () -> Unit, onMake: (List<Uri>, Uri?, String, String) -> Unit) {
        var images by remember { mutableStateOf(emptyList<Uri>()) }
        var voice by remember { mutableStateOf<Uri?>(null) }
        var brand by rememberSaveable { mutableStateOf("") }
        var script by rememberSaveable { mutableStateOf("") }
        val clipboard = LocalClipboardManager.current
        val pickImages = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) images = it }
        val pickVoice = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) voice = it }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("فيديو من صور") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ clipboard.setText(AnnotatedString(PICTURE_PROMPT)) }) { Text("1. انسخ الطلب لـ ChatGPT") }
                    OutlinedButton({ pickImages.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth()) {
                        Text(if (images.isEmpty()) "2. اختار الصور بالترتيب" else "اخترت ${images.size} صورة")
                    }
                    OutlinedTextField(script, { script = it }, label = { Text("3. الصق السكريبت") }, minLines = 3,
                        maxLines = 6, modifier = Modifier.fillMaxWidth())
                    OutlinedButton({ pickVoice.launch("audio/*") }, Modifier.fillMaxWidth()) {
                        Text(if (voice == null) "4. ملف الصوت (لو عندك)" else "الصوت اتضاف")
                    }
                    OutlinedTextField(brand, { brand = it }, label = { Text("اسم صفحتك") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button({ onMake(images, voice, brand.trim(), script) }, enabled = images.isNotEmpty()) { Text("اعمل الفيديو") }
            },
            dismissButton = { TextButton(onDismiss) { Text("إلغاء") } }
        )
    }

    @Composable
    private fun RaceDialog(onDismiss: () -> Unit, onMake: (String, String, String, String) -> Unit) {
        var caption by rememberSaveable { mutableStateOf("كن قائداً وليس مديراً") }
        var boss by rememberSaveable { mutableStateOf("المدير") }
        var leader by rememberSaveable { mutableStateOf("القائد") }
        var brand by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("مدير ولا قائد") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("فيديو رسوم بيتعمل لوحده: نفس العقبات فوق وتحت، وكل واحد بيتصرف بطريقته.")
                    OutlinedTextField(caption, { caption = it }, label = { Text("الجملة اللي تحت") })
                    OutlinedTextField(boss, { boss = it }, label = { Text("اسم اللي فوق") }, singleLine = true)
                    OutlinedTextField(leader, { leader = it }, label = { Text("اسم اللي تحت") }, singleLine = true)
                    OutlinedTextField(brand, { brand = it }, label = { Text("اسم صفحتك") }, singleLine = true)
                }
            },
            confirmButton = { Button({ onMake(caption.trim(), boss.trim(), leader.trim(), brand.trim()) }) { Text("اعمل الفيديو") } },
            dismissButton = { TextButton(onDismiss) { Text("إلغاء") } }
        )
    }

    @Composable
    private fun StoryDialog(onDismiss: () -> Unit, onMake: (String, String, Uri?) -> Unit) {
        var voice by remember { mutableStateOf<Uri?>(null) }
        val pickVoice = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) voice = it }
        var brand by rememberSaveable { mutableStateOf("") }
        var script by rememberSaveable { mutableStateOf("") }
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("قصة متحركة") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("شخصيات بتتحرك. الصق القصة، أو جرب المثال الجاهز.")
                    FilledTonalButton({ script = DEMO_STORY }, Modifier.fillMaxWidth()) { Text("حط المثال الجاهز") }
                    Row {
                        TextButton({ script = OFFICE_STORY }, Modifier.weight(1f)) { Text("مثال: المكتب") }
                        TextButton({ script = MEETING_STORY }, Modifier.weight(1f)) { Text("مثال: الاجتماع") }
                    }
                    OutlinedTextField(script, { script = it }, label = { Text("القصة") }, minLines = 4,
                        maxLines = 7, modifier = Modifier.fillMaxWidth())
                    TextButton({ clipboard.setText(AnnotatedString(STORY_PROMPT)) }) { Text("انسخ الطلب لـ ChatGPT") }
                    OutlinedTextField(brand, { brand = it }, label = { Text("اسم صفحتك") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedButton({ pickVoice.launch("audio/*") }, Modifier.fillMaxWidth()) {
                        Text(if (voice == null) "ملف صوتك (لو عندك)" else "الصوت اتضاف")
                    }
                }
            },
            confirmButton = { Button({ onMake(brand.trim(), script, voice) }, enabled = script.isNotBlank()) { Text("اعمل القصة") } },
            dismissButton = { TextButton(onDismiss) { Text("إلغاء") } }
        )
    }

    /** One row of choices that scrolls sideways. */
    @Composable
    private fun Chips(label: String, options: List<String>, chosen: List<String>, busy: Boolean, onPick: (String) -> Unit) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { FilterChip(it in chosen, { onPick(it) }, label = { Text(it) }, enabled = !busy) }
        }
    }

    /** Everything in an animated scene, changed by touch. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun StoryTools(scene: Scene, busy: Boolean, edit: ((Scene) -> Scene) -> Unit) {
        val spec = decodeStory(scene.story)
        fun set(change: (StorySpec) -> StorySpec) = edit { it.copy(story = encodeStory(change(decodeStory(it.story)))) }
        fun actor(i: Int, change: (Actor) -> Actor) =
            set { s -> s.copy(actors = s.actors.mapIndexed { n, a -> if (n == i) change(a) else a }) }
        Chips("المكان", PLACES, listOf(spec.place), busy) { v -> set { it.copy(place = v) } }
        if (spec.place == PICTURE_PLACE) Text("اختار صورتك من زرار تغيير الصورة تحت.")
        Chips("الكاميرا", CAMERAS, listOf(spec.camera), busy) { v -> set { it.copy(camera = v) } }
        Chips("المؤثرات", EFFECTS, spec.effects, busy) { v ->
            set { it.copy(effects = if (v in it.effects) it.effects - v else it.effects + v) }
        }
        Chips("الأشياء", PROPS, spec.props.map { it.name }, busy) { v ->
            set { s -> s.copy(props = if (s.props.any { it.name == v }) s.props.filterNot { it.name == v } else s.props + Prop(v)) }
        }
        spec.props.forEach { prop ->
            Text("مكان ${prop.name}")
            Slider(prop.x.toFloat(), { v -> set { s -> s.copy(props = s.props.map { if (it.name == prop.name) it.copy(x = v.toInt()) else it }) } },
                valueRange = 0f..100f, enabled = !busy)
        }
        var open by rememberSaveable(scene.id) { mutableStateOf(-1) }
        spec.actors.forEachIndexed { i, a ->
            OutlinedButton({ open = if (open == i) -1 else i }, Modifier.fillMaxWidth()) {
                Text("${a.name.ifBlank { "شخصية ${i + 1}" }} · ${a.color} · ${a.action}")
            }
            if (open == i) {
                // Its own state, so spaces can be typed although the stored line is trimmed.
                var name by remember(scene.id, i) { mutableStateOf(a.name) }
                OutlinedTextField(name, { v -> name = v; actor(i) { it.copy(name = v) } },
                    label = { Text("الاسم") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                Chips("اللون", COLOR_NAMES, listOf(a.color), busy) { v -> actor(i) { it.copy(color = v) } }
                Chips("الحركة", ACTIONS, listOf(a.action), busy) { v -> actor(i) { it.copy(action = v) } }
                val heights = a.action == "طلوع" || a.action == "متعلق"
                Text(if (heights) "يبدأ من ارتفاع" else "يبدأ من (شمال ← يمين)")
                Slider(a.from.toFloat(), { v -> actor(i) { it.copy(from = v.toInt()) } }, valueRange = 0f..100f, enabled = !busy)
                Text(if (heights) "يوصل لارتفاع" else "يروح لحد")
                Slider(a.to.toFloat(), { v -> actor(i) { it.copy(to = v.toInt()) } }, valueRange = 0f..100f, enabled = !busy)
                var say by remember(scene.id, i) { mutableStateOf(a.say) }
                OutlinedTextField(say, { v -> say = v; actor(i) { it.copy(say = v) } },
                    label = { Text("بيقول إيه (فقاعة)") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                Text("توقيت الحركة جوه المشهد")
                RangeSlider(a.start.toFloat()..a.end.toFloat(),
                    { r -> actor(i) { it.copy(start = r.start.toInt(), end = r.endInclusive.toInt()) } },
                    valueRange = 0f..100f, enabled = !busy)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(a.up, { actor(i) { it.copy(up = !it.up) } }, label = { Text("فوق الحيطة") }, enabled = !busy)
                    Spacer(Modifier.weight(1f))
                    TextButton({ open = -1; set { s -> s.copy(actors = s.actors.filterIndexed { n, _ -> n != i }) } }, enabled = !busy) {
                        Text("امسح الشخصية")
                    }
                }
            }
        }
        FilledTonalButton({
            open = spec.actors.size
            set { it.copy(actors = it.actors + Actor(color = COLOR_NAMES[it.actors.size % COLOR_NAMES.size])) }
        }, Modifier.fillMaxWidth(), enabled = !busy && spec.actors.size < 8) { Text("+ شخصية") }
        var title by remember(scene.id) { mutableStateOf(spec.title) }
        OutlinedTextField(title, { v -> title = v; set { it.copy(title = v.trim()) } },
            label = { Text("جملة كبيرة في النص (اختياري)") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
    }

    @Composable
    private fun CartoonDialog(onDismiss: () -> Unit, onMake: (String, String, Uri?) -> Unit) {
        var voice by remember { mutableStateOf<Uri?>(null) }
        val pickVoice = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) voice = it }
        var brand by rememberSaveable { mutableStateOf("") }
        var script by rememberSaveable { mutableStateOf("") }
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("فيديو رسم متحرك") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(brand, { brand = it }, label = { Text("اسم صفحتك") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(script, { script = it }, label = { Text("الصق السكريبت هنا") }, minLines = 5,
                        maxLines = 8, modifier = Modifier.fillMaxWidth())
                    TextButton({ clipboard.setText(AnnotatedString(CARTOON_PROMPT)) }) { Text("انسخ الطلب لـ ChatGPT") }
                    OutlinedButton({ pickVoice.launch("audio/*") }, Modifier.fillMaxWidth()) {
                        Text(if (voice == null) "ملف صوتك (لو عندك)" else "الصوت اتضاف")
                    }
                }
            },
            confirmButton = { Button({ onMake(brand.trim(), script, voice) }, enabled = script.isNotBlank()) { Text("اعمل الفيديو") } },
            dismissButton = { TextButton(onDismiss) { Text("إلغاء") } }
        )
    }

    @Composable
    private fun Confirm(question: String, onNo: () -> Unit, onYes: () -> Unit) {
        AlertDialog(
            onDismissRequest = onNo,
            title = { Text(question) },
            confirmButton = { TextButton(onYes) { Text("أيوه") } },
            dismissButton = { TextButton(onNo) { Text("لا") } }
        )
    }

    @Composable
    private fun ToolRow(content: @Composable RowScope.() -> Unit) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }

    @Composable
    private fun Thumbnail(path: String) {
        val bitmap by produceState<android.graphics.Bitmap?>(null, path) {
            value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.size(72.dp, 112.dp), contentScale = ContentScale.Crop)
        }
    }
}
