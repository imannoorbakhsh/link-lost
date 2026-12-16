package dev.linklost.ui

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneReconnect
import dev.linklost.core.console.DroneView
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import dev.linklost.core.epistemic.map
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.MissionMap
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.core.model.isInside
import dev.linklost.designsystem.Progress
import dev.linklost.designsystem.expiredUnsent
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// Snapshot → words and numbers. Every figure on screen is read or computed here from ConsoleSnapshot (and the velocity the
// console derived from it), so nothing shown can be a made-up value. All pure, all unit tested.

/** Below this speed a drone is treated as stationary: no velocity line, no arrival time. */
const val STILL_M_PER_S = 0.5

// ---------- link and GNSS ----------

enum class LinkHealth { Up, Slow, UplinkLost, PartlyLost, AllLost }

/** How the data link is doing, from each drone's own link: the snapshot's global flag is already "down" when only one is. */
data class LinkSummary(
    val health: LinkHealth,
    /** Drones that cannot be heard (or, for [LinkHealth.UplinkLost], cannot be commanded). */
    val affected: Int = 0,
    /** Time since the drone that has been silent longest was last heard. */
    val forMs: Long? = null,
)

fun linkSummary(
    s: ConsoleSnapshot,
    normalLatencyMs: Long,
): LinkSummary {
    val silent = s.drones.filter { !it.link.downlinkUp }
    val deaf = s.drones.count { !it.link.uplinkUp }
    return when {
        silent.isNotEmpty() ->
            LinkSummary(
                if (silent.size == s.drones.size) LinkHealth.AllLost else LinkHealth.PartlyLost,
                silent.size,
                silent.mapNotNull { it.lastReceivedAtMs }.minOrNull()?.let { s.nowMs - it },
            )
        deaf > 0 -> LinkSummary(LinkHealth.UplinkLost, deaf)
        s.latencyMs > normalLatencyMs -> LinkSummary(LinkHealth.Slow)
        else -> LinkSummary(LinkHealth.Up)
    }
}

/** True when a command to this drone would be sent at once instead of waiting in the queue. */
val DroneView.reachable: Boolean get() = link.uplinkUp

// ---------- one drone ----------

/** Why the drone's position is trusted or not, in a few words: "Kestrel · waypoint 3/7", "Kestrel · no link, GNSS jammed". */
fun positionReason(
    d: DroneView,
    s: ConsoleSnapshot,
): String {
    val why =
        when (d.position.kind) {
            EpistemicKind.Verified -> {
                val mode = d.mode.bestValue
                val next = d.nextWaypoint.bestValue
                if (mode == DroneMode.Route && next != null) "waypoint ${next + 1}/${d.route.size}" else mode?.label ?: "reporting"
            }
            EpistemicKind.Stale -> "last report may be old"
            EpistemicKind.Extrapolated ->
                listOfNotNull(
                    "no link".takeIf { d.gnssFix.kind != EpistemicKind.Verified },
                    (if (s.gnss.jammed) "GNSS jammed" else "no GNSS").takeIf { d.gnssFix.bestValue == false },
                ).joinToString()
            EpistemicKind.Lost -> "position unknown"
        }
    return "${d.callsign} · $why"
}

/** Where a command is and the time that matters now. The countdown is separate, so it can sit in a fixed-width slot. */
fun commandProgress(
    c: Command,
    nowMs: Long,
): Progress =
    when (c.status) {
        CommandStatus.Queued -> Progress("expires in", secondsLeft(c.expiresAtMs, nowMs))
        CommandStatus.Sent -> Progress("reply due in", c.sentAtMs?.let { secondsLeft(it + CommandLifecycle.ACK_TIMEOUT_MS, nowMs) })
        CommandStatus.Acknowledged -> Progress("drone confirmed")
        CommandStatus.TimedOut -> Progress(if (c.expiredUnsent) "never sent" else "outcome unknown")
        CommandStatus.Failed -> Progress("drone refused")
        CommandStatus.Cancelled -> Progress("withdrawn before sending")
    }

/** Whole seconds until [atMs], rounded up, never negative. */
fun secondsLeft(
    atMs: Long,
    nowMs: Long,
): Long = ((atMs - nowMs + 999) / 1_000).coerceAtLeast(0)

/**
 * The time that matters for a command's current state, in words: how long a queued command has before it expires,
 * how long a sent one has before it times out, how long ago a finished one finished.
 */
fun commandDeadline(
    c: Command,
    nowMs: Long,
): String? =
    when (c.status) {
        CommandStatus.Queued -> "expires in ${secondsLeft(c.expiresAtMs, nowMs)} s"
        CommandStatus.Sent -> c.sentAtMs?.let { "${secondsLeft(it + CommandLifecycle.ACK_TIMEOUT_MS, nowMs)} s left for the reply" }
        else -> c.resolvedAtMs?.let { "${formatMmSs(nowMs - it)} ago" }
    }

/** One word for a button or a chip row; the full label stays in the semantics. */
val CommandKind.shortLabel: String
    get() =
        when (this) {
            CommandKind.HoldPosition -> "Hold"
            CommandKind.ResumeRoute -> "Resume"
            CommandKind.ReturnHome -> "Return"
            CommandKind.UploadRoute -> "Route"
        }

/**
 * Ground speed, worked out from reported positions. It is exactly as trustworthy as the position it came from,
 * so it carries the same trust state.
 */
fun groundSpeed(
    position: Epistemic<Vec2>,
    motion: Motion,
): Epistemic<Double> = position.map { motion.velocity.length }

// ---------- return home ----------

/** What "Return home" means from where the drone is believed to be. Straight line, as the sim flies it. */
data class ReturnPlan(
    val from: Vec2,
    val distanceM: Double,
    /** Null while the drone is not moving: without a speed there is no arrival time. */
    val seconds: Long?,
    val leavesGeofence: Boolean,
)

fun returnPlan(
    d: DroneView,
    map: MissionMap,
    motion: Motion?,
): ReturnPlan? {
    val from = d.position.bestValue ?: return null
    val distance = from.distanceTo(map.home)
    val speed = motion?.velocity?.length?.takeIf { it >= STILL_M_PER_S }
    // Sampled every 10 m: the fence is a polygon kilometres across, so a shorter exit would be inside its own drawing width.
    val steps = ceil(distance / 10).toInt().coerceAtLeast(1)
    val leaves = (0..steps).any { i -> !(from + (map.home - from) * (i.toDouble() / steps)).isInside(map.geofence) }
    return ReturnPlan(from, distance, speed?.let { (distance / it).roundToInt().toLong() }, leaves)
}

/** "850 m" under a kilometre, "2.6 km" above. */
fun distanceParts(meters: Double): Pair<String, String> =
    if (meters < 1_000) "${meters.roundToInt()}" to "m" else "${(meters / 100).roundToInt() / 10.0}" to "km"

// ---------- situation ----------

/** "Everything is current", or how many drones are in each state, best first: "1 current · 3 estimated". */
fun situationHeadline(drones: List<DroneView>): String {
    val count = drones.groupingBy { it.position.kind }.eachCount()
    if (count[EpistemicKind.Verified] == drones.size) return "Everything is current"
    return listOf(
        EpistemicKind.Verified to "current",
        EpistemicKind.Stale to "stale",
        EpistemicKind.Extrapolated to "estimated",
        EpistemicKind.Lost to "lost",
    ).mapNotNull { (kind, word) -> count[kind]?.let { "$it $word" } }.joinToString(" · ")
}

/** The oldest position on screen: nothing shown is older than this. Null if a drone has never reported. */
fun oldestReportMs(s: ConsoleSnapshot): Long? =
    s.drones
        .map { it.position.ageMs(s.nowMs) }
        .takeIf { ages -> ages.isNotEmpty() && null !in ages }
        ?.maxOf { it ?: 0 }

// ---------- reconnect ----------

/** "120 m NE of estimate", or "As estimated" when the drone was where the ground thought. */
fun DroneReconnect.driftLabel(): String = driftDirection?.let { "${driftM.roundToInt()} m ${it.name} of estimate" } ?: "As estimated"

/** "−1 %", "+2 %" or "±0 %": the sign is always written, never implied by colour. */
fun DroneReconnect.batteryLabel(): String {
    val delta = batteryChangePct.roundToInt()
    val sign =
        when {
            delta > 0 -> "+"
            delta < 0 -> "−"
            else -> "±"
        }
    return "$sign${abs(delta)} %"
}
