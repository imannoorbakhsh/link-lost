package dev.linklost.ui

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.ThemeMode

/** UI-only state. Sim state lives in ConsoleSnapshot; this holds what the operator is doing. */
data class ConsoleUiState(
    val selected: DroneId? = DroneId(1),
    /** Desktop flow: a command waits here until Shift+Enter or Confirm. */
    val staged: StagedCommand? = null,
    val theme: ThemeMode = ThemeMode.Night,
    val density: DensityMode = DensityMode.Desktop,
    val chaosOpen: Boolean = false,
    /** First-visit banner explaining the console; hidden once dismissed or a scenario starts. */
    val introDismissed: Boolean = false,
    /** Active (or just finished) guided scenario; null when none is shown. */
    val scenario: ScenarioRun? = null,
    /** Mission planning: a route being edited or reviewed; null when not planning. */
    val routeDraft: RouteDraft? = null,
)

data class StagedCommand(
    val droneId: DroneId,
    val kind: CommandKind,
)

sealed interface UiIntent {
    /** Starts (or restarts) the guided scenario at sim time [nowMs]. */
    data class RunScenario(
        val nowMs: Long,
    ) : UiIntent

    /** Sim time moved; fires any scenario steps now due. */
    data class ScenarioTick(
        val nowMs: Long,
    ) : UiIntent

    /** Stops the scenario and clears every chaos effect it caused. */
    data object SkipScenario : UiIntent

    /** Hides the intro banner, or a finished scenario's banner. */
    data object DismissBanner : UiIntent

    /** Starts editing [route] for [droneId] (a copy; nothing is sent yet). */
    data class PlanStart(
        val droneId: DroneId,
        val route: List<Vec2>,
    ) : UiIntent

    data class PlanAdd(
        val point: Vec2,
    ) : UiIntent

    data class PlanMove(
        val index: Int,
        val point: Vec2,
    ) : UiIntent

    data class PlanSelect(
        val index: Int?,
    ) : UiIntent

    data object PlanDeleteSelected : UiIntent

    data class PlanReview(
        val reviewing: Boolean,
    ) : UiIntent

    /** Sends the reviewed draft as an UploadRoute command, if every waypoint is inside [geofence]. */
    data class PlanSend(
        val geofence: List<Vec2>,
    ) : UiIntent

    data object PlanCancel : UiIntent

    data class Select(
        val id: DroneId,
    ) : UiIntent

    data class Stage(
        val kind: CommandKind,
    ) : UiIntent

    data object ConfirmStaged : UiIntent

    data object Cancel : UiIntent

    /** Glove flow: the slide gesture *is* the confirmation. */
    data class IssueNow(
        val kind: CommandKind,
    ) : UiIntent

    data class Resolve(
        val card: DecisionCard,
        val choice: DecisionChoice,
    ) : UiIntent

    data object ToggleTheme : UiIntent

    data object ToggleDensity : UiIntent

    data object ToggleChaos : UiIntent

    data class Chaos(
        val action: ConsoleAction,
    ) : UiIntent
}

/** Keyboard vocabulary, decoupled from Compose key events so the mapping is unit tested. */
sealed interface KeyInput {
    data class Digit(
        val n: Int,
    ) : KeyInput

    data object Space : KeyInput

    data object ShiftEnter : KeyInput

    data object Escape : KeyInput

    data object Delete : KeyInput
}

fun KeyInput.toIntent(droneCount: Int): UiIntent? =
    when (this) {
        is KeyInput.Digit -> if (n in 1..droneCount) UiIntent.Select(DroneId(n)) else null
        KeyInput.Space -> UiIntent.Stage(CommandKind.HoldPosition)
        KeyInput.ShiftEnter -> UiIntent.ConfirmStaged
        KeyInput.Escape -> UiIntent.Cancel
        KeyInput.Delete -> UiIntent.PlanDeleteSelected
    }

/** Result of a reduction: new UI state plus actions to send to the sim. */
data class Reduction(
    val state: ConsoleUiState,
    val actions: List<ConsoleAction> = emptyList(),
)

/** Edits are only possible while editing (not while reviewing). */
private fun ConsoleUiState.editDraft(edit: (RouteDraft) -> RouteDraft): Reduction =
    Reduction(routeDraft?.takeUnless { it.reviewing }?.let { copy(routeDraft = edit(it)) } ?: this)

fun ConsoleUiState.reduce(intent: UiIntent): Reduction =
    when (intent) {
        is UiIntent.Select -> Reduction(copy(selected = intent.id, staged = staged?.takeIf { it.droneId == intent.id }))
        is UiIntent.Stage -> Reduction(selected?.let { copy(staged = StagedCommand(it, intent.kind)) } ?: this)
        UiIntent.ConfirmStaged ->
            staged?.let { Reduction(copy(staged = null), listOf(ConsoleAction.IssueCommand(it.droneId, it.kind))) }
                ?: Reduction(this)
        UiIntent.Cancel ->
            when {
                staged != null -> Reduction(copy(staged = null))
                chaosOpen -> Reduction(copy(chaosOpen = false))
                else -> Reduction(this)
            }
        is UiIntent.IssueNow ->
            selected?.let { Reduction(copy(staged = null), listOf(ConsoleAction.IssueCommand(it, intent.kind))) }
                ?: Reduction(this)
        is UiIntent.Resolve ->
            Reduction(copy(selected = intent.card.droneId), listOf(ConsoleAction.ResolveDecision(intent.card.id, intent.choice)))
        UiIntent.ToggleTheme -> Reduction(copy(theme = if (theme == ThemeMode.Day) ThemeMode.Night else ThemeMode.Day))
        UiIntent.ToggleDensity ->
            Reduction(copy(density = if (density == DensityMode.Glove) DensityMode.Desktop else DensityMode.Glove, staged = null))
        UiIntent.ToggleChaos -> Reduction(copy(chaosOpen = !chaosOpen))
        is UiIntent.Chaos -> Reduction(this, listOf(intent.action))
        is UiIntent.RunScenario -> {
            val (run, actions) = ScenarioRun(intent.nowMs).advance(intent.nowMs)
            Reduction(copy(scenario = run, introDismissed = true, staged = null), actions)
        }
        is UiIntent.ScenarioTick -> {
            val run = scenario?.takeUnless { it.finished } ?: return Reduction(this)
            val (next, actions) = run.advance(intent.nowMs)
            if (next == run) Reduction(this) else Reduction(copy(scenario = next), actions)
        }
        UiIntent.SkipScenario ->
            if (scenario == null) Reduction(this) else Reduction(copy(scenario = null), listOf(ConsoleAction.ResetChaos))
        UiIntent.DismissBanner -> Reduction(copy(introDismissed = true, scenario = scenario?.takeUnless { it.finished }))
        is UiIntent.PlanStart ->
            Reduction(
                copy(routeDraft = RouteDraft(intent.droneId, intent.route), selected = intent.droneId, staged = null),
            )
        is UiIntent.PlanAdd -> editDraft { it.add(intent.point) }
        is UiIntent.PlanMove -> editDraft { it.move(intent.index, intent.point) }
        is UiIntent.PlanSelect -> editDraft { it.select(intent.index) }
        UiIntent.PlanDeleteSelected -> editDraft { it.deleteSelected() }
        is UiIntent.PlanReview -> Reduction(copy(routeDraft = routeDraft?.copy(reviewing = intent.reviewing, selected = null)))
        is UiIntent.PlanSend -> {
            val d = routeDraft?.takeIf { it.reviewing && it.canSend(intent.geofence) } ?: return Reduction(this)
            Reduction(copy(routeDraft = null), listOf(ConsoleAction.UploadRoute(d.droneId, d.waypoints)))
        }
        UiIntent.PlanCancel -> Reduction(copy(routeDraft = null))
    }
