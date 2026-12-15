package dev.linklost.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.core.console.Severity
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.MissionMap
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.core.model.headingOf
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.Palette
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.color
import dev.linklost.designsystem.pathEffect
import dev.linklost.designsystem.style
import dev.linklost.designsystem.styledOutline
import dev.linklost.designsystem.wash
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val GRID_M = 500.0
private const val ZOOM_STEP = 1.4

/** Below this speed a drone is treated as stationary and gets no velocity line. */
private const val STILL_M_PER_S = 0.5

/** Distance-ring steps in metres; three rings at 1x, 2x and 3x the largest step that fits. */
private val RING_STEPS = listOf(50.0, 100.0, 250.0, 500.0, 1_000.0)

@Composable
fun MissionMapView(
    snapshot: ConsoleSnapshot,
    selected: DroneId?,
    onSelect: (DroneId) -> Unit,
    modifier: Modifier = Modifier,
    draft: RouteDraft? = null,
    onPlan: (UiIntent) -> Unit = {},
    motion: Map<DroneId, Motion> = emptyMap(),
) {
    val palette = LinkLost.palette
    val small = LinkLost.text.small
    val strokes = LinkLost.strokes
    val spacing = LinkLost.spacing
    val target = LinkLost.density.minTarget
    val measurer = rememberTextMeasurer()
    var size by remember { mutableStateOf(Size.Zero) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hover by remember { mutableStateOf<Offset?>(null) }
    // Overlays the drone labels must keep clear of, measured where they really are.
    var controlsBox by remember { mutableStateOf<LabelBox?>(null) }
    var legendBox by remember { mutableStateOf<LabelBox?>(null) }
    val map = snapshot.map
    // Gesture handlers outlive recompositions: read the latest values, never a captured snapshot.
    val latestSnapshot by rememberUpdatedState(snapshot)
    val latestDraft by rememberUpdatedState(draft)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnPlan by rememberUpdatedState(onPlan)

    // Pure read: the fitted camera is derived, not written, so drawing never mutates state.
    fun cam(): Camera = camera ?: Camera.fit(map.widthM, map.heightM, size.width, size.height)

    fun draftHit(
        x: Float,
        y: Float,
        radius: Float,
    ): Int? = latestDraft?.let { d -> nearestWithin(d.waypoints.map { cam().toScreen(it, size.width, size.height) }, x, y, radius) }

    Box(modifier) {
        Canvas(
            Modifier
                .fillMaxSize()
                .testTag("mission-map")
                .onSizeChanged {
                    // Keep the operator's pan/zoom across resizes; only the initial fit is derived from size.
                    size = Size(it.width.toFloat(), it.height.toFloat())
                }.semantics { contentDescription = mapDescription(snapshot, selected) }
                .pointerInput(Unit) {
                    // Hit-test at the PRESS, not where touch slop is crossed: a quick drag starts 20+ px away and
                    // would otherwise miss the waypoint and pan the map (found by MapPointerTest).
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val hit =
                            latestDraft?.takeUnless { it.reviewing }?.let {
                                draftHit(
                                    down.position.x,
                                    down.position.y,
                                    target.toPx() / 2,
                                )
                            }
                        val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                        if (hit != null) {
                            latestOnPlan(UiIntent.PlanSelect(hit))
                            latestOnPlan(UiIntent.PlanMove(hit, cam().toWorld(slop.position.x, slop.position.y, size.width, size.height)))
                            drag(slop.id) { c ->
                                latestOnPlan(UiIntent.PlanMove(hit, cam().toWorld(c.position.x, c.position.y, size.width, size.height)))
                                c.consume()
                            }
                        } else {
                            val first = slop.position - down.position
                            camera = cam().panBy(first.x, first.y)
                            drag(slop.id) { c ->
                                val d = c.positionChange()
                                camera = cam().panBy(d.x, d.y)
                                c.consume()
                            }
                        }
                    }
                }.pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val c = cam()
                        val hitPx = target.toPx() / 2
                        val editing = latestDraft?.takeUnless { it.reviewing }
                        if (editing != null) {
                            val hit = draftHit(tap.x, tap.y, hitPx)
                            latestOnPlan(
                                if (hit !=
                                    null
                                ) {
                                    UiIntent.PlanSelect(hit)
                                } else {
                                    UiIntent.PlanAdd(c.toWorld(tap.x, tap.y, size.width, size.height))
                                },
                            )
                            return@detectTapGestures
                        }
                        latestSnapshot.drones
                            .mapNotNull { d -> d.position.bestValue?.let { d to c.toScreen(it, size.width, size.height) } }
                            .minByOrNull { (_, p) -> hypot(p.first - tap.x, p.second - tap.y) }
                            ?.takeIf { (_, p) -> hypot(p.first - tap.x, p.second - tap.y) <= hitPx }
                            ?.let { (d, _) -> latestOnSelect(d.id) }
                    }
                }.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.first()
                            when (event.type) {
                                PointerEventType.Scroll -> {
                                    val factor = if (change.scrollDelta.y < 0) ZOOM_STEP else 1 / ZOOM_STEP
                                    camera = cam().zoomAt(factor, change.position.x, change.position.y, size.width, size.height)
                                    change.consume()
                                }
                                // Hover feeds the coordinate readout; it never consumes, so taps and drags are unaffected.
                                PointerEventType.Move, PointerEventType.Enter -> hover = change.position
                                PointerEventType.Exit -> hover = null
                                else -> Unit
                            }
                        }
                    }
                },
        ) {
            if (size.width <= 0f) return@Canvas
            val c = cam()
            val ctx = MapDrawContext(c, palette, measurer, small, strokes.hairline.toPx(), strokes.regular.toPx(), strokes.bold.toPx())
            ctx.drawBase(this, snapshot)
            snapshot.drones.sortedBy { it.id == selected }.forEach { ctx.drawRoute(this, it, it.id == selected) }
            // Drones named on a warning or critical decision: they must stand out even while their data is fresh.
            val attention =
                snapshot.decisions
                    .filter { it.severity != Severity.Info }
                    .flatMap { card -> card.droneIds.map { it to card.severity } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, severities) -> severities.minBy { it.ordinal } }
            val selectedDrone = selected?.let(snapshot::drone)
            val rings = selectedDrone?.let { ctx.drawDistanceRings(this, it, snapshot.map) }.orEmpty()
            // Selected drone last so its symbol sits on top; its label is placed first so it gets the best spot.
            val drones = snapshot.drones.sortedBy { it.id == selected }
            val droneLabels =
                drones.mapNotNull { ctx.drawDrone(this, it, it.id == selected, motion[it.id], snapshot.nowMs, attention[it.id]) }
            val orderedLabels = droneLabels.sortedByDescending { it.emphasis }
            val overlays = listOfNotNull(controlsBox, legendBox)
            ctx.placeAndDrawLabels(this, orderedLabels + ctx.staticLabels(this, snapshot) + rings, overlays, spacing.sm.toPx())
            draft?.let { ctx.drawDraft(this, it, snapshot.map.geofence) }
        }
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .padding(spacing.sm)
                .onGloballyPositioned { controlsBox = it.boundsInParent().toLabelBox() },
            horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap),
        ) {
            LlButton(
                "+",
                { camera = cam().zoomAt(ZOOM_STEP, size.width / 2, size.height / 2, size.width, size.height) },
                emphasis = Emphasis.Secondary,
            )
            LlButton("−", { camera = cam().zoomAt(1 / ZOOM_STEP, size.width / 2, size.height / 2, size.width, size.height) })
            LlButton("Fit", { camera = null })
        }
        if (size.width > 0f) {
            MapLegend(
                pxPerMeter = cam().pxPerMeter,
                maxBarPx = size.width / 4,
                selected = selected?.let(snapshot::drone),
                pointer = hover?.let { cam().toWorld(it.x, it.y, size.width, size.height) },
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(spacing.sm)
                        .onGloballyPositioned { legendBox = it.boundsInParent().toLabelBox() },
            )
        }
    }
}

private fun Rect.toLabelBox() = LabelBox(left, top, width, height)

/** Scale bar, what the velocity line means, and where things are: the selected drone, and the pointer when hovering. */
@Composable
private fun MapLegend(
    pxPerMeter: Double,
    maxBarPx: Float,
    selected: DroneView?,
    pointer: Vec2?,
    modifier: Modifier = Modifier,
) {
    val palette = LinkLost.palette
    val meters = listOf(100.0, 250.0, 500.0, 1_000.0, 2_000.0).lastOrNull { it * pxPerMeter <= maxBarPx } ?: 100.0
    val barDp = with(LocalDensity.current) { (meters * pxPerMeter).toFloat().toDp() }
    Column(
        modifier
            .background(palette.elevated, RoundedCornerShape(LinkLost.radii.sm))
            .styledOutline(palette.line, LinkLost.strokes.hairline, LinkLost.radii.sm, LineStyle.Solid)
            .padding(horizontal = LinkLost.spacing.sm, vertical = LinkLost.spacing.xs)
            .testTag("map-legend"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm)) {
            val ink = palette.text
            Canvas(Modifier.width(barDp).height(LinkLost.spacing.sm).testTag("scale-bar")) {
                val w = LinkLost.strokes.regular.toPx()
                drawLine(ink, Offset(0f, size.height), Offset(size.width, size.height), w)
                drawLine(ink, Offset(w / 2, 0f), Offset(w / 2, size.height), w)
                drawLine(ink, Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
            }
            LlText(if (meters >= 1_000) "${(meters / 1_000).toInt()} km" else "${meters.toInt()} m", role = TextRole.Small)
        }
        LlText("Line ahead of a drone: next ${MotionTracker.VECTOR_SECONDS} s", role = TextRole.Small, tone = Tone.Muted)
        if (selected != null) {
            val p = selected.position
            val at = p.bestValue
            val approx = if (p is Epistemic.Extrapolated) "≈ " else ""
            LlText(
                "${selected.id.number} ${selected.callsign}  " + (at?.let { "$approx${coordinates(it)}" } ?: "position unknown"),
                role = TextRole.Small,
                tone = if (p.kind == EpistemicKind.Verified) Tone.Text else p.kind.style().tone,
                modifier = Modifier.testTag("readout-selected"),
            )
        }
        if (pointer != null) {
            LlText(
                "Pointer  ${coordinates(pointer)}",
                role = TextRole.Small,
                tone = Tone.Muted,
                modifier = Modifier.testTag("readout-pointer"),
            )
        }
    }
}

/** "E 1445 · N 762 m": metres east and north of the map origin, the same frame as the telemetry table. */
fun coordinates(v: Vec2): String = "E ${v.x.roundToInt()} · N ${v.y.roundToInt()} m"

private fun mapDescription(
    s: ConsoleSnapshot,
    selected: DroneId?,
): String =
    "Mission map. " +
        s.drones.joinToString(". ") { d ->
            val k = d.position.kind
            val age = d.position.ageMs(s.nowMs)?.let { ", last seen ${formatMmSs(it)} ago" } ?: ""
            val sel = if (d.id == selected) ", selected" else ""
            "${d.callsign}: ${k.style().label}$age$sel"
        }

/** A label to place: drone labels first (by [emphasis]), then static map features and ring distances. */
private class MapLabel(
    val text: String,
    val tone: Tone,
    val anchor: Offset,
    val gap: Float,
    /** What the anchor's own drawing occupies (symbol, velocity line); no label may cover it. */
    val keepClear: List<LabelBox>,
    val emphasis: Int = 0,
    val selected: Boolean = false,
    /** Static features and ring distances are plain text; drone labels get a box. */
    val boxed: Boolean = true,
)

private class MapDrawContext(
    val cam: Camera,
    val palette: Palette,
    val measurer: TextMeasurer,
    val labelStyle: TextStyle,
    val hairline: Float,
    val regular: Float,
    val bold: Float,
) {
    /** Symbol half-size: the drone dart is about 2.6 x this long. */
    val r = regular * 5

    fun DrawScope.screen(v: Vec2): Offset = cam.toScreen(v, size.width, size.height).let { Offset(it.first, it.second) }

    fun drawBase(
        scope: DrawScope,
        s: ConsoleSnapshot,
    ) = with(scope) {
        drawRect(palette.bg)
        val map = s.map
        // Grid (decorative)
        var gx = 0.0
        while (gx <= map.widthM) {
            drawLine(palette.grid, screen(Vec2(gx, 0.0)), screen(Vec2(gx, map.heightM)), hairline)
            gx += GRID_M
        }
        var gy = 0.0
        while (gy <= map.heightM) {
            drawLine(palette.grid, screen(Vec2(0.0, gy)), screen(Vec2(map.widthM, gy)), hairline)
            gy += GRID_M
        }
        // Terrain contours (decorative)
        map.contours.forEach { contour ->
            contour.segments.forEach { (a, b) -> drawLine(palette.contour, screen(a), screen(b), hairline) }
        }
        // Geofence
        val fence = Path()
        map.geofence.forEachIndexed { i, v ->
            val p = screen(v)
            if (i == 0) fence.moveTo(p.x, p.y) else fence.lineTo(p.x, p.y)
        }
        fence.close()
        // A boundary, not an alarm: hairline dashes, so it never out-shouts a drone with a problem.
        drawPath(fence, palette.danger, style = Stroke(hairline, pathEffect = LineStyle.Dashed.pathEffect(density)))
        // Home
        val home = screen(map.home)
        val h = bold * 3
        drawRect(palette.muted, Offset(home.x - h, home.y - h), Size(h * 2, h * 2), style = Stroke(regular))
    }

    /** "Home" and "Geofence" go through the same placement as drone labels, so they never touch each other or a drone. */
    fun staticLabels(
        scope: DrawScope,
        s: ConsoleSnapshot,
    ): List<MapLabel> =
        with(scope) {
            val home = screen(s.map.home)
            val h = bold * 3
            // Anchor the fence label on its top-left corner: away from Home, which sits low on the map.
            val corner =
                s.map.geofence
                    .map { screen(it) }
                    .minBy { it.x + it.y }
            listOf(
                MapLabel("Home", Tone.Muted, home, h * 2, listOf(LabelBox(home.x - h, home.y - h, h * 2, h * 2)), boxed = false),
                MapLabel("Geofence", Tone.Danger, corner, regular * 2, emptyList(), boxed = false),
            )
        }

    /**
     * The planned route. Only the selected drone's route shows its waypoints and the next one; the others are a
     * faint dotted loop, so four routes never compete with the drones themselves.
     */
    fun drawRoute(
        scope: DrawScope,
        d: DroneView,
        selected: Boolean,
    ) = with(scope) {
        val next = d.nextWaypoint.bestValue
        d.route.indices.forEach { i ->
            val a = screen(d.route[i])
            val b = screen(d.route[(i + 1) % d.route.size])
            drawLine(if (selected) palette.muted else palette.line, a, b, hairline, pathEffect = LineStyle.Dotted.pathEffect(density))
            if (selected) {
                val isNext = i == next && d.position.kind != EpistemicKind.Lost
                drawCircle(if (isNext) palette.accent else palette.muted, regular * 2, a, style = Stroke(if (isNext) bold else hairline))
            }
        }
    }

    /** Three labelled distance rings around the selected drone, sized to the mission area (not the window). */
    fun drawDistanceRings(
        scope: DrawScope,
        d: DroneView,
        map: MissionMap,
    ): List<MapLabel> =
        with(scope) {
            val pos = d.position.bestValue ?: return@with emptyList()
            val p = screen(pos)
            val room = min(min(size.width, size.height).toDouble(), min(map.widthM, map.heightM) * cam.pxPerMeter) * 0.3
            val step = RING_STEPS.lastOrNull { 3 * it * cam.pxPerMeter <= room } ?: RING_STEPS.first()
            (1..3).map { k ->
                val meters = step * k
                val px = (meters * cam.pxPerMeter).toFloat()
                drawCircle(palette.line, px, p, style = Stroke(hairline))
                val text = if (meters >= 1_000) "${trimZero(meters / 1_000)} km" else "${meters.toInt()} m"
                MapLabel(text, Tone.Muted, p + Offset(0f, -px), hairline * 2, emptyList(), boxed = false)
            }
        }

    private fun trimZero(v: Double): String = if (v == v.toInt().toDouble()) v.toInt().toString() else v.toString()

    /**
     * One drone: uncertainty ring, velocity line, then the symbol. Shape and line carry the trust state on their own:
     * verified = filled dart, stale = hollow dashed dart, estimated = open chevron with a centre dot and a dotted ring,
     * lost = sparse circle with a cross and no direction (heading is no longer known).
     *
     * Hierarchy: the selected drone and any drone with a problem (not verified, or named on a warning or critical
     * decision) are full size with a boxed label; a healthy, unselected drone is smaller with a plain muted label.
     */
    fun drawDrone(
        scope: DrawScope,
        d: DroneView,
        selected: Boolean,
        motion: Motion?,
        nowMs: Long,
        attention: Severity?,
    ): MapLabel? =
        with(scope) {
            val pos = d.position.bestValue ?: return@with null
            val kind = d.position.kind
            val style = kind.style()
            val tone = palette.color(style.tone)
            val effect = style.line.pathEffect(density)
            val p = screen(pos)
            val problem = kind != EpistemicKind.Verified || attention != null
            val prominent = selected || problem
            val scale = if (prominent) 1f else 0.8f

            // Selection halo first, so the uncertainty ring stays visible on top of it.
            if (selected) {
                drawCircle(palette.selected, r * 2.4f, p)
                drawCircle(palette.accent, r * 2.4f, p, style = Stroke(bold))
            }

            // Uncertainty ring: radius in metres, drawn to scale.
            val position = d.position
            if (position is Epistemic.Extrapolated) {
                val ringPx = (position.uncertaintyM * cam.pxPerMeter).toFloat()
                drawCircle(palette.wash(style.tone), ringPx, p)
                drawCircle(tone, ringPx, p, style = Stroke(regular, pathEffect = effect))
            }

            val velocity = motion?.velocity?.takeIf { kind != EpistemicKind.Lost && it.length >= STILL_M_PER_S }
            val lineClear =
                if (velocity == null) {
                    emptyList()
                } else {
                    val lenPx = (velocity.length * MotionTracker.VECTOR_SECONDS * cam.pxPerMeter).toFloat()
                    val a = headingOf(velocity) * PI / 180
                    val dir = Offset(sin(a).toFloat(), -cos(a).toFloat())
                    val start = p + dir * (r * 1.7f)
                    val end = p + dir * (r * 1.7f + lenPx)
                    drawLine(tone, start, end, regular, pathEffect = effect)
                    drawCircle(tone, regular * 1.2f, end)
                    // Labels must not sit on the line: keep small boxes along it clear.
                    generateSequence(0f) { it + r }
                        .takeWhile { it <= lenPx }
                        .map { t -> start + dir * t }
                        .map { q -> LabelBox(q.x - regular * 2, q.y - regular * 2, regular * 4, regular * 4) }
                        .toList()
                }

            val headingDeg = d.headingDeg.bestValue ?: velocity?.let(::headingOf)
            when {
                kind == EpistemicKind.Lost || headingDeg == null -> {
                    drawCircle(palette.bg, r, p)
                    drawCircle(tone, r, p, style = Stroke(regular, pathEffect = effect))
                    val x = r * 0.55f
                    drawLine(tone, p + Offset(-x, -x), p + Offset(x, x), regular)
                    drawLine(tone, p + Offset(x, -x), p + Offset(-x, x), regular)
                }
                kind == EpistemicKind.Extrapolated -> {
                    // Solid stroke: a dotted 16 px chevron reads as noise. The open shape is the cue; the ring and
                    // the velocity line around it carry the dotted line style.
                    drawPath(chevron(p, headingDeg, scale), tone, style = Stroke(regular))
                    drawCircle(tone, regular * 1.3f, p)
                }
                kind == EpistemicKind.Stale -> {
                    val dart = dart(p, headingDeg, scale)
                    drawPath(dart, palette.bg)
                    drawPath(dart, tone, style = Stroke(regular, pathEffect = effect))
                }
                else -> {
                    val dart = dart(p, headingDeg, scale)
                    drawPath(dart, tone)
                    drawPath(dart, palette.bg, style = Stroke(hairline))
                }
            }

            val age = d.position.ageMs(nowMs)
            val stateText =
                when {
                    // Short on the map (the roster and panel carry the full state); never colour alone.
                    position is Epistemic.Extrapolated -> "±${position.uncertaintyM.toInt()} m"
                    // A healthy-looking drone that a decision names: say so in words, not only with a coloured box.
                    kind == EpistemicKind.Verified && attention != null -> "needs decision"
                    kind == EpistemicKind.Verified || age == null -> null
                    else -> "${style.label} ${formatMmSs(age)}"
                }
            val reach = r * 2.4f
            val labelTone =
                when {
                    !prominent -> Tone.Muted
                    kind == EpistemicKind.Verified && attention != null -> attention.style().tone
                    else -> style.tone
                }
            MapLabel(
                text = listOfNotNull("${d.id.number} ${d.callsign}", stateText).joinToString(" · "),
                tone = labelTone,
                anchor = p,
                gap = reach * 1.1f,
                keepClear = listOf(LabelBox(p.x - reach, p.y - reach, reach * 2, reach * 2)) + lineClear,
                emphasis =
                    when {
                        selected -> 2
                        problem -> 1
                        else -> 0
                    },
                selected = selected,
                boxed = prominent,
            )
        }

    /** Closed arrowhead pointing along [headingDeg] (0 = north, clockwise), with a notch at the back. */
    private fun dart(
        p: Offset,
        headingDeg: Double,
        scale: Float,
    ): Path = shape(p, headingDeg, scale, listOf(0f to -1.6f, 1f to 1f, 0f to 0.55f, -1f to 1f), close = true)

    /** Open V: the direction is a guess, so the shape is literally not closed. */
    private fun chevron(
        p: Offset,
        headingDeg: Double,
        scale: Float,
    ): Path = shape(p, headingDeg, scale, listOf(-1f to 1f, 0f to -1.6f, 1f to 1f), close = false)

    private fun shape(
        p: Offset,
        headingDeg: Double,
        scale: Float,
        points: List<Pair<Float, Float>>,
        close: Boolean,
    ): Path {
        val size = r * scale
        val a = headingDeg * PI / 180
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val path = Path()
        points.forEachIndexed { i, (x, y) ->
            val px = p.x + (x * c - y * s) * size
            val py = p.y + (x * s + y * c) * size
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        if (close) path.close()
        return path
    }

    /** Places every label in one pass so none overlaps another label, a symbol, the zoom controls or the legend. */
    fun placeAndDrawLabels(
        scope: DrawScope,
        labels: List<MapLabel>,
        overlays: List<LabelBox>,
        margin: Float,
    ) = with(scope) {
        val pad = hairline * 3
        val layouts =
            labels.map { l ->
                val weight = if (l.selected) FontWeight.SemiBold else null
                measurer.measure(l.text, labelStyle.copy(color = palette.color(l.tone), fontWeight = weight))
            }
        val requests =
            labels.zip(layouts).map { (l, t) ->
                LabelRequest(l.anchor.x, l.anchor.y, t.size.width + pad * 2, t.size.height + pad * 2, gap = l.gap)
            }
        val boxes = placeLabels(requests, size.width, size.height, obstacles = overlays + labels.flatMap { it.keepClear }, margin)
        labels.indices.forEach { i ->
            val b = boxes[i]
            val l = labels[i]
            if (l.boxed) {
                // A label pushed away from its drone gets a thin leader line, so it is never ambiguous whose it is.
                val near = Offset(l.anchor.x.coerceIn(b.left, b.right), l.anchor.y.coerceIn(b.top, b.bottom))
                val dist = (near - l.anchor).getDistance()
                if (dist > l.gap * 1.25f) {
                    // Start at the edge of the symbol's clear zone, never across the symbol itself.
                    val start = l.anchor + (near - l.anchor) * (l.gap / 1.1f / dist)
                    drawLine(palette.color(l.tone), start, near, hairline)
                }
                drawRect(palette.elevated, Offset(b.left, b.top), Size(b.width, b.height))
                val outline = if (l.selected) palette.accent else palette.color(l.tone)
                drawRect(outline, Offset(b.left, b.top), Size(b.width, b.height), style = Stroke(if (l.selected) regular else hairline))
            } else {
                // Plain labels get the map background behind them, so a fence or ring line never runs through the text.
                drawRect(palette.bg, Offset(b.left, b.top), Size(b.width, b.height))
            }
            drawText(layouts[i], topLeft = Offset(b.left + pad, b.top + pad))
        }
    }

    /** The route being planned: solid accent loop, numbered waypoints; outside-geofence ones in danger. */
    fun drawDraft(
        scope: DrawScope,
        draft: RouteDraft,
        geofence: List<Vec2>,
    ) = with(scope) {
        val pts = draft.waypoints.map { screen(it) }
        if (pts.size > 1) pts.indices.forEach { i -> drawLine(palette.accent, pts[i], pts[(i + 1) % pts.size], regular) }
        val outside = draft.outside(geofence).toSet()
        pts.forEachIndexed { i, p ->
            val tone = if (i in outside) Tone.Danger else Tone.Accent
            val wr = regular * 4
            drawCircle(palette.bg, wr, p)
            drawCircle(palette.color(tone), wr, p, style = Stroke(if (i == draft.selected) bold * 2 else regular))
            val layout = measurer.measure("${i + 1}", labelStyle.copy(color = palette.color(tone)))
            drawText(layout, topLeft = p + Offset(wr * 1.4f, -wr * 2.4f))
        }
    }
}
