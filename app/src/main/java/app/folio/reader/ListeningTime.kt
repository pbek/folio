package app.folio.reader

import kotlin.math.roundToLong

internal data class ListeningTime(val totalMs: Double, val elapsedMs: Double) {
    val remainingMs = totalMs - elapsedMs
    val progress = if (totalMs > 0) (elapsedMs / totalMs).toFloat() else 0f
}

internal fun formatListeningTime(milliseconds: Double): String {
    val seconds = (milliseconds / 1_000).roundToLong()
    if (seconds == 0L && milliseconds > 0) return "<1s"
    val hours = seconds / 3_600
    val minutes = seconds / 60 % 60
    val remainder = seconds % 60
    return when {
        hours > 0 -> "${hours}h ${minutes.toString().padStart(2, '0')}m ${remainder.toString().padStart(2, '0')}s"
        minutes > 0 -> "${minutes}m ${remainder.toString().padStart(2, '0')}s"
        else -> "${remainder}s"
    }
}
