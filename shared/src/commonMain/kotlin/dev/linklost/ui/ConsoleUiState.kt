package dev.linklost.ui

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.model.DroneId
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
)

data class StagedCommand(
    val droneId: DroneId,
    val kind: CommandKind,
)

sealed interface UiIntent {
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
}

fun KeyInput.toIntent(droneCount: Int): UiIntent? =
    when (this) {
        is KeyInput.Digit -> if (n in 1..droneCount) UiIntent.Select(DroneId(n)) else null
        KeyInput.Space -> UiIntent.Stage(CommandKind.HoldPosition)
        KeyInput.ShiftEnter -> UiIntent.ConfirmStaged
        KeyInput.Escape -> UiIntent.Cancel
    }

/** Result of a reduction: new UI state plus actions to send to the sim. */
data class Reduction(
    val state: ConsoleUiState,
    val actions: List<ConsoleAction> = emptyList(),
)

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
    }
