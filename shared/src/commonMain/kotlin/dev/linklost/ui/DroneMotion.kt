package dev.linklost.ui

import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2

/** Velocity worked out from positions the ground station received, and when that was last true. */
data class Motion(
    /** Metres per second, east (x) and north (y). */
    val velocity: Vec2,
    val asOfMs: Long,
    /** The last verified position. The snapshot only holds the newest estimate, so the console remembers where the drone really was. */
    val lastFix: Vec2? = null,
)

/**
 * Derives each drone's velocity from the positions in successive snapshots. The console never sees the
 * sim's own velocity, so this is what an operator's screen can honestly know: distance over time between
 * reports. A new sample is taken only when a new report arrived; with no reports the last motion stays,
 * and the map draws it in the drone's trust style. Pure and deterministic, so it is unit tested.
 */
data class MotionTracker(
    private val samples: Map<DroneId, List<Sample>> = emptyMap(),
    val motion: Map<DroneId, Motion> = emptyMap(),
) {
    data class Sample(
        val reportAtMs: Long,
        val atMs: Long,
        val position: Vec2,
    )

    fun update(s: ConsoleSnapshot): MotionTracker {
        val nextSamples = samples.toMutableMap()
        val nextMotion = motion.toMutableMap()
        for (d in s.drones) {
            val reportAt = d.position.lastSeenAtMs ?: continue
            val pos = d.position.bestValue ?: continue
            val previous = samples[d.id].orEmpty()
            if (previous.lastOrNull()?.reportAtMs == reportAt) continue
            // An extrapolated value is projected to "now"; a reported one belongs to its report time.
            val at = if (d.position is Epistemic.Extrapolated) s.nowMs else reportAt
            val kept = (previous + Sample(reportAt, at, pos)).filter { at - it.atMs <= WINDOW_MS }
            nextSamples[d.id] = kept
            val oldest = kept.first()
            val dtMs = at - oldest.atMs
            val fix = if (d.position is Epistemic.Verified) pos else motion[d.id]?.lastFix
            if (dtMs >= MIN_SPAN_MS) nextMotion[d.id] = Motion((pos - oldest.position) * (1_000.0 / dtMs), at, fix)
        }
        return MotionTracker(nextSamples, nextMotion)
    }

    companion object {
        /** Samples older than this are dropped, so a turn shows up within a few seconds. */
        const val WINDOW_MS = 3_000L

        /** Never divide by a tiny interval: jitter would look like speed. */
        const val MIN_SPAN_MS = 1_000L

        /** The map draws each velocity as the distance covered in this many seconds. */
        const val VECTOR_SECONDS = 20
    }
}
