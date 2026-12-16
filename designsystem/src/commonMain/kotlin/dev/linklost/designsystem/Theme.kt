package dev.linklost.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import dev.linklost.designsystem.generated.GeneratedTokens
import dev.linklost.designsystem.resources.Res
import dev.linklost.designsystem.resources.plex_mono_medium
import dev.linklost.designsystem.resources.plex_sans_regular
import dev.linklost.designsystem.resources.plex_sans_semibold
import org.jetbrains.compose.resources.Font

// Shapes only. Values come from design-tokens/tokens.json via GeneratedTokens.

/** Every colour the console uses, for one theme. Values come from tokens.json; UI asks for a [Tone] or a field here, never a hex. */
@Immutable
data class Palette(
    /**
     * Step 0 of three luminance steps (page < panels < elevated, in both themes): the page behind panels.
     */
    val bg: Color,
    /** The top status strip (same step as panels). */
    val header: Color,
    /** Step 1: panels (roster, side panel). */
    val surface: Color,
    /** Step 2: cards and controls that sit on a panel (decision cards, drone rows, the command dock, the map legend). */
    val elevated: Color,
    /** The selected row. Always paired with an accent outline. */
    val selected: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val ok: Color,
    val warn: Color,
    val danger: Color,
    // Trust states. Separate from ok/warn/danger (commands, severities) so an estimate never shares the interactive accent.
    val verified: Color,
    val stale: Color,
    val estimated: Color,
    val lost: Color,
    /** Decorative dividers, distance rings and other drones' routes. Exempt from contrast rules; never the only cue. */
    val line: Color,
    /** The map grid: one step quieter than [line], so it never competes with a drone. Decorative, exempt. */
    val grid: Color,
    /** Decorative terrain contours. Exempt from contrast rules. */
    val contour: Color,
    /** The map canvas: darker than [bg], so the map reads as the deepest layer between the rails. */
    val map: Color,
    /** Text and icons on an [accent] fill. */
    val onAccent: Color,
    // Tints (trust colour with alpha): the flat fill of a focal header or an error ring. Always paired with an outline and words.
    val verifiedTint: Color,
    val estimatedTint: Color,
    val lostTint: Color,
)

/** The 4 dp spacing scale (xs 4 to xxl 32). */
@Immutable
data class Spacing(
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val lg: Dp,
    val xl: Dp,
    val xxl: Dp,
)

/** Line widths: [hairline] for every border and rule, [regular] for the focus ring and the selected waypoint. */
@Immutable
data class Strokes(
    val hairline: Dp,
    val regular: Dp,
)

/** Corner radii. Nothing is rounder than [md]. */
@Immutable
data class Radii(
    val sm: Dp,
    val md: Dp,
)

/** Fixed layout measures: rail widths, breakpoints and the columns that keep ticking numbers from moving their neighbours. */
@Immutable
data class LayoutTokens(
    val narrowBreakpoint: Dp,
    /** Left rail, "know": fleet and video. */
    val railKnow: Dp,
    /** Right rail, "act": decisions, review and commands. */
    val railAct: Dp,
    val topBar: Dp,
    /** From this window width the status strip centres clock, link and GNSS; below it the strip wraps. */
    val stripBreakpoint: Dp,
    val stripButton: Dp,
    val icon: Dp,
    /** Space inside a chip before and after its glyph. */
    val chipPad: Dp,
    /** Number plus unit at the end of a trust line; fixed, so a ticking value never moves anything. */
    val valueSlot: Dp,
    /** A roster row always keeps this much room for the drone's command. */
    val commandSlot: Dp,
    /** "D1" column of the reconnect table. */
    val nameColumn: Dp,
    /** Chip column of the trust key. */
    val keyColumn: Dp,
    /** Chip column of "What happens next"; fits the widest command state. */
    val stepColumn: Dp,
)

/** One size and line height from the type scale; both in sp. */
@Immutable
data class TypeSize(
    val size: TextUnit,
    val lineHeight: TextUnit,
)

/** The sizes behind [TextStyles], as in tokens.json. None is under 12 sp. */
@Immutable
data class TypeScale(
    val small: TypeSize,
    /** Field labels: rendered uppercase and muted, above or beside a value. */
    val label: TypeSize,
    val body: TypeSize,
    /** Numbers: monospaced, so digits line up and do not jitter. */
    val value: TypeSize,
    val title: TypeSize,
    /** The one headline of the right rail. Nothing else on the screen is this large. */
    val focal: TypeSize,
)

/** What changes between desktop and glove mode: the smallest target, the gap between controls and padding. */
@Immutable
data class DensityTokens(
    val minTarget: Dp,
    val gap: Dp,
    val padding: Dp,
)

/** Uppercase labels need a little tracking to stay readable at 12 sp. */
private const val LABEL_TRACKING = 0.06

/** Which [Palette] is in use. */
enum class ThemeMode { Day, Night }

/** [Glove] makes every target at least 56 dp and commits with a slide; [Desktop] uses 32 dp targets and buttons. */
enum class DensityMode { Glove, Desktop }

/** Semantic colour roles. Components ask for a role, never a raw colour. */
enum class Tone { Text, Muted, Accent, Ok, Warn, Danger, OnAccent, Verified, Stale, Estimated, Lost }

/** The colour a [Tone] stands for in this palette. */
fun Palette.color(tone: Tone): Color =
    when (tone) {
        Tone.Text -> text
        Tone.Muted -> muted
        Tone.Accent -> accent
        Tone.Ok -> ok
        Tone.Warn -> warn
        Tone.Danger -> danger
        Tone.OnAccent -> onAccent
        Tone.Verified -> verified
        Tone.Stale -> stale
        Tone.Estimated -> estimated
        Tone.Lost -> lost
    }

/** Dims content that is no longer current (a frozen video frame). Light enough to still read the frame; always paired with a state label. */
fun Palette.scrim(): Color = bg.copy(alpha = 0.3f)

/**
 * Ten text styles: the nine Figma text styles (LL/Title, LL/Body and so on, same weights) plus [control], button text that
 * steps up a size in glove density.
 */
@Immutable
data class TextStyles(
    val small: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val title: TextStyle,
    /** Uppercase, slightly tracked field label. [LlText] uppercases it on screen and keeps the original words for accessibility. */
    val label: TextStyle,
    /** Every number the operator reads: monospaced, so changing digits do not jitter. */
    val value: TextStyle,
    /** Units, and numbers inside small text. */
    val valueSmall: TextStyle,
    /** Button text: one step larger in glove density. */
    val control: TextStyle,
    val focal: TextStyle,
    val focalValue: TextStyle,
)

/** A text style by name, for [LlText]. */
enum class TextRole { Small, Body, BodyStrong, Title, Label, Value, ValueSmall, Control, Focal, FocalValue }

/** The style a [TextRole] stands for. */
fun TextStyles.of(role: TextRole): TextStyle =
    when (role) {
        TextRole.Small -> small
        TextRole.Body -> body
        TextRole.BodyStrong -> bodyStrong
        TextRole.Title -> title
        TextRole.Label -> label
        TextRole.Value -> value
        TextRole.ValueSmall -> valueSmall
        TextRole.Control -> control
        TextRole.Focal -> focal
        TextRole.FocalValue -> focalValue
    }

/** Token values outside composition (tests, previews). In UI code use [LinkLost]. */
object Tokens {
    fun palette(mode: ThemeMode): Palette = if (mode == ThemeMode.Day) GeneratedTokens.day else GeneratedTokens.night

    fun density(mode: DensityMode): DensityTokens = if (mode == DensityMode.Glove) GeneratedTokens.glove else GeneratedTokens.desktop

    val spacing: Spacing get() = GeneratedTokens.spacing
    val strokes: Strokes get() = GeneratedTokens.strokes
    val radii: Radii get() = GeneratedTokens.radii
    val layout: LayoutTokens get() = GeneratedTokens.layout
    val typeScale: TypeScale get() = GeneratedTokens.typeScale
}

private val LocalPalette = staticCompositionLocalOf { GeneratedTokens.day }
private val LocalDensityTokens = staticCompositionLocalOf { GeneratedTokens.desktop }
private val LocalDensityMode = staticCompositionLocalOf { DensityMode.Desktop }
private val LocalTextStyles =
    staticCompositionLocalOf<TextStyles> { error("LinkLostTheme is missing: wrap content in LinkLostTheme { }") }

/** Accessors for the current theme. The only way UI code gets colours, sizes and type. */
object LinkLost {
    val palette: Palette @Composable get() = LocalPalette.current
    val density: DensityTokens @Composable get() = LocalDensityTokens.current
    val densityMode: DensityMode @Composable get() = LocalDensityMode.current
    val text: TextStyles @Composable get() = LocalTextStyles.current
    val spacing: Spacing get() = Tokens.spacing
    val strokes: Strokes get() = Tokens.strokes
    val radii: Radii get() = Tokens.radii
    val layout: LayoutTokens get() = Tokens.layout
}

/** Provides the palette, density, spacing and text styles to [content]. Everything in the design system needs it. */
@Composable
fun LinkLostTheme(
    theme: ThemeMode = ThemeMode.Day,
    density: DensityMode = DensityMode.Desktop,
    content: @Composable () -> Unit,
) {
    val sans =
        FontFamily(
            Font(Res.font.plex_sans_regular, FontWeight.Normal),
            Font(Res.font.plex_sans_semibold, FontWeight.SemiBold),
        )
    val mono = FontFamily(Font(Res.font.plex_mono_medium, FontWeight.Medium))
    val scale = Tokens.typeScale
    val styles =
        remember(sans, mono, density) {
            fun TypeSize.sans(weight: FontWeight = FontWeight.Normal) =
                TextStyle(fontFamily = sans, fontWeight = weight, fontSize = size, lineHeight = lineHeight)

            fun TypeSize.mono() = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = size, lineHeight = lineHeight)

            TextStyles(
                small = scale.small.sans(),
                body = scale.body.sans(),
                bodyStrong = scale.body.sans(FontWeight.SemiBold),
                title = scale.title.sans(FontWeight.SemiBold),
                label = scale.label.sans(FontWeight.SemiBold).copy(letterSpacing = LABEL_TRACKING.em),
                value = scale.value.mono(),
                valueSmall = scale.small.mono(),
                control = (if (density == DensityMode.Glove) scale.title else scale.body).sans(FontWeight.SemiBold),
                focal = scale.focal.sans(FontWeight.SemiBold),
                focalValue = scale.focal.mono(),
            )
        }
    CompositionLocalProvider(
        LocalPalette provides Tokens.palette(theme),
        LocalDensityTokens provides Tokens.density(density),
        LocalDensityMode provides density,
        LocalTextStyles provides styles,
        content = content,
    )
}
