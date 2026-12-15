package dev.linklost.core.sim

import dev.linklost.core.console.FaultEvent
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.console.VideoFrame
import dev.linklost.core.model.DroneId

/** Applies one fault to the world, now. Pure: (world, event) -> world. */
internal object FaultInjector {
    fun inject(
        w: World,
        e: FaultEvent,
    ): World {
        val ids = targets(w, e.target)
        val restoresAt = e.durationMs?.let { w.nowMs + it }
        val tag = tag(w, e.target)
        return when (e.kind) {
            FaultKind.LinkDown -> linkDown(w, ids, uplink = true, downlink = true, restoresAt, tag)
            FaultKind.UplinkDown -> linkDown(w, ids, uplink = true, downlink = false, restoresAt, tag)
            FaultKind.DownlinkDown -> linkDown(w, ids, uplink = false, downlink = true, restoresAt, tag)
            FaultKind.LinkRestore -> w.updateLinks(ids) { it.copy(uplink = LinkLeg(), downlink = LinkLeg()) }
            FaultKind.LossRate -> w.updateLinks(ids) { it.copy(lossRate = (e.value ?: 0.0).coerceIn(0.0, 1.0)) }
            FaultKind.Latency -> w.updateLinks(ids) { it.copy(extraLatencyMs = (e.value ?: 0.0).toLong().coerceAtLeast(0)) }
            FaultKind.Jitter -> w.updateLinks(ids) { it.copy(jitterMs = (e.value ?: 0.0).toLong().coerceAtLeast(0)) }
            FaultKind.DuplicateRate -> w.updateLinks(ids) { it.copy(duplicateRate = (e.value ?: 0.0).coerceIn(0.0, 1.0)) }
            FaultKind.ClockOffset -> w.updateLinks(ids) { it.copy(clockOffsetMs = (e.value ?: 0.0).toLong()) }
            FaultKind.RouteViaRelay -> w.updateLinks(ids - setOfNotNull(w.relayId)) { it.copy(viaRelay = true) }
            FaultKind.RouteDirect -> w.updateLinks(ids) { it.copy(viaRelay = false) }
            FaultKind.GnssJam -> w.copy(gnssJammedSinceMs = w.gnssJammedSinceMs ?: w.nowMs)
            FaultKind.GnssJamClear -> w.copy(gnssJammedSinceMs = null)
            FaultKind.GnssLost -> w.updateDrones(ids) { it.copy(faults = it.faults.copy(gnssLost = true)) }
            FaultKind.BatterySensorStale ->
                w.updateDrones(
                    ids,
                ) { d -> d.copy(faults = d.faults.copy(frozenBattery = d.faults.frozenBattery ?: (d.batteryPct to w.nowMs))) }
            FaultKind.CameraFailed ->
                w.updateDrones(ids) { d ->
                    d.copy(
                        faults =
                            d.faults.copy(
                                frozenFrame =
                                    d.faults.frozenFrame ?: VideoFrame(d.estimatedPosition, d.headingDeg, w.nowMs),
                            ),
                    )
                }
            FaultKind.ClearSensorFaults -> w.updateDrones(ids) { it.copy(faults = SensorFaults()) }
            FaultKind.Reset -> reset(w)
            FaultKind.Note -> w
        }
    }

    /**
     * Takes legs down for [ids]. The cause ("all@5100", "relay2@5100", "drone3@5100") is how alerts later know which
     * silent drones share one problem. Packets already on the air on a leg that just went down are lost with it.
     */
    fun linkDown(
        w: World,
        ids: Collection<DroneId>,
        uplink: Boolean,
        downlink: Boolean,
        restoresAtMs: Long?,
        tag: String,
    ): World {
        val cause = "$tag@${w.nowMs}"
        val down =
            w.updateLinks(ids) { l ->
                l.copy(
                    uplink = if (uplink) l.uplink.down(w.nowMs, restoresAtMs, cause) else l.uplink,
                    downlink = if (downlink) l.downlink.down(w.nowMs, restoresAtMs, cause) else l.downlink,
                )
            }
        return down.copy(inFlight = down.inFlight.filter { legUp(down, it) })
    }

    /** Clears every fault: links, routing, area jamming, the latency switch and every drone's sensor faults. */
    fun reset(w: World): World =
        w.copy(
            links = w.links.mapValues { DroneLink() },
            gnssJammedSinceMs = null,
            extraLatency = false,
            drones = w.drones.map { it.copy(faults = SensorFaults()) },
        )

    /** Whether the leg a packet travels on is up for its drone right now. */
    fun legUp(
        w: World,
        p: Packet,
    ): Boolean =
        when (p) {
            is TelemetryPacket -> w.downlinkUp(p.droneId)
            is CommandReply -> w.downlinkUp(p.droneId)
            is CommandUplink -> w.uplinkUp(p.command.droneId)
            is CancelNotice -> w.uplinkUp(p.droneId)
        }

    private fun targets(
        w: World,
        t: FaultTarget,
    ): Set<DroneId> =
        when (t) {
            FaultTarget.All -> w.drones.map { it.id }.toSet()
            FaultTarget.Area -> emptySet()
            FaultTarget.Relay -> setOfNotNull(w.relayId)
            is FaultTarget.Drone -> if (w.hasDrone(t.id)) setOf(t.id) else emptySet()
        }

    private fun tag(
        w: World,
        t: FaultTarget,
    ): String =
        when (t) {
            FaultTarget.All, FaultTarget.Area -> "all"
            FaultTarget.Relay -> "relay${w.relayId?.number}"
            is FaultTarget.Drone -> "drone${t.id.number}"
        }

    private fun World.updateLinks(
        ids: Collection<DroneId>,
        f: (DroneLink) -> DroneLink,
    ): World = copy(links = links.mapValues { (id, l) -> if (id in ids) f(l) else l })

    private fun World.updateDrones(
        ids: Collection<DroneId>,
        f: (DroneTruth) -> DroneTruth,
    ): World = copy(drones = drones.map { if (it.id in ids) f(it) else it })
}
