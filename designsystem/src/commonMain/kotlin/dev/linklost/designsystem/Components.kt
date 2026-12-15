package dev.linklost.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.DroneView
import dev.linklost.core.console.Severity
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.formatMmSs
import kotlin.math.roundToInt

// ---------- state → visual mapping (colour + glyph + line style + words) ----------

data class StateStyle(
    val tone: Tone,
    val glyph: Glyph,
    val label: String,
    val line: LineStyle,
)

fun EpistemicKind.style(): StateStyle =
    when (this) {
        EpistemicKind.Verified -> StateStyle(Tone.Verified, Glyph.Check, "Verified", LineStyle.Solid)
        EpistemicKind.Stale -> StateStyle(Tone.Stale, Glyph.Clock, "Stale", LineStyle.Dashed)
        EpistemicKind.Extrapolated -> StateStyle(Tone.Estimated, Glyph.Estimate, "Extrapolated", LineStyle.Dotted)
        EpistemicKind.Lost -> StateStyle(Tone.Lost, Glyph.Lost, "Lost", LineStyle.LongDash)
    }

/** Never claims success before the drone acknowledged. */
fun CommandStatus.style(): StateStyle =
    when (this) {
        CommandStatus.Queued -> StateStyle(Tone.Warn, Glyph.Clock, "Queued · waiting for link", LineStyle.Dashed)
        CommandStatus.Sent -> StateStyle(Tone.Accent, Glyph.Send, "Sent · awaiting acknowledgement", LineStyle.Dotted)
        CommandStatus.Acknowledged -> StateStyle(Tone.Ok, Glyph.Check, "Acknowledged by drone", LineStyle.Solid)
        CommandStatus.TimedOut -> StateStyle(Tone.Danger, Glyph.Warning, "Timed out · outcome unknown", LineStyle.LongDash)
        CommandStatus.Failed -> StateStyle(Tone.Danger, Glyph.Lost, "Failed", LineStyle.LongDash)
        // Withdrawn by the operator: nothing happened, so it is quiet, but still said in words and a line style.
        CommandStatus.Cancelled -> StateStyle(Tone.Muted, Glyph.Close, "Cancelled by operator", LineStyle.LongDash)
    }

fun Severity.style(): StateStyle =
    when (this) {
        Severity.Critical -> StateStyle(Tone.Danger, Glyph.Warning, "Critical", LineStyle.Solid)
        Severity.Warning -> StateStyle(Tone.Warn, Glyph.Warning, "Warning", LineStyle.Dashed)
        Severity.Info -> StateStyle(Tone.Accent, Glyph.Info, "Info", LineStyle.Dotted)
    }

fun lastSeenText(
    value: Epistemic<*>,
    nowMs: Long,
): String = value.ageMs(nowMs)?.let { "Last seen ${formatMmSs(it)}" } ?: "Never seen"

// ---------- status badge ----------

/**
 * Icon + words + colour, plus a line-style outline. A healthy status may drop the outline ([outlined] = false) so the
 * screen stays calm; problems keep it, which makes "something is wrong" visible without relying on colour.
 */
@Composable
fun StatusBadge(
    label: String,
    style: StateStyle,
    modifier: Modifier = Modifier,
    outlined: Boolean = true,
) {
    Row(
        modifier =
            modifier
                .then(
                    if (outlined) {
                        Modifier.styledOutline(LinkLost.palette.color(style.tone), LinkLost.strokes.hairline, LinkLost.radii.sm, style.line)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = LinkLost.spacing.sm, vertical = LinkLost.spacing.xs)
                .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(style.glyph, style.tone)
        LlText(label, role = TextRole.Small, tone = style.tone, maxLines = 1)
    }
}

/** Trust badge for any telemetry: icon + word + line style + colour, plus age when not Verified. */
@Composable
fun EpistemicBadge(
    value: Epistemic<*>,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val style = value.kind.style()
    val age = value.ageMs(nowMs)
    val label =
        when {
            // Extrapolated data may be fresh but still uncertain: the radius is the useful number.
            value is Epistemic.Extrapolated -> "${style.label} ±${value.uncertaintyM.roundToInt()} m"
            value.kind == EpistemicKind.Verified || age == null -> style.label
            else -> "${style.label} · ${formatMmSs(age)}"
        }
    StatusBadge(label, style, modifier.testTag("epistemic-${value.kind.name}"))
}

// ---------- telemetry value ----------

@Composable
fun <T> TelemetryValue(
    label: String,
    value: Epistemic<T>,
    nowMs: Long,
    format: (T) -> String,
    modifier: Modifier = Modifier,
    /** Hide the "Stale · Last seen" line when the caller shows one shared line for several values. */
    showStatusLine: Boolean = true,
    /** Muted unit after the number ("m", "%", "°"), so the digits stay comparable down the column. */
    unit: String? = null,
) {
    val style = value.kind.style()
    // A readout cell: uppercase muted label above the trust icon, a semi-bold tabular value and its muted unit.
    Column(modifier.semantics(mergeDescendants = true) {}) {
        LlText(label, role = TextRole.Label, tone = Tone.Muted, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(style.glyph, style.tone)
            when (value) {
                is Epistemic.Verified -> LlText(format(value.value), role = TextRole.Value, maxLines = 1)
                is Epistemic.Stale -> LlText(format(value.value), role = TextRole.Value, maxLines = 1)
                is Epistemic.Extrapolated -> LlText("≈ ${format(value.value)}", role = TextRole.Value, maxLines = 1)
                is Epistemic.Lost ->
                    LlText(
                        value.lastKnown?.let(format) ?: "—",
                        role = TextRole.Value,
                        tone = Tone.Muted,
                        strikethrough = value.lastKnown != null,
                        maxLines = 1,
                    )
            }
            if (unit != null) LlText(unit, role = TextRole.Small, tone = Tone.Muted, maxLines = 1)
        }
        if (value !is Epistemic.Verified && showStatusLine) {
            val extra = (value as? Epistemic.Extrapolated)?.let { " ±${it.uncertaintyM.roundToInt()} m" } ?: ""
            LlText("${style.label}$extra · ${lastSeenText(value, nowMs)}", role = TextRole.Small, tone = style.tone)
        }
    }
}

// ---------- buttons ----------

/**
 * Primary: filled, the one action that answers "what next". Secondary: outlined. Quiet: text only, for settings that
 * should not compete with the situation (theme, density); the outline appears while pressed, the focus ring as always.
 */
enum class Emphasis { Primary, Secondary, Quiet }

@Composable
fun LlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasis: Emphasis = Emphasis.Secondary,
    enabled: Boolean = true,
    glyph: Glyph? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val palette = LinkLost.palette
    val shape = RoundedCornerShape(LinkLost.radii.md)
    val filled = enabled && emphasis == Emphasis.Primary
    val contentTone =
        when {
            !enabled -> Tone.Muted
            filled -> Tone.OnAccent
            else -> Tone.Accent
        }
    Row(
        modifier =
            modifier
                .interactive(onClick, enabled = enabled, interactionSource = source)
                .then(if (filled) Modifier.background(palette.accent, shape) else Modifier)
                .then(
                    if (emphasis == Emphasis.Quiet && !pressed) {
                        Modifier
                    } else {
                        Modifier.styledOutline(
                            color = if (pressed) palette.text else palette.color(if (enabled) Tone.Accent else Tone.Muted),
                            width = if (pressed) LinkLost.strokes.bold else LinkLost.strokes.hairline,
                            radius = LinkLost.radii.md,
                            style = if (enabled) LineStyle.Solid else LineStyle.Dotted,
                        )
                    },
                ).padding(horizontal = LinkLost.density.padding, vertical = LinkLost.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) GlyphIcon(glyph, contentTone)
        LlText(label, role = TextRole.BodyStrong, tone = contentTone, maxLines = 1)
    }
}

/** A command action plus the honest status of the last time it was issued. */
@Composable
fun CommandButton(
    label: String,
    lastStatus: CommandStatus?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** The time that matters for [lastStatus] ("expires in 12 s"); shown beside the status words, never instead of them. */
    deadline: String? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
        LlButton(label, onClick, Modifier.fillMaxWidth().testTag("command-$label"), enabled = enabled)
        if (lastStatus != null) CommandStatusBadge(label, lastStatus, deadline)
    }
}

/**
 * Whether a command got through, readable at a glance: an outlined badge with the state's icon, words and line style
 * (solid only once the drone acknowledged), plus the deadline that matters in that state.
 */
@Composable
fun CommandStatusBadge(
    label: String,
    status: CommandStatus,
    deadline: String? = null,
) {
    val s = status.style()
    FlowRow(
        Modifier
            .styledOutline(LinkLost.palette.color(s.tone), LinkLost.strokes.hairline, LinkLost.radii.sm, s.line)
            .padding(horizontal = LinkLost.spacing.sm, vertical = LinkLost.spacing.xs)
            .semantics(mergeDescendants = true) {}
            .testTag("command-status-$label"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(s.glyph, s.tone)
        LlText(s.label, role = TextRole.Small, tone = s.tone)
        if (deadline != null) LlText("· $deadline", role = TextRole.Small, tone = Tone.Muted)
    }
}

/**
 * Glove-mode commit: drag the thumb past 85 % of the track. A tap alone never commits.
 * Screen readers get a single "Slide to …" action.
 */
@Composable
fun SlideToCommit(
    label: String,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = LinkLost.palette
    val target = LinkLost.density.minTarget
    val shape = RoundedCornerShape(LinkLost.radii.md)
    var trackPx by remember { mutableIntStateOf(0) }
    var offsetPx by remember { mutableFloatStateOf(0f) }
    val thumbPx = with(LocalDensity.current) { target.toPx() }
    val maxPx = (trackPx - thumbPx).coerceAtLeast(0f)
    val progress = if (maxPx == 0f) 0f else offsetPx / maxPx
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(target)
                .onSizeChanged { trackPx = it.width }
                .styledOutline(
                    palette.color(if (enabled) Tone.Accent else Tone.Muted),
                    LinkLost.strokes.regular,
                    LinkLost.radii.md,
                    if (enabled) LineStyle.Solid else LineStyle.Dotted,
                ).semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = "Slide to $label"
                    if (enabled) {
                        onClick(label = "Slide to $label") {
                            onCommit()
                            true
                        }
                    }
                }.testTag("slide-$label"),
        contentAlignment = Alignment.CenterStart,
    ) {
        LlText(
            if (progress > 0.85f) "Release to $label" else "Slide to $label",
            modifier = Modifier.align(Alignment.Center).padding(start = target),
            role = TextRole.BodyStrong,
            tone = if (enabled) Tone.Text else Tone.Muted,
        )
        Box(
            Modifier
                .offset { IntOffset(offsetPx.roundToInt(), 0) }
                .size(target)
                .background(palette.color(if (enabled) Tone.Accent else Tone.Muted), shape)
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = enabled,
                    state = rememberDraggableState { delta -> offsetPx = (offsetPx + delta).coerceIn(0f, maxPx) },
                    onDragStopped = {
                        if (maxPx > 0f && offsetPx >= maxPx * 0.85f) onCommit()
                        offsetPx = 0f
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(Glyph.Send, Tone.OnAccent)
        }
    }
}

// ---------- drone row ----------

@Composable
fun DroneRow(
    drone: DroneView,
    selected: Boolean,
    nowMs: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keyHint: String? = null,
) {
    val palette = LinkLost.palette
    val trust = drone.position.kind.style()
    // Two lines: callsign and trust badge, then mode and battery. The callsign keeps its width; the badge takes the rest.
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .interactive(onClick, role = Role.Tab, onClickLabel = "Select ${drone.callsign}")
                .semantics { this.selected = selected }
                .background(if (selected) palette.selected else palette.elevated, RoundedCornerShape(LinkLost.radii.md))
                .styledOutline(
                    if (selected) palette.accent else palette.line,
                    LinkLost.strokes.hairline,
                    LinkLost.radii.md,
                    LineStyle.Solid,
                ).padding(horizontal = LinkLost.density.padding, vertical = LinkLost.spacing.xs)
                .testTag("drone-row-${drone.id.number}"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            if (keyHint != null) LlText(keyHint, role = TextRole.Numeric, tone = Tone.Muted)
            LlText(drone.callsign, role = TextRole.BodyStrong, maxLines = 1)
            Spacer(Modifier.weight(1f))
            EpistemicBadge(drone.position, nowMs)
        }
        // "Selected" sits on the second line, so it never squeezes the trust badge on the first.
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            val battery = drone.batteryPct.bestValue
            LlText(
                (drone.mode.bestValue?.label ?: "Mode unknown") + " · " + (battery?.let { "Battery ${it.roundToInt()} %" } ?: "Battery —"),
                Modifier.weight(1f),
                role = TextRole.Small,
                tone = if (drone.batteryPct.kind == EpistemicKind.Verified) Tone.Muted else trust.tone,
                maxLines = 1,
            )
            if (selected) LlText("Selected", role = TextRole.Small, tone = Tone.Accent, maxLines = 1)
        }
    }
}

// ---------- decision card ----------

@Composable
fun DecisionCardView(
    card: DecisionCard,
    nowMs: Long,
    onChoice: (DecisionChoice) -> Unit,
    modifier: Modifier = Modifier,
    /** Replaces the plain detail text with structured content (e.g. the reconnect card's delta badges). */
    body: (@Composable () -> Unit)? = null,
) {
    val palette = LinkLost.palette
    val sev = card.severity.style()
    val glove = LinkLost.densityMode == DensityMode.Glove
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(palette.elevated, RoundedCornerShape(LinkLost.radii.md))
                .styledOutline(palette.color(sev.tone), LinkLost.strokes.hairline, LinkLost.radii.md, sev.line)
                .padding(LinkLost.density.padding)
                .testTag("decision-${card.id}"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
            GlyphIcon(sev.glyph, sev.tone)
            LlText(sev.label, role = TextRole.Small, tone = sev.tone)
            Spacer(Modifier.weight(1f))
            LlText("Raised ${formatMmSs(nowMs - card.createdAtMs)} ago", role = TextRole.Small, tone = Tone.Muted)
        }
        LlText(card.title, role = TextRole.BodyStrong)
        when {
            body != null -> body()
            card.detail.isNotEmpty() -> LlText(card.detail, role = TextRole.Small, tone = Tone.Muted)
        }
        val perDrone = card.choices.filterIsInstance<DecisionChoice.IssueFor>()
        ChoiceButtons(card.choices - perDrone.toSet(), glove, onChoice, firstIsPrimary = true)
        // Grouped card: one line per drone (name, then its actions), so a four-drone card stays short. In glove mode the
        // name gets its own line and the three 56 dp actions share the next, so no action wraps on its own.
        perDrone.groupBy { it.droneId }.forEach { (droneId, choices) ->
            val name = "${droneId.number} ${choices.first().callsign}"
            val tag = Modifier.fillMaxWidth().testTag("decision-${card.id}-drone-${droneId.number}")
            val gap = Arrangement.spacedBy(LinkLost.density.gap)
            if (glove) {
                Column(tag, verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
                    LlText(name, role = TextRole.BodyStrong, maxLines = 1)
                    Row(horizontalArrangement = gap) { choices.forEach { c -> LlButton(c.label, { onChoice(c) }) } }
                }
            } else {
                FlowRow(tag, horizontalArrangement = gap, verticalArrangement = gap, itemVerticalAlignment = Alignment.CenterVertically) {
                    LlText(name, Modifier.width(LinkLost.layout.labelColumn), TextRole.BodyStrong, maxLines = 1)
                    choices.forEach { c -> LlButton(c.label, { onChoice(c) }) }
                }
            }
        }
    }
}

@Composable
private fun ChoiceButtons(
    choices: List<DecisionChoice>,
    glove: Boolean,
    onChoice: (DecisionChoice) -> Unit,
    firstIsPrimary: Boolean,
) {
    fun emphasis(i: Int) = if (firstIsPrimary && i == 0) Emphasis.Primary else Emphasis.Secondary
    if (glove) {
        Column(verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
            choices.forEachIndexed {
                i,
                choice,
                ->
                LlButton(choice.label, { onChoice(choice) }, Modifier.fillMaxWidth(), emphasis = emphasis(i))
            }
        }
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
            verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
        ) {
            choices.forEachIndexed { i, choice -> LlButton(choice.label, { onChoice(choice) }, emphasis = emphasis(i)) }
        }
    }
}

/** Fixed-width spacer from the spacing scale (so callers never need raw dp). */
@Composable
fun Gap(size: Dp = LinkLost.spacing.sm) = Spacer(Modifier.width(size).height(size))
