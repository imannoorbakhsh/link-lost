package dev.linklost.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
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

/**
 * The only text composable. Size, weight and font come from [role], colour from [tone]; labels are uppercased on screen
 * only. Ellipsizes instead of clipping.
 */
@Composable
fun LlText(
    text: String,
    modifier: Modifier = Modifier,
    role: TextRole = TextRole.Body,
    tone: Tone = Tone.Text,
    maxLines: Int = Int.MAX_VALUE,
    strikethrough: Boolean = false,
    align: TextAlign = TextAlign.Start,
    /** What a screen reader says instead of [text], when the short form on screen needs its context. */
    spoken: String = text,
) {
    val style = LinkLost.text.of(role)
    // Labels are uppercase on screen only; screen readers and tests get the original words (uppercase is often spelled out).
    val label = role == TextRole.Label
    BasicText(
        text = if (label) text.uppercase() else text,
        modifier =
            if (label || spoken != text) {
                modifier.clearAndSetSemantics { if (spoken.isNotEmpty()) this.text = AnnotatedString(spoken) }
            } else {
                modifier
            },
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

    /** Whole-dp dots: 1.5 dp dots blurred unevenly at 1x. */
    Dotted(listOf(1f, 2f)),

    /** Long dashes: heavy enough to read as an alarm outline, but still different from [Solid] without colour. */
    LongDash(listOf(10f, 3f)),

    /** The geofence: a limit, not a state, so its dashes are long and its gaps wide. Always named on the map. */
    Fence(listOf(10f, 6f)),
}

/** The dash pattern scaled by [unitPx] (the pixels in one dp); null for a solid line. */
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
 * Everything clickable goes through here: enforces the density's minimum target size and draws the keyboard focus ring,
 * 2 px of accent with a dark or light line inside it. The inner line keeps the ring visible on an accent-filled button,
 * and drawing both inside the bounds keeps it from being clipped by a scrolling rail.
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
    val gap = LinkLost.palette.onAccent
    val stroke = LinkLost.strokes
    val radius = LinkLost.radii.md
    return this
        .defaultMinSize(minWidth = target, minHeight = target)
        .then(
            if (focused) {
                Modifier.drawWithContent {
                    drawContent()

                    fun ring(
                        color: Color,
                        inset: Float,
                        width: Float,
                    ) = drawRoundRect(
                        color,
                        Offset(inset + width / 2, inset + width / 2),
                        Size(size.width - 2 * inset - width, size.height - 2 * inset - width),
                        CornerRadius(radius.toPx()),
                        Stroke(width),
                    )
                    ring(ring, 0f, stroke.regular.toPx())
                    ring(gap, stroke.regular.toPx(), stroke.hairline.toPx())
                }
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
