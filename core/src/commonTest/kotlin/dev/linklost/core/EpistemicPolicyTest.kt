package dev.linklost.core

import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.core.epistemic.PositionReport
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EpistemicPolicyTest {
    private val t0 = 10_000L

    @Test
    fun classifyBoundaries() {
        assertEquals(EpistemicKind.Verified, EpistemicPolicy.classify(1, t0, t0).kind)
        assertEquals(EpistemicKind.Verified, EpistemicPolicy.classify(1, t0, t0 + 1_999).kind)
        assertEquals(EpistemicKind.Stale, EpistemicPolicy.classify(1, t0, t0 + 2_000).kind)
        assertEquals(EpistemicKind.Stale, EpistemicPolicy.classify(1, t0, t0 + 59_999).kind)
        assertEquals(EpistemicKind.Lost, EpistemicPolicy.classify(1, t0, t0 + 60_000).kind)
    }

    @Test
    fun lostKeepsLastKnownValueAndTime() {
        val lost = assertIs<Epistemic.Lost<Int>>(EpistemicPolicy.classify(42, t0, t0 + 90_000))
        assertEquals(42, lost.lastKnown)
        assertEquals(t0, lost.lastSeenAtMs)
    }

    @Test
    fun neverObservedIsLostWithoutTimestamp() {
        assertEquals(Epistemic.Lost(null, null), EpistemicPolicy.classify<Int>(null, null, t0))
        assertEquals(Epistemic.Lost(null, null), EpistemicPolicy.position(null, t0))
    }

    @Test
    fun observationFromTheFutureIsRejected() {
        assertFailsWith<IllegalArgumentException> { EpistemicPolicy.classify(1, t0 + 1, t0) }
    }

    private fun report(
        gnssFix: Boolean = true,
        lastFixAt: Long = t0,
    ) = PositionReport(Vec2(100.0, 200.0), Vec2(10.0, 0.0), measuredAtMs = t0, gnssFix = gnssFix, lastGnssFixAtMs = lastFixAt)

    @Test
    fun freshReportWithFixIsVerified() {
        assertEquals(Epistemic.Verified(Vec2(100.0, 200.0), t0), EpistemicPolicy.position(report(), t0 + 1_999))
    }

    @Test
    fun jammedGnssIsExtrapolatedEvenWhenFresh() {
        val p = assertIs<Epistemic.Extrapolated<Vec2>>(EpistemicPolicy.position(report(gnssFix = false, lastFixAt = t0 - 10_000), t0))
        // Radius counts from the last GNSS fix, not from the packet.
        assertEquals(EpistemicPolicy.uncertaintyRadius(10_000), p.uncertaintyM)
    }

    @Test
    fun staleLinkExtrapolatesAlongVelocity() {
        val p = assertIs<Epistemic.Extrapolated<Vec2>>(EpistemicPolicy.position(report(), t0 + 2_000))
        assertEquals(Vec2(120.0, 200.0), p.value)
        assertEquals(EpistemicPolicy.uncertaintyRadius(2_000), p.uncertaintyM)
    }

    @Test
    fun positionIsLostAtSixtySeconds() {
        assertEquals(EpistemicKind.Extrapolated, EpistemicPolicy.position(report(), t0 + 59_999).kind)
        assertEquals(Epistemic.Lost(Vec2(100.0, 200.0), t0), EpistemicPolicy.position(report(), t0 + 60_000))
    }

    @Test
    fun uncertaintyStartsAtBaseAndGrowsMonotonically() {
        assertEquals(EpistemicPolicy.BASE_UNCERTAINTY_M, EpistemicPolicy.uncertaintyRadius(0))
        assertEquals(EpistemicPolicy.BASE_UNCERTAINTY_M, EpistemicPolicy.uncertaintyRadius(-5))
        val radii = (0..600_000L step 100).map(EpistemicPolicy::uncertaintyRadius)
        assertTrue(radii.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun formatsMinutesAndSeconds() {
        assertEquals("00:00", formatMmSs(0))
        assertEquals("00:00", formatMmSs(-1))
        assertEquals("00:59", formatMmSs(59_999))
        assertEquals("01:01", formatMmSs(61_000))
        assertEquals("100:00", formatMmSs(6_000_000))
    }
}
