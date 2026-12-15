package dev.linklost.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * WCAG 2.2 contrast for every token pair the components actually draw.
 * Text: 4.5:1 (SC 1.4.3). Non-text UI and state graphics: 3:1 (SC 1.4.11).
 * `line` and `contour` are decorative and deliberately not listed.
 */
class ContrastTest {
    private fun ratio(
        a: Color,
        b: Color,
    ): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun check(
        min: Double,
        pairs: (Palette) -> List<Triple<String, Color, Color>>,
    ) {
        val failures =
            ThemeMode.entries.flatMap { mode ->
                pairs(Tokens.palette(mode)).mapNotNull { (name, fg, bg) ->
                    val r = ratio(fg, bg)
                    if (r < min) "$mode $name = ${(r * 100).toInt() / 100.0}:1 (< $min)" else null
                }
            }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    private fun onBackgrounds(
        p: Palette,
        vararg fg: Pair<String, Color>,
    ) = fg.flatMap { (n, c) ->
        // Every surface layer text or state graphics can sit on.
        listOf(
            Triple("$n on map", c, p.map),
            Triple("$n on bg", c, p.bg),
            Triple("$n on header", c, p.header),
            Triple("$n on surface", c, p.surface),
            Triple("$n on elevated", c, p.elevated),
            Triple("$n on selected", c, p.selected),
        )
    }

    @Test
    fun surfacesAreDistinctLuminanceSteps() =
        // In both themes the map is the darkest step and elevated cards the lightest, so a card always reads as "on top".
        ThemeMode.entries.forEach { mode ->
            val p = Tokens.palette(mode)
            val steps = listOf(p.map, p.bg, p.surface, p.elevated).map { it.luminance() }
            assertTrue(steps == steps.sorted() && steps.distinct().size == 4, "$mode: surfaces must be four rising steps, got $steps")
        }

    private fun Palette.allForegrounds() =
        arrayOf(
            "text" to text,
            "muted" to muted,
            "accent" to accent,
            "ok" to ok,
            "warn" to warn,
            "danger" to danger,
            "verified" to verified,
            "stale" to stale,
            "estimated" to estimated,
            "lost" to lost,
        )

    @Test
    fun textPairsMeetFourPointFive() =
        check(4.5) { p ->
            onBackgrounds(p, *p.allForegrounds()) + Triple("onAccent on accent", p.color(Tone.OnAccent), p.accent)
        }

    /** A focal header is a tint laid over the rail. */
    private fun Palette.headers() =
        listOf(
            Triple("verified", verifiedTint.compositeOver(surface), verified),
            Triple("estimated", estimatedTint.compositeOver(surface), estimated),
            Triple("lost", lostTint.compositeOver(surface), lost),
        )

    @Test
    fun textOnTintedHeadersMeetsFourPointFive() =
        check(4.5) { p ->
            p.headers().flatMap { (n, fill, _) ->
                listOf(Triple("text on $n tint", p.text, fill), Triple("muted on $n tint", p.muted, fill))
            }
        }

    @Test
    fun focalFiguresOnTheirOwnTintMeetThree() {
        // Day red on its tint is 4.3:1. That is only allowed because the tint carries the trust colour at focal size, and
        // WCAG counts 24 px as large text (3:1). Anything smaller on a tint uses text or muted.
        assertTrue(Tokens.typeScale.focal.size.value >= 24f)
        check(3.0) { p -> p.headers().map { (n, fill, own) -> Triple("$n on its own tint", own, fill) } }
    }

    @Test
    fun nonTextPairsMeetThree() =
        check(3.0) { p ->
            // Focus ring, selection outline, state icons/outlines, disabled outline, pressed outline, map markers.
            onBackgrounds(p, *p.allForegrounds())
        }

    @Test
    fun estimatedNeverLooksLikeTheInteractiveAccent() =
        // The old palette drew estimates in the accent colour, so an uncertainty ring looked like a selection.
        ThemeMode.entries.forEach { mode ->
            val p = Tokens.palette(mode)
            assertTrue(p.estimated != p.accent, "$mode: estimated equals accent")
        }

    @Test
    fun trustStatesAreFourDistinctColours() =
        ThemeMode.entries.forEach { mode ->
            val p = Tokens.palette(mode)
            assertTrue(setOf(p.verified, p.stale, p.estimated, p.lost).size == 4, "$mode: trust colours collide")
        }

    @Test
    fun ratioMathMatchesKnownValues() {
        assertTrue(ratio(Color.Black, Color.White) in 20.9..21.1)
        assertTrue(ratio(Color.White, Color.White) in 0.99..1.01)
    }

    @Test
    fun decorationStaysQuieterThanContent() =
        // Map hierarchy: grid < lines < any state colour. Decoration (exempt from contrast minimums) must never out-shout a drone.
        ThemeMode.entries.forEach { mode ->
            val p = Tokens.palette(mode)
            val grid = ratio(p.grid, p.map)
            val line = ratio(p.line, p.map)
            assertTrue(grid < line, "$mode: grid ($grid) must be quieter than line ($line)")
            assertTrue(ratio(p.contour, p.map) < 1.5, "$mode: contours must stay faint")
            for (c in listOf(p.verified, p.stale, p.estimated, p.lost, p.accent)) {
                assertTrue(ratio(c, p.map) > line * 2, "$mode: a state colour must clearly out-contrast decoration")
            }
        }
}
