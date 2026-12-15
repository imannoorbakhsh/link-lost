package dev.linklost.designsystem

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp

@Composable
fun LlText(
    text: String,
    modifier: Modifier = Modifier,
    role: TextRole = TextRole.Body,
    tone: Tone = Tone.Text,
    maxLines: Int = Int.MAX_VALUE,
    strikethrough: Boolean = false,
    align: TextAlign = TextAlign.Start,
) {
    val style = LinkLost.text.of(role)
    // Labels are uppercase on screen only; screen readers and tests get the original words (uppercase is often spelled out).
    val label = role == TextRole.Label
    BasicText(
        text = if (label) text.uppercase() else text,
        modifier = if (label) modifier.clearAndSetSemantics { this.text = AnnotatedString(text) } else modifier,
        style =
            style.copy(
                color = LinkLost.palette.color(tone),
                textDecoration = if (strikethrough) TextDecoration.LineThrough else null,
                textAlign = align,
            ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Line styles carry trust level on their own, so state never depends on colour alone. */
enum class LineStyle(
    /** Dash and gap in dp; empty for an unbroken line. */
    val dash: List<Float>,
) {
    Solid(emptyList()),
    Dashed(listOf(4f, 3f)),
    Dotted(listOf(1.5f, 3f)),

    /** Long dashes: heavy enough to read as an alarm outline, but still different from [Solid] without colour. */
    LongDash(listOf(10f, 3f)),
}

fun LineStyle.pathEffect(unitPx: Float): PathEffect? =
    dash.takeIf { it.isNotEmpty() }?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it] * unitPx }) }

/** Rounded outline drawn with a [LineStyle]. */
fun Modifier.styledOutline(
    color: Color,
    width: Dp,
    radius: Dp,
    style: LineStyle,
): Modifier =
    drawBehind {
        val w = width.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(w / 2, w / 2),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(width = w, pathEffect = style.pathEffect(density)),
        )
    }

/**
 * Everything clickable goes through here: enforces the density's minimum target size and draws a
 * visible focus ring (accent, bold stroke) for keyboard users.
 */
@Composable
fun Modifier.interactive(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClickLabel: String? = null,
    interactionSource: MutableInteractionSource? = null,
): Modifier {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val target = LinkLost.density.minTarget
    val ring = LinkLost.palette.accent
    return this
        .defaultMinSize(minWidth = target, minHeight = target)
        .then(
            if (focused) {
                Modifier.border(LinkLost.strokes.bold, ring, RoundedCornerShape(LinkLost.radii.md))
            } else {
                Modifier
            },
        ).clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = onClick,
        )
}
