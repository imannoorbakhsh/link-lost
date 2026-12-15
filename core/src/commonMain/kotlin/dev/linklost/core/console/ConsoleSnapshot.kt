package dev.linklost.core.console

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.MissionMap
import dev.linklost.core.model.Vec2

/**
 * Everything the operator console knows at one instant. This is the only sim output the UI sees:
 * it contains the ground station's *beliefs* (epistemic telemetry), never the sim's ground truth.
 */
data class ConsoleSnapshot(
    val nowMs: Long,
    val link: LinkStatus,
    val gnss: GnssStatus,
    val latencyMs: Long,
    val drones: List<DroneView>,
    val commands: List<Command>,
    val decisions: List<DecisionCard>,
    val map: MissionMap,
) {
    fun drone(id: DroneId): DroneView? = drones.firstOrNull { it.id == id }

    /** Newest command for a drone, if any. */
    fun latestCommand(id: DroneId): Command? = commands.lastOrNull { it.droneId == id }
}

data class LinkStatus(
    val up: Boolean,
    /** When the current outage started; null while the link is up. */
    val downSinceMs: Long?,
    /** When a chaos-induced outage ends; null while the link is up. */
    val restoresAtMs: Long?,
)

data class GnssStatus(
    val jammed: Boolean,
    val jammedSinceMs: Long?,
)

data class DroneView(
    val id: DroneId,
    val callsign: String,
    val position: Epistemic<Vec2>,
    val headingDeg: Epistemic<Double>,
    val altitudeM: Epistemic<Double>,
    val batteryPct: Epistemic<Double>,
    val mode: Epistemic<DroneMode>,
    val gnssFix: Epistemic<Boolean>,
    val route: List<Vec2>,
    val nextWaypoint: Epistemic<Int>,
    /** Simulated camera feed. Frames come over the same link, so they go stale and get lost with it. */
    val video: Epistemic<VideoFrame>,
    /** Sim time the last telemetry packet arrived at the ground station. */
    val lastReceivedAtMs: Long?,
)

enum class Severity { Critical, Warning, Info }

/** A decision the operator owes. Cards are docked beside the map, never modal. */
data class DecisionCard(
    val id: String,
    /** The drone this card is about; for a grouped card, the first of [droneIds]. */
    val droneId: DroneId,
    val severity: Severity,
    val title: String,
    val detail: String,
    val createdAtMs: Long,
    val choices: List<DecisionChoice>,
    /** Every drone sharing this card's cause. One entry unless the card is grouped. */
    val droneIds: List<DroneId> = listOf(droneId),
)

/** One simulated downward-camera frame: where it was looking, which way was up, and when it was captured. */
data class VideoFrame(
    val center: Vec2,
    val headingDeg: Double,
    val capturedAtMs: Long,
)

sealed interface DecisionChoice {
    val label: String

    data class Issue(
        val kind: CommandKind,
    ) : DecisionChoice {
        override val label: String get() = kind.label
    }

    /** Same command to every drone still on a grouped card; closes the card. */
    data class IssueAll(
        val kind: CommandKind,
    ) : DecisionChoice {
        override val label: String get() = "All: ${kind.label}"
    }

    /** Command to one drone on a grouped card; removes only that drone from the card. */
    data class IssueFor(
        val droneId: DroneId,
        val callsign: String,
        val kind: CommandKind,
    ) : DecisionChoice {
        /** Short verb: the row is already headed by the drone's name, and three must fit across a glove-width panel. */
        override val label: String
            get() =
                when (kind) {
                    CommandKind.ReturnHome -> "Home"
                    CommandKind.HoldPosition -> "Hold"
                    CommandKind.ResumeRoute -> "Resume"
                    CommandKind.UploadRoute -> kind.label
                }
    }

    data class Retry(
        val commandId: String,
    ) : DecisionChoice {
        override val label: String get() = "Retry"
    }

    data object Dismiss : DecisionChoice {
        override val label: String get() = "Dismiss"
    }
}

/** Operator inputs. Applied at the start of the next 10 Hz tick so runs stay deterministic. */
sealed interface ConsoleAction {
    data class IssueCommand(
        val droneId: DroneId,
        val kind: CommandKind,
    ) : ConsoleAction

    /** Replaces a drone's route; goes through the normal command lifecycle (queue, send, ack). */
    data class UploadRoute(
        val droneId: DroneId,
        val waypoints: List<Vec2>,
    ) : ConsoleAction

    data class RetryCommand(
        val commandId: String,
    ) : ConsoleAction

    data class ResolveDecision(
        val cardId: String,
        val choice: DecisionChoice,
    ) : ConsoleAction

    /** Cuts every link for [ChaosDefaults.LINK_DROP_MS]. */
    data object DropLink : ConsoleAction

    data class SetGnssJammed(
        val jammed: Boolean,
    ) : ConsoleAction

    data class SetExtraLatency(
        val enabled: Boolean,
    ) : ConsoleAction

    /** Clears every active chaos effect (link drop, jamming, latency). */
    data object ResetChaos : ConsoleAction
}

object ChaosDefaults {
    const val LINK_DROP_MS = 30_000L
    const val BASE_LATENCY_MS = 200L
    const val EXTRA_LATENCY_MS = 2_500L
}
