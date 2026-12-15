package dev.linklost.designsystem

import androidx.compose.ui.graphics.Color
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
    ) = fg.flatMap { (n, c) -> listOf(Triple("$n on bg", c, p.bg), Triple("$n on surface", c, p.surface)) }

    @Test
    fun textPairsMeetFourPointFive() =
        check(4.5) { p ->
            onBackgrounds(
                p,
                "text" to p.text,
                "muted" to p.muted,
                "accent" to p.accent,
                "ok" to p.ok,
                "warn" to p.warn,
                "danger" to p.danger,
            ) + Triple("onAccent on accent", p.color(Tone.OnAccent), p.accent)
        }

    @Test
    fun nonTextPairsMeetThree() =
        check(3.0) { p ->
            // Focus ring, selection outline, state icons/outlines, disabled outline, pressed outline, map markers.
            onBackgrounds(
                p,
                "accent" to p.accent,
                "ok" to p.ok,
                "warn" to p.warn,
                "danger" to p.danger,
                "muted" to p.muted,
                "text" to p.text,
            )
        }

    @Test
    fun ratioMathMatchesKnownValues() {
        assertTrue(ratio(Color.Black, Color.White) in 20.9..21.1)
        assertTrue(ratio(Color.White, Color.White) in 0.99..1.01)
    }
}
