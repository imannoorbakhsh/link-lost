package dev.linklost.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * The single icon style: 24-unit grid, 2-unit round-capped strokes, no fills except [Glyph.Verified].
 * Decorative by default; the text next to an icon carries the meaning for screen readers.
 */
enum class Glyph {
    /** Filled, unlike every other glyph: the only state that needs no second look. */
    Verified,
    Stale,
    Check,
    Clock,
    Estimate,
    Lost,
    Link,
    LinkOff,
    Gnss,
    GnssOff,
    Warning,
    Info,
    Sun,
    Moon,
    Glove,
    Bolt,
    Close,
    Retry,
    Send,
    Play,
    Battery,
}

/** A [glyph] as a [size] square icon in the colour of [tone]. */
@Composable
fun GlyphIcon(
    glyph: Glyph,
    tone: Tone,
    modifier: Modifier = Modifier,
    size: Dp = LinkLost.layout.icon,
) {
    val color = LinkLost.palette.color(tone)
    val cutout = LinkLost.palette.surface
    Canvas(modifier.size(size)) { drawGlyph(glyph, color, cutout) }
}

/** Draws [glyph] into the current bounds in [color]; [cutout] is the colour behind it, for shapes that punch a hole. */
fun DrawScope.drawGlyph(
    glyph: Glyph,
    color: Color,
    /** The surface behind the glyph: what shows through the tick of [Glyph.Verified]. */
    cutout: Color,
) {
    val u = size.minDimension / 24f
    val stroke = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun p(
        x: Float,
        y: Float,
    ) = Offset(x * u, y * u)

    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ) = drawLine(color, p(x1, y1), p(x2, y2), stroke.width, StrokeCap.Round)

    fun circle(
        r: Float,
        cx: Float = 12f,
        cy: Float = 12f,
        effect: PathEffect? = null,
    ) = drawCircle(color, r * u, p(cx, cy), style = Stroke(stroke.width, cap = StrokeCap.Round, pathEffect = effect))

    fun poly(vararg pts: Pair<Float, Float>) {
        val path = Path()
        pts.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * u, y * u) else path.lineTo(x * u, y * u) }
        drawPath(path, color, style = stroke)
    }

    when (glyph) {
        Glyph.Check -> {
            circle(9f)
            poly(8f to 12.5f, 11f to 15.5f, 16f to 9f)
        }
        Glyph.Clock -> {
            circle(9f)
            poly(12f to 7f, 12f to 12f, 15.5f to 14f)
        }
        Glyph.Verified -> {
            drawCircle(color, 10.5f * u, p(12f, 12f))
            val tick = Path()
            tick.moveTo(7f * u, 12.5f * u)
            tick.lineTo(10.7f * u, 16f * u)
            tick.lineTo(17f * u, 8.5f * u)
            drawPath(tick, cutout, style = Stroke(3f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Glyph.Stale ->
            drawCircle(
                color,
                9f * u,
                p(12f, 12f),
                style =
                    Stroke(
                        3f * u,
                        pathEffect =
                            PathEffect.dashPathEffect(
                                floatArrayOf(
                                    4.2f * u,
                                    2.9f * u,
                                ),
                            ),
                    ),
            )
        Glyph.Estimate -> {
            circle(10f, effect = PathEffect.dashPathEffect(floatArrayOf(1.2f * u, 4f * u)))
            poly(7.5f to 15.5f, 12f to 8f, 16.5f to 15.5f)
        }
        Glyph.Battery -> {
            poly(4f to 8f, 18f to 8f, 18f to 16f, 4f to 16f, 4f to 8f)
            line(21f, 10.5f, 21f, 13.5f)
            line(7.5f, 12f, 11.5f, 12f)
        }
        Glyph.Lost -> {
            circle(9f)
            line(8.5f, 8.5f, 15.5f, 15.5f)
            line(15.5f, 8.5f, 8.5f, 15.5f)
        }
        Glyph.Link -> {
            line(4f, 18f, 4f, 14f)
            line(9f, 18f, 9f, 10f)
            line(14f, 18f, 14f, 7f)
            line(19f, 18f, 19f, 4f)
        }
        Glyph.LinkOff -> {
            line(4f, 18f, 4f, 14f)
            line(9f, 18f, 9f, 10f)
            line(14f, 18f, 19f, 13f)
            line(19f, 18f, 14f, 13f)
        }
        Glyph.Gnss -> {
            circle(3f)
            circle(8f, effect = null)
            line(12f, 1.5f, 12f, 4f)
            line(12f, 20f, 12f, 22.5f)
        }
        Glyph.GnssOff -> {
            circle(3f)
            circle(8f, effect = PathEffect.dashPathEffect(floatArrayOf(2f * u, 3f * u)))
            line(4f, 4f, 20f, 20f)
        }
        Glyph.Warning -> {
            poly(12f to 3f, 22f to 20f, 2f to 20f, 12f to 3f)
            line(12f, 9f, 12f, 14f)
            line(12f, 17f, 12f, 17.01f)
        }
        Glyph.Info -> {
            circle(9f)
            line(12f, 11f, 12f, 16f)
            line(12f, 8f, 12f, 8.01f)
        }
        Glyph.Sun -> {
            circle(4f)
            for ((a, b, c, d) in listOf(
                listOf(12f, 2f, 12f, 4f),
                listOf(12f, 20f, 12f, 22f),
                listOf(2f, 12f, 4f, 12f),
                listOf(20f, 12f, 22f, 12f),
            )) {
                line(a, b, c, d)
            }
        }
        Glyph.Moon -> drawArc(color, 60f, 250f, false, p(4f, 4f), Size(16f * u, 16f * u), style = stroke)
        Glyph.Glove -> {
            poly(7f to 21f, 7f to 9f, 9.5f to 9f, 9.5f to 4f, 12f to 4f, 12f to 9f)
            poly(12f to 6f, 14.5f to 6f, 14.5f to 10f)
            poly(14.5f to 8f, 17f to 8f, 17f to 21f, 7f to 21f)
        }
        Glyph.Bolt -> poly(13f to 2f, 5f to 14f, 12f to 14f, 11f to 22f, 19f to 10f, 12f to 10f, 13f to 2f)
        Glyph.Close -> {
            line(6f, 6f, 18f, 18f)
            line(18f, 6f, 6f, 18f)
        }
        Glyph.Retry -> {
            drawArc(color, -60f, 300f, false, p(4f, 4f), Size(16f * u, 16f * u), style = stroke)
            poly(16f to 3f, 17f to 6.5f, 13.5f to 7.5f)
        }
        Glyph.Play -> poly(8f to 5f, 19f to 12f, 8f to 19f, 8f to 5f)
        Glyph.Send -> {
            line(4f, 12f, 19f, 12f)
            poly(13f to 6f, 19f to 12f, 13f to 18f)
        }
    }
}
