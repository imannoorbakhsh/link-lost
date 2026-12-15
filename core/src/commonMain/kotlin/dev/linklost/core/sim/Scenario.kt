package dev.linklost.core.sim

import dev.linklost.core.model.Contour
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.MissionMap
import dev.linklost.core.model.Vec2
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Stateless, seeded noise (SplitMix64): the same (seed, a, b) always gives the same value in [-1, 1). */
internal object Noise {
    fun signed(
        seed: Long,
        a: Long,
        b: Long,
    ): Double {
        var z = seed + a * -0x61c8864680b583ebL + b * 0x5851f42d4c957f2dL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 11).toDouble() / (1L shl 53).toDouble() * 2.0 - 1.0
    }
}

internal object Scenario {
    const val LOW_BATTERY_PCT = 25.0

    /** The relay drone the others can route through. Nobody routes through it until a scenario says so. */
    val RELAY = DroneId(2)

    private data class Plan(
        val callsign: String,
        val route: List<Vec2>,
        val batteryPct: Double,
    )

    private val plans =
        listOf(
            Plan("Kestrel", listOf(Vec2(900.0, 900.0), Vec2(1700.0, 700.0), Vec2(2000.0, 1300.0), Vec2(1200.0, 1500.0)), 92.0),
            Plan("Heron", listOf(Vec2(2400.0, 600.0), Vec2(3400.0, 800.0), Vec2(3500.0, 1500.0), Vec2(2600.0, 1400.0)), 81.0),
            Plan("Swift", listOf(Vec2(700.0, 1800.0), Vec2(1500.0, 2100.0), Vec2(1650.0, 1700.0), Vec2(900.0, 1550.0)), 67.0),
            Plan("Plover", listOf(Vec2(2600.0, 2000.0), Vec2(3500.0, 2500.0), Vec2(3600.0, 1900.0), Vec2(2900.0, 1700.0)), 24.0),
        )

    /** Drone ids and callsigns, in roster order: what scenario targets refer to. */
    val fleet: List<Pair<DroneId, String>> get() = plans.mapIndexed { i, plan -> DroneId(i + 1) to plan.callsign }

    val map: MissionMap by lazy {
        MissionMap(
            widthM = 4_000.0,
            heightM = 3_000.0,
            home = Vec2(500.0, 450.0),
            geofence =
                listOf(
                    Vec2(200.0, 200.0),
                    Vec2(3_800.0, 200.0),
                    Vec2(3_800.0, 2_800.0),
                    Vec2(2_200.0, 2_800.0),
                    Vec2(1_900.0, 2_350.0),
                    Vec2(200.0, 2_350.0),
                ),
            contours = Terrain.contours(listOf(40.0, 80.0, 120.0, 160.0), cellM = 50.0, widthM = 4_000.0, heightM = 3_000.0),
        )
    }

    fun initialWorld(seed: Long): World =
        World(
            seed = seed,
            tick = 0,
            map = map,
            drones =
                plans.mapIndexed { i, plan ->
                    val jitter = Vec2(Noise.signed(seed, i.toLong(), 1) * 40.0, Noise.signed(seed, i.toLong(), 2) * 40.0)
                    val driftAngle = Noise.signed(seed, i.toLong(), 3) * PI
                    DroneTruth(
                        id = DroneId(i + 1),
                        callsign = plan.callsign,
                        position = plan.route.first() + jitter,
                        velocity = Vec2.ZERO,
                        headingDeg = 0.0,
                        altitudeM = 120.0,
                        batteryPct = plan.batteryPct,
                        mode = DroneMode.Route,
                        route = plan.route,
                        waypointIndex = 1,
                        holdPoint = null,
                        insDrift = Vec2.ZERO,
                        driftRate = Vec2(cos(driftAngle), sin(driftAngle)) * World.INS_DRIFT_M_PER_S,
                        altitudePhase = Noise.signed(seed, i.toLong(), 4) * PI,
                        lastGnssFixAtMs = 0,
                    )
                },
            links = plans.indices.associate { DroneId(it + 1) to DroneLink() },
            relayId = RELAY,
            gnssJammedSinceMs = null,
            extraLatency = false,
            inFlight = emptyList(),
            ground = GroundState.EMPTY.copy(routes = plans.mapIndexed { i, plan -> DroneId(i + 1) to plan.route }.toMap()),
        )
}

/** Procedural terrain: a few smooth hills, contoured with marching squares. */
internal object Terrain {
    private data class Hill(
        val x: Double,
        val y: Double,
        val heightM: Double,
        val sigmaM: Double,
    )

    private val hills =
        listOf(
            Hill(1_300.0, 1_200.0, 150.0, 520.0),
            Hill(2_900.0, 1_100.0, 120.0, 450.0),
            Hill(3_100.0, 2_300.0, 190.0, 600.0),
            Hill(900.0, 2_400.0, 90.0, 380.0),
        )

    fun heightAt(
        x: Double,
        y: Double,
    ): Double =
        hills.sumOf { h ->
            val dx = x - h.x
            val dy = y - h.y
            h.heightM * exp(-(dx * dx + dy * dy) / (2 * h.sigmaM * h.sigmaM))
        }

    fun contours(
        levels: List<Double>,
        cellM: Double,
        widthM: Double,
        heightM: Double,
    ): List<Contour> {
        val cols = (widthM / cellM).toInt()
        val rows = (heightM / cellM).toInt()
        val grid = Array(rows + 1) { r -> DoubleArray(cols + 1) { c -> heightAt(c * cellM, r * cellM) } }
        return levels.map { level ->
            val segments = mutableListOf<Pair<Vec2, Vec2>>()
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    segments += cellSegments(grid, r, c, cellM, level)
                }
            }
            Contour(level, segments)
        }
    }

    private fun cellSegments(
        g: Array<DoubleArray>,
        r: Int,
        c: Int,
        cell: Double,
        level: Double,
    ): List<Pair<Vec2, Vec2>> {
        val corners =
            listOf(
                Vec2(c * cell, r * cell) to g[r][c],
                Vec2((c + 1) * cell, r * cell) to g[r][c + 1],
                Vec2((c + 1) * cell, (r + 1) * cell) to g[r + 1][c + 1],
                Vec2(c * cell, (r + 1) * cell) to g[r + 1][c],
            )
        val crossings =
            corners.indices.mapNotNull { i ->
                val (pa, va) = corners[i]
                val (pb, vb) = corners[(i + 1) % 4]
                if ((va < level) == (vb < level)) {
                    null
                } else {
                    pa + (pb - pa) * ((level - va) / (vb - va))
                }
            }
        return crossings.chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
    }
}
