package app.folio.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

internal object ModelDownloads {
    private const val PACK = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
    private const val DOWNLOAD_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$PACK.tar.bz2"
    private const val SHA256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427"
    private const val BYTES = 128_774_318L
    private const val INSTALLED_BYTES = 145_316_356L
    const val JOB_ID = 301
    private const val CHANNEL = "model-downloads"

    private val files = setOf("text_encoder.int8.onnx", "duration_predictor.int8.onnx",
        "vector_estimator.int8.onnx", "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin",
        "LICENSE", "README.md")
    private val lock = Mutex()
    data class Status(val message: String, val percent: Int? = null, val busy: Boolean = false)
    val status = MutableStateFlow<Status?>(null)

    private fun root(context: Context) = File(context.filesDir, "voice-models")
    fun directory(context: Context) = File(root(context), PACK)
    fun isInstalled(context: Context) = File(directory(context), ".ready").isFile

    @RequiresApi(34)
    private fun scheduler(context: Context) =
        context.getSystemService(JobScheduler::class.java).forNamespace("folio-model-downloads")

    fun start(context: Context, metered: Boolean) {
        if (isInstalled(context) || status.value?.busy == true) return
        status.value = Status("Waiting for a network…", busy = true)
        if (Build.VERSION.SDK_INT >= 34) {
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, ModelDownloadJob::class.java))
                .setUserInitiated(true)
                .setRequiredNetworkType(if (metered) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED)
                .setEstimatedNetworkBytes(BYTES, 0)
                .build()
            val scheduled = runCatching { scheduler(context).schedule(job) }
                .getOrDefault(JobScheduler.RESULT_FAILURE)
            if (scheduled != JobScheduler.RESULT_SUCCESS) status.value = Status("Couldn't schedule download. Try again.")
        } else {
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(
                    if (metered) NetworkType.CONNECTED else NetworkType.UNMETERED,
                ).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(PACK, ExistingWorkPolicy.KEEP, request)
        }
    }

    suspend fun restoreStatus(context: Context) = withContext(Dispatchers.IO) {
        if (status.value != null || isInstalled(context)) return@withContext
        val pending = if (Build.VERSION.SDK_INT >= 34) {
            scheduler(context).getPendingJob(JOB_ID) != null
        } else {
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(PACK).get().any { !it.state.isFinished }
        }
        if (pending) status.compareAndSet(null, Status("Waiting for a network…", busy = true))
    }

    fun cancel(context: Context) {
        if (Build.VERSION.SDK_INT >= 34) scheduler(context).cancel(JOB_ID)
        else WorkManager.getInstance(context).cancelUniqueWork(PACK)
        status.value = Status("Download canceled. You can resume it.")
    }

    suspend fun remove(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            Narrator.releaseDownloadedModel()
            check(directory(context).deleteRecursively()) { "Couldn't remove the model." }
            status.value = Status("Supertonic 3 removed")
        }
    }

    suspend fun install(
        context: Context,
        connect: (URL) -> HttpURLConnection,
        progress: (Status) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (isInstalled(context)) return@withLock true
            val root = root(context).apply { mkdirs() }
            val archive = File(root, "$PACK.part")
            val staging = File(root, "$PACK.staging")
            fun report(message: String, percent: Int? = null, busy: Boolean = true) {
                val update = Status(message, percent, busy)
                status.value = update
                progress(update)
            }
            try {
                check(staging.deleteRecursively())
                check(root.usableSpace >= INSTALLED_BYTES + (BYTES - archive.length()).coerceAtLeast(0)) {
                    "Not enough storage for the download and installation."
                }
                download(archive, connect) { report("Downloading Supertonic 3…", it) }
                report("Verifying Supertonic 3…")
                val digest = MessageDigest.getInstance("SHA-256")
                archive.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        digest.update(buffer, 0, size)
                    }
                }
                if (digest.digest().toHexString() != SHA256) {
                    archive.delete()
                    error("Model verification failed. Try downloading again.")
                }
                report("Installing Supertonic 3…")
                extract(archive, staging)
                currentCoroutineContext().ensureActive()
                check(File(staging, ".ready").createNewFile())
                check(directory(context).deleteRecursively() && staging.renameTo(directory(context)))
                archive.delete()
                report("Supertonic 3 installed", busy = false)
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                android.util.Log.w("Folio", "Model installation failed", failure)
                report(if (failure is IllegalStateException && !failure.message.isNullOrBlank() &&
                    failure.message != "Check failed.") failure.message!!
                    else "Couldn't install Supertonic 3. Tap Download & use to retry.", busy = false)
                false
            } finally {
                staging.deleteRecursively()
            }
        }
    }

    private suspend fun download(file: File, connect: (URL) -> HttpURLConnection, progress: (Int) -> Unit) {
        if (file.length() == BYTES) return
        var offset = file.length().takeIf { it < BYTES } ?: 0
        val connection = connect(URL(DOWNLOAD_URL))
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            when (connection.responseCode) {
                200 -> offset = 0
                206 -> check(connection.getHeaderField("Content-Range") == "bytes $offset-${BYTES - 1}/$BYTES")
                else -> error("Download failed. Check your connection and try again.")
            }
            var lastPercent = -1
            connection.inputStream.use { input ->
                java.io.FileOutputStream(file, offset > 0).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        check(offset + size <= BYTES)
                        output.write(buffer, 0, size)
                        offset += size
                        val percent = (offset * 100 / BYTES).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            progress(percent)
                        }
                    }
                }
            }
            check(offset == BYTES)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun extract(archive: File, staging: File) {
        check(staging.mkdir())
        val remaining = files.toMutableSet()
        var bytes = 0L
        TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = tar.nextEntry ?: break
                if (entry.isDirectory && entry.name == "$PACK/") continue
                val name = entry.name.removePrefix("$PACK/")
                check(entry.isFile && entry.name == "$PACK/$name" && remaining.remove(name))
                File(staging, name).outputStream().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = tar.read(buffer)
                        if (size < 0) break
                        bytes += size
                        check(bytes <= INSTALLED_BYTES)
                        output.write(buffer, 0, size)
                    }
                }
            }
        }
        check(remaining.isEmpty() && bytes == INSTALLED_BYTES)
    }

    fun notification(context: Context, state: Status): Notification {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Voice model downloads", NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Folio voice models")
            .setContentText(state.message)
            .setOnlyAlertOnce(true)
            .setProgress(100, state.percent ?: 0, state.busy && state.percent == null)
            .build()
    }

    fun updateNotification(context: Context, state: Status) {
        if (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            context.getSystemService(NotificationManager::class.java).notify(JOB_ID, notification(context, state))
        }
    }
}

@RequiresApi(34)
class ModelDownloadJob : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        setNotification(params, ModelDownloads.JOB_ID,
            ModelDownloads.notification(this, ModelDownloads.Status("Preparing download…", busy = true)),
            JOB_END_NOTIFICATION_POLICY_REMOVE)
        job = CoroutineScope(Dispatchers.Main.immediate).launch {
            ModelDownloads.install(this@ModelDownloadJob, { url ->
                checkNotNull(params.network).openConnection(url) as HttpURLConnection
            }) { update ->
                ModelDownloads.updateNotification(this@ModelDownloadJob, update)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}

class ModelDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val status = ModelDownloads.Status("Preparing download…", busy = true)
        val notification = ModelDownloads.notification(applicationContext, status)
        setForeground(if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(ModelDownloads.JOB_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(ModelDownloads.JOB_ID, notification))
        val installed = ModelDownloads.install(applicationContext, { it.openConnection() as HttpURLConnection }) {
            ModelDownloads.updateNotification(applicationContext, it)
        }
        return if (installed) Result.success() else Result.failure()
    }
}
