package dev.linklost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.DroneView
import dev.linklost.core.console.Severity
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.EpistemicPolicy
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.formatMmSs
import dev.linklost.designsystem.ActionRow
import dev.linklost.designsystem.DecisionAction
import dev.linklost.designsystem.DecisionRow
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.Emphasis
import dev.linklost.designsystem.EpistemicBadge
import dev.linklost.designsystem.ExpiredStyle
import dev.linklost.designsystem.FactRow
import dev.linklost.designsystem.FocalHeader
import dev.linklost.designsystem.FocalTone
import dev.linklost.designsystem.Glyph
import dev.linklost.designsystem.GlyphIcon
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LlButton
import dev.linklost.designsystem.LlText
import dev.linklost.designsystem.Measure
import dev.linklost.designsystem.Progress
import dev.linklost.designsystem.Reading
import dev.linklost.designsystem.ReconnectChange
import dev.linklost.designsystem.ReconnectPanel
import dev.linklost.designsystem.ReviewPanel
import dev.linklost.designsystem.ReviewStep
import dev.linklost.designsystem.SectionHeader
import dev.linklost.designsystem.SlideToCommit
import dev.linklost.designsystem.TelemetryValue
import dev.linklost.designsystem.TextRole
import dev.linklost.designsystem.Tone
import dev.linklost.designsystem.TrustLine
import dev.linklost.designsystem.UnansweredCommand
import dev.linklost.designsystem.ageMeasure
import dev.linklost.designsystem.bottomHairline
import dev.linklost.designsystem.style
import dev.linklost.designsystem.trustMeasure
import kotlin.math.roundToInt

// Right rail, "what to do": one focal message, the decisions that follow from it, then facts about the selected drone.

private val growth = Measure("+${EpistemicPolicy.UNCERTAINTY_GROWTH_M_PER_S.roundToInt()}", "m/s")

/** Everything in the right rail except the dock. An armed command replaces it: reviewing is the only thing left to do. */
@Composable
internal fun ActContent(
    s: ConsoleSnapshot,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    motion: Motion?,
) {
    val drone = ui.selected?.let(s::drone)
    val staged = ui.staged
    if (staged != null && drone != null && staged.droneId == drone.id) {
        ArmedReview(s, drone, staged.kind, ui, onIntent, motion)
        return
    }
    val critical = s.decisions.filter { it.severity == Severity.Critical }
    val reconnect = s.decisions.filter { it.reconnect != null }
    val others = s.decisions - critical.toSet() - reconnect.toSet()
    when {
        critical.isNotEmpty() -> critical.forEach { CriticalCard(s, it, onIntent) }
        reconnect.isEmpty() -> Situation(s)
    }
    if (reconnect.isNotEmpty()) ReconnectCards(s, reconnect, onIntent)
    if (others.isNotEmpty()) {
        if (critical.isEmpty()) SectionHeader("Next: decisions waiting · ${others.size}")
        others.forEach { OtherCard(s, it, onIntent, compact = critical.isNotEmpty()) }
    }
    if (drone == null) return
    val planning = ui.routeDraft?.droneId == drone.id
    if (planning) MissionPlan(s, drone, ui, onIntent)
    SelectedFacts(s, drone, motion)
    if (!planning) MissionPlan(s, drone, ui, onIntent)
}

// ---------- focal messages ----------

/** No critical decision: how much of the picture is current, in one line. */
@Composable
private fun Situation(s: ConsoleSnapshot) {
    val kinds = s.drones.map { it.position.kind }
    val tone =
        when {
            EpistemicKind.Lost in kinds -> FocalTone.Lost
            kinds.all { it == EpistemicKind.Verified } -> FocalTone.Calm
            else -> FocalTone.Estimated
        }
    val waiting = s.decisions.size
    FocalHeader(
        "Situation",
        situationHeadline(s.drones),
        tone,
        Modifier.testTag("situation"),
        meta = {
            LlText(if (waiting == 0) "no decisions waiting" else "$waiting waiting", role = TextRole.Small, tone = Tone.Muted)
        },
    ) {
        val oldest = oldestReportMs(s)
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            when {
                oldest == null -> LlText("Waiting for the first reports")
                else -> {
                    LlText("All ${s.drones.size} reported within")
                    Reading(ageMeasure(oldest).copy(unit = if (oldest < EpistemicPolicy.VERIFIED_MAX_AGE_MS) "s" else "min"))
                }
            }
        }
    }
}

/** Lost contact: how long, then one row of actions per drone. One cause for the whole fleet also gets actions for all. */
@Composable
private fun CriticalCard(
    s: ConsoleSnapshot,
    card: DecisionCard,
    onIntent: (UiIntent) -> Unit,
) {
    fun resolve(choice: DecisionChoice) = onIntent(UiIntent.Resolve(card, choice))

    val drones = card.droneIds.mapNotNull(s::drone)
    val silentSince = drones.mapNotNull { it.lastReceivedAtMs }.minOrNull()
    val wholeFleet = drones.size == s.drones.size && drones.size > 1
    Column(Modifier.fillMaxWidth().testTag("decision-${card.id}")) {
        FocalHeader(
            "Decision queue · ${s.decisions.size}",
            if (drones.size == 1) "Link lost · D${drones.single().id.number}" else "Link lost · ${drones.size} aircraft",
            FocalTone.Lost,
            figure = silentSince?.let { formatMmSs(s.nowMs - it) },
            meta = {
                Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
                    LlText("raised", role = TextRole.Small, tone = Tone.Muted)
                    LlText(formatMmSs(s.nowMs - card.createdAtMs), role = TextRole.ValueSmall)
                    LlText("ago", role = TextRole.Small, tone = Tone.Muted)
                }
            },
        ) { LlText(card.title) }
        SectionHeader(if (wholeFleet) "Next: one command for all, or one by one" else "Next: one decision per aircraft")
        if (wholeFleet) {
            ActionRow(
                card.choices.filterIsInstance<DecisionChoice.IssueAll>().mapIndexed { i, c ->
                    DecisionAction(c.label, { resolve(c) }, recommended = i == 0)
                },
                Modifier.bottomHairline().padding(start = LinkLost.spacing.lg, end = LinkLost.spacing.lg, bottom = LinkLost.spacing.md),
            )
        }
        drones.forEach { d ->
            val choices =
                card.choices.filter {
                    it is DecisionChoice.Issue || (it is DecisionChoice.IssueFor && it.droneId == d.id)
                }
            DecisionRow(
                name = "D${d.id.number}",
                position = d.position,
                nowMs = s.nowMs,
                // The whole fleet shares one cause, already in the header; repeating it four times would push rows off screen.
                reason = if (wholeFleet) null else positionReason(d, s),
                growth = growth.takeIf { !wholeFleet && d.position is Epistemic.Extrapolated },
                actions =
                    choices
                        .mapNotNull { c ->
                            c.kind?.let { c to it }
                        }.filter { (_, kind) -> kind in linkLossActions }
                        .mapIndexed { i, (c, kind) ->
                            DecisionAction(
                                if (kind == CommandKind.ReturnHome) kind.label else kind.shortLabel,
                                { resolve(c) },
                                recommended = !wholeFleet && i == 0,
                                enabled = !s.commands.isPending(d.id, kind),
                            )
                        },
                modifier = Modifier.testTag("decision-${card.id}-drone-${d.id.number}"),
            )
        }
        DismissRow({ resolve(DecisionChoice.Dismiss) })
    }
}

/** The two that answer a lost link. Resume is also possible, from the command dock. */
private val linkLossActions = setOf(CommandKind.ReturnHome, CommandKind.HoldPosition)

private val DecisionChoice.kind: CommandKind?
    get() =
        when (this) {
            is DecisionChoice.Issue -> kind
            is DecisionChoice.IssueAll -> kind
            is DecisionChoice.IssueFor -> kind
            is DecisionChoice.Retry, DecisionChoice.Dismiss -> null
        }

@Composable
private fun DismissRow(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().bottomHairline().padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.xs),
        horizontalArrangement = Arrangement.End,
    ) { LlButton("Dismiss", onClick, emphasis = Emphasis.Quiet) }
}

/** Links that came back one after another each raise a card; they are one message to the operator, so they share one panel. */
@Composable
private fun ReconnectCards(
    s: ConsoleSnapshot,
    cards: List<DecisionCard>,
    onIntent: (UiIntent) -> Unit,
) {
    val reports = cards.mapNotNull { it.reconnect }
    ReconnectPanel(
        downFor = formatMmSs(reports.maxOf { it.linkDownMs }),
        backAt = formatMmSs(cards.maxOf { it.createdAtMs }),
        changes =
            reports.flatMap { it.drones }.map { d ->
                ReconnectChange(
                    key = d.callsign,
                    name = "D${d.droneId.number}",
                    drift = d.driftDirection?.let { Measure("${d.driftM.roundToInt()}", "m ${it.name}") } ?: Measure("as estimated", ""),
                    driftSpoken = d.driftLabel(),
                    battery = "${d.batteryBeforePct.roundToInt()}→${d.batteryAfterPct.roundToInt()}",
                    batteryChange = d.batteryLabel(),
                )
            },
        unanswered =
            reports.flatMap { it.expired }.distinct().map { e ->
                val command = s.commands.lastOrNull { it.droneId == e.droneId && it.kind == e.kind && it.status == CommandStatus.TimedOut }
                val style = command?.style() ?: CommandStatus.TimedOut.style()
                UnansweredCommand(
                    "${e.kind.label} · D${e.droneId.number}",
                    if (style == ExpiredStyle) "waited too long for the link" else "check the drone's mode before repeating",
                    style,
                )
            },
        onDismiss = { cards.forEach { onIntent(UiIntent.Resolve(it, DecisionChoice.Dismiss)) } },
        modifier = Modifier.testTag("decision-${cards.first().id}"),
    )
}

/** Any other decision. [compact] under a critical one: title and actions on one line, so nothing is pushed off screen. */
@Composable
private fun OtherCard(
    s: ConsoleSnapshot,
    card: DecisionCard,
    onIntent: (UiIntent) -> Unit,
    compact: Boolean,
) {
    val rail = Modifier.fillMaxWidth().bottomHairline().testTag("decision-${card.id}")

    fun enabled(c: DecisionChoice) = c.kind?.let { !s.commands.isPending(card.droneId, it) } ?: true

    fun resolve(c: DecisionChoice) = onIntent(UiIntent.Resolve(card, c))
    if (compact) {
        Row(
            rail.padding(start = LinkLost.spacing.lg, end = LinkLost.spacing.sm, top = LinkLost.spacing.sm, bottom = LinkLost.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LlText(card.title, Modifier.weight(1f), TextRole.Small, maxLines = 2)
            card.choices.forEach { c ->
                val emphasis = if (c == DecisionChoice.Dismiss) Emphasis.Quiet else Emphasis.Secondary
                LlButton(c.kind?.shortLabel ?: c.label, { resolve(c) }, emphasis = emphasis, enabled = enabled(c))
            }
        }
        return
    }
    Column(
        rail.padding(horizontal = LinkLost.spacing.lg, vertical = LinkLost.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Warning, if (card.severity == Severity.Info) Tone.Muted else Tone.Warn)
            LlText(card.title, role = TextRole.BodyStrong)
        }
        if (card.detail.isNotEmpty()) LlText(card.detail, role = TextRole.Small, tone = Tone.Muted)
        // Core lists the safest command first. Retry is never recommended: the drone may already have acted on the first one.
        val recommended = card.choices.firstOrNull { it.kind != null }
        ActionRow(
            card.choices.map { DecisionAction(it.label, { resolve(it) }, recommended = it == recommended, enabled = enabled(it)) },
            Modifier.padding(top = LinkLost.spacing.xs),
        )
    }
}

// ---------- armed ----------

@Composable
private fun ArmedReview(
    s: ConsoleSnapshot,
    d: DroneView,
    kind: CommandKind,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
    motion: Motion?,
) {
    val reachable = d.reachable
    val queueSeconds = CommandLifecycle.QUEUE_EXPIRY_MS / 1_000
    val verb = kind.label.lowercase()
    val notVerified = d.position.kind != EpistemicKind.Verified
    ReviewPanel(
        eyebrow = if (reachable) "Armed · not yet sent" else "Armed · not yet queued",
        headline = "${kind.label} → Drone ${d.id.number}",
        summary =
            if (reachable) Progress("Link up · sends at once") else Progress("No link · will queue, expires after", queueSeconds),
        commitLabel = if (reachable) "Send $verb" else "Queue $verb",
        onCommit = { onIntent(if (ui.density == DensityMode.Glove) UiIntent.IssueNow(kind) else UiIntent.ConfirmStaged) },
        onCancel = { onIntent(UiIntent.Cancel) },
        // Only the states this command can still pass through: with a link there is no queue to wait in.
        steps =
            listOfNotNull(
                ReviewStep(CommandStatus.Queued.style(), Progress("until link returns, max", queueSeconds)).takeIf { !reachable },
                ReviewStep(CommandStatus.Sent.style(), Progress("waits for reply, max", CommandLifecycle.ACK_TIMEOUT_MS / 1_000)),
                ReviewStep(CommandStatus.Acknowledged.style(), Progress("drone confirmed")),
                ReviewStep(CommandStatus.TimedOut.style(), Progress("outcome unknown")),
                ReviewStep(CommandStatus.Failed.style(), Progress("drone refused")),
                ReviewStep(ExpiredStyle, Progress("never sent")).takeIf { !reachable },
            ),
        uncertain = {
            FactRow("Start position") { EpistemicBadge(d.position) }
            FactRow(if (d.position is Epistemic.Extrapolated) "Position error" else "Last report") {
                Reading(trustMeasure(d.position, s.nowMs))
            }
            if (d.position is Epistemic.Extrapolated) FactRow("Error growth") { Reading(growth) }
        },
        plan = {
            val approx = if (notVerified) "≈ " else ""
            when (kind) {
                CommandKind.ReturnHome ->
                    returnPlan(d, s.map, motion)?.let { plan ->
                        val (value, unit) = distanceParts(plan.distanceM)
                        FactRow("Route home") { Reading(Measure(approx + value, unit)) }
                        if (plan.seconds != null) {
                            FactRow("Time at current speed") { Reading(Measure(approx + formatMmSs(plan.seconds * 1_000), "min")) }
                        }
                        FactRow("Geofence") {
                            LlText(
                                approx + if (plan.leavesGeofence) "leaves it" else "clear",
                                role = TextRole.Value,
                                tone = if (plan.leavesGeofence) Tone.Warn else Tone.Text,
                            )
                        }
                    }
                CommandKind.ResumeRoute ->
                    d.nextWaypoint.bestValue?.let { FactRow("Next waypoint") { Reading(Measure("$approx${it + 1}/${d.route.size}", "")) } }
                CommandKind.HoldPosition, CommandKind.UploadRoute ->
                    FactRow("Holds at") { LlText("its position when the command arrives", role = TextRole.Small) }
            }
            TelemetryValue("Battery now", d.batteryPct, s.nowMs, { "${it.roundToInt()}" }, unit = "%")
        },
        modifier = Modifier.testTag("staged-confirm"),
    )
}

// ---------- selected drone ----------

@Composable
private fun SelectedFacts(
    s: ConsoleSnapshot,
    d: DroneView,
    motion: Motion?,
) {
    SectionHeader("Drone ${d.id.number} ${d.callsign} · selected")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = LinkLost.spacing.lg).testTag("telemetry"),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
    ) {
        TelemetryValue("East", d.position, s.nowMs, { "${it.x.roundToInt()}" }, showStatusLine = false, unit = "m")
        TelemetryValue("North", d.position, s.nowMs, { "${it.y.roundToInt()}" }, showStatusLine = false, unit = "m")
        if (motion != null) {
            val speed = groundSpeed(d.position, motion)
            TelemetryValue("Ground speed", speed, s.nowMs, { "${(it * 10).roundToInt() / 10.0}" }, showStatusLine = false, unit = "m/s")
        }
        TrustLine(d.position, s.nowMs)
        // These share one packet: when they agree, say "Stale · Last seen" once, not five times.
        val packet = listOf(d.headingDeg, d.altitudeM, d.batteryPct, d.mode, d.gnssFix)
        val each = packet.map { it.kind to it.lastSeenAtMs }.distinct().size > 1
        TelemetryValue("Altitude", d.altitudeM, s.nowMs, { "${it.roundToInt()}" }, showStatusLine = each, unit = "m")
        TelemetryValue(
            "Heading",
            d.headingDeg,
            s.nowMs,
            { "${it.roundToInt() % 360}".padStart(3, '0') },
            showStatusLine = each,
            unit = "°",
        )
        TelemetryValue("Battery", d.batteryPct, s.nowMs, { "${it.roundToInt()}" }, showStatusLine = each, unit = "%")
        TelemetryValue("Mode", d.mode, s.nowMs, { it.label }, showStatusLine = each)
        TelemetryValue("GNSS", d.gnssFix, s.nowMs, { if (it) "fix" else "no fix" }, showStatusLine = each)
        if (!each) TrustLine(d.batteryPct, s.nowMs, " (all five readings)")
    }
}

/** Plan, review, send: edits stay local until sent; the upload then follows the normal command states. */
@Composable
private fun MissionPlan(
    s: ConsoleSnapshot,
    d: DroneView,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    SectionHeader("Mission plan")
    Column(
        Modifier.fillMaxWidth().padding(start = LinkLost.spacing.lg, end = LinkLost.spacing.lg, bottom = LinkLost.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.sm),
    ) {
        val draft = ui.routeDraft?.takeIf { it.droneId == d.id }
        val lastUpload = s.commands.lastOrNull { it.droneId == d.id && it.kind == CommandKind.UploadRoute }
        if (lastUpload != null) UploadStatus(lastUpload.kind, lastUpload.status)
        when {
            draft == null -> {
                LlText("${d.route.size} waypoints in the current route.", role = TextRole.Small, tone = Tone.Muted)
                LlButton("Edit route", { onIntent(UiIntent.PlanStart(d.id, d.route)) }, Modifier.fillMaxWidth().testTag("plan-edit"))
            }
            draft.reviewing -> PlanReview(s, d, draft, ui, onIntent)
            else -> PlanEdit(s, draft, onIntent)
        }
    }
}

@Composable
private fun PlanSummary(
    s: ConsoleSnapshot,
    draft: RouteDraft,
) {
    val (length, unit) = distanceParts(draft.loopLengthM)
    LlText(
        "${draft.waypoints.size} waypoints · $length $unit loop",
        role = TextRole.BodyStrong,
        modifier = Modifier.testTag("plan-summary"),
    )
    val outside = draft.outside(s.map.geofence)
    if (outside.isNotEmpty()) {
        LlText(
            "Outside the geofence: waypoint ${outside.joinToString { "${it + 1}" }}. The drone would refuse this route.",
            role = TextRole.Small,
            tone = Tone.Danger,
            modifier = Modifier.testTag("plan-outside"),
        )
    }
}

@Composable
private fun PlanEdit(
    s: ConsoleSnapshot,
    draft: RouteDraft,
    onIntent: (UiIntent) -> Unit,
) {
    PlanSummary(s, draft)
    LlText("Tap the map to add a waypoint. Drag a waypoint to move it.", role = TextRole.Small, tone = Tone.Muted)
    val selected = draft.selected
    LlButton(
        if (selected != null) "Delete waypoint ${selected + 1}" else "Delete waypoint (select one)",
        { onIntent(UiIntent.PlanDeleteSelected) },
        Modifier.fillMaxWidth().testTag("plan-delete"),
        enabled = selected != null,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(LinkLost.density.gap)) {
        LlButton("Cancel", { onIntent(UiIntent.PlanCancel) }, Modifier.weight(1f).testTag("plan-cancel"))
        LlButton(
            "Review",
            { onIntent(UiIntent.PlanReview(true)) },
            Modifier.weight(1f).testTag("plan-review"),
            emphasis = Emphasis.Primary,
            enabled = draft.waypoints.isNotEmpty(),
        )
    }
}

/** Exactly what will be sent. */
@Composable
private fun PlanReview(
    s: ConsoleSnapshot,
    d: DroneView,
    draft: RouteDraft,
    ui: ConsoleUiState,
    onIntent: (UiIntent) -> Unit,
) {
    PlanSummary(s, draft)
    val fence = s.map.geofence
    val outside = draft.outside(fence)
    Column(Modifier.fillMaxWidth().testTag("plan-review-list"), verticalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs)) {
        draft.waypoints.forEachIndexed { i, p ->
            LlText(
                "${i + 1}  E ${p.x.roundToInt()} m · N ${p.y.roundToInt()} m" + if (i in outside) "  outside" else "",
                role = TextRole.ValueSmall,
                tone = if (i in outside) Tone.Danger else Tone.Text,
            )
        }
    }
    if (!d.reachable) {
        val seconds = CommandLifecycle.QUEUE_EXPIRY_MS / 1_000
        LlText("No link: the route will queue and expire after $seconds s.", role = TextRole.Small, tone = Tone.Warn)
    }
    val canSend = draft.canSend(fence)
    if (ui.density == DensityMode.Glove) {
        SlideToCommit("send route", { onIntent(UiIntent.PlanSend(fence)) }, enabled = canSend)
    } else {
        LlButton(
            "Send route to ${d.callsign}",
            { onIntent(UiIntent.PlanSend(fence)) },
            Modifier.fillMaxWidth().testTag("plan-send"),
            emphasis = Emphasis.Primary,
            enabled = canSend,
        )
    }
    LlButton("Back to editing", { onIntent(UiIntent.PlanReview(false)) }, Modifier.fillMaxWidth().testTag("plan-back"))
}

@Composable
private fun UploadStatus(
    kind: CommandKind,
    status: CommandStatus,
) {
    val style = status.style()
    Row(
        Modifier.testTag("command-status-${kind.label}"),
        horizontalArrangement = Arrangement.spacedBy(LinkLost.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(style.glyph, style.tone)
        LlText("${kind.label}: ${style.label}", role = TextRole.Small, tone = style.tone)
    }
}
