package dev.linklost.core.epistemic

import dev.linklost.core.model.Vec2

/**
 * The single place that decides how much a reading can be trusted.
 * Boundaries are inclusive on the worse side: exactly 2 s old is Stale, exactly 60 s old is Lost.
 */
object EpistemicPolicy {
    const val VERIFIED_MAX_AGE_MS = 2_000L
    const val LOST_AFTER_MS = 60_000L

    /** Error radius right after the last good fix. */
    const val BASE_UNCERTAINTY_M = 5.0

    /** Error growth per second without a fix; deliberately above the sim's worst dead-reckoning drift. */
    const val UNCERTAINTY_GROWTH_M_PER_S = 3.0

    fun <T> classify(
        value: T?,
        measuredAtMs: Long?,
        nowMs: Long,
    ): Epistemic<T> {
        if (value == null || measuredAtMs == null) return Epistemic.Lost(null, null)
        val age = ageOf(measuredAtMs, nowMs)
        return when {
            age < VERIFIED_MAX_AGE_MS -> Epistemic.Verified(value, measuredAtMs)
            age < LOST_AFTER_MS -> Epistemic.Stale(value, measuredAtMs)
            else -> Epistemic.Lost(value, measuredAtMs)
        }
    }

    /**
     * Position is Verified only with a fresh report *and* a GNSS fix. With GNSS jammed or the
     * report stale it is Extrapolated: dead-reckoned forward by the reported velocity, with an
     * error radius that grows from the last moment the position was actually known.
     */
    fun position(
        report: PositionReport?,
        nowMs: Long,
    ): Epistemic<Vec2> {
        if (report == null) return Epistemic.Lost(null, null)
        val age = ageOf(report.measuredAtMs, nowMs)
        if (age >= LOST_AFTER_MS) return Epistemic.Lost(report.position, report.measuredAtMs)

        val linkStale = age >= VERIFIED_MAX_AGE_MS
        if (!linkStale && report.gnssFix) return Epistemic.Verified(report.position, report.measuredAtMs)

        val knownSinceMs = if (report.gnssFix) report.measuredAtMs else report.lastGnssFixAtMs
        val estimate = report.position + report.velocity * (age / 1_000.0)
        return Epistemic.Extrapolated(estimate, report.measuredAtMs, uncertaintyRadius(nowMs - knownSinceMs))
    }

    /** Error radius in metres after [msWithoutFix] without a position fix. Never shrinks with time. */
    fun uncertaintyRadius(msWithoutFix: Long): Double =
        BASE_UNCERTAINTY_M + UNCERTAINTY_GROWTH_M_PER_S * (msWithoutFix.coerceAtLeast(0) / 1_000.0)

    private fun ageOf(
        measuredAtMs: Long,
        nowMs: Long,
    ): Long {
        require(nowMs >= measuredAtMs) { "Observation from the future: measured $measuredAtMs, now $nowMs" }
        return nowMs - measuredAtMs
    }
}

/** What a drone last said about where it is. [position] is the drone's own estimate, dead-reckoned while it has no GNSS fix. */
data class PositionReport(
    val position: Vec2,
    val velocity: Vec2,
    val measuredAtMs: Long,
    val gnssFix: Boolean,
    val lastGnssFixAtMs: Long,
)
