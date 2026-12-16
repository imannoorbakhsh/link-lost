package dev.linklost.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.formatMmSs
import kotlin.math.roundToInt

/** A number and its unit, as the trust line and every fact row write it. */
data class Measure(
    val value: String,
    val unit: String,
)

/** Tenths of a second while a report is fresh ("0.3 s"), mm:ss once age matters ("00:12 ago"). */
fun ageMeasure(ageMs: Long): Measure {
    val fresh = ageMs < EpistemicPolicy.VERIFIED_MAX_AGE_MS
    return if (fresh) Measure("${ageMs / 1_000}.${ageMs % 1_000 / 100}", "s") else Measure(formatMmSs(ageMs), "ago")
}

/** The one number that says how far to trust a position: its error when estimated, otherwise its age. */
fun trustMeasure(
    position: Epistemic<*>,
    nowMs: Long,
): Measure =
    when (position) {
        is Epistemic.Extrapolated -> Measure("±${position.uncertaintyM.roundToInt()}", "m")
        else -> position.ageMs(nowMs)?.let(::ageMeasure) ?: Measure("—", "")
    }

/** Mono digits with a muted unit. Both columns are fixed, so a ticking number never moves its neighbours. */
@Composable
fun ValueSlot(
    measure: Measure,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Text,
) {
    Row(
        modifier.width(LinkLost.layout.valueSlot),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LlText(measure.value, Modifier.weight(1f), TextRole.Value, tone, maxLines = 1, align = TextAlign.End)
        LlText(measure.unit, Modifier.width(LinkLost.spacing.xl), TextRole.ValueSmall, Tone.Muted, maxLines = 1)
    }
}

/** Value and unit that hug their content, for the right edge of a fact row or inside a sentence. */
@Composable
fun Reading(
    measure: Measure,
    modifier: Modifier = Modifier,
    small: Boolean = false,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LlText(measure.value, role = if (small) TextRole.ValueSmall else TextRole.Value, maxLines = 1)
        if (measure.unit.isNotEmpty()) LlText(measure.unit, role = TextRole.ValueSmall, tone = Tone.Muted, maxLines = 1)
    }
}

/** Muted label on the left, the fact on the right edge: facts line up down a rail. */
@Composable
fun FactRow(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LlText(label, tone = Tone.Muted, maxLines = 1)
        Spacer(Modifier.weight(1f))
        content()
    }
}

/**
 * One telemetry value with its trust. A verified value is just the number; anything else adds its glyph and, unless the
 * caller shows one shared line for a whole packet, the words "Stale · Last seen mm:ss".
 */
@Composable
fun <T> TelemetryValue(
    label: String,
    value: Epistemic<T>,
    nowMs: Long,
    format: (T) -> String,
    modifier: Modifier = Modifier,
    showStatusLine: Boolean = true,
    /** Muted unit after the number ("m", "%", "°"), so the digits stay comparable down the column. */
    unit: String? = null,
) {
    val style = value.kind.style()
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.End) {
        FactRow(label) {
            if (value.kind != EpistemicKind.Verified) GlyphIcon(style.glyph, style.tone)
            when (value) {
                is Epistemic.Verified -> LlText(format(value.value), role = TextRole.Value, maxLines = 1)
                is Epistemic.Stale -> LlText(format(value.value), role = TextRole.Value, maxLines = 1)
                is Epistemic.Extrapolated -> LlText("≈ ${format(value.value)}", role = TextRole.Value, maxLines = 1)
                is Epistemic.Lost ->
                    LlText(
                        value.lastKnown?.let(format) ?: "—",
                        role = TextRole.Value,
                        tone = Tone.Muted,
                        strikethrough = value.lastKnown != null,
                        maxLines = 1,
                    )
            }
            if (unit != null) LlText(unit, role = TextRole.ValueSmall, tone = Tone.Muted, maxLines = 1)
        }
        if (showStatusLine) TrustLine(value, nowMs)
    }
}

/** "Estimated ±105 m · Last seen 00:35" for a value that is not verified; nothing while it is. */
@Composable
fun TrustLine(
    value: Epistemic<*>,
    nowMs: Long,
    /** Extra words when one line speaks for several values. */
    scope: String = "",
) {
    if (value is Epistemic.Verified) return
    val style = value.kind.style()
    val error = (value as? Epistemic.Extrapolated)?.let { " ±${it.uncertaintyM.roundToInt()} m" } ?: ""
    LlText("${style.label}$error · ${lastSeenText(value, nowMs)}$scope", role = TextRole.Small, tone = style.tone)
}
