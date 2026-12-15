package dev.linklost.ui

import dev.linklost.core.console.BuiltInScenarios
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ScenarioScript

/**
 * A scripted scenario as UI steps. The timeline is data ([BuiltInScenarios], validated JSON); events at the same time
 * form one step, whose hint is the last one given. Pure: [ScenarioRun.advance] takes sim time and returns the actions
 * now due, so a run is deterministic and unit tested.
 */
data class ScenarioSteps(
    val script: ScenarioScript,
) {
    data class Step(
        val atMs: Long,
        val actions: List<ConsoleAction>,
        val hint: String,
    )

    val steps: List<Step> =
        script.events.groupBy { it.atMs }.map { (at, events) ->
            Step(at, events.flatMap { it.toActions() }, events.mapNotNull { it.hint }.lastOrNull().orEmpty())
        }

    val durationMs: Long get() = steps.last().atMs
}

/** The 50-second walk through the failure modes, built from [BuiltInScenarios.guided]. */
val GuidedScenario: ScenarioSteps = ScenarioSteps(BuiltInScenarios.guided)

/** One run of a scenario (the guided one unless told otherwise), started at sim time [startedAtMs]. */
data class ScenarioRun(
    val startedAtMs: Long,
    val nextStep: Int = 0,
    val scenario: ScenarioSteps = GuidedScenario,
) {
    val finished: Boolean get() = nextStep >= scenario.steps.size

    /** Hint of the most recent step that has fired (and had one), or null before the first one. */
    val hint: String? get() =
        scenario.steps
            .take(nextStep)
            .lastOrNull { it.hint.isNotEmpty() }
            ?.hint

    /** Fires every step due at [nowMs] (none twice) and returns the new run plus their actions. */
    fun advance(nowMs: Long): Pair<ScenarioRun, List<ConsoleAction>> {
        val elapsed = nowMs - startedAtMs
        val due = scenario.steps.drop(nextStep).takeWhile { it.atMs <= elapsed }
        return copy(nextStep = nextStep + due.size) to due.flatMap { it.actions }
    }
}
