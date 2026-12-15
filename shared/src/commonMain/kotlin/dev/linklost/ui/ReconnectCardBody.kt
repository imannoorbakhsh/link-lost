package dev.linklost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.linklost.core.console.DroneReconnect
import dev.linklost.core.console.ReconnectReport
import dev.linklost.designsystem.Glyph
import dev.linklost.designsystem.GlyphIcon
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.StateStyle
import dev.linklost.designsystem.StatusBadge
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import kotlin.math.abs
import kotlin.math.roundToInt

/** "120 m NE of estimate", or "As estimated" when the drone was where the ground thought. */
fun DroneReconnect.driftLabel(): String = driftDirection?.let { "${driftM.roundToInt()} m ${it.name} of estimate" } ?: "As estimated"

/** "−1 %", "+2 %" or "±0 %": the sign is always written, never implied by colour. */
fun DroneReconnect.batteryLabel(): String {
    val delta = batteryChangePct.roundToInt()
    val sign =
        when {
            delta > 0 -> "+"
            delta < 0 -> "−"
            else -> "±"
        }
    return "$sign${abs(delta)} %"
}

/** One row per drone: callsign, then a drift badge and a battery badge. Expired commands last. */
@Composable
fun ReconnectCardBody(report: ReconnectReport) {
    Column(Modifier.fillMaxWidth().testTag("reconnect-body"), verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
        LlText("Reported by the drones after reconnecting:", role = TextRole.Small, tone = Tone.Muted)
        report.drones.forEach { d ->
            FlowRow(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("reconnect-${d.callsign}"),
                horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                LlText(d.callsign, Modifier.width(LinkLost.layout.labelColumn), TextRole.BodyStrong, maxLines = 1)
                // Both badges wrap together: in glove width they drop under the callsign as a pair, never one orphaned badge.
                Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    val drift =
                        if (d.driftDirection == null) {
                            StateStyle(Tone.Verified, Glyph.Check, "", LineStyle.Solid)
                        } else {
                            StateStyle(Tone.Estimated, Glyph.Estimate, "", LineStyle.Dotted)
                        }
                    StatusBadge(d.driftLabel(), drift)
                    StatusBadge(d.batteryLabel(), StateStyle(Tone.Muted, Glyph.Battery, "", LineStyle.Solid))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            if (report.expired.isEmpty()) {
                GlyphIcon(Glyph.Check, Tone.Muted)
                LlText("No commands expired.", role = TextRole.Small, tone = Tone.Muted)
            } else {
                GlyphIcon(Glyph.Warning, Tone.Warn)
                val list = report.expired.joinToString { "${it.callsign} ${it.kind.label}" }
                LlText("Expired while down: $list", role = TextRole.Small, tone = Tone.Warn)
            }
        }
    }
}
