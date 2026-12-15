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
import dev.linklost.designsystem.generated.GeneratedTokens
import dev.linklost.designsystem.resources.Res
import dev.linklost.designsystem.resources.plex_mono_medium
import dev.linklost.designsystem.resources.plex_sans_regular
import dev.linklost.designsystem.resources.plex_sans_semibold
import org.jetbrains.compose.resources.Font

// Shapes only. Values come from design-tokens/tokens.json via GeneratedTokens.

@Immutable
data class Palette(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val ok: Color,
    val warn: Color,
    val danger: Color,
    /** Decorative dividers and map grid. Exempt from contrast rules; never the only cue. */
    val line: Color,
    /** Decorative terrain contours. Exempt from contrast rules. */
    val contour: Color,
)

@Immutable
data class Spacing(
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val lg: Dp,
    val xl: Dp,
    val xxl: Dp,
)

@Immutable
data class Strokes(
    val hairline: Dp,
    val regular: Dp,
    val bold: Dp,
)

@Immutable
data class Radii(
    val sm: Dp,
    val md: Dp,
)

@Immutable
data class LayoutTokens(
    val narrowBreakpoint: Dp,
    val sidePanel: Dp,
    val rosterPanel: Dp,
    val topBar: Dp,
)

@Immutable
data class TypeSize(
    val size: TextUnit,
    val lineHeight: TextUnit,
)

@Immutable
data class TypeScale(
    val small: TypeSize,
    val body: TypeSize,
    val title: TypeSize,
)

@Immutable
data class DensityTokens(
    val minTarget: Dp,
    val gap: Dp,
    val icon: Dp,
    val padding: Dp,
)

enum class ThemeMode { Day, Night }

enum class DensityMode { Glove, Desktop }

/** Semantic colour roles. Components ask for a role, never a raw colour. */
enum class Tone { Text, Muted, Accent, Ok, Warn, Danger, OnAccent }

fun Palette.color(tone: Tone): Color =
    when (tone) {
        Tone.Text -> text
        Tone.Muted -> muted
        Tone.Accent -> accent
        Tone.Ok -> ok
        Tone.Warn -> warn
        Tone.Danger -> danger
        // Measured: bg on accent is 6.4:1 (day) and 9.0:1 (night); text on accent fails at night.
        Tone.OnAccent -> bg
    }

/** Translucent fill of a tone (uncertainty areas, heading cones). Always paired with an outline. */
fun Palette.wash(tone: Tone): Color = color(tone).copy(alpha = 0.14f)

/** Dims content that is no longer current (a frozen video frame). Light enough to still read the frame; always paired with a state label. */
fun Palette.scrim(): Color = bg.copy(alpha = 0.3f)

@Immutable
data class TextStyles(
    val small: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val title: TextStyle,
    /** Tabular figures (monospaced) so changing numbers do not jitter. */
    val numeric: TextStyle,
)

enum class TextRole { Small, Body, BodyStrong, Title, Numeric }

fun TextStyles.of(role: TextRole): TextStyle =
    when (role) {
        TextRole.Small -> small
        TextRole.Body -> body
        TextRole.BodyStrong -> bodyStrong
        TextRole.Title -> title
        TextRole.Numeric -> numeric
    }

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
private val LocalThemeMode = staticCompositionLocalOf { ThemeMode.Day }
private val LocalTextStyles =
    staticCompositionLocalOf<TextStyles> { error("LinkLostTheme is missing: wrap content in LinkLostTheme { }") }

/** Accessors for the current theme. The only way UI code gets colours, sizes and type. */
object LinkLost {
    val palette: Palette @Composable get() = LocalPalette.current
    val density: DensityTokens @Composable get() = LocalDensityTokens.current
    val densityMode: DensityMode @Composable get() = LocalDensityMode.current
    val themeMode: ThemeMode @Composable get() = LocalThemeMode.current
    val text: TextStyles @Composable get() = LocalTextStyles.current
    val spacing: Spacing get() = Tokens.spacing
    val strokes: Strokes get() = Tokens.strokes
    val radii: Radii get() = Tokens.radii
    val layout: LayoutTokens get() = Tokens.layout
}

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
        remember(sans, mono) {
            TextStyles(
                small = TextStyle(fontFamily = sans, fontSize = scale.small.size, lineHeight = scale.small.lineHeight),
                body = TextStyle(fontFamily = sans, fontSize = scale.body.size, lineHeight = scale.body.lineHeight),
                bodyStrong =
                    TextStyle(
                        fontFamily = sans,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scale.body.size,
                        lineHeight = scale.body.lineHeight,
                    ),
                title =
                    TextStyle(
                        fontFamily = sans,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scale.title.size,
                        lineHeight = scale.title.lineHeight,
                    ),
                numeric =
                    TextStyle(
                        fontFamily = mono,
                        fontWeight = FontWeight.Medium,
                        fontSize = scale.body.size,
                        lineHeight = scale.body.lineHeight,
                    ),
            )
        }
    CompositionLocalProvider(
        LocalPalette provides Tokens.palette(theme),
        LocalDensityTokens provides Tokens.density(density),
        LocalDensityMode provides density,
        LocalThemeMode provides theme,
        LocalTextStyles provides styles,
        content = content,
    )
}
