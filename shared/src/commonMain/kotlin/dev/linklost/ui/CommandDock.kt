package dev.linklost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.core.model.formatMmSs
import dev.linklost.designsystem.CommandButton
import dev.linklost.designsystem.CommandStatusBadge
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.SlideToCommit
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.styledOutline

/**
 * The time that matters for a command's current state, in words: how long a queued command has before it expires,
 * how long a sent one has before it times out, how long ago a finished one finished. Pure, so it is unit tested.
 */
fun commandDeadline(
    c: Command,
    nowMs: Long,
): String? {
    fun secondsUntil(atMs: Long) = ((atMs - nowMs + 999) / 1_000).coerceAtLeast(0)
    return when (c.status) {
        CommandStatus.Queued -> "expires in ${secondsUntil(c.expiresAtMs)} s"
        CommandStatus.Sent -> c.sentAtMs?.let { "${secondsUntil(it + CommandLifecycle.ACK_TIMEOUT_MS)} s left for the reply" }
        else -> c.resolvedAtMs?.let { "${formatMmSs(nowMs - it)} ago" }
    }
}

/**
 * Commands for the selected drone and what became of them, in one place that never scrolls out of view.
 * Desktop: a button stages the command, Shift+Enter or Confirm sends it. Glove: the slide is the confirmation.
 * While a command of the same kind is queued or sent, its control is disabled: a duplicate would only queue behind it.
 */
@Composable
fun CommandDock(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LinkLost.palette
    val d = ui.selected?.let(s::drone)
    Column(
        modifier
            .fillMaxWidth()
            .background(palette.surface)
            // Scrollable only so a very small window can still reach everything; at normal sizes it fits.
            .verticalScroll(rememberScrollState())
            .padding(LinkLost.density.padding)
            .testTag("command-dock"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            LlText("Commands", role = TextRole.Label, tone = Tone.Muted)
            if (d != null) LlText("${d.id.number} ${d.callsign}", role = TextRole.BodyStrong)
            if (!s.link.up) LlText("No link: commands queue and expire after 20 s.", role = TextRole.Small, tone = Tone.Warn)
        }
        if (d == null) {
            LlText("Select a drone (keys 1–4) to command it.", role = TextRole.Small, tone = Tone.Muted)
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Three side by side when there is room; stacked in a narrow window so every status stays one line wide.
            val sideBySide = maxWidth >= LinkLost.layout.sidePanel * 2
            if (sideBySide) {
                Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
                    CommandKind.operatorActions.forEach { kind -> CommandControl(s, d, kind, ui, onIntent, Modifier.weight(1f)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
                    CommandKind.operatorActions.forEach { kind -> CommandControl(s, d, kind, ui, onIntent, Modifier.fillMaxWidth()) }
                }
            }
        }
        val staged = ui.staged
        if (staged != null && staged.droneId == d.id && ui.density == DensityMode.Desktop) {
            StagedConfirm(staged.kind, d.callsign, onIntent)
        }
    }
}

@Composable
private fun CommandControl(
    s: ConsoleSnapshot,
    d: DroneView,
    kind: CommandKind,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier,
) {
    val last = s.commands.lastOrNull { it.droneId == d.id && it.kind == kind }
    val pending = s.commands.isPending(d.id, kind)
    val deadline = last?.let { commandDeadline(it, s.nowMs) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
        if (ui.density == DensityMode.Glove) {
            SlideToCommit(kind.label.lowercase(), { onIntent(UiIntent.IssueNow(kind)) }, enabled = !pending)
            if (last != null) CommandStatusBadge(kind.label, last.status, deadline)
        } else {
            CommandButton(kind.label, last?.status, { onIntent(UiIntent.Stage(kind)) }, enabled = !pending, deadline = deadline)
        }
        // Only a queued command can be withdrawn; once sent, the drone may already be acting on it.
        if (last != null && CommandLifecycle.canCancel(last)) {
            LlButton(
                "Cancel",
                { onIntent(UiIntent.CancelCommand(last.id)) },
                Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Cancel queued ${kind.label} for ${d.callsign}" }
                    .testTag("cancel-${kind.label}"),
            )
        }
    }
}

@Composable
private fun StagedConfirm(
    kind: CommandKind,
    callsign: String,
    onIntent: (UiIntent) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .styledOutline(LinkLost.palette.accent, LinkLost.strokes.hairline, LinkLost.radii.md, LineStyle.Dashed)
            .padding(LinkLost.density.padding)
            .testTag("staged-confirm"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        LlText("Confirm: ${kind.label} → $callsign", role = TextRole.BodyStrong)
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
            LlButton(
                "Confirm (Shift+Enter)",
                { onIntent(UiIntent.ConfirmStaged) },
                emphasis = Emphasis.Primary,
                modifier = Modifier.testTag("confirm-staged"),
            )
            LlButton("Cancel (Esc)", { onIntent(UiIntent.Cancel) })
        }
    }
}
