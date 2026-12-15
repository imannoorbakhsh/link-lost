package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.TickClock
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.core.sim.World
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RobustnessTest {
    @Test
    fun commandsForUnknownDronesAreIgnoredNotCrashing() {
        val sim = ConsoleSimulation()
        sim.advanceBy(1_000)
        sim.dispatch(ConsoleAction.IssueCommand(DroneId(99), CommandKind.HoldPosition))
        sim.dispatch(ConsoleAction.UploadRoute(DroneId(99), listOf(Vec2(1_000.0, 1_000.0))))
        val after = sim.advanceBy(2_000)
        assertTrue(after.commands.isEmpty())
    }

    @Test
    fun aFailingLoopStopsAndReportsInsteadOfCrashing() =
        runTest {
            val controller = ConsoleController(ConsoleSimulation(), TickClock { error("clock broke") })
            controller.run() // returns instead of throwing
            assertEquals("clock broke", controller.failure.value)
        }

    @Test
    fun commandHistoryIsBounded() {
        val sim = ConsoleSimulation()
        repeat(World.COMMAND_HISTORY + 40) {
            sim.dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
            sim.advanceBy(500)
        }
        val kept = sim.currentWorld.ground.commands
        assertTrue(kept.size <= World.COMMAND_HISTORY + 5, "kept ${kept.size}")
        assertEquals("C${World.COMMAND_HISTORY + 40}", kept.last().id, "newest kept")
    }

    @Test
    fun pruningKeepsCommandsThatOpenCardsReferTo() {
        val sim = ConsoleSimulation()
        sim.advanceBy(1_000)
        sim.dispatch(ConsoleAction.IssueCommand(DroneId(4), CommandKind.ResumeRoute)) // refused: battery reserve
        sim.advanceBy(2_000)
        repeat(World.COMMAND_HISTORY + 10) {
            sim.dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
            sim.advanceBy(500)
        }
        assertTrue(
            sim.currentWorld.ground.commands
                .any { it.id == "C1" },
            "the failed command behind an open Retry card is kept",
        )
        assertTrue(sim.snapshot.decisions.any { it.id == "cmd-C1" })
    }
}
