package dev.linklost.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import kotlin.math.roundToInt

// The pieces the two rails are made of. Each takes plain words, Epistemic values and callbacks; none knows the simulator.

/** Hairline along the bottom edge: rows are separated by a line, never by boxes inside boxes. */
@Composable
fun Modifier.bottomHairline(color: Color = LinkLost.palette.line): Modifier {
    val width = LinkLost.strokes.hairline
    return drawBehind {
        val y = size.height - width.toPx() / 2
        drawLine(color, Offset(0f, y), Offset(size.width, y), width.toPx())
    }
}

/** A muted uppercase heading for a group of rows, with an optional [trailing] item at the end. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = LinkLost.spacing.lg, end = LinkLost.spacing.lg, top = LinkLost.spacing.lg, bottom = LinkLost.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LlText(title, Modifier.weight(1f).semantics { heading() }, TextRole.Label, Tone.Muted)
        trailing()
    }
}

/** What a focal header is about. The tint is never alone: the header says the same in words, and a hairline closes it. */
enum class FocalTone { Calm, Estimated, Lost, Armed }

/** The one message to read first: eyebrow, headline at focal size, one line of summary. There is one per view. */
@Composable
fun FocalHeader(
    eyebrow: String,
    headline: String,
    tone: FocalTone,
    modifier: Modifier = Modifier,
    /** A duration at focal size beside the headline ("00:38"). */
    figure: String? = null,
    meta: @Composable () -> Unit = {},
    summary: @Composable () -> Unit,
) {
    val p = LinkLost.palette
    val (fill, line) =
        when (tone) {
            FocalTone.Calm -> p.verifiedTint to p.verified
            FocalTone.Estimated -> p.estimatedTint to p.estimated
            FocalTone.Lost -> p.lostTint to p.lost
            FocalTone.Armed -> p.selected to p.accent
        }
    Column(
        modifier
            .fillMaxWidth()
            .background(fill)
            .bottomHairline(line)
            .padding(LinkLost.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LlText(eyebrow, Modifier.weight(1f), TextRole.Label, if (tone == FocalTone.Armed) Tone.Accent else Tone.Muted)
            meta()
        }
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm)) {
            LlText(headline, Modifier.weight(1f).semantics { heading() }, TextRole.Focal)
            if (figure != null) {
                LlText(figure, role = TextRole.FocalValue, tone = if (tone == FocalTone.Lost) Tone.Lost else Tone.Text, maxLines = 1)
            }
        }
        summary()
    }
}

// ---------- roster ----------

/** Words beside a command state, with a countdown when one is running. Two fixed digits, so 10 → 9 moves nothing. */
data class Progress(
    val words: String,
    val seconds: Long? = null,
)

/** A drone's latest command as its roster row shows it. */
data class RosterCommand(
    val title: String,
    val progress: Progress,
    val style: StateStyle,
)

/**
 * One drone: the trust line (name · state · value), why and battery, then its own command. The command slot has a fixed
 * height whether or not there is a command, so rows never move under the pointer.
 */
@Composable
fun RosterRow(
    name: String,
    position: Epistemic<*>,
    nowMs: Long,
    detail: String,
    battery: Epistemic<Double>,
    command: RosterCommand?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Fills the command slot when there is no command. */
    idle: String = "No command",
) {
    val palette = LinkLost.palette
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Column(
        modifier
            .fillMaxWidth()
            .interactive(onClick, role = Role.Tab, onClickLabel = "Select $name", interactionSource = source)
            .semantics { this.selected = selected }
            .then(
                if (selected) {
                    Modifier
                        .background(palette.selected)
                        .styledOutline(palette.accent, LinkLost.strokes.hairline, 0.dp, LineStyle.Solid)
                } else {
                    Modifier.background(if (hovered) palette.elevated else Color.Transparent).bottomHairline()
                },
            ).padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            LlText(name, role = TextRole.BodyStrong, maxLines = 1)
            EpistemicBadge(position)
            Spacer(Modifier.weight(1f))
            ValueSlot(trustMeasure(position, nowMs))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            LlText(detail, Modifier.weight(1f), TextRole.Small, Tone.Muted, maxLines = 1)
            BatteryReading(battery)
        }
        Row(
            Modifier.fillMaxWidth().height(LinkLost.layout.commandSlot).testTag("command-slot"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (command == null) {
                LlText(idle, role = TextRole.Small, tone = Tone.Muted)
            } else {
                Column(Modifier.weight(1f)) {
                    LlText(command.title, role = TextRole.BodyStrong, maxLines = 1)
                    ProgressText(command.progress)
                }
                StateChip(command.style, spoken = "${command.title}, ${command.style.label.lowercase()}")
            }
        }
    }
}

@Composable
private fun BatteryReading(battery: Epistemic<Double>) {
    val style = battery.kind.style()
    Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        // The battery has its own clock: a stuck sensor is stale while the position beside it is verified.
        if (battery.kind != EpistemicKind.Verified) GlyphIcon(style.glyph, style.tone, size = LinkLost.spacing.md)
        LlText("BAT", role = TextRole.Small, tone = Tone.Muted, spoken = "Battery ${style.label.lowercase()}")
        Reading(Measure(battery.bestValue?.roundToInt()?.toString() ?: "—", "%"), small = true)
    }
}

/** [Progress] as small muted words, with the countdown in mono digits when there is one. */
@Composable
fun ProgressText(
    progress: Progress,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        LlText(progress.words, role = TextRole.Small, tone = Tone.Muted, maxLines = 1)
        if (progress.seconds != null) Reading(Measure(progress.seconds.toString().padStart(2), "s"), small = true)
    }
}

/** What the four chips mean, with the limits the policy really uses. */
@Composable
fun TrustKey(
    verifiedUnderMs: Long,
    lostAfterMs: Long,
    modifier: Modifier = Modifier,
) {
    val fresh = verifiedUnderMs / 1_000
    val lost = lostAfterMs / 1_000
    Column(
        modifier.fillMaxWidth().padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        LlText("Trust", role = TextRole.Label, tone = Tone.Muted)
        for ((kind, limit) in listOf(
            EpistemicKind.Verified to Measure("< $fresh", "s"),
            EpistemicKind.Stale to Measure("$fresh–$lost", "s"),
            EpistemicKind.Extrapolated to null,
            EpistemicKind.Lost to Measure("> $lost", "s"),
        )) {
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(LinkLost.layout.keyColumn)) { StateChip(kind.style()) }
                if (limit == null) LlText("calculated", role = TextRole.Small, tone = Tone.Muted) else Reading(limit, small = true)
            }
        }
    }
}

// ---------- decisions ----------

/** One button on a decision: its [label], what it does, and whether it is the recommended choice. */
data class DecisionAction(
    val label: String,
    val onClick: () -> Unit,
    val recommended: Boolean = false,
    /** False while the drone already has this command queued or sent. */
    val enabled: Boolean = true,
)

/** One drone on a decision: the facts and the actions that depend on them share one row. At most one is recommended. */
@Composable
fun DecisionRow(
    name: String,
    position: Epistemic<*>,
    nowMs: Long,
    /** Null when the header above already says it for every row. */
    reason: String?,
    actions: List<DecisionAction>,
    modifier: Modifier = Modifier,
    /** How fast the error grows, when it does. */
    growth: Measure? = null,
) {
    Column(
        modifier.fillMaxWidth().bottomHairline().padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            LlText(name, Modifier.width(LinkLost.spacing.xl), TextRole.BodyStrong, maxLines = 1)
            EpistemicBadge(position)
            Spacer(Modifier.weight(1f))
            ValueSlot(trustMeasure(position, nowMs))
        }
        if (reason != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LlText(reason, Modifier.weight(1f), TextRole.Small, Tone.Muted, maxLines = 1)
                if (growth != null) Reading(growth, small = true)
            }
        }
        if (actions.isNotEmpty()) ActionRow(actions, Modifier.padding(top = LinkLost.spacing.xs))
    }
}

/** Equal buttons in a fixed order; the recommended one is filled and says so in words under it. */
@Composable
fun ActionRow(
    actions: List<DecisionAction>,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
        actions.forEach { a ->
            Column(Modifier.weight(1f), Arrangement.spacedBy(LinkLost.spacing.xs), Alignment.CenterHorizontally) {
                LlButton(
                    a.label,
                    a.onClick,
                    Modifier.fillMaxWidth(),
                    emphasis = if (a.recommended) Emphasis.Primary else Emphasis.Secondary,
                    enabled = a.enabled,
                )
                if (a.recommended) LlText("Recommended", role = TextRole.Label, tone = Tone.Accent)
            }
        }
    }
}

// ---------- review ----------

/** A state the command will pass through, and what it means. */
data class ReviewStep(
    val style: StateStyle,
    val meaning: Progress,
)

/**
 * Read top to bottom before committing: what is armed, what is uncertain, what is planned, the buttons, what happens next.
 * The steps are muted because none of them has happened. Glove density commits with a slide, desktop with a button.
 */
@Composable
fun ReviewPanel(
    eyebrow: String,
    headline: String,
    summary: Progress,
    commitLabel: String,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
    steps: List<ReviewStep>,
    uncertain: @Composable ColumnScope.() -> Unit,
    plan: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val lg = LinkLost.spacing.lg
    val group = Arrangement.spacedBy(LinkLost.spacing.sm)
    Column(modifier.fillMaxWidth()) {
        FocalHeader(eyebrow, headline, FocalTone.Armed) {
            Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                LlText(summary.words)
                if (summary.seconds != null) Reading(Measure(summary.seconds.toString(), "s"))
            }
        }
        SectionHeader("Review before you commit")
        Column(
            Modifier.fillMaxWidth().bottomHairline().padding(start = lg, end = lg, bottom = LinkLost.spacing.md),
            verticalArrangement = group,
            content = uncertain,
        )
        Column(
            Modifier.fillMaxWidth().bottomHairline().padding(start = lg, end = lg, top = LinkLost.spacing.md, bottom = lg),
            verticalArrangement = group,
            content = plan,
        )
        if (LinkLost.densityMode == DensityMode.Glove) {
            Column(
                Modifier.fillMaxWidth().bottomHairline().padding(lg),
                verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
            ) {
                SlideToCommit(commitLabel.replaceFirstChar { it.lowercase() }, onCommit)
                LlButton("Cancel", onCancel, Modifier.fillMaxWidth().testTag("cancel-staged"))
            }
        } else {
            Row(Modifier.fillMaxWidth().bottomHairline().padding(lg), horizontalArrangement = group) {
                Column(Modifier.weight(1f), group, Alignment.CenterHorizontally) {
                    LlButton("Cancel", onCancel, Modifier.fillMaxWidth().testTag("cancel-staged"))
                    KeyHint("Esc", "cancel")
                }
                Column(Modifier.weight(2f), group, Alignment.CenterHorizontally) {
                    LlButton(commitLabel, onCommit, Modifier.fillMaxWidth().testTag("confirm-staged"), Emphasis.Primary)
                    KeyHint("Shift+Enter", "commit")
                }
            }
        }
        SectionHeader("What happens next")
        Column(Modifier.fillMaxWidth().padding(start = lg, end = lg, bottom = lg), verticalArrangement = group) {
            steps.forEach { step ->
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(LinkLost.layout.stepColumn)) { StateChip(step.style, upcoming = true) }
                    ProgressText(step.meaning)
                }
            }
        }
    }
}

// ---------- reconnect ----------

/** What changed for one drone while the operator was blind. */
data class ReconnectChange(
    val key: String,
    val name: String,
    /** Distance and direction ("40", "m SE"), or words alone when there was no drift. */
    val drift: Measure,
    /** The full sentence for a screen reader ("40 m SE of estimate"). */
    val driftSpoken: String,
    val battery: String,
    val batteryChange: String,
)

/** A command the drone never confirmed. */
data class UnansweredCommand(
    val title: String,
    val advice: String,
    val style: StateStyle,
)

/**
 * What changed while the link was down: how long, drift from the estimate and battery per drone, and the commands that
 * never got an answer. [onDismiss] closes it.
 */
@Composable
fun ReconnectPanel(
    downFor: String,
    backAt: String,
    changes: List<ReconnectChange>,
    unanswered: List<UnansweredCommand>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rail = Modifier.fillMaxWidth().padding(horizontal = LinkLost.spacing.lg)
    val aligned = Alignment.CenterVertically
    Column(modifier.fillMaxWidth()) {
        FocalHeader("While you were disconnected", "Link was down", FocalTone.Calm, figure = downFor, meta = {
            Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
                LlText("back at T+", role = TextRole.Small, tone = Tone.Muted)
                LlText(backAt, role = TextRole.ValueSmall)
            }
        }) {
            Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = aligned) {
                LlText("Commands without an answer")
                LlText(unanswered.size.toString(), role = TextRole.Value)
            }
        }
        SectionHeader("Drift from estimate · battery")
        Column(rail) {
            changes.forEach { c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .bottomHairline()
                        .padding(vertical = LinkLost.spacing.sm)
                        .testTag("reconnect-${c.key}"),
                    verticalAlignment = aligned,
                ) {
                    LlText(c.name, Modifier.width(LinkLost.layout.nameColumn), TextRole.BodyStrong, maxLines = 1)
                    Row(
                        Modifier.weight(1f).semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
                        verticalAlignment = aligned,
                    ) {
                        LlText(c.drift.value, role = TextRole.Value, maxLines = 1, spoken = c.driftSpoken)
                        if (c.drift.unit.isNotEmpty()) {
                            LlText(c.drift.unit, role = TextRole.ValueSmall, tone = Tone.Muted, maxLines = 1, spoken = "")
                        }
                    }
                    LlText(c.battery, role = TextRole.Value, maxLines = 1)
                    LlText(
                        c.batteryChange,
                        Modifier.width(LinkLost.layout.nameColumn).padding(start = LinkLost.spacing.sm),
                        TextRole.ValueSmall,
                        Tone.Muted,
                        maxLines = 1,
                    )
                }
            }
        }
        SectionHeader("Commands without an answer")
        Column(rail, verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.md)) {
            if (unanswered.isEmpty()) LlText("Every command got an answer.", role = TextRole.Small, tone = Tone.Muted)
            unanswered.forEach { u ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = aligned) {
                    Column(Modifier.weight(1f)) {
                        LlText(u.title, role = TextRole.BodyStrong, maxLines = 1)
                        LlText(u.advice, role = TextRole.Small, tone = Tone.Muted, maxLines = 1)
                    }
                    StateChip(u.style)
                }
            }
        }
        LlButton(
            "Dismiss",
            onDismiss,
            Modifier.fillMaxWidth().padding(LinkLost.spacing.lg),
            emphasis = Emphasis.Primary,
        )
    }
}
