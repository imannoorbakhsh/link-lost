package dev.linklost.core.console

import dev.linklost.core.model.DroneId

/**
 * Faults a scenario can inject. Link faults act on a drone's own link (uplink = ground to drone, downlink = drone to
 * ground); sensor faults act inside one drone while its link stays fine.
 */
enum class FaultKind(
    /** The name used in scenario JSON. */
    val jsonName: String,
) {
    /** Both directions down; restores after `durationMs`, or stays down until [LinkRestore]. */
    LinkDown("linkDown"),
    UplinkDown("uplinkDown"),
    DownlinkDown("downlinkDown"),
    LinkRestore("linkRestore"),

    /** Fraction of packets lost on the link, 0.0 to 1.0 (`value`). */
    LossRate("lossRate"),

    /** Extra one-way latency on the link in milliseconds (`value`). */
    Latency("latency"),

    /** Random extra delay per packet, 0 to `value` ms. Packets can overtake each other. */
    Jitter("jitter"),

    /** Fraction of packets delivered twice, 0.0 to 1.0 (`value`). */
    DuplicateRate("duplicateRate"),

    /** The drone's clock runs `value` ms ahead (negative: behind) of the ground's. */
    ClockOffset("clockOffset"),

    /** The drone's traffic goes through the relay drone; if the relay loses its link, so does this drone. */
    RouteViaRelay("routeViaRelay"),
    RouteDirect("routeDirect"),

    /** Area jamming: every drone loses GNSS. */
    GnssJam("gnssJam"),
    GnssJamClear("gnssJamClear"),

    /** One drone loses GNSS (its own receiver), while its link is fine. */
    GnssLost("gnssLost"),

    /** The battery sensor stops updating; the drone keeps sending its last reading with that reading's time. */
    BatterySensorStale("batterySensorStale"),

    /** The camera stops; the drone keeps sending its last frame with that frame's time. */
    CameraFailed("cameraFailed"),
    ClearSensorFaults("clearSensorFaults"),

    /** Clears every fault, link and sensor alike. */
    Reset("reset"),

    /** No fault; carries a hint for the operator. */
    Note("note"),
    ;

    companion object {
        fun fromJson(name: String): FaultKind? = entries.firstOrNull { it.jsonName == name }
    }
}

sealed interface FaultTarget {
    /** Every drone's link (or, for sensor faults, every drone). */
    data object All : FaultTarget

    /** The operating area, for area effects such as GNSS jamming. */
    data object Area : FaultTarget

    /** The relay drone the others can route through. */
    data object Relay : FaultTarget

    data class Drone(
        val id: DroneId,
    ) : FaultTarget
}

/** One scripted fault, [atMs] after the scenario starts. */
data class FaultEvent(
    val atMs: Long,
    val target: FaultTarget,
    val kind: FaultKind,
    val durationMs: Long? = null,
    val value: Double? = null,
    /** One short line for the operator, shown while this step is the latest. */
    val hint: String? = null,
) {
    /**
     * The actions this event becomes. Events that mean exactly what an existing chaos action does map to that action, so
     * the guided scenario drives the sim the same way it always has; everything else is an [ConsoleAction.InjectFault].
     */
    fun toActions(): List<ConsoleAction> =
        when {
            kind == FaultKind.Note -> emptyList()
            kind == FaultKind.Reset && target == FaultTarget.All -> listOf(ConsoleAction.ResetChaos)
            kind == FaultKind.LinkDown && target == FaultTarget.All && durationMs == ChaosDefaults.LINK_DROP_MS ->
                listOf(ConsoleAction.DropLink)
            kind == FaultKind.GnssJam -> listOf(ConsoleAction.SetGnssJammed(true))
            kind == FaultKind.GnssJamClear -> listOf(ConsoleAction.SetGnssJammed(false))
            else -> listOf(ConsoleAction.InjectFault(this))
        }
}

/** A named, validated fault timeline. Built-in ones live in [BuiltInScenarios]; any other comes from [ScenarioJson]. */
data class ScenarioScript(
    val name: String,
    val title: String,
    val description: String,
    val events: List<FaultEvent>,
) {
    val durationMs: Long get() = events.maxOfOrNull { it.atMs } ?: 0L
}

/** One drone's link as the console sees it. */
data class DroneLinkView(
    val uplinkUp: Boolean,
    val downlinkUp: Boolean,
    val viaRelay: Boolean,
    val isRelay: Boolean,
    val lossRate: Double,
    val latencyMs: Long,
)
