package dev.linklost.core.model

/** Formats a non-negative duration as `mm:ss`; minutes keep counting past 99 rather than wrapping. */
fun formatMmSs(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0) / 1_000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}
