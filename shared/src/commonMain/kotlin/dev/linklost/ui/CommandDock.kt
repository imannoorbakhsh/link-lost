package dev.linklost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.designsystem.CommandButton
import dev.linklost.designsystem.CommandStatusBadge
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.Progress
import dev.linklost.designsystem.ProgressText
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.style

/**
 * Commands for the selected drone and what became of them, pinned to the bottom of the right rail so they never scroll
 * out of view. A button only arms the command; the review panel sends it (a button on desktop, a slide with gloves).
 * While a command of the same kind is queued or sent its button is disabled: a duplicate would only queue behind it.
 */
@Composable
internal fun CommandDock(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier = Modifier,
    /** Narrow windows stack the buttons, each with its own status under it. */
    stacked: Boolean = false,
) {
    val d = ui.selected?.let(s::drone)
    Column(modifier.fillMaxWidth().background(LinkLost.palette.elevated).testTag("command-dock")) {
        Box(Modifier.fillMaxWidth().height(LinkLost.strokes.hairline).background(LinkLost.palette.line))
        Column(
            // Scrollable only so a very small window can still reach everything; at normal sizes it fits.
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(LinkLost.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
        ) {
            if (d == null) {
                LlText("Command", role = TextRole.Label, tone = Tone.Muted)
                LlText("Select a drone (keys 1–${s.drones.size}) to command it.", role = TextRole.Small, tone = Tone.Muted)
                return@Column
            }
            if (stacked) StackedCommands(s, d, onIntent) else CommandRow(s, d, onIntent)
        }
    }
}

/**
 * Status above, buttons below: the buttons are pinned to the bottom edge, so they never move when a status or a Cancel
 * button appears over them.
 */
@Composable
private fun CommandRow(
    s: ConsoleSnapshot,
    d: DroneView,
    onIntent: (UiIntent) -> Unit,
) {
    // Everything still in flight; otherwise the last thing that happened.
    val own = s.commands.filter { it.droneId == d.id && it.kind in CommandKind.operatorActions }
    val shown = own.filter { !it.status.isTerminal }.ifEmpty { listOfNotNull(own.lastOrNull()) }
    if (shown.isEmpty()) StatusLine { DockTitle(d) }
    shown.forEach { c ->
        StatusLine {
            CommandStatusBadge(
                c.kind.label,
                c.style(),
                commandDeadline(c, s.nowMs),
                title = c.kind.shortLabel,
                modifier = Modifier.weight(1f),
            )
            if (CommandLifecycle.canCancel(c)) CancelButton(c, d, onIntent)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
        CommandKind.operatorActions.forEach { kind ->
            LlButton(
                kind.shortLabel,
                { onIntent(UiIntent.Stage(kind)) },
                Modifier.weight(1f).testTag("command-${kind.label}"),
                enabled = !s.commands.isPending(d.id, kind),
                spoken = kind.label,
            )
        }
    }
}

@Composable
private fun StatusLine(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = LinkLost.density.minTarget),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Which drone the buttons act on, and whether a command would go out now or wait. */
@Composable
private fun DockTitle(d: DroneView) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm), itemVerticalAlignment = Alignment.CenterVertically) {
        LlText("Command · Drone ${d.id.number}", role = TextRole.Label, tone = Tone.Muted, maxLines = 1)
        ProgressText(
            if (d.reachable) {
                Progress("Link up · sends at once")
            } else {
                Progress("No link · queues for", CommandLifecycle.QUEUE_EXPIRY_MS / 1_000)
            },
        )
    }
}

@Composable
private fun StackedCommands(
    s: ConsoleSnapshot,
    d: DroneView,
    onIntent: (UiIntent) -> Unit,
) {
    DockTitle(d)
    CommandKind.operatorActions.forEach { kind ->
        val last = s.commands.lastOrNull { it.droneId == d.id && it.kind == kind }
        CommandButton(
            kind.label,
            last?.status,
            { onIntent(UiIntent.Stage(kind)) },
            Modifier.fillMaxWidth(),
            enabled = !s.commands.isPending(d.id, kind),
            deadline = last?.let { commandDeadline(it, s.nowMs) },
            statusStyle = last?.style(),
        )
        if (last != null && CommandLifecycle.canCancel(last)) CancelButton(last, d, onIntent, Modifier.fillMaxWidth())
    }
}

/** Only a queued command can be withdrawn; once sent, the drone may already be acting on it. */
@Composable
private fun CancelButton(
    c: Command,
    d: DroneView,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    LlButton(
        "Cancel",
        { onIntent(UiIntent.CancelCommand(c.id)) },
        modifier
            .semantics { contentDescription = "Cancel queued ${c.kind.label} for ${d.callsign}" }
            .testTag("cancel-${c.kind.label}"),
    )
}
