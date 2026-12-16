package dev.linklost.core.sim

import dev.linklost.core.command.Command
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.VideoFrame
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.MissionMap
import dev.linklost.core.model.Vec2

/** Complete sim state: ground truth, the radio channel and the ground station's beliefs. Immutable. */
internal data class World(
    val seed: Long,
    val tick: Long,
    val map: MissionMap,
    val drones: List<DroneTruth>,
    /** Every drone has its own link; a drone routed via [relayId] also needs the relay's link. */
    val links: Map<DroneId, DroneLink>,
    val relayId: DroneId?,
    val gnssJammedSinceMs: Long?,
    val extraLatency: Boolean,
    val inFlight: List<Packet>,
    val ground: GroundState,
) {
    val nowMs: Long get() = tick * TICK_MS
    val gnssJammed: Boolean get() = gnssJammedSinceMs != null

    /** Latency shared by every link (base plus the chaos "add latency" switch); per-link extras come on top, see [latencyMs]. */
    val latencyMs: Long get() = ChaosDefaults.BASE_LATENCY_MS + if (extraLatency) ChaosDefaults.EXTRA_LATENCY_MS else 0L

    fun link(id: DroneId): DroneLink = links[id] ?: DroneLink()

    private fun routedViaRelay(id: DroneId): Boolean = link(id).viaRelay && relayId != null && relayId != id

    /** Ground to drone works: the drone's own uplink, and the relay's if the drone routes through it. */
    fun uplinkUp(id: DroneId): Boolean = link(id).uplink.up && (!routedViaRelay(id) || link(relayId!!).uplink.up)

    /** Drone to ground works: the drone's own downlink, and the relay's if the drone routes through it. */
    fun downlinkUp(id: DroneId): Boolean = link(id).downlink.up && (!routedViaRelay(id) || link(relayId!!).downlink.up)

    /** One-way latency for this drone: shared latency, its own extra, plus a hop and the relay's extra when relayed. */
    fun latencyMs(id: DroneId): Long =
        latencyMs + link(id).extraLatencyMs + if (routedViaRelay(id)) RELAY_HOP_MS + link(relayId!!).extraLatencyMs else 0L

    /** Why this drone cannot reach the ground: the relay's outage if that is what cut it off, else its own downlink's. */
    fun outageCause(id: DroneId): String? =
        when {
            !link(id).downlink.up -> link(id).downlink.cause
            routedViaRelay(id) && !link(relayId!!).downlink.up -> link(relayId).downlink.cause
            else -> null
        }

    /** The legs that are effectively down for any drone (own or through the relay). */
    private val downLegs: List<LinkLeg>
        get() =
            drones.flatMap { d ->
                val own = link(d.id)
                val relayed = if (routedViaRelay(d.id)) link(relayId!!).let { listOf(it.uplink, it.downlink) } else emptyList()
                (listOf(own.uplink, own.downlink) + relayed).filterNot { it.up }
            }

    /** Every link works in both directions. The console's single "link" badge summarises this. */
    val linkUp: Boolean get() = drones.all { uplinkUp(it.id) && downlinkUp(it.id) }

    /** When the oldest current outage began; null while every link is up. */
    val linkDownSinceMs: Long? get() = downLegs.mapNotNull { it.downSinceMs }.minOrNull()

    /** When the last current outage is due to end; null if every link is up or any outage has no end time. */
    val linkRestoresAtMs: Long?
        get() =
            downLegs.takeIf { it.isNotEmpty() }?.let { legs ->
                if (legs.any { it.restoresAtMs == null }) null else legs.maxOf { it.restoresAtMs!! }
            }

    fun drone(id: DroneId): DroneTruth = drones.first { it.id == id }

    fun hasDrone(id: DroneId): Boolean = drones.any { it.id == id }

    companion object {
        const val TICK_MS = 100L
        const val SPEED_M_PER_S = 15.0
        const val INS_DRIFT_M_PER_S = 0.6
        const val DRAIN_MOVING_PCT_PER_S = 0.03
        const val DRAIN_HOLD_PCT_PER_S = 0.02
        const val RECOVERY_CARD_AFTER_MS = 30_000L
        const val COMMAND_HISTORY = 100

        /** Extra one-way delay for traffic that goes through the relay drone. */
        const val RELAY_HOP_MS = 100L

        /** A telemetry gap at least this long counts as a disconnection worth a "while you were disconnected" report. */
        const val RECONNECT_REPORT_AFTER_MS = 5_000L
    }
}

/** One direction of one drone's link. [cause] names the fault that took it down, so alerts can group by cause. */
internal data class LinkLeg(
    val downSinceMs: Long? = null,
    val restoresAtMs: Long? = null,
    val cause: String? = null,
) {
    val up: Boolean get() = downSinceMs == null

    /** Takes the leg down (or extends an outage already running, keeping its start and cause). */
    fun down(
        nowMs: Long,
        restoresAtMs: Long?,
        cause: String,
    ): LinkLeg = LinkLeg(downSinceMs ?: nowMs, restoresAtMs, this.cause ?: cause)
}

internal data class DroneLink(
    /** Ground to drone. */
    val uplink: LinkLeg = LinkLeg(),
    /** Drone to ground. */
    val downlink: LinkLeg = LinkLeg(),
    /** Fraction of packets lost on this link (both directions), 0 to 1. */
    val lossRate: Double = 0.0,
    val extraLatencyMs: Long = 0,
    val viaRelay: Boolean = false,
    /** Up to this much random extra delay per packet; packets can arrive out of order. */
    val jitterMs: Long = 0,
    /** Fraction of packets that arrive twice. */
    val duplicateRate: Double = 0.0,
    /** How far the drone's clock is ahead of the ground's (negative: behind); stamps its telemetry. */
    val clockOffsetMs: Long = 0,
)

/** Faults inside one drone while its link may be fine. Frozen readings keep the time they were taken. */
internal data class SensorFaults(
    val gnssLost: Boolean = false,
    val frozenBattery: Pair<Double, Long>? = null,
    val frozenFrame: VideoFrame? = null,
)

internal data class DroneTruth(
    val id: DroneId,
    val callsign: String,
    val position: Vec2,
    val velocity: Vec2,
    val headingDeg: Double,
    val altitudeM: Double,
    val batteryPct: Double,
    val mode: DroneMode,
    val route: List<Vec2>,
    val waypointIndex: Int,
    val holdPoint: Vec2?,
    /** Accumulated dead-reckoning drift while GNSS is jammed; zero with a fix. */
    val driftError: Vec2,
    val driftRate: Vec2,
    val altitudePhase: Double,
    val lastGnssFixAtMs: Long,
    /** Command ids the ground has told this drone are cancelled; a copy that arrives later is refused. */
    val cancelled: Set<String> = emptySet(),
    val faults: SensorFaults = SensorFaults(),
    /** How this drone answered each command id (null = accepted, else the refusal). A duplicate gets the same answer, never a second run. */
    val handled: Map<String, String?> = emptyMap(),
) {
    /** What the drone itself believes its position is. */
    val estimatedPosition: Vec2 get() = position + driftError
}

internal sealed interface Packet {
    val deliverAtMs: Long
}

internal data class TelemetryPacket(
    override val deliverAtMs: Long,
    val droneId: DroneId,
    val measuredAtMs: Long,
    val position: Vec2,
    val velocity: Vec2,
    val headingDeg: Double,
    val altitudeM: Double,
    val batteryPct: Double,
    val mode: DroneMode,
    val gnssFix: Boolean,
    val lastGnssFixAtMs: Long,
    val waypointIndex: Int,
    /** Each sensor reading keeps its own time: with a stuck battery sensor this lags [measuredAtMs]. */
    val batteryMeasuredAtMs: Long = measuredAtMs,
    /** Per-drone sequence number (the drone's tick): the ground keeps only reports newer than the last one it kept. */
    val seq: Long = 0,
    /** The latest camera frame the drone has; with a failed camera it is the last frame before the failure. */
    val videoFrame: VideoFrame? = null,
) : Packet

internal data class CommandUplink(
    override val deliverAtMs: Long,
    val command: Command,
) : Packet

/** Ground to drone: this queued command was cancelled, refuse it if a copy ever arrives. */
internal data class CancelNotice(
    override val deliverAtMs: Long,
    val droneId: DroneId,
    val commandId: String,
) : Packet

internal data class CommandReply(
    override val deliverAtMs: Long,
    /** The drone that replies: the reply travels on that drone's downlink. */
    val droneId: DroneId,
    val commandId: String,
    val accepted: Boolean,
    val reason: String?,
) : Packet

/** The ground station: only what has actually arrived over the link, plus operator bookkeeping. */
internal data class GroundState(
    val telemetry: Map<DroneId, TelemetryPacket>,
    val receivedAtMs: Map<DroneId, Long>,
    val commands: List<Command>,
    val cards: List<DecisionCard>,
    val raisedCardKeys: Set<String>,
    /** Routes as the ground station knows them: the plan, updated only by acknowledged uploads. */
    val routes: Map<DroneId, List<Vec2>>,
    val nextCommandSeq: Int,
    /** Drones that reported again this tick after a gap; turned into one report card, then cleared. */
    val reconnects: List<Reconnect> = emptyList(),
) {
    companion object {
        val EMPTY =
            GroundState(
                telemetry = emptyMap(),
                receivedAtMs = emptyMap(),
                commands = emptyList(),
                cards = emptyList(),
                raisedCardKeys = emptySet(),
                routes = emptyMap(),
                nextCommandSeq = 1,
            )
    }
}

/**
 * One drone's first report after a gap. [estimate] is where the ground last believed the drone was
 * (the pre-gap report dead-reckoned to the new report's time); [reported] is what the drone now says.
 */
internal data class Reconnect(
    val droneId: DroneId,
    val silentSinceMs: Long,
    val estimate: Vec2,
    val reported: Vec2,
    val batteryBefore: Double,
    val batteryAfter: Double,
)
