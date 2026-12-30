package com.walid.videostudio

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

/** recordingFor is the target being recorded ("" when idle); toggle starts or stops it. */
class VoiceRecorder(val recordingFor: String, val toggle: (String) -> Unit)

/** Records from the microphone. Asks for permission when needed, and keeps the take if the screen closes. */
@Composable
fun rememberVoiceRecorder(store: Store, say: (String) -> Unit, done: (target: String, path: String, ms: Long) -> Unit): VoiceRecorder {
    val context = LocalContext.current
    var target by remember { mutableStateOf("") }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    val finished by rememberUpdatedState(done)

    fun stop() {
        val active = recorder ?: return
        val file = output ?: return
        val id = target
        recorder = null
        target = ""
        val ms = runCatching {
            active.stop()
            val meta = MediaMetadataRetriever()
            try {
                meta.setDataSource(file.absolutePath)
                meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            } finally {
                meta.release()
            }
        }.getOrDefault(0L)
        active.release()
        if (ms < 300) {
            file.delete()
            say("التسجيل قصير جداً")
        } else finished(id, file.absolutePath, ms)
    }
    fun start(id: String) {
        val file = store.newRecording()
        val next = MediaRecorder()
        runCatching {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioSamplingRate(SAMPLE_RATE)
            next.setAudioEncodingBitRate(128_000)
            next.setOutputFile(file.absolutePath)
            next.prepare()
            next.start()
        }.onSuccess {
            recorder = next
            output = file
            target = id
            say("")
        }.onFailure {
            next.release()
            say("تعذر بدء التسجيل")
        }
    }
    var asking by rememberSaveable { mutableStateOf("") }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start(asking) else say("محتاج إذن المايك علشان تسجل")
    }
    // Keep what was recorded if the screen closes or the app goes to the background.
    val stopNow by rememberUpdatedState(::stop)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stopNow() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); stopNow() }
    }

    return VoiceRecorder(target) { id ->
        if (target == id) stop()
        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            stop()
            start(id)
        } else {
            asking = id
            askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
