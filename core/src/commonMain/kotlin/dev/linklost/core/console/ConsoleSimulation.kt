package dev.linklost.core.console

import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.core.epistemic.PositionReport
import dev.linklost.core.sim.Scenario
import dev.linklost.core.sim.SimEngine
import dev.linklost.core.sim.World
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * The only public door into the sim. Wraps the pure [SimEngine] with a pending-action queue.
 * Same seed + same actions on the same ticks = identical snapshots.
 * Not thread-safe: drive it from one thread (the UI's main dispatcher).
 */
class ConsoleSimulation(
    seed: Long = DEFAULT_SEED,
) {
    private var world: World = Scenario.initialWorld(seed)
    private val pending = mutableListOf<ConsoleAction>()

    var snapshot: ConsoleSnapshot = project(world)
        private set

    /** Ground truth, visible to same-module tests only. */
    internal val currentWorld: World get() = world

    /** Queues [action]; it takes effect at the start of the next tick. */
    fun dispatch(action: ConsoleAction) {
        pending += action
    }

    fun tick(): ConsoleSnapshot {
        world = SimEngine.step(world, pending.toList())
        pending.clear()
        snapshot = project(world)
        return snapshot
    }

    /** Advances whole ticks until at least [ms] of sim time has passed. */
    fun advanceBy(ms: Long): ConsoleSnapshot {
        repeat(((ms + TICK_MS - 1) / TICK_MS).toInt()) { tick() }
        return snapshot
    }

    companion object {
        const val DEFAULT_SEED = 7L
        const val TICK_MS = World.TICK_MS
        private const val COMMAND_HISTORY = 40
    }

    private fun project(w: World): ConsoleSnapshot =
        ConsoleSnapshot(
            nowMs = w.nowMs,
            link = LinkStatus(up = w.linkUp, downSinceMs = w.linkDownSinceMs, restoresAtMs = w.linkRestoresAtMs),
            gnss = GnssStatus(jammed = w.gnssJammed, jammedSinceMs = w.gnssJammedSinceMs),
            latencyMs = w.latencyMs,
            drones =
                w.drones.map { d ->
                    val p = w.ground.telemetry[d.id]
                    val at = p?.measuredAtMs
                    DroneView(
                        id = d.id,
                        callsign = d.callsign,
                        position =
                            EpistemicPolicy.position(
                                p?.let { PositionReport(it.position, it.velocity, it.measuredAtMs, it.gnssFix, it.lastGnssFixAtMs) },
                                w.nowMs,
                            ),
                        headingDeg = EpistemicPolicy.classify(p?.headingDeg, at, w.nowMs),
                        altitudeM = EpistemicPolicy.classify(p?.altitudeM, at, w.nowMs),
                        // Each reading keeps its own time: a stuck battery sensor goes stale while the link is fine.
                        batteryPct = EpistemicPolicy.classify(p?.batteryPct, p?.batteryMeasuredAtMs, w.nowMs),
                        mode = EpistemicPolicy.classify(p?.mode, at, w.nowMs),
                        gnssFix = EpistemicPolicy.classify(p?.gnssFix, at, w.nowMs),
                        route = w.ground.routes[d.id].orEmpty(),
                        nextWaypoint = EpistemicPolicy.classify(p?.waypointIndex, at, w.nowMs),
                        video = EpistemicPolicy.classify(p?.videoFrame, p?.videoFrame?.capturedAtMs, w.nowMs),
                        lastReceivedAtMs = w.ground.receivedAtMs[d.id],
                        link =
                            DroneLinkView(
                                uplinkUp = w.uplinkUp(d.id),
                                downlinkUp = w.downlinkUp(d.id),
                                viaRelay = w.link(d.id).viaRelay && w.relayId != d.id,
                                isRelay = w.relayId == d.id,
                                lossRate = w.link(d.id).lossRate,
                                latencyMs = w.latencyMs(d.id),
                            ),
                    )
                },
            commands = w.ground.commands.takeLast(COMMAND_HISTORY),
            decisions = w.ground.cards.sortedWith(compareBy({ it.severity.ordinal }, { it.createdAtMs })),
            map = w.map,
        )
}

/** Injectable pacing for the sim loop. Tests pass a virtual-time or manual clock. */
fun interface TickClock {
    suspend fun awaitNextTick()
}

/**
 * Paces ticks against absolute deadlines (start + n x interval), so the time a tick takes to compute
 * does not accumulate as drift. The old delay(interval)-after-each-tick ran sim time slow by the
 * per-tick work (about 5 % in the browser). If the loop falls more than [MAX_BEHIND] ticks behind
 * (a background tab, a debugger), it resets instead of replaying a burst of catch-up ticks.
 */
class DelayTickClock(
    private val intervalMs: Long = ConsoleSimulation.TICK_MS,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : TickClock {
    private var next: ComparableTimeMark? = null

    override suspend fun awaitNextTick() {
        val interval = intervalMs.milliseconds
        val now = timeSource.markNow()
        val deadline = (next ?: now) + interval
        next = if (now - deadline > interval * MAX_BEHIND) now else deadline
        val wait = deadline - now
        if (wait.isPositive()) delay(wait)
    }

    private companion object {
        const val MAX_BEHIND = 5
    }
}

/** Runs a [ConsoleSimulation] at 10 Hz and publishes immutable snapshots. */
class ConsoleController(
    private val simulation: ConsoleSimulation = ConsoleSimulation(),
    private val clock: TickClock = DelayTickClock(),
) {
    private val mutableState = MutableStateFlow(simulation.snapshot)
    val state: StateFlow<ConsoleSnapshot> = mutableState.asStateFlow()

    fun dispatch(action: ConsoleAction) = simulation.dispatch(action)

    /** Advances exactly one tick and publishes the result. Used by [run] and by tests. */
    fun step(): ConsoleSnapshot {
        val next = simulation.tick()
        mutableState.value = next
        return next
    }

    private val mutableFailure = MutableStateFlow<String?>(null)

    /** Why the loop stopped, if it failed. The UI shows it instead of the app crashing. */
    val failure: StateFlow<String?> = mutableFailure.asStateFlow()

    /**
     * Ticks until cancelled. A failure inside a tick stops the loop and is published on [failure];
     * cancellation is always rethrown so structured concurrency keeps working.
     */
    suspend fun run() {
        while (true) {
            try {
                clock.awaitNextTick()
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableFailure.value = e.message ?: e::class.simpleName ?: "unknown error"
                return
            }
        }
    }
}
