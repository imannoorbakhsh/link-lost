package dev.linklost.ui

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.BuiltInScenarios
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.DecisionChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuidedScenarioTest {
    private val steps = GuidedScenario.steps

    @Test
    fun timelineStartsCleanAndIsOrdered() {
        assertEquals(0L, steps.first().atMs)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResetChaos), steps.first().actions)
        assertTrue(steps.zipWithNext().all { (a, b) -> a.atMs < b.atMs })
    }

    @Test
    fun everyHintIsOneShortLine() {
        for (s in steps) {
            assertTrue(s.hint.length <= 70, "hint too long (${s.hint.length}): ${s.hint}")
            assertFalse(s.hint.contains('\n'))
        }
    }

    @Test
    fun hintsNameRealButtonsAndNeverOnlyAColour() {
        val buttons =
            CommandKind.operatorActions.map { it.shortLabel } +
                listOf(DecisionChoice.Dismiss.label, DecisionChoice.Retry("").label, "Restart", "Skip", "Run again")
        val colours = Regex("""\b(blue|teal|cyan|green|red|amber|yellow|orange)\b""", RegexOption.IGNORE_CASE)
        val hints =
            BuiltInScenarios.all
                .flatMap { ScenarioSteps(it).steps }
                .map { it.hint }
                .filter { it.isNotEmpty() }
        for (hint in hints) {
            for (named in Regex("""\bpress ([A-Z][\w ]*?)(?=[:,.]|$| on | to )""").findAll(hint)) {
                val label = named.groupValues[1]
                assertTrue(label in buttons, "'$hint' names a button '$label'; the buttons are $buttons")
            }
            assertFalse(colours.containsMatchIn(hint), "'$hint' points at something by colour alone")
        }
    }

    @Test
    fun stepsFireOnceAtTheirExactBoundary() {
        val (started, first) = ScenarioRun(startedAtMs = 1_000).advance(1_000)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResetChaos), first)
        assertTrue(started.advance(1_000 + 2_900).second.isEmpty(), "nothing before 3 s")
        val (dropped, atThree) = started.advance(1_000 + 3_000)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.DropLink), atThree)
        assertTrue(dropped.advance(1_000 + 3_000).second.isEmpty(), "a step never fires twice")
    }

    @Test
    fun aLateTickFiresEveryMissedStepInOrder() {
        val (run, actions) = ScenarioRun(0).advance(GuidedScenario.durationMs)
        assertEquals(steps.flatMap { it.actions }, actions)
        assertTrue(run.finished)
        assertEquals(steps.last().hint, run.hint)
    }

    @Test
    fun runDismissesIntroAndResetsChaos() {
        val r = ConsoleUiState().reduce(UiIntent.RunScenario(5_000))
        assertTrue(r.state.introDismissed)
        assertEquals(5_000L, r.state.scenario?.startedAtMs)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResetChaos), r.actions)
    }

    @Test
    fun skipStopsTheScenarioAndClearsChaos() {
        val running =
            ConsoleUiState()
                .reduce(UiIntent.RunScenario(0))
                .state
                .reduce(UiIntent.ScenarioTick(3_000))
                .state
        val skipped = running.reduce(UiIntent.SkipScenario)
        assertNull(skipped.state.scenario)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResetChaos), skipped.actions)
        assertTrue(
            skipped.state
                .reduce(UiIntent.ScenarioTick(10_000))
                .actions
                .isEmpty(),
            "no steps after skip",
        )
        assertTrue(ConsoleUiState().reduce(UiIntent.SkipScenario).actions.isEmpty(), "skip without a scenario is a no-op")
    }

    @Test
    fun restartBeginsTheTimelineAgain() {
        val midway =
            ConsoleUiState()
                .reduce(UiIntent.RunScenario(0))
                .state
                .reduce(UiIntent.ScenarioTick(12_000))
                .state
        val restarted = midway.reduce(UiIntent.RunScenario(20_000))
        assertEquals(20_000L, restarted.state.scenario?.startedAtMs)
        assertEquals(1, restarted.state.scenario?.nextStep)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResetChaos), restarted.actions)
    }

    @Test
    fun finishedScenarioTicksAreNoOpsAndCloseHidesIt() {
        val done =
            ConsoleUiState()
                .reduce(UiIntent.RunScenario(0))
                .state
                .reduce(UiIntent.ScenarioTick(60_000))
                .state
        assertTrue(done.scenario!!.finished)
        assertEquals(done, done.reduce(UiIntent.ScenarioTick(90_000)).state)
        assertNull(done.reduce(UiIntent.DismissBanner).state.scenario)
    }

    @Test
    fun drivesTheRealSimulationOnSchedule() {
        val sim = ConsoleSimulation()
        var ui = ConsoleUiState()

        fun send(i: UiIntent) {
            val r = ui.reduce(i)
            ui = r.state
            r.actions.forEach(sim::dispatch)
        }

        fun runTo(ms: Long) {
            while (sim.snapshot.nowMs < ms) {
                sim.tick()
                send(UiIntent.ScenarioTick(sim.snapshot.nowMs))
            }
        }
        sim.advanceBy(2_000)
        val t0 = sim.snapshot.nowMs
        send(UiIntent.RunScenario(t0))
        runTo(t0 + 2_900)
        assertTrue(sim.snapshot.link.up, "link still up before 3 s")
        runTo(t0 + 3_100)
        assertFalse(sim.snapshot.link.up, "link dropped at 3 s")
        runTo(t0 + 10_100)
        assertTrue(sim.snapshot.gnss.jammed, "GNSS jammed at 10 s")
        runTo(t0 + 34_000)
        assertTrue(sim.snapshot.link.up, "link back after the 30 s drop")
        runTo(t0 + 50_100)
        assertFalse(sim.snapshot.gnss.jammed, "jam cleared at the end")
        assertTrue(ui.scenario!!.finished)
    }
}
