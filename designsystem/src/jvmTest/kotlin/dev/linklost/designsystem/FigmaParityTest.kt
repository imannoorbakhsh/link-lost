package dev.linklost.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * design-tokens/figma-export.json is the Figma file as exported; tokens.json and the generated Kotlin must agree with it.
 * Anything that drifts fails here, in either direction: a Figma variable with no code twin, or a code value that moved.
 */
@OptIn(ExperimentalTestApi::class)
class FigmaParityTest {
    private val root = File("..").canonicalFile
    private val figma = MiniJson.obj(MiniJson.parse(File(root, "design-tokens/figma-export.json").readText()))
    private val tokens = MiniJson.obj(MiniJson.parse(File(root, "design-tokens/tokens.json").readText()))

    private fun collection(name: String) = MiniJson.obj(MiniJson.obj(MiniJson.obj(figma["variables"])[name])["vars"])

    private fun hexToArgb(hex: String): Int {
        val d = hex.removePrefix("#")
        val rgb = d.take(6).toLong(16)
        val alpha = if (d.length == 8) d.substring(6).toLong(16) else 255L
        return ((alpha shl 24) or rgb).toInt()
    }

    /** Figma name (`color/estimated-tint`) to the Palette field, written out so a rename shows up here. */
    private val palette: Map<String, (Palette) -> Color> =
        mapOf(
            "color/bg" to { it.bg },
            "color/header" to { it.header },
            "color/surface" to { it.surface },
            "color/elevated" to { it.elevated },
            "color/selected" to { it.selected },
            "color/text" to { it.text },
            "color/muted" to { it.muted },
            "color/accent" to { it.accent },
            "color/verified" to { it.verified },
            "color/stale" to { it.stale },
            "color/estimated" to { it.estimated },
            "color/lost" to { it.lost },
            "color/danger" to { it.danger },
            "color/line" to { it.line },
            "color/grid" to { it.grid },
            "color/map" to { it.map },
            "color/onAccent" to { it.onAccent },
            "color/estimated-tint" to { it.estimatedTint },
            "color/lost-tint" to { it.lostTint },
            "color/verified-tint" to { it.verifiedTint },
            "color/warn" to { it.warn },
        )

    /** The tokens.json key for a Figma colour name: `color/estimated-tint` is `estimatedTint`. */
    private fun jsonKey(figmaName: String): String =
        figmaName
            .removePrefix("color/")
            .split('-')
            .mapIndexed { i, p ->
                if (i ==
                    0
                ) {
                    p
                } else {
                    p.replaceFirstChar { it.uppercase() }
                }
            }.joinToString("")

    @Test
    fun everyFigmaColourVariableHasACodeTwin() {
        val missing = collection("Color").keys - palette.keys
        assertTrue(missing.isEmpty(), "Figma colour variables with no mapping to Palette: $missing")
    }

    @Test
    fun colourValuesMatchFigmaInBothModesInJsonAndGeneratedKotlin() {
        val modes = mapOf("Night" to ("night" to ThemeMode.Night), "Day" to ("day" to ThemeMode.Day))
        val wrong = mutableListOf<String>()
        for ((name, perMode) in collection("Color")) {
            for ((figmaMode, target) in modes) {
                val (jsonMode, theme) = target
                val expected = hexToArgb(MiniJson.obj(perMode)[figmaMode] as String)
                val inJson = hexToArgb(MiniJson.obj(MiniJson.obj(tokens["color"])[jsonMode])[jsonKey(name)] as String)
                val inKotlin = palette.getValue(name)(Tokens.palette(theme)).toArgb()
                if (inJson !=
                    expected
                ) {
                    wrong +=
                        "$name $figmaMode: tokens.json ${inJson.toUInt().toString(16)} != Figma ${expected.toUInt().toString(16)}"
                }
                if (inKotlin !=
                    expected
                ) {
                    wrong +=
                        "$name $figmaMode: Kotlin ${inKotlin.toUInt().toString(16)} != Figma ${expected.toUInt().toString(16)}"
                }
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun colourOnlyInCodeIsListedAndIntended() {
        // Not Figma variables: `ok` (command acknowledged, same green as verified) and `contour` (decorative terrain lines).
        val codeOnly = setOf("ok", "contour")
        val inJson = MiniJson.obj(MiniJson.obj(tokens["color"])["night"]).keys
        val inFigma = collection("Color").keys.map(::jsonKey).toSet()
        assertEquals(codeOnly, inJson - inFigma, "tokens.json colours without a Figma variable")
        assertEquals(emptySet(), inFigma - inJson, "Figma colours missing from tokens.json")
    }

    @Test
    fun sizesMatchFigmaFoundationAndDensity() {
        val f = collection("Foundation")

        fun fig(name: String) = (MiniJson.obj(f[name])["Value"] as Double)
        val spacing = Tokens.spacing
        val checks =
            mapOf(
                "space/xs" to spacing.xs.value,
                "space/sm" to spacing.sm.value,
                "space/md" to spacing.md.value,
                "space/lg" to spacing.lg.value,
                "space/xl" to spacing.xl.value,
                "radius/sm" to Tokens.radii.sm.value,
                "radius/md" to Tokens.radii.md.value,
                "stroke/hairline" to Tokens.strokes.hairline.value,
                "type/focal" to Tokens.typeScale.focal.size.value,
                "type/focal-line" to Tokens.typeScale.focal.lineHeight.value,
                "layout/rail-know" to Tokens.layout.railKnow.value,
                "layout/rail-act" to Tokens.layout.railAct.value,
            )
        assertEquals(f.keys, checks.keys, "Foundation variables not covered by this test (or removed from Figma)")
        for ((name, code) in checks) assertEquals(fig(name).toFloat(), code, "$name")

        val d = collection("Density")

        fun dens(
            name: String,
            mode: String,
        ) = (MiniJson.obj(d[name])[mode] as Double).toFloat()
        for ((figmaMode, mode) in listOf("Desktop" to DensityMode.Desktop, "Glove" to DensityMode.Glove)) {
            assertEquals(dens("density/control/height", figmaMode), Tokens.density(mode).minTarget.value, "control height $figmaMode")
            assertEquals(dens("density/gap", figmaMode), Tokens.density(mode).gap.value, "gap $figmaMode")
        }
        assertEquals(setOf("density/control/height", "density/gap", "density/text/body"), d.keys)
    }

    /** Figma text style, the code style it is, the Figma weight, and the font family class. */
    private class Expected(
        val select: (TextStyles) -> TextStyle,
        val mono: Boolean,
    )

    private val styles: Map<String, Expected> =
        mapOf(
            "LL/Title" to Expected({ it.title }, false),
            "LL/Body" to Expected({ it.body }, false),
            "LL/Body strong" to Expected({ it.bodyStrong }, false),
            "LL/Label" to Expected({ it.label }, false),
            "LL/Small" to Expected({ it.small }, false),
            "LL/Value" to Expected({ it.value }, true),
            "LL/Value small" to Expected({ it.valueSmall }, true),
            "LL/Focal" to Expected({ it.focal }, false),
            "LL/Focal value" to Expected({ it.focalValue }, true),
        )

    /**
     * Weights that differ from Figma on purpose, see docs/decisions.md "Type weights". Only Plex Sans 400 and 600 and
     * Plex Mono 500 are bundled. The test pins both sides: if either moves, or the font is added, this fails.
     */
    private val weightDeviations =
        mapOf(
            "LL/Title" to FontWeight.SemiBold,
            "LL/Value" to FontWeight.Medium,
            "LL/Value small" to FontWeight.Medium,
            "LL/Focal" to FontWeight.SemiBold,
            "LL/Focal value" to FontWeight.Medium,
        )

    private fun figmaWeight(font: String): FontWeight =
        when {
            font.endsWith("SemiBold") -> FontWeight.SemiBold
            font.endsWith("Bold") -> FontWeight.Bold
            font.endsWith("Regular") -> FontWeight.Normal
            else -> fail("unknown Figma font weight in \"$font\"")
        }

    @Test
    fun textStylesMatchFigmaFontSizeAndLineHeight() =
        runComposeUiTest {
            lateinit var text: TextStyles
            setContent {
                LinkLostTheme(density = DensityMode.Desktop) { text = LinkLost.text }
            }
            runOnIdle {}
            val specs = MiniJson.list(figma["textStyles"]).map { MiniJson.obj(it) }
            assertEquals(styles.keys, specs.map { it["name"] as String }.toSet(), "Figma text styles not covered by this test")
            val sansFamily = text.body.fontFamily
            val monoFamily = text.value.fontFamily
            val problems = mutableListOf<String>()
            for (spec in specs) {
                val name = spec["name"] as String
                val font = spec["font"] as String
                val expected = styles.getValue(name)
                val style = expected.select(text)
                if (!font.startsWith(if (expected.mono) "IBM Plex Mono" else "IBM Plex Sans")) {
                    problems +=
                        "$name: unexpected Figma font $font"
                }
                if (style.fontFamily !=
                    (if (expected.mono) monoFamily else sansFamily)
                ) {
                    problems += "$name: wrong font family (Figma: $font)"
                }
                if (style.fontSize.value !=
                    (spec["size"] as Double).toFloat()
                ) {
                    problems += "$name: size ${style.fontSize} != ${spec["size"]}"
                }
                if (style.lineHeight.value !=
                    (spec["lh"] as Double).toFloat()
                ) {
                    problems += "$name: line height ${style.lineHeight} != ${spec["lh"]}"
                }
                val want = figmaWeight(font)
                val deviation = weightDeviations[name]
                if (deviation == null) {
                    if (style.fontWeight != want) problems += "$name: weight ${style.fontWeight} != Figma $want"
                } else {
                    if (deviation == want) problems += "$name: listed as a weight deviation but Figma already says $want"
                    if (style.fontWeight != deviation) problems += "$name: weight ${style.fontWeight} != the recorded deviation $deviation"
                }
            }
            assertTrue(problems.isEmpty(), problems.joinToString("\n"))
        }

    @Test
    fun bodyTextVariableIsTheControlTextSizeInBothDensities() =
        runComposeUiTest {
            var desktop = 0f
            var glove = 0f
            setContent {
                LinkLostTheme(density = DensityMode.Desktop) { desktop = LinkLost.text.control.fontSize.value }
                LinkLostTheme(density = DensityMode.Glove) { glove = LinkLost.text.control.fontSize.value }
            }
            runOnIdle {}
            val v = MiniJson.obj(collection("Density")["density/text/body"])
            assertEquals((v["Desktop"] as Double).toFloat(), desktop)
            assertEquals((v["Glove"] as Double).toFloat(), glove)
        }

    @Test
    fun noTextStyleIsSmallerThanTwelve() {
        val scale = Tokens.typeScale
        for (size in listOf(scale.small, scale.label, scale.body, scale.value, scale.title, scale.focal)) {
            assertTrue(size.size.value >= 12f, "text ${size.size} is under 12 sp")
        }
    }

    /**
     * Every Figma component and the code that draws it. `designsystem` means a reusable composable or draw function in
     * :designsystem; `screen` means a piece that only exists in the console screen, so it lives in :shared.
     * The symbol must still be declared in that module, so a rename or deletion fails here.
     */
    private val components: Map<String, Pair<String, String>> =
        mapOf(
            "Symbol/UAV" to ("designsystem" to "fun DrawScope.drawUav("),
            "Symbol/Home" to ("designsystem" to "fun DrawScope.drawHome("),
            "Map/Waypoint" to ("screen" to "fun drawRoute("),
            "TrustChip" to ("designsystem" to "fun StateChip("),
            "CommandBadge" to ("designsystem" to "fun CommandStatusBadge("),
            "Button" to ("designsystem" to "fun LlButton("),
            "Key hint" to ("designsystem" to "fun KeyHint("),
            "Status/Item" to ("screen" to "fun StripItem("),
            "Fact" to ("designsystem" to "fun FactRow("),
            "Roster/Row" to ("designsystem" to "fun RosterRow("),
            "Roster/Trust key" to ("designsystem" to "fun TrustKey("),
            "Video" to ("screen" to "fun VideoPanel("),
            "Focal header" to ("designsystem" to "fun FocalHeader("),
            "Decision/Row" to ("designsystem" to "fun DecisionRow("),
            "Section header" to ("designsystem" to "fun SectionHeader("),
            "Command/Panel" to ("screen" to "fun CommandDock("),
            "Command/Commit" to ("designsystem" to "fun ReviewPanel("),
            "Command/Step" to ("designsystem" to "class ReviewStep("),
            "Summary/Row" to ("designsystem" to "class ReconnectChange("),
            "Summary/Outcome" to ("designsystem" to "class UnansweredCommand("),
            "Status/Strip" to ("screen" to "fun StatusStrip("),
            "Map/Base" to ("screen" to "fun drawBase("),
            "Map/Range rings" to ("screen" to "fun drawDistanceRings("),
            "Map/Label" to ("screen" to "fun placeLabels("),
            "Map/Footer" to ("screen" to "fun MapFooter("),
        )

    private fun sourceOf(module: String): String =
        File(root, "$module/src/commonMain").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }

    @Test
    fun everyFigmaComponentMapsToDeclaredCode() {
        val inFigma = MiniJson.list(figma["components"]).map { it as String }.toSet()
        assertEquals(inFigma, components.keys, "Figma components and the mapping in this test differ")
        val design = sourceOf("designsystem")
        val shared = sourceOf("shared")
        for ((component, target) in components) {
            val (where, symbol) = target
            val haystack = if (where == "designsystem") design else shared
            assertTrue(haystack.contains(symbol), "$component: `$symbol` is not declared in $where")
        }
    }
}
