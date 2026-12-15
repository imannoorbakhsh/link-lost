package dev.linklost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.formatMmSs
import dev.linklost.designsystem.CommandButton
import dev.linklost.designsystem.DecisionCardView
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.DroneRow
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.EpistemicBadge
import dev.linklost.designsystem.Glyph
import dev.linklost.designsystem.GlyphIcon
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.SlideToCommit
import dev.linklost.designsystem.StateStyle
import dev.linklost.designsystem.StatusBadge
import dev.linklost.designsystem.TelemetryValue
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.ThemeMode
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.lastSeenText
import dev.linklost.designsystem.style
import dev.linklost.designsystem.styledOutline
import kotlin.math.roundToInt

/** Stateful entry: owns the 10 Hz controller and UI state, and handles the keyboard. */
@Composable
fun LinkLostConsole(
    controller: ConsoleController = remember { ConsoleController() },
    initialUi: ConsoleUiState = ConsoleUiState(),
) {
    LaunchedEffect(controller) { controller.run() }
    val snapshot by controller.state.collectAsState()
    var ui by remember { mutableStateOf(initialUi) }
    val focus = remember { FocusRequester() }

    fun send(intent: UiIntent) {
        val r = ui.reduce(intent)
        ui = r.state
        r.actions.forEach(controller::dispatch)
    }

    // Drives the guided scenario from sim time with one long-lived collector (not a coroutine per tick).
    LaunchedEffect(controller) {
        controller.state.collect { s -> if (ui.scenario?.finished == false) send(UiIntent.ScenarioTick(s.nowMs)) }
    }
    val failure by controller.failure.collectAsState()

    LinkLostTheme(theme = ui.theme, density = ui.density) {
        ConsoleScreen(
            snapshot = snapshot,
            ui = ui,
            onIntent = ::send,
            simulationError = failure,
            modifier =
                Modifier
                    .focusRequester(focus)
                    .focusable()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val input =
                            when {
                                e.key == Key.Enter && e.isShiftPressed -> KeyInput.ShiftEnter
                                e.key == Key.Spacebar -> KeyInput.Space
                                e.key == Key.Escape -> KeyInput.Escape
                                e.key == Key.One -> KeyInput.Digit(1)
                                e.key == Key.Two -> KeyInput.Digit(2)
                                e.key == Key.Three -> KeyInput.Digit(3)
                                e.key == Key.Four -> KeyInput.Digit(4)
                                e.key == Key.Delete -> KeyInput.Delete
                                else -> null
                            }
                        val intent = input?.toIntent(snapshot.drones.size) ?: return@onPreviewKeyEvent false
                        send(intent)
                        true
                    },
        )
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** Stateless console. Everything it shows comes from [snapshot] and [ui]. */
@Composable
fun ConsoleScreen(
    snapshot: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier = Modifier,
    simulationError: String? = null,
) {
    val palette = LinkLost.palette
    BoxWithConstraints(modifier.fillMaxSize().background(palette.bg).testTag("console-root")) {
        val narrow = maxWidth < LinkLost.layout.narrowBreakpoint
        Column(Modifier.fillMaxSize()) {
            TopBar(snapshot, ui, onIntent)
            if (simulationError != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .styledOutline(palette.danger, LinkLost.strokes.regular, LinkLost.radii.sm, LineStyle.Solid)
                        .padding(LinkLost.density.padding)
                        .testTag("simulation-error"),
                    horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlyphIcon(Glyph.Warning, Tone.Danger)
                    LlText(
                        "Simulation stopped: $simulationError. Data below is frozen; restart the app.",
                        role = TextRole.BodyStrong,
                        tone = Tone.Danger,
                    )
                }
            }
            GuideBanner(snapshot, ui, onIntent)
            if (ui.chaosOpen) ChaosDrawer(snapshot, onIntent)
            if (narrow) {
                Column(Modifier.fillMaxSize()) {
                    MissionMapView(
                        snapshot,
                        ui.selected,
                        { onIntent(UiIntent.Select(it)) },
                        Modifier.fillMaxWidth().weight(0.55f),
                        draft = ui.routeDraft,
                        onPlan = onIntent,
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(0.45f)
                            .background(palette.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(LinkLost.density.padding)
                            .testTag("bottom-panel"),
                        verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
                    ) {
                        SidePanelContent(snapshot, ui, onIntent)
                        Roster(snapshot, ui, onIntent)
                    }
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .width(LinkLost.layout.rosterPanel)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(LinkLost.density.padding),
                        verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
                    ) { Roster(snapshot, ui, onIntent) }
                    MissionMapView(
                        snapshot,
                        ui.selected,
                        { onIntent(UiIntent.Select(it)) },
                        Modifier.weight(1f).fillMaxHeight(),
                        draft = ui.routeDraft,
                        onPlan = onIntent,
                    )
                    Column(
                        Modifier
                            .width(LinkLost.layout.sidePanel)
                            .fillMaxHeight()
                            .background(palette.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(LinkLost.density.padding),
                        verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
                    ) { SidePanelContent(snapshot, ui, onIntent) }
                }
            }
        }
    }
}

// ---------------- top bar & chaos ----------------

@Composable
private fun TopBar(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    // Wraps onto a second line when narrow instead of scrolling sideways: status must never be clipped off-screen.
    FlowRow(
        Modifier
            .fillMaxWidth()
            .heightIn(min = LinkLost.layout.topBar)
            .background(LinkLost.palette.surface)
            .padding(horizontal = LinkLost.density.padding, vertical = LinkLost.spacing.xs)
            .testTag("top-bar"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            LlText("Link Lost", role = TextRole.BodyStrong)
            LlText("SIMULATION", role = TextRole.Small, tone = Tone.Warn)
        }
        LlText("T+${formatMmSs(s.nowMs)}", role = TextRole.Numeric, modifier = Modifier.testTag("mission-clock"))
        val link = s.link
        if (link.up) {
            StatusBadge("Link up", StateStyle(Tone.Ok, Glyph.Link, "", LineStyle.Solid))
        } else {
            val down = formatMmSs(s.nowMs - (link.downSinceMs ?: s.nowMs))
            val back = link.restoresAtMs?.let { " · back in ${((it - s.nowMs + 999) / 1000)} s" } ?: ""
            StatusBadge("Link down $down$back", StateStyle(Tone.Danger, Glyph.LinkOff, "", LineStyle.Sparse), Modifier.testTag("link-down"))
        }
        if (s.gnss.jammed) {
            val since = formatMmSs(s.nowMs - (s.gnss.jammedSinceMs ?: s.nowMs))
            StatusBadge("GNSS jammed $since", StateStyle(Tone.Warn, Glyph.GnssOff, "", LineStyle.Dashed), Modifier.testTag("gnss-jammed"))
        } else {
            StatusBadge("GNSS ok", StateStyle(Tone.Ok, Glyph.Gnss, "", LineStyle.Solid))
        }
        if (s.latencyMs > ChaosDefaults.BASE_LATENCY_MS) {
            StatusBadge("Latency ${s.latencyMs} ms", StateStyle(Tone.Warn, Glyph.Clock, "", LineStyle.Dashed))
        }
        Spacer(Modifier.width(LinkLost.spacing.lg))
        LlButton(
            if (ui.theme == ThemeMode.Day) "Day" else "Night",
            { onIntent(UiIntent.ToggleTheme) },
            glyph = if (ui.theme == ThemeMode.Day) Glyph.Sun else Glyph.Moon,
            modifier = Modifier.testTag("toggle-theme"),
        )
        LlButton(
            if (ui.density == DensityMode.Glove) "Glove" else "Desktop",
            { onIntent(UiIntent.ToggleDensity) },
            glyph = Glyph.Glove,
            modifier = Modifier.testTag("toggle-density"),
        )
        LlButton(
            if (ui.chaosOpen) "Chaos ▲" else "Chaos ▼",
            { onIntent(UiIntent.ToggleChaos) },
            glyph = Glyph.Bolt,
            emphasis = if (ui.chaosOpen) Emphasis.Primary else Emphasis.Secondary,
            modifier = Modifier.testTag("toggle-chaos"),
        )
    }
}

/**
 * One line that tells a first-time visitor what this is and what to try. Not modal: it sits
 * under the top bar. Intro before the scenario, the current hint during it, a wrap-up after.
 */
@Composable
private fun GuideBanner(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    val run = ui.scenario
    if (run == null && ui.introDismissed) return
    Row(
        Modifier
            .fillMaxWidth()
            .background(LinkLost.palette.surface)
            .styledOutline(LinkLost.palette.accent, LinkLost.strokes.regular, LinkLost.radii.sm, LineStyle.Solid)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = LinkLost.density.padding, vertical = LinkLost.spacing.sm)
            .testTag("guide-banner"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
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
                    "Run 50-second scenario",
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
                    { onIntent(UiIntent.RunScenario(s.nowMs)) },
                    glyph = Glyph.Retry,
                    modifier = Modifier.testTag("restart-scenario"),
                )
                LlButton("Close", { onIntent(UiIntent.DismissBanner) }, glyph = Glyph.Close)
            }
            else -> {
                val elapsed = (s.nowMs - run.startedAtMs).coerceAtMost(GuidedScenario.durationMs)
                LlText(
                    "Scenario ${formatMmSs(elapsed)} / ${formatMmSs(GuidedScenario.durationMs)}",
                    role = TextRole.Numeric,
                    tone = Tone.Accent,
                )
                LlText(run.hint.orEmpty(), role = TextRole.BodyStrong, modifier = Modifier.testTag("scenario-hint"))
                LlButton(
                    "Restart",
                    { onIntent(UiIntent.RunScenario(s.nowMs)) },
                    glyph = Glyph.Retry,
                    modifier = Modifier.testTag("restart-scenario"),
                )
                LlButton("Skip", { onIntent(UiIntent.SkipScenario) }, glyph = Glyph.Close, modifier = Modifier.testTag("skip-scenario"))
            }
        }
    }
}

@Composable
private fun ChaosDrawer(
    s: ConsoleSnapshot,
    onIntent: (UiIntent) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(LinkLost.palette.surface)
            .styledOutline(LinkLost.palette.warn, LinkLost.strokes.hairline, LinkLost.radii.sm, LineStyle.Dashed)
            .horizontalScroll(rememberScrollState())
            .padding(LinkLost.density.padding)
            .testTag("chaos-drawer"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.Bolt, Tone.Warn)
        LlText("Inject faults (simulation only)", role = TextRole.BodyStrong, tone = Tone.Warn)
        // The guided scenario is a demo tool, so it lives with the other fault tools, not in the operator's top bar.
        LlButton("Run guided scenario", {
            onIntent(UiIntent.RunScenario(s.nowMs))
        }, glyph = Glyph.Play, modifier = Modifier.testTag("run-scenario-chaos"))
        LlButton("Drop link 30 s", {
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
            if (latencyOn) "Remove latency" else "Add latency +2.5 s",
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

// ---------------- roster ----------------

@Composable
private fun Roster(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    val desktop = ui.density == DensityMode.Desktop
    SectionHeader("Drones", if (desktop) "Keys 1–4 · Space holds" else null)
    s.drones.forEach { d ->
        DroneRow(
            drone = d,
            selected = d.id == ui.selected,
            nowMs = s.nowMs,
            onClick = { onIntent(UiIntent.Select(d.id)) },
            keyHint = if (desktop) d.id.number.toString() else null,
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    hint: String? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm)) {
        LlText(title, role = TextRole.Title, modifier = Modifier.semantics { heading() })
        if (hint != null) LlText(hint, role = TextRole.Small, tone = Tone.Muted)
    }
}

// ---------------- right / bottom panel ----------------

@Composable
private fun SidePanelContent(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    // Order = priority: what is going on, what needs a decision, then details of the selected drone.
    Situation(s)
    SectionHeader("Decisions (${s.decisions.size})")
    if (s.decisions.isEmpty()) {
        LlText("No decisions pending.", role = TextRole.Small, tone = Tone.Muted)
    }
    s.decisions.forEach { card ->
        DecisionCardView(card, s.nowMs, { onIntent(UiIntent.Resolve(card, it)) })
    }
    val drone = ui.selected?.let(s::drone)
    if (drone != null) SelectedDrone(s, drone, ui, onIntent)
}

/** "±111 m" for an estimate, the age for stale data. */
private fun doubtSuffix(
    d: DroneView,
    nowMs: Long,
): String {
    val p = d.position
    return if (p is Epistemic.Extrapolated) "±${p.uncertaintyM.roundToInt()} m" else p.ageMs(nowMs)?.let(::formatMmSs).orEmpty()
}

/** "all 4 drones ±111 m" when every drone shares the same suffix; otherwise "Kestrel ±36 m, Heron 00:12". */
private fun group(
    drones: List<DroneView>,
    total: Int,
    suffix: (DroneView) -> String,
): String {
    val suffixes = drones.map(suffix).distinct()
    return if (drones.size == total && total > 1 && suffixes.size == 1) {
        "all $total drones ${suffixes.single()}".trim()
    } else {
        drones.joinToString { "${it.callsign} ${suffix(it)}".trim() }
    }
}

/** Answers the three questions: what is current, what is stale, what do I do next. */
@Composable
private fun Situation(s: ConsoleSnapshot) {
    val byKind = s.drones.groupBy { it.position.kind }
    val current = byKind[EpistemicKind.Verified].orEmpty()
    val doubtful = byKind[EpistemicKind.Stale].orEmpty() + byKind[EpistemicKind.Extrapolated].orEmpty()
    val lost = byKind[EpistemicKind.Lost].orEmpty()
    Column(
        Modifier.fillMaxWidth().testTag("situation"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        SectionHeader("Situation")
        // Only lines that carry information: an empty category is noise, except "Next", which always answers "what now".
        if (current.isNotEmpty()) SituationLine(Glyph.Check, Tone.Ok, "Current", group(current, s.drones.size) { "" })
        if (doubtful.isNotEmpty()) {
            SituationLine(Glyph.Clock, Tone.Warn, "Stale / estimated", group(doubtful, s.drones.size) { d -> doubtSuffix(d, s.nowMs) })
        }
        if (lost.isNotEmpty()) SituationLine(Glyph.Lost, Tone.Danger, "Lost", group(lost, s.drones.size) { "" })
        SituationLine(Glyph.Send, Tone.Accent, "Next", s.decisions.firstOrNull()?.title ?: "No decisions pending")
    }
}

@Composable
private fun SituationLine(
    glyph: Glyph,
    tone: Tone,
    label: String,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.Top,
    ) {
        GlyphIcon(glyph, tone)
        LlText("$label:", role = TextRole.BodyStrong, tone = tone)
        // Takes the remaining width so long values wrap left-aligned under themselves.
        LlText(value, role = TextRole.Body, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SelectedDrone(
    s: ConsoleSnapshot,
    d: DroneView,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().testTag("selected-drone"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm)) {
            LlText("${d.id.number} ${d.callsign}", role = TextRole.Title, modifier = Modifier.semantics { heading() })
            EpistemicBadge(d.position, s.nowMs)
        }
        VideoPanel(d.video, s.map, s.nowMs)
        TelemetryValue("Position", d.position, s.nowMs, { "E ${it.x.roundToInt()} m · N ${it.y.roundToInt()} m" })
        // The four link telemetry values share one packet: when they agree, say "Stale · Last seen" once, not four times.
        val shared = listOf(d.headingDeg, d.altitudeM, d.batteryPct, d.mode).map { it.kind to it.lastSeenAtMs }.distinct().size == 1
        val perValue = !shared
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.lg)) {
            TelemetryValue("Heading", d.headingDeg, s.nowMs, { "${it.roundToInt()}°" }, Modifier.weight(1f), showStatusLine = perValue)
            TelemetryValue("Altitude", d.altitudeM, s.nowMs, { "${it.roundToInt()} m" }, Modifier.weight(1f), showStatusLine = perValue)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.lg)) {
            TelemetryValue("Battery", d.batteryPct, s.nowMs, { "${it.roundToInt()} %" }, Modifier.weight(1f), showStatusLine = perValue)
            TelemetryValue("Mode", d.mode, s.nowMs, { it.label }, Modifier.weight(1f), showStatusLine = perValue)
        }
        if (shared && d.batteryPct.kind != EpistemicKind.Verified) {
            val st = d.batteryPct.kind.style()
            LlText("${st.label} · ${lastSeenText(d.batteryPct, s.nowMs)} (all four values)", role = TextRole.Small, tone = st.tone)
        }
        SectionHeader("Commands")
        if (!s.link.up) {
            LlText("No link: commands queue and expire after 20 s.", role = TextRole.Small, tone = Tone.Warn)
        }
        CommandKind.operatorActions.forEach { kind ->
            val last = s.commands.lastOrNull { it.droneId == d.id && it.kind == kind }?.status
            if (ui.density == DensityMode.Glove) {
                SlideToCommit(kind.label.lowercase(), { onIntent(UiIntent.IssueNow(kind)) })
                if (last != null) CommandStatusLine(kind, last)
            } else {
                CommandButton(kind.label, last, { onIntent(UiIntent.Stage(kind)) })
            }
        }
        val staged = ui.staged
        if (staged != null && staged.droneId == d.id && ui.density == DensityMode.Desktop) {
            StagedConfirm(staged.kind, d.callsign, onIntent)
        }
        MissionPlan(s, d, ui, onIntent)
    }
}

/** Plan, review, send: edits stay local until sent; the upload then follows the normal command states. */
@Composable
private fun MissionPlan(
    s: ConsoleSnapshot,
    d: DroneView,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    SectionHeader("Mission plan")
    val draft = ui.routeDraft?.takeIf { it.droneId == d.id }
    val lastUpload = s.commands.lastOrNull { it.droneId == d.id && it.kind == CommandKind.UploadRoute }?.status
    if (lastUpload != null) CommandStatusLine(CommandKind.UploadRoute, lastUpload)
    if (draft == null) {
        LlText("${d.route.size} waypoints in the current route.", role = TextRole.Small, tone = Tone.Muted)
        LlButton("Edit route", { onIntent(UiIntent.PlanStart(d.id, d.route)) }, Modifier.fillMaxWidth().testTag("plan-edit"))
        return
    }
    val fence = s.map.geofence
    val outside = draft.outside(fence)
    val km = (draft.loopLengthM / 100).roundToInt() / 10.0
    LlText("${draft.waypoints.size} waypoints · $km km loop", role = TextRole.BodyStrong, modifier = Modifier.testTag("plan-summary"))
    if (outside.isNotEmpty()) {
        LlText(
            "Outside the geofence: waypoint ${outside.joinToString { "${it + 1}" }}. The drone would refuse this route.",
            role = TextRole.Small,
            tone = Tone.Danger,
            modifier = Modifier.testTag("plan-outside"),
        )
    }
    if (!draft.reviewing) {
        LlText("Tap the map to add a waypoint. Drag a waypoint to move it.", role = TextRole.Small, tone = Tone.Muted)
        val sel = draft.selected
        LlButton(
            if (sel != null) "Delete waypoint ${sel + 1}" else "Delete waypoint (select one)",
            { onIntent(UiIntent.PlanDeleteSelected) },
            Modifier.fillMaxWidth().testTag("plan-delete"),
            enabled = sel != null,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
            LlButton(
                "Review",
                { onIntent(UiIntent.PlanReview(true)) },
                emphasis = Emphasis.Primary,
                enabled = draft.waypoints.isNotEmpty(),
                modifier = Modifier.testTag("plan-review"),
            )
            LlButton("Cancel", { onIntent(UiIntent.PlanCancel) }, modifier = Modifier.testTag("plan-cancel"))
        }
        return
    }
    // Review: exactly what will be sent.
    Column(Modifier.fillMaxWidth().testTag("plan-review-list"), verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
        draft.waypoints.forEachIndexed { i, p ->
            LlText(
                "${i + 1}  E ${p.x.roundToInt()} m · N ${p.y.roundToInt()} m" + if (i in outside) "  outside geofence" else "",
                role = TextRole.Numeric,
                tone = if (i in outside) Tone.Danger else Tone.Text,
            )
        }
    }
    if (!s.link.up) LlText("No link: the route will queue and expire after 20 s.", role = TextRole.Small, tone = Tone.Warn)
    val canSend = draft.canSend(fence)
    if (ui.density == DensityMode.Glove) {
        SlideToCommit("send route", { onIntent(UiIntent.PlanSend(fence)) }, enabled = canSend)
    } else {
        LlButton(
            "Send route to ${d.callsign}",
            { onIntent(UiIntent.PlanSend(fence)) },
            Modifier.fillMaxWidth().testTag("plan-send"),
            emphasis = Emphasis.Primary,
            enabled = canSend,
        )
    }
    LlButton("Back to editing", { onIntent(UiIntent.PlanReview(false)) }, Modifier.fillMaxWidth().testTag("plan-back"))
}

@Composable
private fun CommandStatusLine(
    kind: CommandKind,
    status: CommandStatus,
) {
    val st = status.style()
    Row(
        Modifier.semantics(mergeDescendants = true) {}.testTag("command-status-${kind.label}"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(st.glyph, st.tone)
        LlText("${kind.label}: ${st.label}", role = TextRole.Small, tone = st.tone)
    }
}

@Composable
private fun StagedConfirm(
    kind: CommandKind,
    callsign: String,
    onIntent: (UiIntent) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .styledOutline(LinkLost.palette.accent, LinkLost.strokes.regular, LinkLost.radii.md, LineStyle.Dashed)
            .padding(LinkLost.density.padding)
            .testTag("staged-confirm"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
    ) {
        LlText("Confirm: ${kind.label} → $callsign", role = TextRole.BodyStrong)
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
            LlButton("Confirm (Shift+Enter)", {
                onIntent(UiIntent.ConfirmStaged)
            }, emphasis = Emphasis.Primary, modifier = Modifier.testTag("confirm-staged"))
            LlButton("Cancel (Esc)", { onIntent(UiIntent.Cancel) })
        }
    }
}
