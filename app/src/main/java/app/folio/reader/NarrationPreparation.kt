package app.folio.reader

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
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
    private const val ENABLED = "prepareWhileCharging"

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
        val request = OneTimeWorkRequestBuilder<NarrationPreparationWorker>()
            .setConstraints(
                Constraints.Builder().setRequiresCharging(true).setRequiresStorageNotLow(true).build(),
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    private fun preferences(context: Context) = context.getSharedPreferences("narration", Context.MODE_PRIVATE)
}

class NarrationPreparationWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            prepare()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            android.util.Log.w("Folio", "Could not prepare narration while charging", failure)
            Result.failure()
        }
    }

    private suspend fun prepare(): Result {
        val deadline = SystemClock.elapsedRealtime() + WORK_BUDGET_MS
        val context = applicationContext
        val books = BookStorage(context)
        val id = books.selectedBookId() ?: return Result.success()
        fun stillSelected() = NarrationPreparation.enabled(context) &&
            books.selectedBookId() == id && !ListeningRoom.isClearingAudio(id) && !books.isFinished(id)
        if (!stillSelected()) return Result.success()

        val power = ChargingSupply(context)
        if (!power.confirm()) return Result.retry()
        if (!stillSelected()) return Result.success()
        val book = ListeningRoom.book.value?.takeIf { it.id == id }
            ?: books.restore()?.takeIf { it.id == id } ?: return Result.success()
        val voice = books.availableVoice(book)
        val targetMs = NarrationPreparation.ahead(context).durationMs
        val window = PreparedNarrationWindow(book.timeline.index(books.position(book)))
        val workContext = currentCoroutineContext()
        while (stillSelected()) {
            val remainingMs = deadline - SystemClock.elapsedRealtime()
            val buffered = withTimeoutOrNull(remainingMs) {
                ListeningRoom.playbackNeedsAudio.first { !it }
            } != null
            if (!buffered || !power.isSustained()) return Result.retry()
            if (!stillSelected()) return Result.success()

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
                !yielded && stillSelected() && books.availableVoice(book) == voice && power.isSustained()
            }
            if (yielded) continue
            if (audio == null) return if (stillSelected()) Result.retry() else Result.success()
            window.append(audio.durationMs)
        }
        return Result.success()
    }

    private companion object {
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

internal data class ChargingReading(val chargeUah: Long, val full: Boolean) {
    fun confirmsSupplySince(previous: ChargingReading, elapsedMs: Long): Boolean =
        chargeUah >= previous.chargeUah && if (full) {
            previous.full && elapsedMs >= 30_000L
        } else {
            chargeUah > previous.chargeUah
        }
}

internal class ChargingConfirmation(first: ChargingReading, startedAtMs: Long) {
    private var baseline = first
    private var baselineAtMs = startedAtMs
    private var previous = first

    fun observe(current: ChargingReading, nowMs: Long): Boolean {
        // A brief dip during charging can recover. At full, require a fresh stable window after a drop.
        if (current.full != baseline.full || (current.full && current.chargeUah < previous.chargeUah)) {
            baseline = current
            baselineAtMs = nowMs
        }
        previous = current
        return current.confirmsSupplySince(baseline, nowMs - baselineAtMs)
    }
}

private class ChargingSupply(private val context: Context) {
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val batteryStatus = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private var confirmed: ChargingReading? = null

    suspend fun confirm(): Boolean {
        val first = read() ?: return false
        val confirmation = ChargingConfirmation(first, SystemClock.elapsedRealtime())
        repeat(9) {
            delay(10_000L)
            val current = read() ?: return false
            if (confirmation.observe(current, SystemClock.elapsedRealtime())) {
                confirmed = current
                return true
            }
        }
        return false
    }

    fun isSustained(): Boolean {
        val previous = confirmed ?: return false
        val current = read() ?: return false
        if (current.chargeUah < previous.chargeUah) return false
        confirmed = current
        return true
    }

    private fun read(): ChargingReading? {
        val status = context.registerReceiver(null, batteryStatus) ?: return null
        if (status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0) return null
        val state = status.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        if (state != BatteryManager.BATTERY_STATUS_CHARGING && state != BatteryManager.BATTERY_STATUS_FULL) return null
        // The charge counter shows net battery charge; a plugged flag or vendor current reading alone doesn't.
        val charge = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        if (charge <= 0) return null
        return ChargingReading(charge, state == BatteryManager.BATTERY_STATUS_FULL)
    }
}
