package com.walid.videostudio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.*

/** The one export that can run, visible to whichever screen is open. Touched on the main thread only. */
data class ExportState(
    val running: Boolean = false, val progress: Int = 0, val message: String = "",
    val saved: Uri? = null, val projectId: String = ""
)

object ExportJob {
    var state by mutableStateOf(ExportState())
        internal set
    internal var project: Project? = null

    fun start(context: Context, project: Project) {
        if (state.running) return
        this.project = project
        state = ExportState(running = true, projectId = project.id)
        context.startForegroundService(Intent(context, ExportService::class.java))
    }

    fun cancel(context: Context) {
        if (state.running) context.startService(Intent(context, ExportService::class.java).setAction(ExportService.CANCEL))
    }
}

/** Keeps the export going while the app is in the background or the screen is off. */
@UnstableApi
class ExportService : Service() {
    companion object {
        const val CANCEL = "cancel"
        private const val CHANNEL = "export"
        private const val ONGOING = 1
        private const val FINISHED = 2
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var work: Job? = null
    private var transformer: Transformer? = null
    private var wake: PowerManager.WakeLock? = null
    private val notifications get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            finish("التصدير اتلغى")
            return START_NOT_STICKY
        }
        val project = ExportJob.project
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "تصدير الفيديو", NotificationManager.IMPORTANCE_LOW))
        startForeground(ONGOING, progressNotification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (project == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "videostudio:export").apply { acquire(2 * 60 * 60 * 1000L) }
        work = scope.launch {
            try {
                val app = applicationContext
                val (images, sound) = withContext(Dispatchers.IO) {
                    // About 2.5 MB a second of video, twice: the working file and the saved copy.
                    check(cacheDir.usableSpace > project.totalMs * 5000 + 100_000_000) { "مفيش مساحة كفاية على الموبايل" }
                    prepareImages(app, project) to buildSoundtrack(app, project, "export-soundtrack.wav")
                }
                ensureActive()
                val running = export(app, project, images, sound) { error, uri ->
                    finish(error?.let { "فشل التصدير، ومشروعك محفوظ. السبب: $it" } ?: "تم الحفظ في Movies/VideoStudio", uri)
                }
                transformer = running
                val holder = ProgressHolder()
                while (isActive) {
                    if (running.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        ExportJob.state = ExportJob.state.copy(progress = holder.progress)
                        notifications.notify(ONGOING, progressNotification(holder.progress))
                    }
                    delay(500)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish("فشل التصدير، ومشروعك محفوظ. السبب: ${e.message ?: "خطأ غير معروف"}")
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(message: String, saved: Uri? = null) {
        if (ExportJob.state.running) {
            // Only an unfinished export needs stopping.
            if (saved == null) runCatching { transformer?.cancel() }
            ExportJob.state = ExportState(message = message, saved = saved, projectId = ExportJob.state.projectId)
            ExportJob.project = null
            notifications.notify(FINISHED, builder().setContentTitle(message).setAutoCancel(true).build())
        }
        transformer = null
        work?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun builder() = Notification.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))

    private fun progressNotification(progress: Int) = builder()
        .setContentTitle("جاري تصدير الفيديو $progress%")
        .setProgress(100, progress, progress == 0)
        .setOngoing(true)
        .build()

    // Android limits how long this kind of work may run.
    override fun onTimeout(startId: Int) = finish("التصدير أخد وقت أطول من المسموح")

    override fun onDestroy() {
        scope.cancel()
        wake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}
