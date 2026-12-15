package dev.linklost.designsystem

import androidx.compose.ui.graphics.Color
import dev.linklost.core.epistemic.EpistemicKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How far apart the four trust colours look to someone with deuteranopia or protanopia: Machado et al. 2009, severity 1.0,
 * measured as CIEDE2000. The result is not "the colours are safe": several pairs are nearly the same colour. So the test
 * documents the numbers and requires what the design relies on instead, a different glyph, border and word per state.
 */
class ColourVisionTest {
    private val normal = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
    private val deuteranopia =
        listOf(listOf(0.367322, 0.860646, -0.227968), listOf(0.280085, 0.672501, 0.047413), listOf(-0.011820, 0.042940, 0.968881))
    private val protanopia =
        listOf(listOf(0.152286, 1.052583, -0.204868), listOf(0.114503, 0.786281, 0.099216), listOf(-0.003882, -0.048116, 1.051998))

    private data class Lab(
        val l: Double,
        val a: Double,
        val b: Double,
    )

    private fun linear(c: Float): Double = c.toDouble().let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

    /** The colour as seen through [vision], in CIELAB (D65). */
    private fun lab(
        color: Color,
        vision: List<List<Double>>,
    ): Lab {
        val rgb = listOf(color.red, color.green, color.blue).map(::linear)
        val (r, g, b) = vision.map { row -> row.zip(rgb).sumOf { (m, c) -> m * c }.coerceIn(0.0, 1.0) }

        fun f(t: Double) = if (t > 216.0 / 24_389) cbrt(t) else (24_389.0 / 27 * t + 16) / 116
        val x = f((0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047)
        val y = f(0.2126729 * r + 0.7151522 * g + 0.0721750 * b)
        val z = f((0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883)
        return Lab(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }

    private fun ciede2000(
        p: Lab,
        q: Lab,
    ): Double {
        val rad = PI / 180

        fun chromaWeight(c: Double) = sqrt(c.pow(7) / (c.pow(7) + 25.0.pow(7)))

        fun hue(
            a: Double,
            b: Double,
        ) = (atan2(b, a) / rad + 360) % 360

        val g = 0.5 * (1 - chromaWeight((hypot(p.a, p.b) + hypot(q.a, q.b)) / 2))
        val a1 = p.a * (1 + g)
        val a2 = q.a * (1 + g)
        val c1 = hypot(a1, p.b)
        val c2 = hypot(a2, q.b)
        val h1 = hue(a1, p.b)
        val h2 = hue(a2, q.b)
        val turn = h2 - h1
        val shortTurn =
            when {
                turn > 180 -> turn - 360
                turn < -180 -> turn + 360
                else -> turn
            }
        val half = (h1 + h2) / 2
        val meanH =
            when {
                abs(turn) <= 180 -> half
                half < 180 -> half + 180
                else -> half - 180
            }
        val meanL = (p.l + q.l) / 2
        val meanC = (c1 + c2) / 2
        val t =
            1 - 0.17 * cos((meanH - 30) * rad) + 0.24 * cos(2 * meanH * rad) + 0.32 * cos((3 * meanH + 6) * rad) -
                0.20 * cos((4 * meanH - 63) * rad)
        val dl = (q.l - p.l) / (1 + 0.015 * (meanL - 50).pow(2) / sqrt(20 + (meanL - 50).pow(2)))
        val dc = (c2 - c1) / (1 + 0.045 * meanC)
        val dh = 2 * sqrt(c1 * c2) * sin(shortTurn * rad / 2) / (1 + 0.015 * meanC * t)
        val rotation = -2 * chromaWeight(meanC) * sin(60 * rad * exp(-((meanH - 275) / 25).pow(2)))
        return sqrt(dl * dl + dc * dc + dh * dh + rotation * dc * dh)
    }

    private fun Palette.trust(kind: EpistemicKind): Color = color(kind.style().tone)

    /** Distance between two trust colours: normal vision, deuteranopia, protanopia. */
    private fun distances(
        mode: ThemeMode,
        a: EpistemicKind,
        b: EpistemicKind,
    ): List<Double> {
        val p = Tokens.palette(mode)
        return listOf(normal, deuteranopia, protanopia).map { v -> ciede2000(lab(p.trust(a), v), lab(p.trust(b), v)) }
    }

    @Test
    fun ciede2000MatchesThePublishedReferencePair() {
        // First pair of the Sharma, Wu and Dalal (2005) test data.
        assertEquals(2.0425, ciede2000(Lab(50.0, 2.6772, -79.7751), Lab(50.0, 0.0, -82.7485)), 1e-4)
    }

    @Test
    fun trustColourDistancesMatchTheHandoffTable() {
        val v = EpistemicKind.Verified
        val s = EpistemicKind.Stale
        val e = EpistemicKind.Extrapolated
        val l = EpistemicKind.Lost
        // Each row: normal, deuteranopia, protanopia. Under 10 is too close to tell apart by colour alone.
        val night =
            mapOf(
                (v to s) to listOf(40.4, 1.8, 9.0),
                (v to e) to listOf(54.8, 55.4, 52.1),
                (v to l) to listOf(72.7, 16.0, 28.7),
                (s to e) to listOf(53.9, 56.1, 50.7),
                (s to l) to listOf(37.0, 16.7, 23.0),
                (e to l) to listOf(58.9, 41.7, 32.3),
            )
        val day =
            mapOf(
                (v to s) to listOf(39.8, 5.1, 4.2),
                (v to e) to listOf(44.3, 43.4, 42.5),
                (v to l) to listOf(64.8, 7.7, 9.9),
                (s to e) to listOf(44.9, 46.2, 41.8),
                (s to l) to listOf(20.3, 2.7, 5.7),
                (e to l) to listOf(52.5, 47.1, 41.3),
            )
        for ((mode, rows) in mapOf(ThemeMode.Night to night, ThemeMode.Day to day)) {
            for ((pair, expected) in rows) {
                val actual = distances(mode, pair.first, pair.second)
                expected.zip(actual).forEach { (want, got) -> assertEquals(want, got, 0.06, "$mode $pair: $actual") }
            }
        }
    }

    @Test
    fun everyTrustStateDiffersInGlyphBorderAndWord() {
        val styles = EpistemicKind.entries.map { it.style() }
        assertEquals(styles.size, styles.distinctBy { it.glyph }.size, "two trust states share a glyph")
        assertEquals(styles.size, styles.distinctBy { it.label }.size, "two trust states share a word")
        // Compare the drawn dash patterns, not the enum names: two names could still look the same.
        assertEquals(styles.size, styles.distinctBy { it.line.dash }.size, "two trust states share a border style")
    }

    @Test
    fun withNormalVisionEveryPairIsClearlyDifferent() {
        for (mode in ThemeMode.entries) {
            for (a in EpistemicKind.entries) {
                for (b in EpistemicKind.entries.filter { it > a }) {
                    assertTrue(distances(mode, a, b).first() > 20, "$mode: $a and $b look alike")
                }
            }
        }
    }
}
