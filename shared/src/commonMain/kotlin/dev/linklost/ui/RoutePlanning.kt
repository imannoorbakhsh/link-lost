package dev.linklost.ui

import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.isInside
import kotlin.math.hypot

/**
 * A route being edited for one drone. Pure value: every edit returns a new draft.
 * Nothing reaches the drone until the operator reviews and sends it as an UploadRoute command.
 */
data class RouteDraft(
    val droneId: DroneId,
    val waypoints: List<Vec2>,
    val selected: Int? = null,
    val reviewing: Boolean = false,
) {
    fun add(p: Vec2): RouteDraft = copy(waypoints = waypoints + p, selected = waypoints.size)

    fun move(
        index: Int,
        p: Vec2,
    ): RouteDraft =
        if (index in
            waypoints.indices
        ) {
            copy(waypoints = waypoints.toMutableList().also { it[index] = p }, selected = index)
        } else {
            this
        }

    fun select(index: Int?): RouteDraft = copy(selected = index?.takeIf { it in waypoints.indices })

    fun deleteSelected(): RouteDraft =
        selected?.let { s -> copy(waypoints = waypoints.filterIndexed { i, _ -> i != s }, selected = null) } ?: this

    /** Indices of waypoints outside the geofence (the drone would refuse the route). */
    fun outside(geofence: List<Vec2>): List<Int> = waypoints.indices.filter { !waypoints[it].isInside(geofence) }

    fun canSend(geofence: List<Vec2>): Boolean = waypoints.isNotEmpty() && outside(geofence).isEmpty()

    /** Length of the closed loop the drone will fly, in metres. */
    val loopLengthM: Double
        get() = if (waypoints.size < 2) 0.0 else waypoints.indices.sumOf { waypoints[it].distanceTo(waypoints[(it + 1) % waypoints.size]) }
}

/** Index of the screen point nearest to ([x], [y]) within [radius] pixels, or null. */
fun nearestWithin(
    points: List<Pair<Float, Float>>,
    x: Float,
    y: Float,
    radius: Float,
): Int? =
    points.indices
        .minByOrNull { hypot(points[it].first - x, points[it].second - y) }
        ?.takeIf { hypot(points[it].first - x, points[it].second - y) <= radius }
