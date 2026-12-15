package dev.linklost

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.model.DroneId
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.ThemeMode
import dev.linklost.ui.ConsoleScreen
import dev.linklost.ui.ConsoleUiState
import dev.linklost.ui.ScenarioRun
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Renders the real console from deterministic sim states into PNGs (docs/screenshots).
 * Run: ./gradlew :desktopApp:screenshots
 */
private data class Shot(
    val name: String,
    val snapshot: ConsoleSnapshot,
    val ui: ConsoleUiState,
    val widthPx: Int = 1440,
    val heightPx: Int = 900,
)

private fun sim(setup: ConsoleSimulation.() -> Unit): ConsoleSnapshot = ConsoleSimulation().apply(setup).snapshot

private val normal = sim { advanceBy(20_000) }

private val linkLost =
    sim {
        advanceBy(20_000)
        dispatch(ConsoleAction.DropLink)
        advanceBy(25_000)
        dispatch(ConsoleAction.DropLink) // extend the outage so the link is still down when cards appear
        advanceBy(10_000)
    }

private val gnssJammed =
    sim {
        advanceBy(20_000)
        dispatch(ConsoleAction.SetGnssJammed(true))
        advanceBy(45_000)
    }

private val commandFailed =
    sim {
        advanceBy(5_000)
        dispatch(ConsoleAction.IssueCommand(DroneId(4), CommandKind.ResumeRoute))
        advanceBy(3_000)
    }

private val scenarioRunning =
    sim {
        advanceBy(5_000)
        dispatch(ConsoleAction.DropLink)
        advanceBy(4_000)
    }

private fun shots(): List<Shot> {
    // State shots hide the first-visit banner; 00 and 14 show the guidance itself.
    val night = ConsoleUiState(theme = ThemeMode.Night, introDismissed = true)
    val day = ConsoleUiState(theme = ThemeMode.Day, introDismissed = true)
    val plover = DroneId(4)
    return listOf(
        Shot("00-first-visit-night", sim { advanceBy(3_000) }, ConsoleUiState(theme = ThemeMode.Night)),
        Shot("01-normal-night", normal, night),
        Shot("02-normal-day", normal, day),
        Shot("03-link-lost-night", linkLost, night),
        Shot("04-link-lost-day", linkLost, day),
        Shot("05-gnss-jammed-night", gnssJammed, night),
        Shot("06-gnss-jammed-day", gnssJammed, day),
        Shot("07-command-failed-night", commandFailed, night.copy(selected = plover)),
        Shot("08-command-failed-day", commandFailed, day.copy(selected = plover)),
        Shot("09-glove-link-lost-night", linkLost, night.copy(density = DensityMode.Glove)),
        Shot("10-glove-normal-day", normal, day.copy(density = DensityMode.Glove)),
        Shot("11-narrow-link-lost-night", linkLost, night, widthPx = 420, heightPx = 900),
        Shot("12-narrow-glove-gnss-day", gnssJammed, day.copy(density = DensityMode.Glove), widthPx = 420, heightPx = 900),
        Shot("13-chaos-drawer-night", normal, night.copy(chaosOpen = true)),
        Shot("14-scenario-running-night", scenarioRunning, night.copy(scenario = ScenarioRun(startedAtMs = 2_000, nextStep = 2))),
    )
}

fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "docs/screenshots").apply { mkdirs() }
    for (shot in shots()) {
        ImageComposeScene(shot.widthPx, shot.heightPx, Density(1f)) {
            LinkLostTheme(theme = shot.ui.theme, density = shot.ui.density) {
                ConsoleScreen(shot.snapshot, shot.ui, {})
            }
        }.use { scene ->
            // A few frames so bundled fonts finish loading before capture.
            repeat(5) { frame -> scene.render(frame * 16_000_000L) }
            val png = scene.render(100_000_000L).encodeToData(EncodedImageFormat.PNG) ?: error("encode failed: ${shot.name}")
            File(out, "${shot.name}.png").writeBytes(png.bytes)
            println("wrote ${shot.name}.png")
        }
    }
}
