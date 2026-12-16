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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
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
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.Measure
import dev.linklost.designsystem.Palette
import dev.linklost.designsystem.Reading
import dev.linklost.designsystem.StateStyle
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.TextStyles
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.chipSize
import dev.linklost.designsystem.color
import dev.linklost.designsystem.drawChip
import dev.linklost.designsystem.drawHome
import dev.linklost.designsystem.drawLastFix
import dev.linklost.designsystem.drawUav
import dev.linklost.designsystem.homeBounds
import dev.linklost.designsystem.pathEffect
import dev.linklost.designsystem.style
import dev.linklost.designsystem.trustMeasure
import dev.linklost.designsystem.uavBounds
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private const val GRID_M = 500.0
private const val ZOOM_STEP = 1.4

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
    /** An armed "Return home": drawn as a plan, not as something the drone is doing. */
    plannedReturn: ReturnPlan? = null,
) {
    val palette = LinkLost.palette
    val text = LinkLost.text
    val strokes = LinkLost.strokes
    val spacing = LinkLost.spacing
    val target = LinkLost.density.minTarget
    val chipRoom = LinkLost.layout.railAct * 1.5f
    val measurer = rememberTextMeasurer()
    var size by remember { mutableStateOf(Size.Zero) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hover by remember { mutableStateOf<Offset?>(null) }
    // Overlays the drone labels must keep clear of, measured where they really are.
    var controlsBox by remember { mutableStateOf<LabelBox?>(null) }
    var footerBox by remember { mutableStateOf<LabelBox?>(null) }
    val map = snapshot.map
    // Gesture handlers outlive recompositions: read the latest values, never a captured snapshot.
    val latestSnapshot by rememberUpdatedState(snapshot)
    val latestDraft by rememberUpdatedState(draft)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnPlan by rememberUpdatedState(onPlan)

    // Once per snapshot, not per pan or zoom frame. Selected drone last: its symbol is on top, its label placed first.
    val drawOrder = remember(snapshot.drones, selected) { snapshot.drones.sortedBy { it.id == selected } }
    // Drones named on a warning or critical decision: they must stand out even while their data is fresh.
    val attention =
        remember(snapshot.decisions) {
            snapshot.decisions
                .filter { it.severity != Severity.Info }
                .flatMap { it.droneIds }
                .toSet()
        }

    // Pure read: the fitted camera is derived, not written, so drawing never mutates state.
    fun cam(): Camera = camera ?: Camera.fit(map.widthM, map.heightM, size.width, size.height)

    fun draftHit(
        x: Float,
        y: Float,
        radius: Float,
    ): Int? = latestDraft?.let { d -> nearestWithin(d.waypoints.map { cam().toScreen(it, size.width, size.height) }, x, y, radius) }

    // Clip: zoomed or panned map content must never paint over the side panels.
    Box(modifier.clipToBounds()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .testTag("mission-map")
                .onSizeChanged {
                    // Keep the operator's pan/zoom across resizes; only the initial fit is derived from size.
                    size = Size(it.width.toFloat(), it.height.toFloat())
                }.semantics { contentDescription = "Mission map, ${snapshot.drones.size} drones" }
                .pointerInput(Unit) {
                    // Hit-test at the press, not after touch slop: a quick drag would miss the waypoint and pan the map.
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
                                // Only the vertical wheel zooms: a sideways trackpad swipe has y = 0 and must not zoom out.
                                PointerEventType.Scroll ->
                                    if (change.scrollDelta.y != 0f) {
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
            val ctx =
                MapDrawContext(
                    c,
                    palette,
                    measurer,
                    text,
                    strokes.hairline.toPx(),
                    strokes.regular.toPx(),
                    spacing.xs.toPx(),
                    chipRoom.toPx(),
                )
            ctx.drawBase(this, snapshot)
            drawOrder.forEach { ctx.drawRoute(this, it, it.id == selected) }
            val selectedDrone = selected?.let(snapshot::drone)
            val rings = selectedDrone?.let { ctx.drawDistanceRings(this, it, snapshot.map) }.orEmpty()
            val plan = listOfNotNull(plannedReturn?.let { ctx.drawReturn(this, it, snapshot.map) })
            val droneLabels =
                drawOrder.mapNotNull { ctx.drawDrone(this, it, it.id == selected, motion[it.id], snapshot.nowMs, it.id in attention) }
            val orderedLabels = (droneLabels + plan).sortedByDescending { it.emphasis }
            val overlays = listOfNotNull(controlsBox, footerBox)
            ctx.placeAndDrawLabels(this, orderedLabels + ctx.staticLabels(this, snapshot) + rings, overlays, spacing.xs.toPx())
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
                spoken = "Zoom in",
            )
            LlButton(
                "−",
                { camera = cam().zoomAt(1 / ZOOM_STEP, size.width / 2, size.height / 2, size.width, size.height) },
                spoken = "Zoom out",
            )
            LlButton("Fit", { camera = null }, spoken = "Fit the whole map")
        }
        if (size.width > 0f) {
            // The canvas is one picture to a screen reader, so every drone also gets its own node where it is drawn. Pointer
            // input stays with the canvas: these carry semantics only.
            snapshot.drones.forEach { d ->
                val at = d.position.bestValue?.let { cam().toScreen(it, size.width, size.height) } ?: return@forEach
                if (at.first !in 0f..size.width || at.second !in 0f..size.height) return@forEach
                Box(
                    Modifier
                        .offset { IntOffset((at.first - target.toPx() / 2).roundToInt(), (at.second - target.toPx() / 2).roundToInt()) }
                        .size(target)
                        .testTag("map-symbol-${d.id.number}")
                        .semantics {
                            contentDescription = droneDescription(d, snapshot.nowMs)
                            this.selected = d.id == selected
                            onClick(label = "Select") {
                                onSelect(d.id)
                                true
                            }
                        },
                )
            }
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.sm)
                    .onGloballyPositioned { footerBox = it.boundsInParent().toLabelBox() },
                verticalAlignment = Alignment.Bottom,
            ) {
                MapFooter(
                    pxPerMeter = cam().pxPerMeter,
                    maxBarPx = size.width / 4,
                    selected = selected?.let(snapshot::drone),
                    pointer = hover?.let { cam().toWorld(it.x, it.y, size.width, size.height) },
                )
                Spacer(Modifier.weight(1f))
                NorthArrow()
            }
        }
    }
}

private fun Rect.toLabelBox() = LabelBox(left, top, width, height)

/** Scale bar, coordinates (the pointer's while hovering, else the selected drone's), and what the line ahead means. */
@Composable
private fun MapFooter(
    pxPerMeter: Double,
    maxBarPx: Float,
    selected: DroneView?,
    pointer: Vec2?,
    modifier: Modifier = Modifier,
) {
    val palette = LinkLost.palette
    val meters = listOf(100.0, 250.0, 500.0, 1_000.0, 2_000.0).lastOrNull { it * pxPerMeter <= maxBarPx } ?: 100.0
    val barDp = with(LocalDensity.current) { (meters * pxPerMeter).toFloat().toDp() }
    val (value, unit) = distanceParts(meters)
    Row(
        modifier.background(palette.map).testTag("map-legend"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.lg),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
            Reading(Measure(value, unit), small = true)
            Canvas(Modifier.width(barDp).height(LinkLost.spacing.sm).testTag("scale-bar")) {
                val w = LinkLost.strokes.hairline.toPx()
                drawLine(palette.text, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), w)
                drawLine(palette.text, Offset(w / 2, 0f), Offset(w / 2, size.height), w)
                drawLine(palette.text, Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
            }
        }
        Column {
            LlText("Line ahead: next ${MotionTracker.VECTOR_SECONDS} s", role = TextRole.Small, tone = Tone.Muted, maxLines = 1)
            if (pointer != null) {
                LlText(
                    "Pointer ${coordinates(pointer)}",
                    role = TextRole.ValueSmall,
                    tone = Tone.Muted,
                    maxLines = 1,
                    modifier = Modifier.testTag("readout-pointer"),
                )
            } else if (selected != null) {
                val approx = if (selected.position is Epistemic.Verified) "" else "≈ "
                LlText(
                    "D${selected.id.number} " + (selected.position.bestValue?.let { approx + coordinates(it) } ?: "position unknown"),
                    role = TextRole.ValueSmall,
                    tone = Tone.Muted,
                    maxLines = 1,
                    modifier = Modifier.testTag("readout-selected"),
                )
            }
        }
    }
}

/** North is always up; the arrow says so. */
@Composable
private fun NorthArrow(modifier: Modifier = Modifier) {
    val ink = LinkLost.palette.text
    Column(modifier.background(LinkLost.palette.map), horizontalAlignment = Alignment.CenterHorizontally) {
        LlText("N", role = TextRole.Label)
        Canvas(Modifier.width(LinkLost.spacing.md).height(LinkLost.spacing.lg)) {
            val arrow = Path()
            arrow.moveTo(size.width / 2, 0f)
            arrow.lineTo(size.width, size.height)
            arrow.lineTo(size.width / 2, size.height * 0.75f)
            arrow.lineTo(0f, size.height)
            arrow.close()
            drawPath(arrow, ink)
        }
    }
}

/** "E 1445 · N 762 m": metres east and north of the map origin, the same frame as the telemetry table. */
fun coordinates(v: Vec2): String = "E ${v.x.roundToInt()} · N ${v.y.roundToInt()} m"

/** What a screen reader says for one drone on the map: "Drone 2, estimated, error 114 m, last seen 38 s". */
fun droneDescription(
    d: DroneView,
    nowMs: Long,
): String {
    val p = d.position
    return listOfNotNull(
        "Drone ${d.id.number}",
        p.kind
            .style()
            .word
            .lowercase(),
        (p as? Epistemic.Extrapolated)?.let { "error ${it.uncertaintyM.roundToInt()} m" },
        p.ageMs(nowMs)?.let { "last seen ${it / 1_000} s" } ?: "never seen",
    ).joinToString()
}

/** A run of text in one style inside a map label. */
private data class Run(
    val text: String,
    val style: TextStyle,
    val tone: Tone,
)

/** A label to place: drone labels first (by [emphasis]), then static map features and ring distances. */
private class MapLabel(
    /** First line; for a drone, its name. */
    val title: Run,
    val anchor: Offset,
    val gap: Float,
    /** Trust chip after the name; a verified drone needs none, its value says how fresh it is. */
    val chip: StateStyle? = null,
    /** Second line, e.g. "±114" and "m". */
    val detail: List<Run> = emptyList(),
    /** What the anchor's own drawing occupies (symbol, velocity line); no label may cover it. */
    val keepClear: List<LabelBox> = emptyList(),
    val emphasis: Int = 0,
    val selected: Boolean = false,
    /** Sits on its anchor if it can: ring distances belong on the ring. */
    val centered: Boolean = false,
)

private class MapDrawContext(
    val cam: Camera,
    val palette: Palette,
    val measurer: TextMeasurer,
    val text: TextStyles,
    val hairline: Float,
    val regular: Float,
    val pad: Float,
    /** Narrowest map, in pixels, on which every label still carries its trust chip. */
    val chipRoom: Float,
) {
    fun DrawScope.screen(v: Vec2): Offset = cam.toScreen(v, size.width, size.height).let { Offset(it.first, it.second) }

    fun drawBase(
        scope: DrawScope,
        s: ConsoleSnapshot,
    ) = with(scope) {
        drawRect(palette.map)
        val map = s.map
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
        map.contours.forEach { contour ->
            contour.segments.forEach { (a, b) -> drawLine(palette.contour, screen(a), screen(b), hairline) }
        }
        // Geofence: a limit to stay inside, so it has the warning colour, not the colour of a lost drone.
        val fence = Path()
        map.geofence.forEachIndexed { i, v ->
            val p = screen(v)
            if (i == 0) fence.moveTo(p.x, p.y) else fence.lineTo(p.x, p.y)
        }
        fence.close()
        drawPath(fence, palette.warn, style = Stroke(hairline, pathEffect = LineStyle.Fence.pathEffect(density)))
        drawHome(screen(map.home), palette)
    }

    /** "Home" and "Geofence" go through the same placement as drone labels, so they never touch each other or a drone. */
    fun staticLabels(
        scope: DrawScope,
        s: ConsoleSnapshot,
    ): List<MapLabel> =
        with(scope) {
            val home = homeBounds(screen(s.map.home))
            // Anchor the fence label on its top-left corner: away from Home, which sits low on the map.
            val corner =
                s.map.geofence
                    .map { screen(it) }
                    .minBy { it.x + it.y }
            listOf(
                MapLabel(Run("Home", text.small, Tone.Accent), home.center, home.width / 2 + pad, keepClear = listOf(home.toLabelBox())),
                MapLabel(Run("Geofence", text.small, Tone.Warn), corner, pad * 2),
            )
        }

    /** The planned route: dashed loop with square waypoints. The selected drone's is stronger and marks the next waypoint. */
    fun drawRoute(
        scope: DrawScope,
        d: DroneView,
        selected: Boolean,
    ) = with(scope) {
        val next = d.nextWaypoint.bestValue
        val ink = if (selected) palette.muted else palette.muted.copy(alpha = 0.5f)
        val half = LinkLost.spacing.xs.toPx()
        val dashed = LineStyle.Dashed.pathEffect(density)
        d.route.indices.forEach { i ->
            val a = screen(d.route[i])
            val b = screen(d.route[(i + 1) % d.route.size])
            drawLine(ink, a, b, hairline, pathEffect = dashed)
        }
        d.route.forEachIndexed { i, w ->
            val isNext = selected && i == next && d.position.kind != EpistemicKind.Lost
            drawSquare(screen(w), half, palette.map, if (isNext) palette.accent else ink, if (isNext) regular else hairline)
        }
    }

    /**
     * A filled, outlined square around [center], [half] to the middle of the outline. Snapped to whole pixels so the
     * outline stays sharp. Returns the snapped centre.
     */
    private fun DrawScope.drawSquare(
        center: Offset,
        half: Float,
        fill: Color,
        ink: Color,
        stroke: Float,
    ): Offset {
        val outer = half * 2 + stroke
        val corner = Offset((center.x - outer / 2).roundToInt().toFloat(), (center.y - outer / 2).roundToInt().toFloat())
        drawRect(fill, corner, Size(outer, outer))
        drawRect(ink, corner + Offset(stroke / 2, stroke / 2), Size(outer - stroke, outer - stroke), style = Stroke(stroke))
        return corner + Offset(outer / 2, outer / 2)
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
                val px = (step * k * cam.pxPerMeter).toFloat()
                drawCircle(palette.line, px, p, style = Stroke(hairline))
                val (value, unit) = distanceParts(step * k)
                MapLabel(Run("$value $unit", text.valueSmall, Tone.Muted), p + Offset(0f, px), pad, centered = true)
            }
        }

    /** A return that is armed but not sent: dotted, in the action colour, with its length. */
    fun drawReturn(
        scope: DrawScope,
        plan: ReturnPlan,
        map: MissionMap,
    ): MapLabel =
        with(scope) {
            val from = screen(plan.from)
            val home = screen(map.home)
            drawLine(palette.accent, from, home, regular, pathEffect = LineStyle.Dotted.pathEffect(density))
            val (value, unit) = distanceParts(plan.distanceM)
            MapLabel(
                Run("Return home", text.bodyStrong, Tone.Text),
                (from + home) / 2f,
                pad * 2,
                detail = listOf(Run(value, text.valueSmall, Tone.Text), Run(unit, text.valueSmall, Tone.Muted)),
                emphasis = 1,
            )
        }

    /** Small boxes along a line, so labels keep off it without keeping off everything around it. */
    private fun alongLine(
        from: Offset,
        to: Offset,
    ): List<LabelBox> {
        val steps = ((to - from).getDistance() / pad).toInt().coerceAtLeast(1)
        return (0..steps).map { from + (to - from) * (it.toFloat() / steps) }.map {
            LabelBox(
                it.x - regular,
                it.y - regular,
                regular * 2,
                regular * 2,
            )
        }
    }

    /** One drone: error ring to scale, where it was last known to be, its course, then the symbol. Returns its label. */
    fun drawDrone(
        scope: DrawScope,
        d: DroneView,
        selected: Boolean,
        motion: Motion?,
        nowMs: Long,
        needsDecision: Boolean,
    ): MapLabel? =
        with(scope) {
            val pos = d.position.bestValue ?: return@with null
            val kind = d.position.kind
            val style = kind.style()
            val tone = palette.color(style.tone)
            val p = screen(pos)
            val symbol = uavBounds(p)

            val position = d.position
            var reach = symbol.width / 2
            val estimateClear = mutableListOf<LabelBox>()
            if (position is Epistemic.Extrapolated) {
                // Radius in metres, drawn to scale: the drone is somewhere in here.
                val ringPx = (position.uncertaintyM * cam.pxPerMeter).toFloat()
                reach = maxOf(reach, ringPx)
                drawCircle(palette.estimatedTint, ringPx, p)
                drawCircle(tone, ringPx, p, style = Stroke(hairline, pathEffect = LineStyle.Dotted.pathEffect(density)))
                motion?.lastFix?.let { fix ->
                    val at = screen(fix)
                    drawLine(tone, at, p, hairline, pathEffect = LineStyle.Dashed.pathEffect(density))
                    drawLastFix(at, palette)
                    // The jump from known to estimated is the point of the drawing, so no label may hide it.
                    estimateClear += uavBounds(at).toLabelBox()
                    estimateClear += alongLine(at, p)
                }
            }

            // Only a verified drone gets a line ahead: an estimate already has its velocity built in.
            val velocity = motion?.velocity?.takeIf { kind == EpistemicKind.Verified && it.length >= STILL_M_PER_S }
            val lineClear =
                if (velocity == null) {
                    emptyList()
                } else {
                    val end =
                        p + Offset(velocity.x.toFloat(), -velocity.y.toFloat()) * (MotionTracker.VECTOR_SECONDS * cam.pxPerMeter).toFloat()
                    drawLine(tone, p, end, regular)
                    alongLine(p, end)
                }
            drawUav(p, kind, palette)

            val measure = trustMeasure(position, nowMs)
            val detail =
                when {
                    // A healthy-looking drone that a decision names: say so in words.
                    kind == EpistemicKind.Verified && needsDecision -> listOf(Run("needs decision", text.small, Tone.Warn))
                    kind == EpistemicKind.Stale || kind == EpistemicKind.Lost ->
                        listOf(Run("Last seen", text.small, Tone.Muted), Run(measure.value, text.valueSmall, Tone.Text))
                    else -> listOf(Run(measure.value, text.valueSmall, Tone.Text), Run(measure.unit, text.valueSmall, Tone.Muted))
                }
            MapLabel(
                title = Run("D${d.id.number}", text.bodyStrong, Tone.Text),
                anchor = symbol.center,
                gap = reach + pad,
                // On a phone-sized map four chips would cover the routes: the symbol, the reading and the fleet list carry the state.
                chip = style.takeIf { kind != EpistemicKind.Verified && (selected || size.width >= chipRoom) },
                detail = detail,
                keepClear = listOf(symbol.toLabelBox()) + lineClear + estimateClear,
                emphasis =
                    when {
                        selected -> 3
                        kind != EpistemicKind.Verified || needsDecision -> 2
                        else -> 0
                    },
                selected = selected,
            )
        }

    /** A measured label: what to draw and how big it is. */
    private class Laid(
        val title: TextLayoutResult,
        val chip: TextLayoutResult?,
        val detail: List<TextLayoutResult>,
        val size: Size,
    )

    private fun measure(r: Run) = measurer.measure(r.text, r.style.copy(color = palette.color(r.tone)))

    private fun DrawScope.lay(l: MapLabel): Laid {
        val title = measure(l.title)
        val chip = l.chip?.let { measure(Run(it.word.uppercase(), text.label, it.tone)) }
        val detail = l.detail.map(::measure)
        val chipSize = chip?.let { chipSize(it) } ?: Size.Zero
        val first = title.size.width + if (chip == null) 0f else pad * 2 + chipSize.width
        val second = detail.sumOf { it.size.width } + pad * (detail.size - 1).coerceAtLeast(0)
        val height = maxOf(title.size.height.toFloat(), chipSize.height) + (detail.maxOfOrNull { it.size.height } ?: 0)
        return Laid(title, chip, detail, Size(maxOf(first, second) + pad * 2, height + pad * 2))
    }

    /** Places every label in one pass so none overlaps another label, a symbol, the zoom controls or the footer. */
    fun placeAndDrawLabels(
        scope: DrawScope,
        labels: List<MapLabel>,
        overlays: List<LabelBox>,
        margin: Float,
    ) = with(scope) {
        val laid = labels.map { lay(it) }
        val requests =
            labels.zip(laid).map { (l, t) -> LabelRequest(l.anchor.x, l.anchor.y, t.size.width, t.size.height, l.gap, l.centered) }
        val boxes = placeLabels(requests, size.width, size.height, obstacles = overlays + labels.flatMap { it.keepClear }, margin)
        labels.indices.forEach { i -> drawLabel(labels[i], laid[i], boxes[i]) }
    }

    private fun DrawScope.drawLabel(
        l: MapLabel,
        t: Laid,
        b: LabelBox,
    ) {
        // A label pushed away from its anchor gets a thin leader line, so it is never ambiguous whose it is.
        val near = Offset(l.anchor.x.coerceIn(b.left, b.right), l.anchor.y.coerceIn(b.top, b.bottom))
        val distance = (near - l.anchor).getDistance()
        if (!l.centered && distance > l.gap * 1.5f) {
            drawLine(palette.muted, l.anchor + (near - l.anchor) * (l.gap / distance), near, hairline)
        }
        // Whole pixels: text and the outline blur when a label lands between them.
        val left = b.left.roundToInt().toFloat()
        val top = b.top.roundToInt().toFloat()
        // The map colour behind the text, so a fence or ring line never runs through it.
        val fill = if (l.selected) palette.selected else palette.map
        drawRect(fill, Offset(left, top), t.size)
        if (l.selected) {
            val inset = Offset(hairline / 2, hairline / 2)
            drawRect(
                palette.accent,
                Offset(left, top) + inset,
                Size(t.size.width - hairline, t.size.height - hairline),
                style = Stroke(hairline),
            )
        }
        val chipSize = t.chip?.let { chipSize(it) } ?: Size.Zero
        val firstHeight =
            maxOf(
                t.title.size.height
                    .toFloat(),
                chipSize.height,
            )
        val x = left + pad
        val y = top + pad
        drawText(t.title, topLeft = Offset(x, y + (firstHeight - t.title.size.height) / 2))
        if (l.chip != null && t.chip != null) {
            drawChip(l.chip, t.chip, Offset(x + t.title.size.width + pad * 2, y), palette, fill)
        }
        var dx = x
        t.detail.forEach { run ->
            drawText(run, topLeft = Offset(dx, y + firstHeight))
            dx += run.size.width + pad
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
        val half = LinkLost.spacing.sm.toPx()
        pts.forEachIndexed { i, p ->
            val tone = if (i in outside) Tone.Danger else Tone.Accent
            val isSelected = i == draft.selected
            val fill = if (isSelected) palette.selected else palette.map
            val c = drawSquare(p, half, fill, palette.color(tone), if (isSelected) regular * 2 else regular)
            val number = measure(Run("${i + 1}", text.valueSmall, if (isSelected) Tone.Text else tone))
            drawText(
                number,
                topLeft =
                    Offset(
                        (c.x - number.size.width / 2f).roundToInt().toFloat(),
                        (c.y - number.size.height / 2f).roundToInt().toFloat(),
                    ),
            )
        }
    }
}
