package dev.linklost.core.sim

import dev.linklost.core.command.Command
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.DecisionCard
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
    val linkDownSinceMs: Long?,
    val linkRestoresAtMs: Long?,
    val gnssJammedSinceMs: Long?,
    val extraLatency: Boolean,
    val inFlight: List<Packet>,
    val ground: GroundState,
) {
    val nowMs: Long get() = tick * TICK_MS
    val linkUp: Boolean get() = linkDownSinceMs == null
    val gnssJammed: Boolean get() = gnssJammedSinceMs != null
    val latencyMs: Long get() = ChaosDefaults.BASE_LATENCY_MS + if (extraLatency) ChaosDefaults.EXTRA_LATENCY_MS else 0L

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
    }
}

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
    /** Accumulated INS error while GNSS is jammed; zero with a fix. */
    val insDrift: Vec2,
    val driftRate: Vec2,
    val altitudePhase: Double,
    val lastGnssFixAtMs: Long,
) {
    /** What the drone itself believes its position is. */
    val estimatedPosition: Vec2 get() = position + insDrift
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
) : Packet

internal data class CommandUplink(
    override val deliverAtMs: Long,
    val command: Command,
) : Packet

internal data class CommandReply(
    override val deliverAtMs: Long,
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
