package dev.linklost

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.FaultEvent
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.ThemeMode
import dev.linklost.ui.ConsoleScreen
import dev.linklost.ui.ConsoleUiState
import dev.linklost.ui.Motion
import dev.linklost.ui.MotionTracker
import dev.linklost.ui.RouteDraft
import dev.linklost.ui.ScenarioRun
import dev.linklost.ui.StagedCommand
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.util.IdentityHashMap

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
    /** Pixels per dp: 2 renders a high-density screen at twice the pixel size. */
    val scale: Float = 1f,
)

/** Runs the sim tick by tick so the map's velocity lines come from real successive reports, as in the app. */
private class TrackedSim {
    val inner = ConsoleSimulation()
    var tracker = MotionTracker()

    fun dispatch(action: ConsoleAction) = inner.dispatch(action)

    fun advanceBy(ms: Long) {
        repeat(((ms + ConsoleSimulation.TICK_MS - 1) / ConsoleSimulation.TICK_MS).toInt()) { tracker = tracker.update(inner.tick()) }
    }
}

/** Motion per rendered snapshot, looked up by identity at render time. */
private val motions = IdentityHashMap<ConsoleSnapshot, Map<DroneId, Motion>>()

private fun sim(setup: TrackedSim.() -> Unit): ConsoleSnapshot {
    val t = TrackedSim().apply(setup)
    return t.inner.snapshot.also { motions[it] = t.tracker.motion }
}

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

private val commandQueued =
    sim {
        advanceBy(5_000)
        dispatch(ConsoleAction.DropLink)
        advanceBy(1_000)
        dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
        dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.ReturnHome))
        advanceBy(6_000)
    }

private val scenarioRunning =
    sim {
        advanceBy(5_000)
        dispatch(ConsoleAction.DropLink)
        advanceBy(4_000)
    }

/** The battery decision for Plover is open from the start; closing it gives the calm state of the design. */
private fun TrackedSim.closeEveryDecision() =
    inner.snapshot.decisions.forEach { dispatch(ConsoleAction.ResolveDecision(it.id, DecisionChoice.Dismiss)) }

/** Heron (the relay) goes down and takes Swift and Plover with it, under jamming: one cause, three aircraft. */
private fun TrackedSim.loseThreeAircraft() {
    fun fault(
        kind: FaultKind,
        drone: Int,
        durationMs: Long? = null,
    ) = dispatch(ConsoleAction.InjectFault(FaultEvent(0, FaultTarget.Drone(DroneId(drone)), kind, durationMs)))

    advanceBy(20_000)
    closeEveryDecision()
    fault(FaultKind.RouteViaRelay, 3)
    fault(FaultKind.RouteViaRelay, 4)
    advanceBy(5_000)
    fault(FaultKind.LinkDown, 2, durationMs = 48_000)
    advanceBy(7_000)
    dispatch(ConsoleAction.SetGnssJammed(true))
    advanceBy(1_000)
    dispatch(ConsoleAction.IssueCommand(DroneId(4), CommandKind.ReturnHome)) // expires unsent: the design's "no answer" row
    advanceBy(24_000)
    dispatch(ConsoleAction.IssueCommand(DroneId(3), CommandKind.HoldPosition))
    advanceBy(6_000)
}

/** The frames of the approved design, one to one: same selection, same kind of situation, the sim's own numbers. */
private fun designFrames(): List<Shot> {
    val ui = ConsoleUiState(introDismissed = true, selected = DroneId(2))
    val current =
        sim {
            advanceBy(20_000)
            closeEveryDecision()
            advanceBy(1_000)
        }
    val lost = sim { loseThreeAircraft() }
    val restored =
        sim {
            loseThreeAircraft()
            dispatch(ConsoleAction.SetGnssJammed(false))
            dispatch(ConsoleAction.IssueCommand(DroneId(2), CommandKind.ReturnHome))
            advanceBy(12_000)
        }
    val armed = ui.copy(staged = StagedCommand(DroneId(2), CommandKind.ReturnHome))
    return listOf(
        Shot("design-1-current", current, ui),
        Shot("design-2-link-lost", lost, ui),
        Shot("design-3-armed", lost, armed),
        Shot("design-4-restored", restored, ui),
        Shot("design-2-link-lost-day", lost, ui.copy(theme = ThemeMode.Day)),
        Shot("design-2-link-lost-glove", lost, ui.copy(density = DensityMode.Glove)),
        Shot("design-3-armed-glove", lost, armed.copy(density = DensityMode.Glove)),
    )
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
        // The layout promise at a real window size: decision cards and the selected drone in view without scrolling.
        Shot("15-link-lost-selected-night", linkLost, night.copy(selected = DroneId(1))),
        Shot("16-link-lost-selected-day", linkLost, day.copy(selected = DroneId(1))),
        // The command dock mid-flight: Hold queued during an outage, counting down to its expiry.
        Shot("17-command-queued-night", commandQueued, night.copy(selected = DroneId(1))),
    )
}

/** Eight states x four variants (day, night, glove, narrow): taller frames so the side panel content is in view. */
private fun stateMatrix(): List<Shot> {
    val kestrel = DroneId(1)
    val videoStale =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(10_000)
        }
    val videoLost =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(25_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(25_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(16_000)
        }
    val grouped =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(25_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(8_000)
        }
    val reconnected =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(2_000)
            dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
            advanceBy(33_000)
        }
    val jammedLinkLost =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.SetGnssJammed(true))
            dispatch(ConsoleAction.DropLink)
            advanceBy(15_000)
        }
    val route = normal.drone(kestrel)!!.route
    val reviewOk = RouteDraft(kestrel, route, reviewing = true)
    val reviewBlocked = RouteDraft(kestrel, route + Vec2(3_950.0, 2_950.0), reviewing = true)
    val base = ConsoleUiState(introDismissed = true, selected = kestrel)
    val states =
        listOf(
            Triple("video-live", normal, base),
            Triple("video-stale", videoStale, base),
            Triple("video-lost", videoLost, base),
            Triple("route-review", normal, base.copy(routeDraft = reviewOk)),
            Triple("route-blocked", normal, base.copy(routeDraft = reviewBlocked)),
            Triple("grouped-cards", grouped, base),
            Triple("jammed-link-lost", jammedLinkLost, base),
            Triple("reconnect-card", reconnected, base),
        )
    return states.flatMap { (name, snap, ui) ->
        listOf(
            Shot("$name-day", snap, ui.copy(theme = ThemeMode.Day), heightPx = 1_500),
            Shot("$name-night", snap, ui.copy(theme = ThemeMode.Night), heightPx = 1_500),
            // Glove cards are tall: at 1 500 px the reconnect card was cut off below the frame.
            Shot("$name-glove", snap, ui.copy(theme = ThemeMode.Night, density = DensityMode.Glove), heightPx = 2_600),
            Shot("$name-narrow", snap, ui.copy(theme = ThemeMode.Day), widthPx = 420, heightPx = 2_000),
        )
    }
}

/**
 * The per-step design-review set: normal, link lost, GNSS jammed and reconnect, each in day, night, glove and narrow.
 * Frames are tall enough that the whole side panel (it scrolls in the app) is in view.
 */
private fun reviewSet(): List<Shot> {
    val kestrel = DroneId(1)
    val linkLostState =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(2_000)
            dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
            advanceBy(23_000)
            dispatch(ConsoleAction.DropLink) // keep the link down so the grouped card is on screen
            advanceBy(8_000)
        }
    val jammed =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.SetGnssJammed(true))
            advanceBy(30_000)
        }
    val reconnected =
        sim {
            advanceBy(5_000)
            dispatch(ConsoleAction.SetGnssJammed(true))
            dispatch(ConsoleAction.DropLink)
            advanceBy(2_000)
            dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
            advanceBy(33_000)
        }
    val base = ConsoleUiState(introDismissed = true, selected = kestrel)
    return listOf("normal" to normal, "link-lost" to linkLostState, "gnss-jammed" to jammed, "reconnect" to reconnected)
        .flatMap { (name, snap) ->
            listOf(
                Shot("$name-day", snap, base.copy(theme = ThemeMode.Day), heightPx = 2_200),
                Shot("$name-night", snap, base.copy(theme = ThemeMode.Night), heightPx = 2_200),
                Shot("$name-glove", snap, base.copy(theme = ThemeMode.Night, density = DensityMode.Glove), heightPx = 3_400),
                Shot("$name-narrow", snap, base.copy(theme = ThemeMode.Day), widthPx = 420, heightPx = 4_400),
            )
        }
}

/** The design states in Night, Day and Glove at 1x and 2x, for checking line and text sharpness. Not committed. */
private fun visualCheck(): List<Shot> {
    val states = setOf("design-1-current", "design-2-link-lost", "design-3-armed", "design-4-restored")
    val frames = designFrames().filter { it.name in states }
    val variants =
        listOf<Pair<String, (ConsoleUiState) -> ConsoleUiState>>(
            "night" to { it.copy(theme = ThemeMode.Night) },
            "day" to { it.copy(theme = ThemeMode.Day) },
            "glove" to { it.copy(theme = ThemeMode.Night, density = DensityMode.Glove) },
        )
    return listOf(1f, 2f).flatMap { scale ->
        frames.flatMap { f ->
            variants.map { (name, ui) ->
                Shot("${scale.toInt()}x/${f.name.removePrefix("design-")}-$name", f.snapshot, ui(f.ui), scale = scale)
            }
        }
    }
}

/** Two renders side by side at full width, so a review sheet stays readable. */
private fun pairSheet(
    a: Image,
    b: Image,
): Image {
    val surface = Surface.makeRasterN32Premul(a.width + b.width, maxOf(a.height, b.height))
    surface.canvas.drawImage(a, 0f, 0f)
    surface.canvas.drawImage(b, a.width.toFloat(), 0f)
    return surface.makeImageSnapshot()
}

private fun render(shot: Shot): Image =
    ImageComposeScene((shot.widthPx * shot.scale).toInt(), (shot.heightPx * shot.scale).toInt(), Density(shot.scale)) {
        LinkLostTheme(theme = shot.ui.theme, density = shot.ui.density) {
            ConsoleScreen(shot.snapshot, shot.ui, {}, motion = motions[shot.snapshot].orEmpty())
        }
    }.use { scene ->
        // A few frames so bundled fonts finish loading before capture.
        repeat(5) { frame -> scene.render(frame * 16_000_000L) }
        scene.render(100_000_000L)
    }

private fun Image.writePng(file: File) {
    val png = encodeToData(EncodedImageFormat.PNG) ?: error("encode failed: ${file.name}")
    file.writeBytes(png.bytes)
    println("wrote ${file.path}")
}

/** One review sheet per state: its four variants side by side, scaled down. */
private fun contactSheet(images: List<Image>): Image {
    val cellW = 720
    val cellH = 750
    val surface = Surface.makeRasterN32Premul(cellW * images.size, cellH)
    images.forEachIndexed { i, img ->
        val scale = minOf(cellW.toFloat() / img.width, cellH.toFloat() / img.height)
        surface.canvas.drawImageRect(img, Rect.makeXYWH(i * cellW.toFloat(), 0f, img.width * scale, img.height * scale))
    }
    return surface.makeImageSnapshot()
}

/** args: [docs/screenshots] [contact-sheet dir, not committed] [visual-check dir, not committed]. */
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "docs/screenshots" }).apply { mkdirs() }
    val sheets = File(args.getOrElse(1) { "build/screenshot-sheets" }).apply { mkdirs() }
    val check = File(args.getOrElse(2) { "build/visual-check" })
    for (shot in visualCheck()) render(shot).writePng(File(check, "${shot.name}.png").apply { parentFile.mkdirs() })
    for (shot in designFrames() + shots()) render(shot).writePng(File(out, "${shot.name}.png"))
    val states = File(out, "states").apply { mkdirs() }
    stateMatrix().chunked(4).forEach { variants ->
        val images = variants.map { shot -> render(shot).also { it.writePng(File(states, "${shot.name}.png")) } }
        contactSheet(images).writePng(File(sheets, "${variants.first().name.substringBeforeLast("-")}.png"))
    }
    val review = File(out, "review").apply { mkdirs() }
    reviewSet().chunked(4).forEach { variants ->
        val (day, night, glove, narrow) = variants.map { shot -> render(shot).also { it.writePng(File(review, "${shot.name}.png")) } }
        val state = variants.first().name.substringBeforeLast("-")
        pairSheet(day, night).writePng(File(sheets, "review-$state-day-night.png"))
        pairSheet(glove, narrow).writePng(File(sheets, "review-$state-glove-narrow.png"))
    }
}
