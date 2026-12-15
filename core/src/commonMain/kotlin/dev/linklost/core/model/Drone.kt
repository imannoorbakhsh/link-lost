package dev.linklost.core.model

import kotlin.jvm.JvmInline

@JvmInline
value class DroneId(
    val number: Int,
)

enum class DroneMode(
    val label: String,
) {
    Route("On route"),
    Hold("Holding"),
    ReturnHome("Returning home"),
}

/** Static mission geometry shared by the sim and the map. */
data class MissionMap(
    val widthM: Double,
    val heightM: Double,
    val home: Vec2,
    val geofence: List<Vec2>,
    val contours: List<Contour>,
)

/** One terrain contour level as independent line segments (marching-squares output). */
data class Contour(
    val levelM: Double,
    val segments: List<Pair<Vec2, Vec2>>,
)
