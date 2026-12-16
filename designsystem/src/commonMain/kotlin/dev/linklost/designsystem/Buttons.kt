package dev.linklost.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import dev.linklost.core.command.CommandStatus
import kotlin.math.roundToInt

/**
 * Primary: filled, the one recommended or committing action. Secondary: every other action. Quiet: no box until the
 * pointer or the keyboard reaches it, for things that must not compete with a decision (Dismiss).
 */
enum class Emphasis { Primary, Secondary, Quiet }

/** How far a filled button moves towards the text colour under the pointer: enough to notice, text contrast only goes up. */
private const val HOVER_SHIFT = 0.15f

/**
 * States: hover = `selected` fill (a lighter accent when filled), pressed = text-coloured outline, focus = the accent ring
 * from [interactive], disabled = no fill, dotted outline and muted text.
 */
@Composable
fun LlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasis: Emphasis = Emphasis.Secondary,
    enabled: Boolean = true,
    glyph: Glyph? = null,
    /** What a screen reader says when [label] is shortened to fit. */
    spoken: String = label,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val palette = LinkLost.palette
    val filled = enabled && emphasis == Emphasis.Primary
    val fill =
        when {
            !enabled -> Color.Transparent
            filled -> if (hovered) lerp(palette.accent, palette.text, HOVER_SHIFT) else palette.accent
            hovered -> palette.selected
            emphasis == Emphasis.Quiet -> Color.Transparent
            else -> palette.elevated
        }
    val outline =
        when {
            !enabled -> palette.muted
            pressed -> palette.text
            filled || (emphasis == Emphasis.Quiet && !hovered) -> Color.Transparent
            else -> palette.line
        }
    val contentTone =
        when {
            !enabled -> Tone.Muted
            filled -> Tone.OnAccent
            else -> Tone.Text
        }
    Row(
        modifier =
            modifier
                .interactive(onClick, enabled = enabled, interactionSource = source)
                .background(fill, RoundedCornerShape(LinkLost.radii.md))
                .styledOutline(
                    outline,
                    LinkLost.strokes.hairline,
                    LinkLost.radii.md,
                    if (enabled) LineStyle.Solid else LineStyle.Dotted,
                ).padding(horizontal = LinkLost.spacing.sm, vertical = LinkLost.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) GlyphIcon(glyph, contentTone)
        LlText(label, role = TextRole.Control, tone = contentTone, maxLines = 1, spoken = spoken)
    }
}

/** A key and what it does, under the button that does the same. */
@Composable
fun KeyHint(
    key: String,
    meaning: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LlText(
            key,
            Modifier
                .styledOutline(LinkLost.palette.muted, LinkLost.strokes.hairline, LinkLost.radii.sm, LineStyle.Solid)
                .padding(horizontal = LinkLost.spacing.xs),
            TextRole.ValueSmall,
        )
        LlText(meaning, role = TextRole.Small, tone = Tone.Muted)
    }
}

/** A command button with the status of its last issue below it (stacked layouts). */
@Composable
fun CommandButton(
    label: String,
    lastStatus: CommandStatus?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** The time that matters for [lastStatus] ("expires in 12 s"); shown beside the status words, never instead of them. */
    deadline: String? = null,
    /** How [lastStatus] looks; a caller that knows more (a command that expired unsent) can say so. */
    statusStyle: StateStyle? = lastStatus?.style(),
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
        LlButton(label, onClick, Modifier.fillMaxWidth().testTag("command-$label"), enabled = enabled)
        if (statusStyle != null) CommandStatusBadge(label, statusStyle, deadline)
    }
}

/** How far along the track a slide must reach to commit. */
private const val COMMIT_AT = 0.85f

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
                .background(palette.elevated, shape)
                .styledOutline(
                    palette.color(if (enabled) Tone.Accent else Tone.Muted),
                    LinkLost.strokes.hairline,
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
            if (progress > COMMIT_AT) "Release to $label" else "Slide to $label",
            modifier = Modifier.align(Alignment.Center).padding(start = target),
            role = TextRole.Control,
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
                        if (maxPx > 0f && offsetPx >= maxPx * COMMIT_AT) onCommit()
                        offsetPx = 0f
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(Glyph.Send, Tone.OnAccent, size = LinkLost.spacing.xl)
        }
    }
}
