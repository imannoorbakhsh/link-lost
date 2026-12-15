package dev.linklost

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.model.DroneId
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.ThemeMode
import dev.linklost.ui.ConsoleScreen
import dev.linklost.ui.ConsoleUiState
import dev.linklost.ui.MissionMapView
import dev.linklost.ui.VideoPanel

/**
 * Measures what one 10 Hz tick costs to recompose, lay out and draw, offscreen on the JVM (Skia).
 * Run: ./gradlew :desktopApp:redrawBench. Numbers are for this machine only; compare variants, not absolutes.
 */
private const val WARMUP_TICKS = 60
private const val MEASURED_TICKS = 300

private class Stats(
    val name: String,
    samples: List<Long>,
) {
    private val ms = samples.map { it / 1e6 }.sorted()
    val avg = ms.average()
    val p95 = ms[(ms.size * 0.95).toInt().coerceAtMost(ms.size - 1)]
    val max = ms.last()

    override fun toString() =
        "%-26s avg %6.2f ms   p95 %6.2f ms   max %6.2f ms   (%.1f %% of a 100 ms tick at avg)".format(name, avg, p95, max, avg)
}

private fun measure(
    name: String,
    width: Int,
    height: Int,
    content: @Composable (ConsoleSnapshot) -> Unit,
): Stats {
    val sim = ConsoleSimulation()
    sim.advanceBy(5_000)
    sim.dispatch(ConsoleAction.SetGnssJammed(true)) // rings + extrapolated labels: the busier map
    var snap by mutableStateOf(sim.snapshot)
    val samples = mutableListOf<Long>()
    ImageComposeScene(width, height, Density(1f)) {
        LinkLostTheme(theme = ThemeMode.Night) { content(snap) }
    }.use { scene ->
        var frameNanos = 0L
        repeat(WARMUP_TICKS + MEASURED_TICKS) { i ->
            snap = sim.tick()
            Snapshot.sendApplyNotifications()
            frameNanos += 100_000_000L
            val t0 = System.nanoTime()
            scene.render(frameNanos)
            val dt = System.nanoTime() - t0
            if (i >= WARMUP_TICKS) samples += dt
        }
    }
    return Stats(name, samples)
}

private fun simTickCost(): Stats {
    val sim = ConsoleSimulation()
    repeat(WARMUP_TICKS) { sim.tick() }
    val samples =
        List(MEASURED_TICKS) {
            val t0 = System.nanoTime()
            sim.tick()
            System.nanoTime() - t0
        }
    return Stats("sim tick (no UI)", samples)
}

fun main() {
    val ui = ConsoleUiState(introDismissed = true, selected = DroneId(1))
    val results =
        listOf(
            simTickCost(),
            measure("full console 1440x900", 1_440, 900) { s -> ConsoleScreen(s, ui, {}) },
            measure("map only 900x840", 900, 840) { s -> MissionMapView(s, DroneId(1), {}) },
            measure("video panel only 300x169", 300, 169) { s -> VideoPanel(s.drone(DroneId(1))!!.video, s.map, s.nowMs) },
        )
    println("Redraw cost per 10 Hz tick (offscreen JVM/Skia, $MEASURED_TICKS ticks after $WARMUP_TICKS warm-up):")
    results.forEach { println("  $it") }
}
