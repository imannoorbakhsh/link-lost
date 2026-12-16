package dev.linklost.core.sim

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.CompassPoint
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.DroneReconnect
import dev.linklost.core.console.ExpiredCommand
import dev.linklost.core.console.ReconnectReport
import dev.linklost.core.console.Severity
import dev.linklost.core.console.VideoFrame
import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.core.epistemic.PositionReport
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.core.model.headingOf
import dev.linklost.core.model.isInside
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * One pure 10 Hz step. Order inside a tick (fixed, so runs are reproducible):
 * restore link -> operator actions -> drone physics -> ground station sends/expires commands
 * -> drones transmit telemetry -> deliver due packets -> raise decision cards.
 */
internal object SimEngine {
    private const val DT_S = World.TICK_MS / 1_000.0

    // The limits as the operator reads them; text quotes these, never a typed number.
    private val EXPIRY = "${CommandLifecycle.QUEUE_EXPIRY_MS / 1_000} s"
    private val ACK_TIMEOUT = "${CommandLifecycle.ACK_TIMEOUT_MS / 1_000} s"
    private val RESERVE = "${Scenario.LOW_BATTERY_PCT.roundToInt()} %"

    fun step(
        world: World,
        actions: List<ConsoleAction>,
    ): World {
        var w = world.copy(tick = world.tick + 1)
        w = restoreLinkIfDue(w)
        for (action in actions) w = apply(w, action)
        w = w.copy(drones = w.drones.map { move(it, w) })
        w = processCommands(w)
        w = transmitTelemetry(w)
        w = deliver(w)
        return raiseCards(w)
    }

    private fun restoreLinkIfDue(w: World): World {
        fun LinkLeg.restored() = if (restoresAtMs != null && w.nowMs >= restoresAtMs) LinkLeg() else this
        return w.copy(links = w.links.mapValues { (_, l) -> l.copy(uplink = l.uplink.restored(), downlink = l.downlink.restored()) })
    }

    // ---- operator actions ----

    private fun apply(
        w: World,
        action: ConsoleAction,
    ): World =
        when (action) {
            // Commands for drones that do not exist are ignored at intake; they would otherwise fail on delivery.
            is ConsoleAction.IssueCommand -> if (w.hasDrone(action.droneId)) issue(w, action.droneId, action.kind, retryOf = null) else w
            is ConsoleAction.UploadRoute ->
                if (w.hasDrone(
                        action.droneId,
                    )
                ) {
                    issue(w, action.droneId, CommandKind.UploadRoute, retryOf = null, route = action.waypoints)
                } else {
                    w
                }
            is ConsoleAction.RetryCommand -> retry(w, action.commandId)
            is ConsoleAction.CancelCommand -> cancel(w, action.commandId)
            is ConsoleAction.ResolveDecision -> resolve(w, action.cardId, action.choice)
            // One cause for every link: all drones lose both directions together, and packets on the air are lost.
            ConsoleAction.DropLink ->
                FaultInjector.linkDown(
                    w,
                    w.drones.map { it.id },
                    uplink = true,
                    downlink = true,
                    w.nowMs + ChaosDefaults.LINK_DROP_MS,
                    "all",
                )
            is ConsoleAction.SetGnssJammed ->
                w.copy(gnssJammedSinceMs = if (action.jammed) w.gnssJammedSinceMs ?: w.nowMs else null)
            is ConsoleAction.SetExtraLatency -> w.copy(extraLatency = action.enabled)
            ConsoleAction.ResetChaos -> FaultInjector.reset(w)
            is ConsoleAction.InjectFault -> FaultInjector.inject(w, action.event)
        }

    private fun issue(
        w: World,
        droneId: DroneId,
        kind: CommandKind,
        retryOf: String?,
        route: List<Vec2>? = null,
    ): World {
        val seq = w.ground.nextCommandSeq
        val command = CommandLifecycle.create("C$seq", droneId, kind, w.nowMs, retryOf, route)
        return w.copy(ground = w.ground.copy(commands = w.ground.commands + command, nextCommandSeq = seq + 1))
    }

    /**
     * Cancels a command that is still queued. Actions are applied before the ground station sends anything in this tick,
     * so a cancel and a returning link on the same tick resolve in the cancel's favour: the command is never sent.
     * A command that already left (Sent or later) cannot be called back, so the cancel is then ignored.
     */
    private fun cancel(
        w: World,
        commandId: String,
    ): World {
        val c = w.ground.commands.firstOrNull { it.id == commandId } ?: return w
        if (!CommandLifecycle.canCancel(c)) return w
        val cancelled = CommandLifecycle.markCancelled(c, w.nowMs)
        // Belt and braces: tell the drone, so a copy that somehow reaches it is refused.
        val notice = if (w.uplinkUp(c.droneId)) listOf(CancelNotice(w.nowMs + w.latencyMs(c.droneId), c.droneId, c.id)) else emptyList()
        return w.copy(
            ground = w.ground.copy(commands = w.ground.commands.map { if (it.id == commandId) cancelled else it }),
            inFlight = w.inFlight + notice,
        )
    }

    private fun retry(
        w: World,
        commandId: String,
    ): World {
        val original = w.ground.commands.firstOrNull { it.id == commandId } ?: return w
        if (!CommandLifecycle.canRetry(original)) return w
        val seq = w.ground.nextCommandSeq
        val retried = CommandLifecycle.retry(original, "C$seq", w.nowMs)
        val ground =
            w.ground.copy(
                commands = w.ground.commands + retried,
                nextCommandSeq = seq + 1,
                cards = w.ground.cards.filterNot { it.id == commandCardKey(commandId) },
            )
        return w.copy(ground = ground)
    }

    private fun resolve(
        w: World,
        cardId: String,
        choice: DecisionChoice,
    ): World {
        val card = w.ground.cards.firstOrNull { it.id == cardId } ?: return w
        val closed = w.copy(ground = w.ground.copy(cards = w.ground.cards - card))
        return when (choice) {
            is DecisionChoice.Issue -> issue(closed, card.droneId, choice.kind, retryOf = null)
            is DecisionChoice.IssueAll -> card.droneIds.fold(closed) { acc, d -> issue(acc, d, choice.kind, retryOf = null) }
            is DecisionChoice.IssueFor -> {
                if (choice.droneId !in card.droneIds) return w
                val remaining = card.droneIds - choice.droneId
                val reduced =
                    if (remaining.isEmpty()) {
                        closed
                    } else {
                        val left = linkCard(w, linkCardSince(card.id), linkCardCause(card.id), remaining, card.createdAtMs)
                        w.copy(ground = w.ground.copy(cards = w.ground.cards.map { if (it.id == card.id) left else it }))
                    }
                issue(reduced, choice.droneId, choice.kind, retryOf = null)
            }
            is DecisionChoice.Retry -> retry(closed, choice.commandId)
            DecisionChoice.Dismiss -> closed
        }
    }

    // ---- physics (ground truth) ----

    private fun move(
        d: DroneTruth,
        w: World,
    ): DroneTruth {
        val target =
            when (d.mode) {
                DroneMode.Route -> d.route[d.waypointIndex]
                DroneMode.ReturnHome -> w.map.home
                DroneMode.Hold -> d.holdPoint ?: d.position
            }
        val stepM = World.SPEED_M_PER_S * DT_S
        val toTarget = target - d.position
        val arrived = toTarget.length <= stepM
        val newPosition = if (arrived) target else d.position + toTarget.normalized() * stepM
        val velocity = (newPosition - d.position) * (1.0 / DT_S)
        val moving = velocity.length > 0.1
        val nextMode = if (arrived && d.mode == DroneMode.ReturnHome) DroneMode.Hold else d.mode
        val nextHold = if (arrived && d.mode == DroneMode.ReturnHome) w.map.home else d.holdPoint
        val nextWaypoint = if (arrived && d.mode == DroneMode.Route) (d.waypointIndex + 1) % d.route.size else d.waypointIndex
        val drain = if (moving) World.DRAIN_MOVING_PCT_PER_S else World.DRAIN_HOLD_PCT_PER_S
        return d.copy(
            position = newPosition,
            velocity = velocity,
            headingDeg = if (moving) headingOf(velocity) else d.headingDeg,
            altitudeM = 120.0 + 4.0 * sin(w.nowMs / 9_000.0 + d.altitudePhase),
            batteryPct = (d.batteryPct - drain * DT_S).coerceAtLeast(0.0),
            mode = nextMode,
            holdPoint = nextHold,
            waypointIndex = nextWaypoint,
            insDrift = if (noFix(w, d)) d.insDrift + d.driftRate * DT_S else Vec2.ZERO,
            lastGnssFixAtMs = if (noFix(w, d)) d.lastGnssFixAtMs else w.nowMs,
        )
    }

    // ---- ground station command handling ----

    /**
     * Bounded history: keep every live command, every command an open card refers to, and the newest
     * [World.COMMAND_HISTORY] overall. Without this the list (walked every tick) grows for the whole session.
     */
    private fun prune(
        commands: List<Command>,
        cards: List<DecisionCard>,
    ): List<Command> {
        if (commands.size <= World.COMMAND_HISTORY) return commands
        val referenced = cards.map { it.id }.toSet()
        val keepFrom = commands.size - World.COMMAND_HISTORY
        return commands.filterIndexed { i, c -> i >= keepFrom || !c.status.isTerminal || commandCardKey(c.id) in referenced }
    }

    private fun processCommands(w: World): World {
        val uplinks = mutableListOf<Packet>()
        val commands =
            w.ground.commands.map { c ->
                when {
                    // Expiry is checked before sending: at exactly 20 s a queued command times out.
                    CommandLifecycle.isExpired(c, w.nowMs) ->
                        CommandLifecycle.markTimedOut(c, w.nowMs, "No link for $EXPIRY. Dropped so it cannot run late.")
                    c.status == CommandStatus.Queued && w.uplinkUp(c.droneId) -> {
                        val sent = CommandLifecycle.markSent(c, w.nowMs)
                        // A lost uplink still leaves the command Sent: it is retransmitted, and times out after 8 s.
                        uplinks += transmit(w, c.droneId, CHANNEL_UPLINK) { at -> CommandUplink(at, sent) }
                        sent
                    }
                    // No acknowledgement yet: send the same command (same id) again every 2 s. The drone runs it at most once.
                    c.status == CommandStatus.Sent &&
                        !CommandLifecycle.isAckOverdue(c, w.nowMs) &&
                        w.uplinkUp(c.droneId) &&
                        (w.nowMs - (c.sentAtMs ?: w.nowMs)).let { it > 0 && it % RETRANSMIT_MS == 0L } -> {
                        uplinks += transmit(w, c.droneId, CHANNEL_UPLINK) { at -> CommandUplink(at, c) }
                        c
                    }
                    CommandLifecycle.isAckOverdue(c, w.nowMs) ->
                        CommandLifecycle.markTimedOut(
                            c,
                            w.nowMs,
                            "No acknowledgement within $ACK_TIMEOUT. Outcome unknown: check the drone's mode.",
                        )
                    else -> c
                }
            }
        return w.copy(ground = w.ground.copy(commands = prune(commands, w.ground.cards)), inFlight = w.inFlight + uplinks)
    }

    // ---- radio ----

    private const val CHANNEL_TELEMETRY = 1L
    private const val CHANNEL_UPLINK = 2L
    private const val CHANNEL_REPLY = 3L

    /** No GNSS fix: area jamming, or this drone's own receiver has failed. */
    private fun noFix(
        w: World,
        d: DroneTruth,
    ): Boolean = w.gnssJammed || d.faults.gnssLost

    /**
     * Whether this tick's packet on [channel] for [id] is lost, from the link's loss rate (and the relay's, if routed
     * through it). Seeded noise, so a run with losses still replays exactly. A loss rate of 0 never loses anything.
     */
    private fun lost(
        w: World,
        id: DroneId,
        channel: Long,
    ): Boolean {
        val own = w.link(id).lossRate
        val relay = w.relayId?.takeIf { w.link(id).viaRelay && it != id }?.let { w.link(it).lossRate } ?: 0.0
        val rate = 1.0 - (1.0 - own) * (1.0 - relay)
        if (rate <= 0.0) return false
        val u = (Noise.signed(w.seed xor LOSS_SALT, w.tick * 4 + channel, id.number.toLong()) + 1.0) / 2.0
        return u < rate
    }

    private const val LOSS_SALT = 0x10557L
    private const val CHANNEL_SALT = 0x0D0BL

    /** Ground retransmits an unacknowledged command this often, until the 8 s acknowledgement timeout. */
    const val RETRANSMIT_MS = 2_000L

    /**
     * One packet on [id]'s link: lost by the loss rate, otherwise delivered after the link latency plus up to the link's
     * jitter (so packets can overtake each other), and sometimes twice (duplicate rate). All draws are seeded.
     */
    private fun transmit(
        w: World,
        id: DroneId,
        channel: Long,
        make: (Long) -> Packet,
    ): List<Packet> {
        if (lost(w, id, channel)) return emptyList()
        val link = w.link(id)

        fun draw(salt: Long) = (Noise.signed(w.seed xor CHANNEL_SALT xor salt, w.tick * 8 + channel, id.number.toLong()) + 1.0) / 2.0

        fun jitter(salt: Long) = if (link.jitterMs > 0) (draw(salt) * link.jitterMs).toLong() else 0L
        val at = w.nowMs + w.latencyMs(id)
        val first = make(at + jitter(1))
        val twice = link.duplicateRate > 0.0 && draw(2) < link.duplicateRate
        return if (twice) listOf(first, make(at + World.TICK_MS + jitter(3))) else listOf(first)
    }

    private fun transmitTelemetry(w: World): World {
        val packets =
            w.drones.filter { w.downlinkUp(it.id) }.flatMap { d ->
                val battery = d.faults.frozenBattery
                // The drone stamps readings with its own clock, which may be off by the link's clock offset.
                val clock = w.link(d.id).clockOffsetMs
                transmit(w, d.id, CHANNEL_TELEMETRY) { at ->
                    TelemetryPacket(
                        deliverAtMs = at,
                        droneId = d.id,
                        measuredAtMs = w.nowMs + clock,
                        position = d.estimatedPosition,
                        velocity = d.velocity,
                        headingDeg = d.headingDeg,
                        altitudeM = d.altitudeM,
                        batteryPct = battery?.first ?: d.batteryPct,
                        mode = d.mode,
                        gnssFix = !noFix(w, d),
                        lastGnssFixAtMs = d.lastGnssFixAtMs,
                        waypointIndex = d.waypointIndex,
                        batteryMeasuredAtMs = (battery?.second ?: w.nowMs) + clock,
                        videoFrame =
                            (d.faults.frozenFrame ?: VideoFrame(d.estimatedPosition, d.headingDeg, w.nowMs)).let {
                                it.copy(
                                    capturedAtMs =
                                        it.capturedAtMs + clock,
                                )
                            },
                        seq = w.tick,
                    )
                }
            }
        return w.copy(inFlight = w.inFlight + packets)
    }

    private fun deliver(world: World): World {
        val (due, later) = world.inFlight.partition { it.deliverAtMs <= world.nowMs }
        var w = world.copy(inFlight = later)
        // A packet whose leg is down when it is due is lost with the link.
        for (packet in due.filter { FaultInjector.legUp(world, it) }) {
            w =
                when (packet) {
                    is TelemetryPacket -> receiveTelemetry(w, packet)
                    is CommandUplink -> droneReceives(w, packet.command)
                    is CommandReply -> receiveReply(w, packet)
                    is CancelNotice -> droneNotesCancel(w, packet)
                }
        }
        return w
    }

    private fun receiveTelemetry(
        w: World,
        raw: TelemetryPacket,
    ): World {
        val previous = w.ground.telemetry[raw.droneId]
        // A duplicate, or a report overtaken by a newer one (jitter): keep the newer one.
        if (previous != null && previous.seq >= raw.seq) return w
        // A reading cannot be newer than its arrival: a drone clock running ahead must not make data look fresher.
        val p =
            raw.copy(
                measuredAtMs = minOf(raw.measuredAtMs, w.nowMs),
                batteryMeasuredAtMs = minOf(raw.batteryMeasuredAtMs, w.nowMs),
                videoFrame = raw.videoFrame?.let { it.copy(capturedAtMs = minOf(it.capturedAtMs, w.nowMs)) },
            )
        val lastRx = w.ground.receivedAtMs[p.droneId]
        // First report after a gap: compare what the drone now says with what the ground had estimated.
        val reconnect =
            if (previous != null && lastRx != null && w.nowMs - lastRx >= World.RECONNECT_REPORT_AFTER_MS) {
                val estimate =
                    EpistemicPolicy
                        .position(
                            PositionReport(
                                previous.position,
                                previous.velocity,
                                previous.measuredAtMs,
                                previous.gnssFix,
                                previous.lastGnssFixAtMs,
                            ),
                            p.measuredAtMs,
                        ).bestValue ?: previous.position
                Reconnect(p.droneId, lastRx, estimate, p.position, previous.batteryPct, p.batteryPct)
            } else {
                null
            }
        return w.copy(
            ground =
                w.ground.copy(
                    telemetry = w.ground.telemetry + (p.droneId to p),
                    receivedAtMs = w.ground.receivedAtMs + (p.droneId to w.nowMs),
                    reconnects = w.ground.reconnects + listOfNotNull(reconnect),
                    cards = withdrawFromLinkCards(w, p.droneId),
                ),
        )
    }

    /** A drone that reports again leaves any open link-loss card; a card with no drones left closes. */
    private fun withdrawFromLinkCards(
        w: World,
        droneId: DroneId,
    ): List<DecisionCard> =
        w.ground.cards.mapNotNull { card ->
            if (!card.id.startsWith(LINK_CARD_PREFIX) || droneId !in card.droneIds) return@mapNotNull card
            val remaining = card.droneIds - droneId
            if (remaining.isEmpty()) null else linkCard(w, linkCardSince(card.id), linkCardCause(card.id), remaining, card.createdAtMs)
        }

    private fun droneNotesCancel(
        w: World,
        notice: CancelNotice,
    ): World = w.copy(drones = w.drones.map { if (it.id == notice.droneId) it.copy(cancelled = it.cancelled + notice.commandId) else it })

    /** Drone-side guard: an expired command is refused even if it arrives, so it can never fire late. */
    private fun droneReceives(
        w: World,
        command: Command,
    ): World {
        val drone = w.drone(command.droneId)
        // At most once: a duplicate or a retransmission gets the answer the first copy got, and nothing runs again.
        if (command.id in drone.handled) {
            val again = drone.handled.getValue(command.id)
            return w.copy(
                inFlight =
                    w.inFlight +
                        transmit(
                            w,
                            drone.id,
                            CHANNEL_REPLY,
                        ) { at -> CommandReply(at, drone.id, command.id, again == null, again) },
            )
        }
        val refusal =
            when {
                command.status == CommandStatus.Cancelled || command.id in drone.cancelled ->
                    "Cancelled by the operator; the drone refused it."
                w.nowMs >= command.expiresAtMs -> "Arrived after its $EXPIRY expiry; the drone refused it."
                (command.kind == CommandKind.ResumeRoute || command.kind == CommandKind.UploadRoute) &&
                    drone.batteryPct < Scenario.LOW_BATTERY_PCT ->
                    "Refused by the drone: battery is below the $RESERVE reserve."
                command.kind == CommandKind.UploadRoute -> routeRefusal(command.route.orEmpty(), w.map.geofence)
                else -> null
            }
        val updated =
            (
                if (refusal ==
                    null
                ) {
                    execute(drone, command)
                } else {
                    drone
                }
            ).let { it.copy(handled = it.handled + (command.id to refusal)) }
        val replies =
            transmit(
                w,
                drone.id,
                CHANNEL_REPLY,
            ) { at -> CommandReply(at, drone.id, command.id, accepted = refusal == null, reason = refusal) }
        return w.copy(drones = w.drones.map { if (it.id == updated.id) updated else it }, inFlight = w.inFlight + replies)
    }

    /** Drone-side route check: never fly a route that is empty or leaves the geofence. */
    private fun routeRefusal(
        route: List<Vec2>,
        geofence: List<Vec2>,
    ): String? {
        if (route.isEmpty()) return "Refused by the drone: the route has no waypoints."
        val outside = route.indexOfFirst { !it.isInside(geofence) }
        return if (outside >= 0) "Refused by the drone: waypoint ${outside + 1} is outside the geofence." else null
    }

    private fun execute(
        d: DroneTruth,
        command: Command,
    ): DroneTruth =
        when (command.kind) {
            CommandKind.HoldPosition -> d.copy(mode = DroneMode.Hold, holdPoint = d.position)
            CommandKind.ResumeRoute -> d.copy(mode = DroneMode.Route, holdPoint = null)
            CommandKind.ReturnHome -> d.copy(mode = DroneMode.ReturnHome, holdPoint = null)
            CommandKind.UploadRoute -> d.copy(route = command.route.orEmpty(), waypointIndex = 0, mode = DroneMode.Route, holdPoint = null)
        }

    private fun receiveReply(
        w: World,
        reply: CommandReply,
    ): World {
        val commands =
            w.ground.commands.map { c ->
                // A reply to a command we already timed out is ignored: TimedOut is terminal.
                if (c.id != reply.commandId || c.status != CommandStatus.Sent) {
                    c
                } else if (reply.accepted) {
                    CommandLifecycle.markAcknowledged(c, w.nowMs)
                } else {
                    CommandLifecycle.markFailed(c, w.nowMs, reply.reason ?: "Refused by the drone.")
                }
            }
        // The ground only believes a new route once the drone has acknowledged it.
        val acked = commands.firstOrNull { it.id == reply.commandId && it.status == CommandStatus.Acknowledged && it.route != null }
        val routes = acked?.let { w.ground.routes + (it.droneId to it.route.orEmpty()) } ?: w.ground.routes
        return w.copy(ground = w.ground.copy(commands = commands, routes = routes))
    }

    // ---- decision cards ----

    private fun raiseCards(w: World): World {
        val sensor = sensorCards(w)
        val candidates = linkCards(w) + commandCards(w) + batteryCards(w) + sensor + listOfNotNull(reconnectCard(w))
        val fresh = candidates.filter { it.id !in w.ground.raisedCardKeys }
        // A sensor card whose condition has cleared is withdrawn: it would otherwise keep reporting a fault that is gone.
        val active = sensor.map { it.id }.toSet()
        val kept = w.ground.cards.filter { c -> SENSOR_PREFIXES.none { c.id.startsWith(it) } || c.id in active }
        if (fresh.isEmpty() && w.ground.reconnects.isEmpty() && kept.size == w.ground.cards.size) return w
        return w.copy(
            ground =
                w.ground.copy(
                    cards = kept + fresh,
                    raisedCardKeys = w.ground.raisedCardKeys + fresh.map { it.id },
                    reconnects = emptyList(),
                ),
        )
    }

    /**
     * "While you were disconnected": one non-blocking card when drones report again after a gap.
     * Uses only the drones' fresh reports (position, battery) and the ground's own command record.
     */
    private fun reconnectCard(w: World): DecisionCard? {
        val back = w.ground.reconnects
        if (back.isEmpty()) return null
        val since = back.minOf { it.silentSinceMs }
        val report =
            ReconnectReport(
                linkDownMs = w.nowMs - since,
                drones =
                    back.map { r ->
                        val off = r.reported - r.estimate
                        DroneReconnect(
                            droneId = r.droneId,
                            callsign = w.drone(r.droneId).callsign,
                            driftM = off.length,
                            driftDirection = if (off.length < DroneReconnect.DRIFT_NONE_BELOW_M) null else CompassPoint.of(headingOf(off)),
                            batteryBeforePct = r.batteryBefore,
                            batteryAfterPct = r.batteryAfter,
                        )
                    },
                expired =
                    w.ground.commands
                        .filter { c -> c.status == CommandStatus.TimedOut && (c.resolvedAtMs ?: 0) >= since }
                        .map { ExpiredCommand(it.droneId, w.drone(it.droneId).callsign, it.kind) },
            )
        return DecisionCard(
            id = "reconnect-${w.nowMs}",
            droneId = back.first().droneId,
            droneIds = back.map { it.droneId },
            severity = Severity.Info,
            title = "While you were disconnected · link down ${formatMmSs(report.linkDownMs)}",
            detail = plainText(report),
            createdAtMs = w.nowMs,
            choices = listOf(DecisionChoice.Dismiss),
            reconnect = report,
        )
    }

    /** Plain-text form of the report, for screen readers and logs. Derived from the fields, never parsed back. */
    private fun plainText(report: ReconnectReport): String {
        val lines =
            report.drones.map { d ->
                val where =
                    d.driftDirection?.let { "${d.driftM.roundToInt()} m ${it.name} of its last estimate" } ?: "where estimated"
                val delta = d.batteryChangePct.roundToInt()
                val before = d.batteryBeforePct.roundToInt()
                val after = d.batteryAfterPct.roundToInt()
                "${d.callsign}: $where · battery $before % → $after % (${if (delta > 0) "+" else ""}$delta)"
            }
        val expired =
            if (report.expired.isEmpty()) {
                "No commands expired."
            } else {
                "Expired while down: " + report.expired.joinToString { "${it.callsign} ${it.kind.label}" }
            }
        return (lines + expired).joinToString("\n")
    }

    /**
     * One card per shared cause. A drone behind a down relay inherits the relay's cause; a drone silent without a recorded
     * cause (heavy packet loss) is grouped by the tick it went silent.
     */
    private fun linkCards(w: World): List<DecisionCard> =
        w.drones
            .mapNotNull { d -> w.ground.receivedAtMs[d.id]?.let { lastRx -> Triple(d.id, lastRx, w.outageCause(d.id) ?: "rx$lastRx") } }
            .filter { (_, lastRx, _) -> w.nowMs - lastRx >= World.RECOVERY_CARD_AFTER_MS }
            .groupBy { it.third }
            .map { (cause, members) -> linkCard(w, members.minOf { it.second }, cause, members.map { it.first }, createdAtMs = w.nowMs) }

    private val linkLossKinds = listOf(CommandKind.ReturnHome, CommandKind.HoldPosition, CommandKind.ResumeRoute)

    private const val LINK_CARD_PREFIX = "link-"

    /** "link-<since>-<cause>": the cause keeps two simultaneous outages apart; the time rebuilds the text when a drone leaves. */
    private fun linkCardKey(
        sinceMs: Long,
        cause: String,
    ) = "$LINK_CARD_PREFIX$sinceMs-$cause"

    private fun linkCardSince(id: String): Long = id.removePrefix(LINK_CARD_PREFIX).substringBefore("-").toLong()

    private fun linkCardCause(id: String): String = id.removePrefix(LINK_CARD_PREFIX).substringAfter("-")

    /** Builds a link-loss card for [ids]: plain actions for one drone; group plus per-drone actions for several. */
    private fun linkCard(
        w: World,
        lastRx: Long,
        cause: String,
        ids: List<DroneId>,
        createdAtMs: Long,
    ): DecisionCard {
        val since = "T+${formatMmSs(lastRx)}"
        val names = ids.map { w.drone(it).callsign }
        val single = ids.size == 1
        // Name the relay when its outage is what cut the others off: that is the one thing to fix.
        val relay =
            w.relayId
                ?.takeIf { r ->
                    !single && r in ids && ids.any { it != r && w.link(it).viaRelay }
                }?.let { w.drone(it).callsign }
        val choices =
            if (single) {
                linkLossKinds.map { DecisionChoice.Issue(it) } + DecisionChoice.Dismiss
            } else {
                listOf(
                    DecisionChoice.IssueAll(CommandKind.ReturnHome),
                    DecisionChoice.IssueAll(CommandKind.HoldPosition),
                    DecisionChoice.Dismiss,
                ) +
                    ids.zip(names).flatMap { (d, name) -> linkLossKinds.map { k -> DecisionChoice.IssueFor(d, name, k) } }
            }
        return DecisionCard(
            id = linkCardKey(lastRx, cause),
            droneId = ids.first(),
            droneIds = ids,
            severity = Severity.Critical,
            title =
                when {
                    single -> "${names.first()}: no link since $since"
                    relay != null -> "Relay $relay down: no link to ${ids.size} drones since $since"
                    else -> "No link to ${ids.size} drones since $since"
                },
            detail =
                (if (single) "Last telemetry at $since. " else "${names.joinToString()}: last telemetry at $since. ") +
                    (if (relay != null) "${(names - relay).joinToString()} route through $relay. " else "") +
                    "Each drone keeps its last mode until the link returns. Commands queue now and expire after $EXPIRY.",
            createdAtMs = createdAtMs,
            choices = choices,
        )
    }

    private val SENSOR_PREFIXES = listOf("gnss-", "sensor-battery-", "camera-")

    /** How long a sensor fault must last, with the link fine, before it becomes a card. */
    private const val SENSOR_CARD_AFTER_MS = 5_000L

    /**
     * Faults inside one drone while its link works: what the ground can see in fresh telemetry. One card per drone and
     * fault (independent causes stay separate). Area jamming is shown in the top bar, so it raises no per-drone GNSS card.
     */
    private fun sensorCards(w: World): List<DecisionCard> =
        w.ground.telemetry.values.flatMap { p ->
            val rx = w.ground.receivedAtMs[p.droneId] ?: return@flatMap emptyList()
            if (w.nowMs - rx >= EpistemicPolicy.VERIFIED_MAX_AGE_MS) return@flatMap emptyList()
            val name = w.drone(p.droneId).callsign
            val frame = p.videoFrame
            listOfNotNull(
                if (!p.gnssFix && !w.gnssJammed && w.nowMs - p.lastGnssFixAtMs >= SENSOR_CARD_AFTER_MS) {
                    DecisionCard(
                        id = "gnss-${p.droneId.number}-${p.lastGnssFixAtMs}",
                        droneId = p.droneId,
                        severity = Severity.Warning,
                        title = "$name: GNSS lost, link fine",
                        detail = "Position is estimated from inertial sensors and drifts. Hold keeps it near its last fix.",
                        createdAtMs = w.nowMs,
                        choices =
                            listOf(
                                DecisionChoice.Issue(CommandKind.HoldPosition),
                                DecisionChoice.Issue(CommandKind.ReturnHome),
                                DecisionChoice.Dismiss,
                            ),
                    )
                } else {
                    null
                },
                if (w.nowMs - p.batteryMeasuredAtMs >= SENSOR_CARD_AFTER_MS * 2) {
                    DecisionCard(
                        id = "sensor-battery-${p.droneId.number}-${p.batteryMeasuredAtMs}",
                        droneId = p.droneId,
                        severity = Severity.Warning,
                        title = "$name: battery reading stuck",
                        detail = "Last reading ${p.batteryPct.roundToInt()} % at T+${formatMmSs(
                            p.batteryMeasuredAtMs,
                        )}. The link is fine, so the sensor stopped updating.",
                        createdAtMs = w.nowMs,
                        choices = listOf(DecisionChoice.Issue(CommandKind.ReturnHome), DecisionChoice.Dismiss),
                    )
                } else {
                    null
                },
                if (frame != null && w.nowMs - frame.capturedAtMs >= SENSOR_CARD_AFTER_MS) {
                    DecisionCard(
                        id = "camera-${p.droneId.number}-${frame.capturedAtMs}",
                        droneId = p.droneId,
                        severity = Severity.Info,
                        title = "$name: camera feed stopped",
                        detail = "Last frame at T+${formatMmSs(frame.capturedAtMs)}. Telemetry is still live.",
                        createdAtMs = w.nowMs,
                        choices = listOf(DecisionChoice.Dismiss),
                    )
                } else {
                    null
                },
            )
        }

    private fun commandCards(w: World): List<DecisionCard> =
        w.ground.commands
            .filter { it.status == CommandStatus.Failed || it.status == CommandStatus.TimedOut }
            .map { c ->
                val verb = if (c.status == CommandStatus.Failed) "failed" else "timed out"
                DecisionCard(
                    id = commandCardKey(c.id),
                    droneId = c.droneId,
                    severity = Severity.Warning,
                    title = "${w.drone(c.droneId).callsign}: ${c.kind.label} $verb",
                    detail = c.failureReason ?: "",
                    createdAtMs = w.nowMs,
                    choices = listOf(DecisionChoice.Retry(c.id), DecisionChoice.Dismiss),
                )
            }

    private fun batteryCards(w: World): List<DecisionCard> =
        w.ground.telemetry.values
            .filter { it.batteryPct < Scenario.LOW_BATTERY_PCT }
            .map { p ->
                DecisionCard(
                    id = "battery-${p.droneId.number}",
                    droneId = p.droneId,
                    severity = Severity.Warning,
                    title = "${w.drone(p.droneId).callsign}: battery below $RESERVE reserve",
                    detail = "Resume route will be refused below the reserve. Returning home keeps a safe margin.",
                    createdAtMs = w.nowMs,
                    choices = listOf(DecisionChoice.Issue(CommandKind.ReturnHome), DecisionChoice.Dismiss),
                )
            }

    private fun commandCardKey(commandId: String) = "cmd-$commandId"
}
