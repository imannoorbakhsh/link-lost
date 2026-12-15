package dev.linklost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.RosterCommand
import dev.linklost.designsystem.RosterRow
import dev.linklost.designsystem.SectionHeader
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.TrustKey
import dev.linklost.designsystem.style

// Left rail, "what we know": the fleet with each drone's trust and its own command, and the selected drone's camera.

/** The fleet scrolls if the window is short; the camera stays pinned under it. */
@Composable
internal fun KnowRail(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(LinkLost.palette.surface).testTag("left-panel")) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Fleet(s, ui, onIntent)
            TrustKey(EpistemicPolicy.VERIFIED_MAX_AGE_MS, EpistemicPolicy.LOST_AFTER_MS)
        }
        ui.selected?.let(s::drone)?.let { SelectedCamera(s, it) }
    }
}

@Composable
internal fun Fleet(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    SectionHeader("Fleet") {
        if (ui.density == DensityMode.Desktop) LlText("1–${s.drones.size} select", role = TextRole.ValueSmall, tone = Tone.Muted)
    }
    s.drones.forEach { d ->
        val armed = ui.staged?.takeIf { it.droneId == d.id }
        RosterRow(
            name = "Drone ${d.id.number}",
            position = d.position,
            nowMs = s.nowMs,
            detail = positionReason(d, s),
            battery = d.batteryPct,
            command =
                s.latestCommand(d.id)?.takeIf { armed == null }?.let {
                    RosterCommand(it.kind.label, commandProgress(it, s.nowMs), it.style())
                },
            idle = armed?.let { "Armed · ${it.kind.label}" } ?: "No command",
            selected = d.id == ui.selected,
            onClick = { onIntent(UiIntent.Select(d.id)) },
            modifier = Modifier.testTag("drone-row-${d.id.number}"),
        )
    }
}

@Composable
internal fun SelectedCamera(
    s: ConsoleSnapshot,
    d: DroneView,
) {
    Column(Modifier.fillMaxWidth().testTag("selected-drone")) {
        Box(Modifier.fillMaxWidth().height(LinkLost.strokes.hairline).background(LinkLost.palette.line))
        VideoPanel(
            d.video,
            s.map,
            s.nowMs,
            Modifier.padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.md),
            caption = "D${d.id.number} · Camera",
        )
    }
}
