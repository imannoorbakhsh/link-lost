package dev.linklost.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.LineStyle
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.Palette
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.color
import dev.linklost.designsystem.pathEffect
import dev.linklost.designsystem.style
import dev.linklost.designsystem.wash
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val GRID_M = 500.0
private const val ZOOM_STEP = 1.4

@Composable
fun MissionMapView(
    snapshot: ConsoleSnapshot,
    selected: DroneId?,
    onSelect: (DroneId) -> Unit,
    modifier: Modifier = Modifier,
    draft: RouteDraft? = null,
    onPlan: (UiIntent) -> Unit = {},
) {
    val palette = LinkLost.palette
    val small = LinkLost.text.small
    val strokes = LinkLost.strokes
    val spacing = LinkLost.spacing
    val target = LinkLost.density.minTarget
    val measurer = rememberTextMeasurer()
    var size by remember { mutableStateOf(Size.Zero) }
    var camera by remember { mutableStateOf<Camera?>(null) }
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
                }.semantics { contentDescription = mapDescription(snapshot) }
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
                            if (event.type == PointerEventType.Scroll) {
                                val change = event.changes.first()
                                val factor = if (change.scrollDelta.y < 0) ZOOM_STEP else 1 / ZOOM_STEP
                                camera = cam().zoomAt(factor, change.position.x, change.position.y, size.width, size.height)
                                change.consume()
                            }
                        }
                    }
                },
        ) {
            if (size.width <= 0f) return@Canvas
            val c = cam()
            val ctx = MapDrawContext(c, palette, measurer, small, strokes.hairline.toPx(), strokes.regular.toPx(), strokes.bold.toPx())
            ctx.drawBase(this, snapshot)
            // Selected drone first so its label gets the best spot; labels go on top of every marker.
            val labels =
                snapshot.drones
                    .sortedByDescending { it.id == selected }
                    .mapNotNull { ctx.drawDrone(this, it, it.id == selected, snapshot.nowMs) }
            ctx.drawDroneLabels(this, labels)
            draft?.let { ctx.drawDraft(this, it, snapshot.map.geofence) }
            ctx.drawScaleBar(this, spacing.lg.toPx())
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(spacing.sm),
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
    }
}

private fun mapDescription(s: ConsoleSnapshot): String =
    "Mission map. " +
        s.drones.joinToString(". ") { d ->
            val k = d.position.kind
            val age = d.position.ageMs(s.nowMs)?.let { ", last seen ${formatMmSs(it)} ago" } ?: ""
            "${d.callsign}: ${k.style().label}$age"
        }

private class PendingLabel(
    val text: String,
    val tone: Tone,
    val anchor: Offset,
    val markerRadius: Float,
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
            drawLine(palette.line, screen(Vec2(gx, 0.0)), screen(Vec2(gx, map.heightM)), hairline)
            gx += GRID_M
        }
        var gy = 0.0
        while (gy <= map.heightM) {
            drawLine(palette.line, screen(Vec2(0.0, gy)), screen(Vec2(map.widthM, gy)), hairline)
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
        drawPath(fence, palette.danger, style = Stroke(regular, pathEffect = LineStyle.Dashed.pathEffect(density)))
        label(this, "Geofence", screen(map.geofence.first()) + Offset(regular * 2, -labelHeight() - regular * 2), Tone.Danger)
        // Home
        val home = screen(map.home)
        val h = bold * 3
        drawRect(palette.text, Offset(home.x - h, home.y - h), Size(h * 2, h * 2), style = Stroke(regular))
        label(this, "Home", home + Offset(h * 2, -h), Tone.Text)
    }

    /** Draws route, ring, cone and marker; returns the label to place once all markers are down. */
    fun drawDrone(
        scope: DrawScope,
        d: DroneView,
        selected: Boolean,
        nowMs: Long,
    ): PendingLabel? =
        with(scope) {
            // Route and waypoints (plan, always known)
            val next = d.nextWaypoint.bestValue
            d.route.indices.forEach { i ->
                val a = screen(d.route[i])
                val b = screen(d.route[(i + 1) % d.route.size])
                drawLine(palette.muted, a, b, hairline, pathEffect = LineStyle.Dotted.pathEffect(density))
                val isNext = i == next && d.position.kind != EpistemicKind.Lost
                drawCircle(if (isNext) palette.accent else palette.muted, regular * 2, a, style = Stroke(if (isNext) bold else hairline))
            }

            val pos = d.position.bestValue ?: return@with null
            val style = d.position.kind.style()
            val tone = palette.color(style.tone)
            val effect = style.line.pathEffect(density)
            val p = screen(pos)
            val r = regular * 4

            // Uncertainty ring: radius in metres, drawn to scale.
            val position = d.position
            if (position is Epistemic.Extrapolated) {
                val ringPx = (position.uncertaintyM * cam.pxPerMeter).toFloat()
                drawCircle(palette.wash(style.tone), ringPx, p)
                drawCircle(tone, ringPx, p, style = Stroke(regular, pathEffect = effect))
            }

            // Heading cone (omitted when lost: we no longer know it).
            val heading = d.headingDeg.bestValue
            if (heading != null && d.position.kind != EpistemicKind.Lost) {
                val len = r * 4
                val cone = Path()
                cone.moveTo(p.x, p.y)
                for (delta in listOf(-22.0, 22.0)) {
                    val a = (heading + delta) * PI / 180
                    cone.lineTo(p.x + (sin(a) * len).toFloat(), p.y - (cos(a) * len).toFloat())
                }
                cone.close()
                drawPath(cone, palette.wash(style.tone))
                drawPath(cone, tone, style = Stroke(hairline, pathEffect = effect))
            }

            // Marker
            drawCircle(palette.bg, r, p)
            drawCircle(tone, r, p, style = Stroke(bold, pathEffect = effect))
            if (d.position.kind == EpistemicKind.Lost) {
                val x = r * 0.6f
                drawLine(tone, p + Offset(-x, -x), p + Offset(x, x), regular)
                drawLine(tone, p + Offset(x, -x), p + Offset(-x, x), regular)
            }
            if (selected) drawCircle(palette.accent, r * 1.9f, p, style = Stroke(bold))

            val age = d.position.ageMs(nowMs)
            val stateText =
                when {
                    // Short on the map (the roster and panel carry the full state); never colour alone.
                    position is Epistemic.Extrapolated -> "±${position.uncertaintyM.toInt()} m"
                    d.position.kind == EpistemicKind.Verified || age == null -> null
                    else -> "${style.label} ${formatMmSs(age)}"
                }
            PendingLabel(listOfNotNull("${d.id.number} ${d.callsign}", stateText).joinToString(" · "), style.tone, p, r)
        }

    /** Places all drone labels together so none overlaps another label or a marker. */
    fun drawDroneLabels(
        scope: DrawScope,
        labels: List<PendingLabel>,
    ) = with(scope) {
        val pad = hairline * 3
        val layouts = labels.map { measurer.measure(it.text, labelStyle.copy(color = palette.color(it.tone))) }
        val requests =
            labels.zip(layouts).map { (l, t) ->
                LabelRequest(l.anchor.x, l.anchor.y, t.size.width + pad * 2, t.size.height + pad * 2, gap = l.markerRadius * 2.2f)
            }
        val markers =
            labels.map { l -> l.markerRadius * 1.9f }.zip(labels) { rr, l ->
                LabelBox(
                    l.anchor.x - rr,
                    l.anchor.y - rr,
                    rr * 2,
                    rr * 2,
                )
            }
        val boxes = placeLabels(requests, size.width, size.height, obstacles = markers)
        labels.indices.forEach { i ->
            val b = boxes[i]
            val color = palette.color(labels[i].tone)
            drawRect(palette.surface, Offset(b.left, b.top), Size(b.width, b.height))
            drawRect(color, Offset(b.left, b.top), Size(b.width, b.height), style = Stroke(hairline))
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
            val r = regular * 4
            drawCircle(palette.bg, r, p)
            drawCircle(palette.color(tone), r, p, style = Stroke(if (i == draft.selected) bold * 2 else regular))
            label(this, "${i + 1}", p + Offset(r * 1.4f, -r * 2.4f), tone)
        }
    }

    fun drawScaleBar(
        scope: DrawScope,
        margin: Float,
    ) = with(scope) {
        val meters = listOf(100.0, 250.0, 500.0, 1_000.0, 2_000.0).lastOrNull { it * cam.pxPerMeter <= size.width / 4 } ?: 100.0
        val len = (meters * cam.pxPerMeter).toFloat()
        val y = size.height - margin
        drawLine(palette.text, Offset(margin, y), Offset(margin + len, y), regular)
        drawLine(palette.text, Offset(margin, y - regular * 2), Offset(margin, y), regular)
        drawLine(palette.text, Offset(margin + len, y - regular * 2), Offset(margin + len, y), regular)
        val text = if (meters >= 1_000) "${(meters / 1_000).toInt()} km" else "${meters.toInt()} m"
        label(this, text, Offset(margin, y - regular * 3 - labelHeight()), Tone.Text)
    }

    private fun labelHeight(): Float =
        measurer
            .measure("Ag", labelStyle)
            .size.height
            .toFloat()

    /** Plain label for static map features (geofence, home, scale bar). */
    fun label(
        scope: DrawScope,
        text: String,
        at: Offset,
        tone: Tone,
    ) = with(scope) {
        val layout = measurer.measure(text, labelStyle.copy(color = palette.color(tone)))
        // Keep labels inside the canvas: flip to the left of the anchor rather than clip.
        val origin =
            if (at.x + layout.size.width > size.width) Offset((at.x - layout.size.width - regular * 6).coerceAtLeast(0f), at.y) else at
        drawText(layout, topLeft = origin)
    }
}
