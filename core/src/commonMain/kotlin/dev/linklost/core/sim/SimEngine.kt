package dev.linklost.core.sim

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.Severity
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.core.model.headingOf
import dev.linklost.core.model.isInside
import kotlin.math.sin

/**
 * One pure 10 Hz step. Order inside a tick (fixed, so runs are reproducible):
 * restore link -> operator actions -> drone physics -> ground station sends/expires commands
 * -> drones transmit telemetry -> deliver due packets -> raise decision cards.
 */
internal object SimEngine {
    private const val DT_S = World.TICK_MS / 1_000.0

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
        val restoresAt = w.linkRestoresAtMs ?: return w
        return if (w.nowMs >= restoresAt) w.copy(linkDownSinceMs = null, linkRestoresAtMs = null) else w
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
            is ConsoleAction.ResolveDecision -> resolve(w, action.cardId, action.choice)
            ConsoleAction.DropLink ->
                w.copy(
                    linkDownSinceMs = w.linkDownSinceMs ?: w.nowMs,
                    linkRestoresAtMs = w.nowMs + ChaosDefaults.LINK_DROP_MS,
                    // Packets already on the air are lost with the link.
                    inFlight = emptyList(),
                )
            is ConsoleAction.SetGnssJammed ->
                w.copy(gnssJammedSinceMs = if (action.jammed) w.gnssJammedSinceMs ?: w.nowMs else null)
            is ConsoleAction.SetExtraLatency -> w.copy(extraLatency = action.enabled)
            ConsoleAction.ResetChaos ->
                w.copy(linkDownSinceMs = null, linkRestoresAtMs = null, gnssJammedSinceMs = null, extraLatency = false)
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
                        val lastRx = card.id.removePrefix("link-").toLong()
                        val left = linkCard(w, lastRx, remaining, card.createdAtMs)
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
            insDrift = if (w.gnssJammed) d.insDrift + d.driftRate * DT_S else Vec2.ZERO,
            lastGnssFixAtMs = if (w.gnssJammed) d.lastGnssFixAtMs else w.nowMs,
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
                        CommandLifecycle.markTimedOut(c, w.nowMs, "No link for 20 s. Dropped so it cannot run late.")
                    c.status == CommandStatus.Queued && w.linkUp -> {
                        val sent = CommandLifecycle.markSent(c, w.nowMs)
                        uplinks += CommandUplink(w.nowMs + w.latencyMs, sent)
                        sent
                    }
                    CommandLifecycle.isAckOverdue(c, w.nowMs) ->
                        CommandLifecycle.markTimedOut(c, w.nowMs, "No acknowledgement within 8 s. Outcome unknown: check the drone's mode.")
                    else -> c
                }
            }
        return w.copy(ground = w.ground.copy(commands = prune(commands, w.ground.cards)), inFlight = w.inFlight + uplinks)
    }

    // ---- radio ----

    private fun transmitTelemetry(w: World): World {
        if (!w.linkUp) return w
        val packets =
            w.drones.map { d ->
                TelemetryPacket(
                    deliverAtMs = w.nowMs + w.latencyMs,
                    droneId = d.id,
                    measuredAtMs = w.nowMs,
                    position = d.estimatedPosition,
                    velocity = d.velocity,
                    headingDeg = d.headingDeg,
                    altitudeM = d.altitudeM,
                    batteryPct = d.batteryPct,
                    mode = d.mode,
                    gnssFix = !w.gnssJammed,
                    lastGnssFixAtMs = d.lastGnssFixAtMs,
                    waypointIndex = d.waypointIndex,
                )
            }
        return w.copy(inFlight = w.inFlight + packets)
    }

    private fun deliver(world: World): World {
        val (due, later) = world.inFlight.partition { it.deliverAtMs <= world.nowMs }
        var w = world.copy(inFlight = later)
        if (!w.linkUp) return w
        for (packet in due) {
            w =
                when (packet) {
                    is TelemetryPacket -> receiveTelemetry(w, packet)
                    is CommandUplink -> droneReceives(w, packet.command)
                    is CommandReply -> receiveReply(w, packet)
                }
        }
        return w
    }

    private fun receiveTelemetry(
        w: World,
        p: TelemetryPacket,
    ): World {
        val previous = w.ground.telemetry[p.droneId]
        if (previous != null && previous.measuredAtMs >= p.measuredAtMs) return w
        return w.copy(
            ground =
                w.ground.copy(
                    telemetry = w.ground.telemetry + (p.droneId to p),
                    receivedAtMs = w.ground.receivedAtMs + (p.droneId to w.nowMs),
                ),
        )
    }

    /** Drone-side guard: an expired command is refused even if it arrives, so it can never fire late. */
    private fun droneReceives(
        w: World,
        command: Command,
    ): World {
        val drone = w.drone(command.droneId)
        val refusal =
            when {
                w.nowMs >= command.expiresAtMs -> "Arrived after its 20 s expiry; the drone refused it."
                (command.kind == CommandKind.ResumeRoute || command.kind == CommandKind.UploadRoute) &&
                    drone.batteryPct < Scenario.LOW_BATTERY_PCT ->
                    "Refused by the drone: battery is below the 25 % reserve."
                command.kind == CommandKind.UploadRoute -> routeRefusal(command.route.orEmpty(), w.map.geofence)
                else -> null
            }
        val reply = CommandReply(w.nowMs + w.latencyMs, command.id, accepted = refusal == null, reason = refusal)
        val updated = if (refusal == null) execute(drone, command) else drone
        return w.copy(drones = w.drones.map { if (it.id == updated.id) updated else it }, inFlight = w.inFlight + reply)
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
        val candidates = linkCards(w) + commandCards(w) + batteryCards(w)
        val fresh = candidates.filter { it.id !in w.ground.raisedCardKeys }
        if (fresh.isEmpty()) return w
        return w.copy(
            ground =
                w.ground.copy(
                    cards = w.ground.cards + fresh,
                    raisedCardKeys = w.ground.raisedCardKeys + fresh.map { it.id },
                ),
        )
    }

    /**
     * One card per shared cause. Drones that went silent on the same tick lost the same link, so they
     * share one card, keyed by that tick, with group actions plus per-drone actions.
     */
    private fun linkCards(w: World): List<DecisionCard> =
        w.drones
            .mapNotNull { d -> w.ground.receivedAtMs[d.id]?.let { lastRx -> lastRx to d.id } }
            .filter { (lastRx, _) -> w.nowMs - lastRx >= World.RECOVERY_CARD_AFTER_MS }
            .groupBy({ it.first }, { it.second })
            .map { (lastRx, ids) -> linkCard(w, lastRx, ids, createdAtMs = w.nowMs) }

    private val linkLossKinds = listOf(CommandKind.ReturnHome, CommandKind.HoldPosition, CommandKind.ResumeRoute)

    private fun linkCardKey(lastRx: Long) = "link-$lastRx"

    /** Builds a link-loss card for [ids]: plain actions for one drone; group plus per-drone actions for several. */
    private fun linkCard(
        w: World,
        lastRx: Long,
        ids: List<DroneId>,
        createdAtMs: Long,
    ): DecisionCard {
        val since = "T+${formatMmSs(lastRx)}"
        val names = ids.map { w.drone(it).callsign }
        val single = ids.size == 1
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
            id = linkCardKey(lastRx),
            droneId = ids.first(),
            droneIds = ids,
            severity = Severity.Critical,
            title = if (single) "${names.first()}: no link since $since" else "No link to ${ids.size} drones since $since",
            detail =
                (if (single) "Last telemetry at $since. " else "${names.joinToString()}: last telemetry at $since. ") +
                    "Each drone keeps its last mode until the link returns. Commands queue now and expire after 20 s.",
            createdAtMs = createdAtMs,
            choices = choices,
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
                    title = "${w.drone(p.droneId).callsign}: battery below 25 % reserve",
                    detail = "Resume route will be refused below the reserve. Returning home keeps a safe margin.",
                    createdAtMs = w.nowMs,
                    choices = listOf(DecisionChoice.Issue(CommandKind.ReturnHome), DecisionChoice.Dismiss),
                )
            }

    private fun commandCardKey(commandId: String) = "cmd-$commandId"
}
