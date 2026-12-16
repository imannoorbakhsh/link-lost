package dev.linklost.designsystem

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import dev.linklost.core.epistemic.EpistemicKind

// Map symbols, drawn on Canvas. The drone is the friendly-air frame of APP-6 (a bullet shape, open at the bottom) with the
// unmanned-aircraft icon in it. Informed by the standard, not a compliant implementation; see docs/credits.md.

/** Frame and icon in dp, around the drone's position: the position is the middle of the icon. */
private const val FRAME_HALF_WIDTH = 13.2f
private const val FRAME_TOP = -16.3f
private const val FRAME_HEIGHT = 28.8f
private const val CROSS_HALF = 8.15f
private const val HISTORIC_ALPHA = 0.7f

/** What the drone symbol covers, so labels keep clear of it. */
fun DrawScope.uavBounds(at: Offset): Rect =
    Rect(
        at.x - (FRAME_HALF_WIDTH + 1) * density,
        at.y + (FRAME_TOP - 1) * density,
        at.x + (FRAME_HALF_WIDTH + 1) * density,
        at.y + (FRAME_TOP + FRAME_HEIGHT + 1) * density,
    )

private fun DrawScope.framePath(at: Offset): Path {
    val u = density
    val left = at.x - FRAME_HALF_WIDTH * u
    val top = at.y + FRAME_TOP * u

    fun x(v: Float) = left + v * u

    fun y(v: Float) = top + v * u
    return Path().apply {
        moveTo(x(26.4f), y(28.8f))
        cubicTo(x(26.4f), y(4.8f), x(16.8f), y(0f), x(13.2f), y(0f))
        cubicTo(x(9.6f), y(0f), x(0f), y(4.8f), x(0f), y(28.8f))
    }
}

/** The swept wing of an unmanned aircraft, 19.2 x 7.9 dp. */
private fun DrawScope.wingPath(at: Offset): Path {
    val u = density
    val points = listOf(0f to 0f, 9.6f to 4.8f, 19.2f to 0f, 19.2f to 1.92f, 9.6f to 7.92f, 0f to 1.92f)
    return Path().apply {
        points.forEachIndexed { i, (x, y) ->
            val px = at.x + (x - 9.6f) * u
            val py = at.y + (y - 3.4f) * u
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
}

/**
 * One drone, upright like every symbol on a map; its course is the line drawn from it. The trust state changes the shape, not
 * only the colour: verified = solid frame; stale = the same, dimmed; estimated = dashed frame, see-through because the drone
 * is not known to be there; lost = muted and crossed out.
 */
fun DrawScope.drawUav(
    at: Offset,
    kind: EpistemicKind,
    palette: Palette,
) {
    val stroke = 1.5f * density
    val frame = framePath(at)
    val alpha = if (kind == EpistemicKind.Stale || kind == EpistemicKind.Lost) HISTORIC_ALPHA else 1f
    val color = palette.color(if (kind == EpistemicKind.Lost) Tone.Muted else kind.style().tone).copy(alpha = alpha)
    if (kind != EpistemicKind.Extrapolated) drawPath(frame, palette.map)
    val dashes =
        if (kind == EpistemicKind.Extrapolated) PathEffect.dashPathEffect(floatArrayOf(2.5f * density, 2.5f * density)) else null
    drawPath(frame, color, style = Stroke(stroke, pathEffect = dashes))
    drawPath(wingPath(at), color)
    if (kind == EpistemicKind.Lost) {
        val c = CROSS_HALF * density
        drawLine(palette.lost, at + Offset(-c, -c), at + Offset(c, c), 2 * density)
        drawLine(palette.lost, at + Offset(c, -c), at + Offset(-c, c), 2 * density)
    }
}

/** Where the drone was last known to be: an empty frame, so it never reads as a fifth drone. */
fun DrawScope.drawLastFix(
    at: Offset,
    palette: Palette,
) = drawPath(framePath(at), palette.muted.copy(alpha = HISTORIC_ALPHA), style = Stroke(1.5f * density))

/** Home: a marker whose tip stands on the spot. */
fun DrawScope.drawHome(
    at: Offset,
    palette: Palette,
) {
    val u = density
    val path = Path()
    listOf(8f to -11f, -8f to -11f, -8f to -32f, 8f to -32f, 8f to -11f, 0f to 0f, -8f to -11f).forEachIndexed { i, (x, y) ->
        if (i == 0) path.moveTo(at.x + x * u, at.y + y * u) else path.lineTo(at.x + x * u, at.y + y * u)
    }
    drawPath(path, palette.accent, style = Stroke(1.5f * u))
}

/** What [drawHome] covers. */
fun DrawScope.homeBounds(at: Offset): Rect = Rect(at.x - 9 * density, at.y - 33 * density, at.x + 9 * density, at.y + density)

/** Size of a chip drawn by [drawChip] around [word]. Must match [StateChip]: both read chipPad, icon, spacing.sm and radius.md. */
fun DrawScope.chipSize(word: TextLayoutResult): Size {
    val l = Tokens.layout
    val width = l.chipPad + l.icon + l.chipPad + Tokens.spacing.sm
    return Size(word.size.width + width.toPx(), (l.icon + l.chipPad).toPx())
}

/** A [StateChip] on Canvas: border style, glyph and word. */
fun DrawScope.drawChip(
    style: StateStyle,
    word: TextLayoutResult,
    topLeft: Offset,
    palette: Palette,
    background: Color,
) {
    val l = Tokens.layout
    val line = Tokens.strokes.hairline.toPx()
    val pad = l.chipPad.toPx()
    val icon = l.icon.toPx()
    val size = chipSize(word)
    val color = palette.color(style.tone)
    drawRoundRect(
        color,
        topLeft + Offset(line / 2, line / 2),
        Size(size.width - line, size.height - line),
        CornerRadius(Tokens.radii.md.toPx()),
        Stroke(line, pathEffect = style.line.pathEffect(density)),
    )
    val glyph = topLeft + Offset(pad, pad / 2)
    inset(glyph.x, glyph.y, this.size.width - glyph.x - icon, this.size.height - glyph.y - icon) {
        drawGlyph(style.glyph, color, background)
    }
    drawText(word, topLeft = topLeft + Offset(pad + icon + pad, (size.height - word.size.height) / 2))
}
