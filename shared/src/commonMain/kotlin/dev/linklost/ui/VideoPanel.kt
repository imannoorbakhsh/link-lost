package dev.linklost.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.linklost.core.console.VideoFrame
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.ageMs
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.MissionMap
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.Reading
import dev.linklost.designsystem.StateChip
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.ageMeasure
import dev.linklost.designsystem.color
import dev.linklost.designsystem.scrim
import dev.linklost.designsystem.style
import dev.linklost.designsystem.styledOutline
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Width of ground the simulated camera sees, in metres. */
private const val FOOTPRINT_M = 600.0

/** What the operator should read off the panel for each trust level. */
fun videoStateText(
    video: Epistemic<VideoFrame>,
    nowMs: Long,
): String {
    val age = video.ageMs(nowMs)?.let(::formatMmSs)
    return when (video.kind) {
        EpistemicKind.Verified -> "LIVE · simulated feed"
        EpistemicKind.Stale, EpistemicKind.Extrapolated -> "STILL FRAME · $age old"
        EpistemicKind.Lost -> if (age == null) "NO VIDEO · never received" else "NO VIDEO · last frame $age ago"
    }
}

/**
 * Simulated downward camera: a heading-up slice of the terrain under the drone. Live while frames
 * arrive; the last frame frozen, dimmed and aged when stale; nothing but its age when lost.
 * No reticle or targeting overlay, by design.
 */
@Composable
fun VideoPanel(
    video: Epistemic<VideoFrame>,
    map: MissionMap,
    nowMs: Long,
    modifier: Modifier = Modifier,
    caption: String? = null,
) {
    val palette = LinkLost.palette
    val style = video.kind.style()
    val state = videoStateText(video, nowMs)
    val frame = video.bestValue.takeIf { video.kind != EpistemicKind.Lost }
    Column(modifier.fillMaxWidth().testTag("video-panel"), verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm)) {
        if (caption != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LlText(caption, Modifier.weight(1f), TextRole.Small, maxLines = 1)
                video.ageMs(nowMs)?.let { Reading(ageMeasure(it), small = true) }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(palette.map)
                .styledOutline(
                    if (video.kind == EpistemicKind.Verified) palette.line else palette.color(style.tone),
                    LinkLost.strokes.hairline,
                    LinkLost.radii.md,
                    style.line,
                ).semantics { contentDescription = "Camera: $state" },
        ) {
            if (frame != null) {
                val hairline = LinkLost.strokes.hairline
                Canvas(Modifier.fillMaxSize()) {
                    clipRect {
                        drawTerrain(
                            frame,
                            map,
                            size.width,
                            size.height,
                            // In the feed the terrain IS the content, so it uses the readable muted tone,
                            // not the decorative contour token (near-invisible at night by design).
                            palette.muted,
                            palette.line,
                            palette.text,
                            hairline.toPx(),
                        )
                    }
                    if (video.kind != EpistemicKind.Verified) drawRect(palette.scrim())
                }
            }
            StateChip(
                style,
                Modifier
                    .align(Alignment.TopStart)
                    .padding(LinkLost.spacing.sm)
                    .background(palette.map)
                    .testTag("video-state"),
                word =
                    if (video.kind == EpistemicKind.Lost) {
                        "No video"
                    } else if (video.kind == EpistemicKind.Verified) {
                        "Live"
                    } else {
                        "Frozen"
                    },
                spoken = state,
            )
        }
    }
}

/** Contours, grid and routes around [frame], rotated so the drone's heading points up. */
private fun DrawScope.drawTerrain(
    frame: VideoFrame,
    map: MissionMap,
    w: Float,
    h: Float,
    contour: Color,
    grid: Color,
    home: Color,
    stroke: Float,
) {
    val scale = w / FOOTPRINT_M
    val a = -frame.headingDeg * PI / 180
    val ca = cos(a)
    val sa = sin(a)

    fun project(p: Vec2): Offset {
        val dx = p.x - frame.center.x
        val dy = p.y - frame.center.y
        val rx = dx * ca - dy * sa
        val ry = dx * sa + dy * ca
        return Offset((w / 2 + rx * scale).toFloat(), (h / 2 - ry * scale).toFloat())
    }
    val reach = FOOTPRINT_M
    map.contours.forEach { c ->
        c.segments.forEach { (p, q) ->
            if (p.distanceTo(frame.center) < reach) drawLine(contour, project(p), project(q), stroke * 2)
        }
    }
    var gx = (frame.center.x / 100).toInt() * 100.0 - reach
    while (gx <= frame.center.x + reach) {
        drawLine(grid, project(Vec2(gx, frame.center.y - reach)), project(Vec2(gx, frame.center.y + reach)), stroke)
        gx += 100.0
    }
    var gy = (frame.center.y / 100).toInt() * 100.0 - reach
    while (gy <= frame.center.y + reach) {
        drawLine(grid, project(Vec2(frame.center.x - reach, gy)), project(Vec2(frame.center.x + reach, gy)), stroke)
        gy += 100.0
    }
    if (map.home.distanceTo(frame.center) < reach) drawCircle(home, stroke * 6, project(map.home))
}
