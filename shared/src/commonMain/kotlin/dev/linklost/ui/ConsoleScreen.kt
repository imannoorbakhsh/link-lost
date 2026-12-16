package dev.linklost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.core.model.DroneId
import dev.linklost.designsystem.Glyph
import dev.linklost.designsystem.GlyphIcon
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.TrustKey
import dev.linklost.designsystem.bottomHairline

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
        val r = ui.reduce(intent, controller.state.value.commands) // latest commands, so a duplicate never reaches the sim
        ui = r.state
        r.actions.forEach(controller::dispatch)
    }

    // Drives the guided scenario from sim time with one long-lived collector (not a coroutine per tick).
    LaunchedEffect(controller) {
        controller.state.collect { s -> if (ui.scenario?.finished == false) send(UiIntent.ScenarioTick(s.nowMs)) }
    }
    // Velocity from successive reported positions (the console never sees the sim's own velocity).
    var motion by remember { mutableStateOf(MotionTracker()) }
    LaunchedEffect(controller) { controller.state.collect { s -> motion = motion.update(s) } }
    val failure by controller.failure.collectAsState()

    LinkLostTheme(theme = ui.theme, density = ui.density) {
        ConsoleScreen(
            snapshot = snapshot,
            ui = ui,
            onIntent = ::send,
            simulationError = failure,
            motion = motion.motion,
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

/**
 * Stateless console. Everything it shows comes from [snapshot] and [ui]. Docked rails: what we know on the left, what to do on
 * the right, the map between them. Nothing floats over the map except its own controls, so nothing can hide a drone.
 */
@Composable
fun ConsoleScreen(
    snapshot: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    modifier: Modifier = Modifier,
    simulationError: String? = null,
    motion: Map<DroneId, Motion> = emptyMap(),
) {
    val palette = LinkLost.palette
    val selectedMotion = ui.selected?.let(motion::get)
    val armed = ui.staged != null && ui.staged.droneId == ui.selected
    BoxWithConstraints(modifier.fillMaxSize().background(palette.bg).testTag("console-root")) {
        val narrow = maxWidth < LinkLost.layout.narrowBreakpoint
        Column(Modifier.fillMaxSize()) {
            StatusStrip(snapshot, ui, onIntent)
            if (simulationError != null) SimulationError(simulationError)
            GuideBanner(snapshot, ui, onIntent)
            if (ui.chaosOpen) ChaosDrawer(snapshot, onIntent)

            @Composable
            fun Map(modifier: Modifier) =
                MissionMapView(
                    snapshot,
                    ui.selected,
                    { onIntent(UiIntent.Select(it)) },
                    modifier,
                    draft = ui.activeDraft,
                    onPlan = onIntent,
                    motion = motion,
                    plannedReturn =
                        ui.staged?.takeIf { armed && it.kind == CommandKind.ReturnHome }?.let { staged ->
                            snapshot.drone(staged.droneId)?.let { returnPlan(it, snapshot.map, motion[it.id]) }
                        },
                )
            // Arming swaps the content, so it also gets its own scroll position: a review always opens at its top.
            val scroll = key(armed) { rememberScrollState() }
            if (narrow) {
                Map(Modifier.fillMaxWidth().weight(0.5f))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(0.5f)
                        .background(palette.surface)
                        .verticalScroll(scroll)
                        .testTag("bottom-panel"),
                ) {
                    ActContent(snapshot, ui, onIntent, selectedMotion)
                    if (!armed) {
                        Fleet(snapshot, ui, onIntent)
                        ui.selected?.let(snapshot::drone)?.let { SelectedCamera(snapshot, it) }
                        TrustKey(EpistemicPolicy.VERIFIED_MAX_AGE_MS, EpistemicPolicy.LOST_AFTER_MS)
                    }
                }
                // Pinned below the scrolling panel: commands and their delivery status are always in view.
                if (!armed) CommandDock(snapshot, ui, onIntent, stacked = true)
            } else {
                Row(Modifier.fillMaxSize()) {
                    KnowRail(snapshot, ui, onIntent, Modifier.width(LinkLost.layout.railKnow).fillMaxHeight())
                    Map(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier
                            .width(LinkLost.layout.railAct)
                            .fillMaxHeight()
                            .background(palette.surface)
                            .testTag("side-panel"),
                    ) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                            ActContent(snapshot, ui, onIntent, selectedMotion)
                        }
                        if (!armed) CommandDock(snapshot, ui, onIntent)
                    }
                }
            }
        }
    }
}

@Composable
private fun SimulationError(message: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(LinkLost.palette.lostTint)
            .bottomHairline(LinkLost.palette.lost)
            .padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.sm)
            .testTag("simulation-error"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.Warning, Tone.Danger)
        LlText("Simulation stopped: $message. Data below is frozen; restart the app.", role = TextRole.BodyStrong)
    }
}
