package dev.linklost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.linklost.core.console.BuiltInScenarios
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.formatMmSs
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.Glyph
import dev.linklost.designsystem.GlyphIcon
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.Measure
import dev.linklost.designsystem.Reading
import dev.linklost.designsystem.StateChip
import dev.linklost.designsystem.StateStyle
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.ThemeMode
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.bottomHairline
import dev.linklost.designsystem.style
import dev.linklost.designsystem.styledOutline

/** The strip answers "can I trust the whole picture": clock, link, GNSS. View settings sit apart on the right. */
@Composable
internal fun StatusStrip(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(LinkLost.palette.header)
            .bottomHairline()
            .testTag("top-bar"),
    ) {
        val inset = Modifier.padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.xs)
        if (maxWidth >= LinkLost.layout.stripBreakpoint) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = LinkLost.layout.topBar).then(inset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f)) { Identity(s) }
                Health(s)
                Row(Modifier.weight(1f), Arrangement.spacedBy(LinkLost.spacing.sm, Alignment.End)) { ViewSettings(ui, onIntent) }
            }
        } else {
            // Wraps onto another line when narrow instead of scrolling sideways: status must never be clipped off-screen.
            FlowRow(
                inset,
                horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.md),
                verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Identity(s)
                Health(s)
                Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm)) { ViewSettings(ui, onIntent) }
            }
        }
    }
}

@Composable
private fun Identity(s: ConsoleSnapshot) {
    Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.md), verticalAlignment = Alignment.CenterVertically) {
        LlText("LINK LOST", role = TextRole.BodyStrong, maxLines = 1)
        LlText("SIMULATION", role = TextRole.Label, maxLines = 1)
        LlText("${s.drones.size} UAV", role = TextRole.Small, tone = Tone.Muted, maxLines = 1)
    }
}

@Composable
private fun Health(s: ConsoleSnapshot) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        StripItem("T+", Modifier.testTag("mission-clock")) { LlText(formatMmSs(s.nowMs), role = TextRole.Value) }
        val link = linkSummary(s, ChaosDefaults.BASE_LATENCY_MS)
        val down = link.health == LinkHealth.AllLost || link.health == LinkHealth.PartlyLost
        StripItem("Datalink", if (down) Modifier.testTag("link-down") else Modifier) {
            val of = "${link.affected}/${s.drones.size}"
            when (link.health) {
                LinkHealth.Up -> StateChip(EpistemicKind.Verified.style(), word = "Link up")
                LinkHealth.Slow -> StateChip(EpistemicKind.Stale.style(), word = "Slow link")
                LinkHealth.UplinkLost -> StateChip(EpistemicKind.Stale.style(), word = "$of no uplink")
                LinkHealth.PartlyLost -> StateChip(EpistemicKind.Lost.style(), word = "$of lost")
                LinkHealth.AllLost -> StateChip(EpistemicKind.Lost.style(), word = "No link")
            }
            if (link.forMs != null) {
                LlText(formatMmSs(link.forMs), role = TextRole.Value)
            } else {
                Reading(Measure("${s.latencyMs}", "ms"))
            }
        }
        StripItem("GNSS", if (s.gnss.jammed) Modifier.testTag("gnss-jammed") else Modifier) {
            val without = s.drones.count { it.gnssFix.bestValue == false }
            when {
                s.gnss.jammed -> StateChip(EpistemicKind.Extrapolated.style(), word = "Jammed")
                without > 0 -> StateChip(EpistemicKind.Extrapolated.style(), word = "$without/${s.drones.size} no fix")
                else -> StateChip(EpistemicKind.Verified.style(), word = "Fix")
            }
            s.gnss.jammedSinceMs?.let { LlText(formatMmSs(s.nowMs - it), role = TextRole.Value) }
        }
    }
}

@Composable
private fun StripItem(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LlText(label, role = TextRole.Label, tone = Tone.Muted, maxLines = 1)
        content()
    }
}

@Composable
private fun ViewSettings(
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    val button = Modifier.widthIn(min = LinkLost.layout.stripButton)
    LlButton(
        if (ui.chaosOpen) "Chaos ▲" else "Chaos ▼",
        { onIntent(UiIntent.ToggleChaos) },
        button.testTag("toggle-chaos"),
        emphasis = if (ui.chaosOpen) Emphasis.Secondary else Emphasis.Quiet,
    )
    LlButton(if (ui.theme == ThemeMode.Day) "Day" else "Night", { onIntent(UiIntent.ToggleTheme) }, button.testTag("toggle-theme"))
    LlButton(
        if (ui.density == DensityMode.Glove) "Glove" else "Desktop",
        { onIntent(UiIntent.ToggleDensity) },
        button.testTag("toggle-density"),
    )
}

/**
 * One line that tells a first-time visitor what this is and what to try. Not modal: it sits
 * under the strip. Intro before the scenario, the current hint during it, a wrap-up after.
 */
@Composable
internal fun GuideBanner(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    val run = ui.scenario
    if (run == null && ui.introDismissed) return
    Row(
        Modifier
            .fillMaxWidth()
            .background(LinkLost.palette.selected)
            .bottomHairline(LinkLost.palette.accent)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.sm)
            .testTag("guide-banner"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.Info, Tone.Accent)
        when {
            run == null -> {
                LlText(
                    "A simulated drone console. See what happens when the link drops:",
                    role = TextRole.BodyStrong,
                    modifier = Modifier.testTag("intro-text"),
                )
                LlButton(
                    "Run ${GuidedScenario.durationMs / 1_000}-second scenario",
                    { onIntent(UiIntent.RunScenario(s.nowMs)) },
                    emphasis = Emphasis.Primary,
                    glyph = Glyph.Play,
                    modifier = Modifier.testTag("run-scenario"),
                )
                LlButton("Explore on my own", { onIntent(UiIntent.DismissBanner) }, modifier = Modifier.testTag("dismiss-intro"))
            }
            run.finished -> {
                LlText(run.hint.orEmpty(), role = TextRole.BodyStrong, modifier = Modifier.testTag("scenario-hint"))
                LlButton(
                    "Run again",
                    { onIntent(UiIntent.RunScenario(s.nowMs, run.scenario)) },
                    glyph = Glyph.Retry,
                    modifier = Modifier.testTag("restart-scenario"),
                )
                LlButton("Close", { onIntent(UiIntent.DismissBanner) }, glyph = Glyph.Close)
            }
            else -> {
                val elapsed = (s.nowMs - run.startedAtMs).coerceAtMost(run.scenario.durationMs)
                LlText(
                    "Scenario ${formatMmSs(elapsed)} / ${formatMmSs(run.scenario.durationMs)}",
                    role = TextRole.Value,
                    tone = Tone.Accent,
                )
                LlText(run.hint.orEmpty(), role = TextRole.BodyStrong, modifier = Modifier.testTag("scenario-hint"))
                LlButton(
                    "Restart",
                    { onIntent(UiIntent.RunScenario(s.nowMs, run.scenario)) },
                    glyph = Glyph.Retry,
                    modifier = Modifier.testTag("restart-scenario"),
                )
                LlButton("Skip", { onIntent(UiIntent.SkipScenario) }, glyph = Glyph.Close, modifier = Modifier.testTag("skip-scenario"))
            }
        }
    }
}

@Composable
internal fun ChaosDrawer(
    s: ConsoleSnapshot,
    onIntent: (UiIntent) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(LinkLost.palette.surface)
            .styledOutline(LinkLost.palette.warn, LinkLost.strokes.hairline, LinkLost.radii.sm, LineStyle.Dashed)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.sm)
            .testTag("chaos-drawer"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StateChip(StateStyle(Tone.Warn, Glyph.Bolt, "Faults", LineStyle.Dashed))
        LlText("Inject faults (simulation only)", role = TextRole.BodyStrong)
        // The guided scenario is a demo tool, so it lives with the other fault tools, not in the operator's strip.
        LlButton("Run guided scenario", {
            onIntent(UiIntent.RunScenario(s.nowMs))
        }, glyph = Glyph.Play, modifier = Modifier.testTag("run-scenario-chaos"))
        // The other scripted scenarios (fault injection as data): one minimal control each.
        BuiltInScenarios.all.drop(1).forEach { script ->
            LlButton("Run ${script.title.lowercase()}", {
                onIntent(UiIntent.RunScenario(s.nowMs, ScenarioSteps(script)))
            }, glyph = Glyph.Play, modifier = Modifier.testTag("run-scenario-${script.name}"))
        }
        LlButton("Drop link ${ChaosDefaults.LINK_DROP_MS / 1_000} s", {
            onIntent(UiIntent.Chaos(ConsoleAction.DropLink))
        }, glyph = Glyph.LinkOff, modifier = Modifier.testTag("chaos-drop"))
        LlButton(
            if (s.gnss.jammed) "Clear GNSS jam" else "Jam GNSS",
            { onIntent(UiIntent.Chaos(ConsoleAction.SetGnssJammed(!s.gnss.jammed))) },
            glyph = Glyph.GnssOff,
            modifier = Modifier.testTag("chaos-jam"),
        )
        val latencyOn = s.latencyMs > ChaosDefaults.BASE_LATENCY_MS
        LlButton(
            if (latencyOn) "Remove latency" else "Add latency +${ChaosDefaults.EXTRA_LATENCY_MS / 1_000.0} s",
            { onIntent(UiIntent.Chaos(ConsoleAction.SetExtraLatency(!latencyOn))) },
            glyph = Glyph.Clock,
            modifier = Modifier.testTag("chaos-latency"),
        )
        LlButton(
            "Reset",
            { onIntent(UiIntent.Chaos(ConsoleAction.ResetChaos)) },
            glyph = Glyph.Retry,
            modifier = Modifier.testTag("chaos-reset"),
        )
        LlButton("Close (Esc)", { onIntent(UiIntent.ToggleChaos) }, glyph = Glyph.Close)
    }
}
