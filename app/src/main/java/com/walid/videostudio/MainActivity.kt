package com.walid.videostudio

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.WindowManager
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        if (savedInstanceState == null) store.deleteUnusedImages(store.load())
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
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
        fun update(next: List<Project>) {
            projects = next
            store.save(next)
        }
        val open = projects.find { it.id == openId }
        if (open == null) {
            ProjectList(projects, onOpen = { openId = it }, onCreate = { name ->
                val p = Project(UUID.randomUUID().toString(), name)
                update(projects + p)
                openId = p.id
            }, onRename = { id, name ->
                update(projects.map { if (it.id == id) it.copy(name = name) else it })
            }, onDelete = { id -> update(projects.filterNot { it.id == id }) })
        } else {
            BackHandler { openId = null }
            Editor(store, open) { change ->
                update(projects.map { if (it.id == open.id) change(it) else it })
            }
        }
    }

    @Composable
    private fun ProjectList(projects: List<Project>, onOpen: (String) -> Unit, onCreate: (String) -> Unit,
                            onRename: (String, String) -> Unit, onDelete: (String) -> Unit) {
        var name by rememberSaveable { mutableStateOf("") }
        var deleting by remember { mutableStateOf<Project?>(null) }
        var renaming by remember { mutableStateOf<Project?>(null) }
        var newName by remember { mutableStateOf("") }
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
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("VIDEO STUDIO", style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(name, { name = it }, label = { Text("اسم المشروع الجديد") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { onCreate(name.trim()); name = "" }, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("إنشاء مشروع")
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(projects, key = { _, p -> p.id }) { _, p ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(p.id) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text("${p.name} — ${p.scenes.size} مشهد")
                            Row {
                                TextButton({ newName = p.name; renaming = p }) { Text("تغيير الاسم") }
                                TextButton({ deleting = p }) { Text("مسح") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Editor(store: Store, project: Project, change: ((Project) -> Project) -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        var transformer by remember { mutableStateOf<Transformer?>(null) }
        var progress by remember { mutableIntStateOf(0) }
        var message by remember { mutableStateOf("") }
        var replacing by rememberSaveable { mutableStateOf("") }
        var deletingScene by remember { mutableStateOf<String?>(null) }
        deletingScene?.let { id ->
            Confirm("حذف المشهد؟", onNo = { deletingScene = null }) {
                change { p -> p.copy(scenes = p.scenes.filterNot { it.id == id }) }
                deletingScene = null
            }
        }

        // Block leaving the editor while a long operation runs.
        BackHandler(enabled = busy) {}

        DisposableEffect(Unit) {
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }

        val addImages = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { uris ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            scope.launch {
                busy = true
                val scenes = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        runCatching { Scene(UUID.randomUUID().toString(), store.importImage(uri)) }.getOrNull()
                    }
                }
                change { it.copy(scenes = it.scenes + scenes) }
                if (scenes.size < uris.size) message = "تعذر فتح ${uris.size - scenes.size} صورة"
                busy = false
            }
        }
        val replaceImage = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            val id = replacing
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                busy = true
                val path = withContext(Dispatchers.IO) { runCatching { store.importImage(uri) }.getOrNull() }
                if (path == null) message = "تعذر فتح الصورة"
                else change { p -> p.copy(scenes = p.scenes.map { if (it.id == id) it.copy(image = path) else it }) }
                busy = false
            }
        }
        val imagesOnly = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        var audioFor by rememberSaveable { mutableStateOf("") }
        // An empty audioFor means the pick is the project's background music.
        val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            val id = audioFor
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                busy = true
                val picked = withContext(Dispatchers.IO) { runCatching { store.importAudio(uri) }.getOrNull() }
                if (picked == null) message = "تعذر فتح ملف الصوت"
                else change { p ->
                    if (id.isEmpty()) p.copy(music = picked.first)
                    else p.copy(scenes = p.scenes.map {
                        if (it.id == id) it.copy(audio = picked.first, audioMs = picked.second) else it
                    })
                }
                busy = false
            }
        }

        LaunchedEffect(transformer) {
            val holder = ProgressHolder()
            while (transformer != null) {
                if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress
                delay(300)
            }
        }

        fun setScene(id: String, edit: (Scene) -> Scene) =
            change { p -> p.copy(scenes = p.scenes.map { if (it.id == id) edit(it) else it }) }

        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(project.name, style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { addImages.launch(imagesOnly) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("إضافة صور")
            }
            Button(
                onClick = {
                    busy = true
                    progress = 0
                    message = ""
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    fun done(error: String?) {
                        busy = false
                        transformer = null
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        message = error?.let { "فشل التصدير: $it" } ?: "تم الحفظ في Movies/VideoStudio"
                    }
                    scope.launch {
                        val app = context.applicationContext
                        runCatching {
                            val sound = withContext(Dispatchers.IO) { buildSoundtrack(app, project) }
                            export(app, project, sound, ::done)
                        }.onSuccess { transformer = it }.onFailure { done(it.message ?: "خطأ غير معروف") }
                    }
                },
                enabled = !busy && project.scenes.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("تصدير الفيديو 9:16") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ audioFor = ""; pickAudio.launch("audio/*") }, enabled = !busy) {
                    Text(if (project.music.isEmpty()) "إضافة موسيقى" else "تغيير الموسيقى")
                }
                if (project.music.isNotEmpty()) TextButton({ change { it.copy(music = "") } }, enabled = !busy) { Text("إزالة الموسيقى") }
            }
            if (busy && transformer == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (transformer != null) {
                Text("جاري التصدير $progress% — خلي التطبيق مفتوح")
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (message.isNotEmpty()) Text(message)

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(project.scenes, key = { _, s -> s.id }) { i, scene ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("مشهد ${i + 1}")
                            Thumbnail(scene.image)
                            OutlinedTextField(
                                scene.title, { v -> setScene(scene.id) { it.copy(title = v) } },
                                label = { Text("عنوان كبير (اختياري)") }, enabled = !busy, modifier = Modifier.fillMaxWidth()
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ audioFor = scene.id; pickAudio.launch("audio/*") }, enabled = !busy) {
                                    Text(if (scene.audio.isEmpty()) "إضافة تعليق صوتي" else "تغيير الصوت")
                                }
                                if (scene.audio.isNotEmpty()) TextButton(
                                    { setScene(scene.id) { it.copy(audio = "", audioMs = 0) } }, enabled = !busy
                                ) { Text("إزالة") }
                            }
                            OutlinedTextField(
                                scene.text, { v -> setScene(scene.id) { it.copy(text = v) } },
                                label = { Text("الترجمة تحت") }, enabled = !busy, modifier = Modifier.fillMaxWidth()
                            )
                            if (scene.audio.isNotEmpty()) Text("المدة حسب الصوت: ${"%.1f".format(scene.durationMs / 1000f)} ث")
                            else Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ setScene(scene.id) { it.copy(seconds = (it.seconds - 1).coerceAtLeast(1)) } }, enabled = !busy) { Text("−") }
                                Text("${scene.seconds} ث")
                                TextButton({ setScene(scene.id) { it.copy(seconds = (it.seconds + 1).coerceAtMost(30)) } }, enabled = !busy) { Text("+") }
                            }
                            Row {
                                TextButton({ change { it.copy(scenes = it.scenes.moved(i, i - 1)) } }, enabled = !busy && i > 0) { Text("لفوق") }
                                TextButton({ change { it.copy(scenes = it.scenes.moved(i, i + 1)) } }, enabled = !busy && i < project.scenes.lastIndex) { Text("لتحت") }
                                TextButton({ replacing = scene.id; replaceImage.launch(imagesOnly) }, enabled = !busy) { Text("تغيير") }
                                TextButton({ deletingScene = scene.id }, enabled = !busy) { Text("حذف") }
                            }
                        }
                    }
                }
            }
        }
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
    private fun Thumbnail(path: String) {
        val bitmap by produceState<android.graphics.Bitmap?>(null, path) {
            value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(160.dp), contentScale = ContentScale.Fit)
        }
    }
}
