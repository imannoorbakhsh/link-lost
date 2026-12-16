package dev.linklost.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.formatMmSs

// State → visual mapping. Every state is a colour, a glyph, a border style and a word, so colour is never the only cue.

/** How one state looks: a [tone], a [glyph], a [line] style and words, so colour is never the only cue. */
data class StateStyle(
    val tone: Tone,
    val glyph: Glyph,
    /** The whole meaning in words; what a screen reader says. */
    val label: String,
    val line: LineStyle,
    /** The one or two words on a chip. */
    val word: String = label,
)

/** How a trust level is drawn: verified solid, stale dashed, estimated dotted, lost long-dashed. */
fun EpistemicKind.style(): StateStyle =
    when (this) {
        EpistemicKind.Verified -> StateStyle(Tone.Verified, Glyph.Verified, "Verified", LineStyle.Solid)
        EpistemicKind.Stale -> StateStyle(Tone.Stale, Glyph.Stale, "Stale", LineStyle.Dashed)
        EpistemicKind.Extrapolated -> StateStyle(Tone.Estimated, Glyph.Estimate, "Estimated", LineStyle.Dotted)
        EpistemicKind.Lost -> StateStyle(Tone.Lost, Glyph.Lost, "Lost", LineStyle.LongDash)
    }

/** Never claims success before the drone acknowledged. */
fun CommandStatus.style(): StateStyle =
    when (this) {
        CommandStatus.Queued -> StateStyle(Tone.Warn, Glyph.Clock, "Queued · waiting for link", LineStyle.Dashed, "Queued")
        CommandStatus.Sent -> StateStyle(Tone.Estimated, Glyph.Send, "Sent · awaiting acknowledgement", LineStyle.Dotted, "Sent")
        CommandStatus.Acknowledged -> StateStyle(Tone.Ok, Glyph.Check, "Acknowledged by drone", LineStyle.Solid, "Acknowledged")
        CommandStatus.TimedOut -> StateStyle(Tone.Danger, Glyph.Warning, "Timed out · outcome unknown", LineStyle.LongDash, "Timed out")
        CommandStatus.Failed -> StateStyle(Tone.Danger, Glyph.Lost, "Failed", LineStyle.LongDash)
        // Withdrawn by the operator: nothing happened, so it is quiet, but still said in words and a line style.
        CommandStatus.Cancelled -> StateStyle(Tone.Muted, Glyph.Close, "Cancelled by operator", LineStyle.LongDash, "Cancelled")
    }

/** A command that ran out of time in the queue. It never left the ground, so its outcome is known: nothing happened. */
val ExpiredStyle = StateStyle(Tone.Muted, Glyph.Close, "Expired · never sent", LineStyle.Dashed, "Expired")

/** True when the command timed out while still queued, as opposed to sent and never answered. */
val Command.expiredUnsent: Boolean get() = status == CommandStatus.TimedOut && sentAtMs == null

/** The style of a command as the operator should read it: expired-unsent is its own state, otherwise its [CommandStatus]. */
fun Command.style(): StateStyle = if (expiredUnsent) ExpiredStyle else status.style()

/** "Last seen 00:12", or "Never seen" when there was no report. */
fun lastSeenText(
    value: Epistemic<*>,
    nowMs: Long,
): String = value.ageMs(nowMs)?.let { "Last seen ${formatMmSs(it)}" } ?: "Never seen"

// ---------- chips ----------

/**
 * Border + glyph + word. [upcoming] mutes a state that has not happened yet, so a preview never reads as a result.
 * [drawChip] draws the same chip on the map Canvas from the same tokens; change the two together.
 */
@Composable
fun StateChip(
    style: StateStyle,
    modifier: Modifier = Modifier,
    word: String = style.word,
    /** What a screen reader says when the word alone is too short to stand on its own. */
    spoken: String = word,
    upcoming: Boolean = false,
) {
    val tone = if (upcoming) Tone.Muted else style.tone
    Row(
        modifier =
            modifier
                .styledOutline(LinkLost.palette.color(tone), LinkLost.strokes.hairline, LinkLost.radii.md, style.line)
                .padding(start = LinkLost.layout.chipPad, end = LinkLost.spacing.sm)
                .padding(vertical = LinkLost.layout.chipPad / 2)
                .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LinkLost.layout.chipPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(style.glyph, tone)
        LlText(word, role = TextRole.Label, tone = tone, maxLines = 1, spoken = spoken)
    }
}

/** The trust state of one telemetry value. The number that goes with it (age, error) sits beside the chip, never inside it. */
@Composable
fun EpistemicBadge(
    value: Epistemic<*>,
    modifier: Modifier = Modifier,
) = StateChip(value.kind.style(), modifier.testTag("epistemic-${value.kind.name}"))

/** What became of a command: the state chip, then the command's [title] and the [deadline] that matters in that state. */
@Composable
fun CommandStatusBadge(
    label: String,
    style: StateStyle,
    deadline: String? = null,
    title: String? = null,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier.semantics(mergeDescendants = true) {}.testTag("command-status-$label"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        StateChip(style, spoken = style.label)
        if (title != null) LlText(title, role = TextRole.Small)
        if (deadline != null) LlText("· $deadline", role = TextRole.Small, tone = Tone.Muted)
    }
}
