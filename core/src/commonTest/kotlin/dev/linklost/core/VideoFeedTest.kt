package dev.linklost.core

import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VideoFeedTest {
    private val kestrel = DroneId(1)

    private fun ConsoleSimulation.runUntil(ms: Long): ConsoleSnapshot {
        while (snapshot.nowMs < ms) tick()
        return snapshot
    }

    @Test
    fun liveThenFrozenFrameWithItsAgeThenLost() {
        val sim = ConsoleSimulation()
        val live = sim.runUntil(3_000).drone(kestrel)!!.video
        assertEquals(EpistemicKind.Verified, live.kind)

        sim.dispatch(ConsoleAction.DropLink)
        val lastFrame =
            sim
                .tick()
                .drone(kestrel)!!
                .video.lastSeenAtMs!!
        sim.runUntil(25_000)
        sim.dispatch(ConsoleAction.DropLink) // keep the link down past 60 s
        val stale = sim.runUntil(lastFrame + 30_000).drone(kestrel)!!.video
        val still = assertIs<Epistemic.Stale<*>>(stale)
        assertEquals(lastFrame, still.lastSeenAtMs, "the still frame is the last one received, not a new one")

        sim.runUntil(50_000)
        sim.dispatch(ConsoleAction.DropLink)
        assertEquals(
            EpistemicKind.Lost,
            sim
                .runUntil(lastFrame + 60_000)
                .drone(kestrel)!!
                .video.kind,
        )
    }

    @Test
    fun gnssJamDoesNotStopTheFeed() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.SetGnssJammed(true))
        assertEquals(
            EpistemicKind.Verified,
            sim
                .runUntil(20_000)
                .drone(kestrel)!!
                .video.kind,
        )
    }
}
