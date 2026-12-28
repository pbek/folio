package app.folio.reader

import android.content.Context
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class NarrationAhead(val minutes: Int, val label: String) {
    HALF_HOUR(30, "30 min"),
    HOUR(60, "1 hour"),
    TWO_HOURS(120, "2 hours");

    val durationMs: Long get() = minutes * 60_000L
}

internal object NarrationPreparation {
    private const val WORK = "narration-preparation"
    private const val POWER_CHECK = "narration-preparation-power-check"
    private const val ENABLED = "prepareWhileCharging"
    private val storageConstraint = Constraints.Builder().setRequiresStorageNotLow(true).build()

    fun enabled(context: Context): Boolean = preferences(context).getBoolean(ENABLED, false)

    fun ahead(context: Context): NarrationAhead {
        val minutes = preferences(context).getInt("prepareAheadMinutes", NarrationAhead.HALF_HOUR.minutes)
        return NarrationAhead.entries.firstOrNull { it.minutes == minutes } ?: NarrationAhead.HALF_HOUR
    }

    fun saveAhead(context: Context, ahead: NarrationAhead) {
        preferences(context).edit().putInt("prepareAheadMinutes", ahead.minutes).apply()
        schedule(context)
    }

    fun save(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply()
        if (enabled) schedule(context) else cancel(context)
    }

    fun schedule(context: Context, replace: Boolean = true) {
        if (!enabled(context)) return
        // WorkManager's charging constraint can be unmet when Android pauses charging at a limit.
        // Check for external power periodically so docking works even when Folio isn't running.
        val check = PeriodicWorkRequestBuilder<NarrationPowerCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(storageConstraint)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(POWER_CHECK, ExistingPeriodicWorkPolicy.KEEP, check)
        enqueuePreparation(context, replace)
    }

    fun enqueuePreparation(context: Context, replace: Boolean) {
        if (!enabled(context) || !isOnExternalPower(context)) {
            if (replace) WorkManager.getInstance(context).cancelUniqueWork(WORK)
            return
        }
        val request = OneTimeWorkRequestBuilder<NarrationPreparationWorker>()
            .setConstraints(storageConstraint)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }

    fun cancel(context: Context) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(POWER_CHECK)
        workManager.cancelUniqueWork(WORK)
    }

    private fun preferences(context: Context) = context.getSharedPreferences("narration", Context.MODE_PRIVATE)
}

class NarrationPowerCheckWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        NarrationPreparation.enqueuePreparation(applicationContext, replace = false)
        return Result.success()
    }
}

class NarrationPreparationWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            prepare()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            android.util.Log.w("Folio", "Could not prepare narration on external power", failure)
            Result.failure()
        }
    }

    private suspend fun prepare(): Result {
        val deadline = SystemClock.elapsedRealtime() + WORK_BUDGET_MS
        val context = applicationContext
        if (!NarrationPreparation.enabled(context) || !isOnExternalPower(context)) return Result.success()
        val books = BookStorage(context)
        val id = books.selectedBookId() ?: return Result.success()
        fun stillSelected() = NarrationPreparation.enabled(context) &&
            books.selectedBookId() == id && !ListeningRoom.isClearingAudio(id) && !books.isFinished(id)
        if (!stillSelected()) return Result.success()

        val book = ListeningRoom.book.value?.takeIf { it.id == id }
            ?: books.restore(pruneCachedAudio = false)?.takeIf { it.id == id } ?: return Result.success()
        val voice = books.availableVoice(book)
        val targetMs = NarrationPreparation.ahead(context).durationMs
        val window = PreparedNarrationWindow(book.timeline.index(books.position(book)))
        val workContext = currentCoroutineContext()
        while (stillSelected() && isOnExternalPower(context)) {
            val remainingMs = deadline - SystemClock.elapsedRealtime()
            if (remainingMs <= 0) return Result.retry()
            // Recheck power while waiting for playback to give up the narrator.
            val buffered = withTimeoutOrNull(minOf(remainingMs, PLAYBACK_WAIT_MS)) {
                ListeningRoom.playbackNeedsAudio.first { !it }
            } != null
            if (!buffered) continue
            if (!stillSelected() || !isOnExternalPower(context)) return Result.success()

            val start = books.position(book)
            if (start.finished) return Result.success()
            val offset = if (voice == books.voice(book)) start.offsetMs else 0
            val preparedMs = window.moveTo(book.timeline.index(start), offset)
            if (preparedMs >= targetMs || window.next == book.timeline.size) return Result.success()

            val position = book.timeline.position(window.next)
            val passage = book.chapters[position.chapter].passages[position.passage]
            var yielded = false
            val audio = Narrator.prepareAhead(context, id, passage, voice) { startingPassage ->
                workContext.ensureActive()
                yielded = startingPassage && ListeningRoom.playbackNeedsAudio.value
                !yielded && stillSelected() && books.availableVoice(book) == voice && isOnExternalPower(context)
            }
            if (yielded) continue
            if (audio == null) {
                return if (stillSelected() && isOnExternalPower(context)) Result.retry() else Result.success()
            }
            window.append(audio.durationMs)
        }
        return Result.success()
    }

    private companion object {
        const val PLAYBACK_WAIT_MS = 2_000L
        // Restart long runs from the saved audio before reaching WorkManager's execution limit.
        const val WORK_BUDGET_MS = 8 * 60_000L
    }
}

internal class PreparedNarrationWindow(start: Int) {
    private val durations = ArrayDeque<Long>()
    private var totalMs = 0L
    val firstPassageMs: Long get() = durations.firstOrNull() ?: 0
    var next = start
        private set

    fun moveTo(index: Int, offsetMs: Long): Long {
        val first = next - durations.size
        if (index < first || index > next) {
            durations.clear()
            totalMs = 0
            next = index
        } else {
            repeat(index - first) { totalMs -= durations.removeFirst() }
        }
        return totalMs - offsetMs.coerceIn(0, firstPassageMs)
    }

    fun append(durationMs: Long) {
        durations.addLast(durationMs)
        totalMs += durationMs
        next++
    }
}
