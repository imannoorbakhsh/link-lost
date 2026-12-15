package dev.linklost.ui

import dev.linklost.core.console.ConsoleAction

/**
 * A scripted 50-second walk through the failure modes. Pure: [advance] takes sim time and returns
 * the actions that are now due, so the timeline is deterministic and unit tested.
 * Each step replaces the single hint line the visitor sees.
 */
object GuidedScenario {
    data class Step(
        val atMs: Long,
        val actions: List<ConsoleAction>,
        val hint: String,
    )

    val steps: List<Step> =
        listOf(
            Step(0, listOf(ConsoleAction.ResetChaos), "The link drops in 3 seconds. Watch the drone badges."),
            Step(3_000, listOf(ConsoleAction.DropLink), "Link lost. Pick a drone and press Hold position: it will queue."),
            Step(10_000, listOf(ConsoleAction.SetGnssJammed(true)), "GNSS jammed too. Blue rings show where each drone could be."),
            Step(23_000, emptyList(), "A command queued for 20 s times out instead of firing late."),
            Step(34_000, emptyList(), "Link is back. Retry anything that timed out from Decisions."),
            Step(50_000, listOf(ConsoleAction.SetGnssJammed(false)), "Scenario done. Run it again, or open Chaos to try your own."),
        )

    val durationMs: Long get() = steps.last().atMs
}

/** One run of the guided scenario, started at sim time [startedAtMs]. */
data class ScenarioRun(
    val startedAtMs: Long,
    val nextStep: Int = 0,
) {
    val finished: Boolean get() = nextStep >= GuidedScenario.steps.size

    /** Hint of the most recent step that has fired, or null before the first one. */
    val hint: String? get() = GuidedScenario.steps.getOrNull(nextStep - 1)?.hint

    /** Fires every step due at [nowMs] (none twice) and returns the new run plus their actions. */
    fun advance(nowMs: Long): Pair<ScenarioRun, List<ConsoleAction>> {
        val elapsed = nowMs - startedAtMs
        val due = GuidedScenario.steps.drop(nextStep).takeWhile { it.atMs <= elapsed }
        return copy(nextStep = nextStep + due.size) to due.flatMap { it.actions }
    }
}
