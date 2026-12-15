package dev.linklost.core.command

import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2

enum class CommandKind(
    val label: String,
) {
    HoldPosition("Hold position"),
    ResumeRoute("Resume route"),
    ReturnHome("Return home"),

    /** Replaces the drone's route with [Command.route]; sent from the mission-planning review. */
    UploadRoute("Send route"),
    ;

    companion object {
        /** One-tap actions shown as command buttons. Route upload has its own plan-review-send flow. */
        val operatorActions: List<CommandKind> = listOf(HoldPosition, ResumeRoute, ReturnHome)
    }
}

enum class CommandStatus {
    Queued,
    Sent,
    Acknowledged,
    TimedOut,
    Failed,

    /** Withdrawn by the operator while still queued. It was never sent, and the drone refuses it if a copy arrives anyway. */
    Cancelled,
    ;

    val isTerminal: Boolean get() = this == Acknowledged || this == TimedOut || this == Failed || this == Cancelled
}

/**
 * One operator command. Only [CommandLifecycle] creates new states, so an instance
 * always holds a status that was reached through legal transitions.
 */
data class Command(
    val id: String,
    val droneId: DroneId,
    val kind: CommandKind,
    val createdAtMs: Long,
    val status: CommandStatus,
    val sentAtMs: Long? = null,
    val resolvedAtMs: Long? = null,
    val failureReason: String? = null,
    val retryOf: String? = null,
    /** Waypoints for [CommandKind.UploadRoute]; null for every other kind. */
    val route: List<Vec2>? = null,
) {
    /** After this moment the command must never be executed, however late it arrives. */
    val expiresAtMs: Long get() = createdAtMs + CommandLifecycle.QUEUE_EXPIRY_MS
}

class IllegalCommandTransition(
    from: CommandStatus,
    to: CommandStatus,
) : IllegalStateException("Illegal command transition $from -> $to")

object CommandLifecycle {
    /** A command that could not be sent within this window is dropped, so it never fires late. */
    const val QUEUE_EXPIRY_MS = 20_000L

    /** A sent command with no acknowledgement after this long is TimedOut (outcome unknown). */
    const val ACK_TIMEOUT_MS = 8_000L

    private val legal: Map<CommandStatus, Set<CommandStatus>> =
        mapOf(
            // Cancel is only possible before sending: once Sent, the drone may already be executing it.
            CommandStatus.Queued to setOf(CommandStatus.Sent, CommandStatus.TimedOut, CommandStatus.Cancelled),
            CommandStatus.Sent to setOf(CommandStatus.Acknowledged, CommandStatus.Failed, CommandStatus.TimedOut),
            CommandStatus.Acknowledged to emptySet(),
            CommandStatus.TimedOut to emptySet(),
            CommandStatus.Failed to emptySet(),
            CommandStatus.Cancelled to emptySet(),
        )

    fun canTransition(
        from: CommandStatus,
        to: CommandStatus,
    ): Boolean = to in legal.getValue(from)

    fun create(
        id: String,
        droneId: DroneId,
        kind: CommandKind,
        nowMs: Long,
        retryOf: String? = null,
        route: List<Vec2>? = null,
    ): Command {
        require((kind == CommandKind.UploadRoute) == (route != null)) { "A route payload goes with UploadRoute and nothing else" }
        return Command(id, droneId, kind, nowMs, CommandStatus.Queued, retryOf = retryOf, route = route)
    }

    fun markSent(
        command: Command,
        nowMs: Long,
    ): Command {
        check(!isExpired(command, nowMs)) { "Command ${command.id} expired; it must time out, not be sent" }
        return transition(command, CommandStatus.Sent, nowMs).copy(sentAtMs = nowMs)
    }

    fun markAcknowledged(
        command: Command,
        nowMs: Long,
    ): Command = transition(command, CommandStatus.Acknowledged, nowMs).copy(resolvedAtMs = nowMs)

    fun markFailed(
        command: Command,
        nowMs: Long,
        reason: String,
    ): Command = transition(command, CommandStatus.Failed, nowMs).copy(resolvedAtMs = nowMs, failureReason = reason)

    fun markTimedOut(
        command: Command,
        nowMs: Long,
        reason: String,
    ): Command = transition(command, CommandStatus.TimedOut, nowMs).copy(resolvedAtMs = nowMs, failureReason = reason)

    fun markCancelled(
        command: Command,
        nowMs: Long,
    ): Command = transition(command, CommandStatus.Cancelled, nowMs).copy(resolvedAtMs = nowMs, failureReason = CANCELLED_REASON)

    /** Only a queued command can be cancelled: it has not left the ground station yet. */
    fun canCancel(command: Command): Boolean = command.status == CommandStatus.Queued

    const val CANCELLED_REASON = "Cancelled by the operator before it was sent."

    /** Queued and past its expiry: it must time out instead of being sent. Boundary is inclusive. */
    fun isExpired(
        command: Command,
        nowMs: Long,
    ): Boolean = command.status == CommandStatus.Queued && nowMs >= command.expiresAtMs

    /** Sent and still unacknowledged after [ACK_TIMEOUT_MS]. Boundary is inclusive. */
    fun isAckOverdue(
        command: Command,
        nowMs: Long,
    ): Boolean = command.status == CommandStatus.Sent && nowMs >= (command.sentAtMs ?: Long.MAX_VALUE) + ACK_TIMEOUT_MS

    fun canRetry(command: Command): Boolean = command.status == CommandStatus.Failed || command.status == CommandStatus.TimedOut

    /** A retry is a brand-new command with a fresh expiry; the original stays in its terminal state. */
    fun retry(
        command: Command,
        newId: String,
        nowMs: Long,
    ): Command {
        check(canRetry(command)) { "Only Failed or TimedOut commands can be retried, not ${command.status}" }
        return create(newId, command.droneId, command.kind, nowMs, retryOf = command.id, route = command.route)
    }

    private fun transition(
        command: Command,
        to: CommandStatus,
        nowMs: Long,
    ): Command {
        if (!canTransition(command.status, to)) throw IllegalCommandTransition(command.status, to)
        require(nowMs >= command.createdAtMs) { "Transition before creation" }
        return command.copy(status = to)
    }
}
