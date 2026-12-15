package dev.linklost.core.console

import dev.linklost.core.model.DroneId
import dev.linklost.core.sim.Scenario

/**
 * Reads a scripted fault scenario from JSON and validates it, collecting every problem with a clear message instead of
 * stopping at the first. A small hand-written parser (objects, arrays, strings, numbers, booleans, null): the core module
 * has no JSON dependency.
 *
 * ```json
 * { "name": "relay-outage", "title": "Relay outage", "description": "…",
 *   "events": [ { "atMs": 5000, "target": "relay", "fault": "linkDown", "durationMs": 30000, "hint": "…" } ] }
 * ```
 * Targets: `all`, `area` (GNSS jamming), `relay`, a drone's callsign or number.
 */
object ScenarioJson {
    sealed interface Result {
        data class Ok(
            val script: ScenarioScript,
        ) : Result

        data class Invalid(
            val errors: List<String>,
        ) : Result
    }

    /** The default fleet: drone ids and callsigns the targets refer to. */
    val defaultFleet: List<Pair<DroneId, String>> get() = Scenario.fleet

    const val MAX_HINT = 70
    private const val MAX_AT_MS = 3_600_000L
    private const val MAX_LATENCY_MS = 60_000.0
    private const val MAX_JITTER_MS = 10_000.0
    private val VALUE_KINDS = setOf(FaultKind.LossRate, FaultKind.Latency, FaultKind.Jitter, FaultKind.DuplicateRate, FaultKind.ClockOffset)
    private val NAME = Regex("[a-z0-9]+(-[a-z0-9]+)*")
    private val TOP_KEYS = setOf("name", "title", "description", "events")
    private val EVENT_KEYS = setOf("atMs", "target", "fault", "durationMs", "value", "hint")

    fun parse(
        json: String,
        fleet: List<Pair<DroneId, String>> = defaultFleet,
        relay: DroneId? = Scenario.RELAY,
    ): Result {
        val root =
            try {
                JsonReader(json).document()
            } catch (e: JsonSyntaxError) {
                return Result.Invalid(listOf(e.message ?: "malformed JSON"))
            }
        val errors = mutableListOf<String>()
        if (root !is Json.Obj) return Result.Invalid(listOf("the scenario must be a JSON object"))
        (root.fields.keys - TOP_KEYS).forEach { errors += "unknown field '$it' (expected: ${TOP_KEYS.joinToString()})" }
        val name = root.string("name", errors, required = true)
        if (name != null && !NAME.matches(name)) errors += "name '$name' must be lowercase words joined by '-', e.g. 'relay-outage'"
        val title = root.string("title", errors, required = true)
        val description = root.string("description", errors, required = false) ?: ""
        val events = root.fields["events"]
        val parsed =
            when {
                events == null -> {
                    errors += "missing field 'events'"
                    emptyList()
                }
                events !is Json.Arr -> {
                    errors += "'events' must be an array"
                    emptyList()
                }
                events.items.isEmpty() -> {
                    errors += "'events' must contain at least one event"
                    emptyList()
                }
                else -> events.items.mapIndexedNotNull { i, e -> event(i + 1, e, fleet, relay, errors) }
            }
        parsed.zipWithNext().forEachIndexed { i, (a, b) ->
            if (b.atMs <
                a.atMs
            ) {
                errors += "event ${i + 2}: atMs ${b.atMs} comes before ${a.atMs} of event ${i + 1}; events must be in time order"
            }
        }
        return if (errors.isEmpty() && name != null && title != null) {
            Result.Ok(ScenarioScript(name, title, description, parsed))
        } else {
            Result.Invalid(errors)
        }
    }

    private fun event(
        n: Int,
        json: Json,
        fleet: List<Pair<DroneId, String>>,
        relay: DroneId?,
        errors: MutableList<String>,
    ): FaultEvent? {
        if (json !is Json.Obj) {
            errors += "event $n: must be an object"
            return null
        }
        val before = errors.size
        val local = mutableListOf<String>()
        (json.fields.keys - EVENT_KEYS).forEach { local += "unknown field '$it' (expected: ${EVENT_KEYS.joinToString()})" }
        val atMs = json.long("atMs", local, required = true)
        if (atMs != null && atMs !in 0..MAX_AT_MS) local += "atMs must be between 0 and $MAX_AT_MS, got $atMs"
        val faultName = json.string("fault", local, required = true)
        val kind = faultName?.let { FaultKind.fromJson(it) }
        if (faultName != null && kind == null) {
            local += "unknown fault '$faultName' (expected one of: ${FaultKind.entries.joinToString { it.jsonName }})"
        }
        val targetName = json.string("target", local, required = true)
        val target = targetName?.let { resolveTarget(it, fleet, relay) }
        if (targetName != null && target == null) {
            local +=
                "unknown target '$targetName' (expected all, area, relay, or one of: ${fleet.joinToString {
                    "${it.second} (${it.first.number})"
                }})"
        }
        val duration = json.long("durationMs", local, required = false)
        if (duration != null && duration <= 0) local += "durationMs must be positive, got $duration"
        val value = json.double("value", local, required = false)
        val hint = json.string("hint", local, required = false)
        if (hint != null &&
            (hint.contains('\n') || hint.length > MAX_HINT)
        ) {
            local += "hint must be one line of at most $MAX_HINT characters"
        }
        if (kind != null && target != null) local += compatibility(kind, target, duration, value, relay)
        local.forEach { errors += "event $n: $it" }
        return if (errors.size == before && atMs != null && kind != null && target != null) {
            FaultEvent(atMs, target, kind, duration, value, hint)
        } else {
            null
        }
    }

    private fun resolveTarget(
        name: String,
        fleet: List<Pair<DroneId, String>>,
        relay: DroneId?,
    ): FaultTarget? =
        when (name.lowercase()) {
            "all" -> FaultTarget.All
            "area" -> FaultTarget.Area
            "relay" -> if (relay != null) FaultTarget.Relay else null
            else ->
                fleet
                    .firstOrNull { (id, callsign) -> callsign.equals(name, ignoreCase = true) || id.number.toString() == name }
                    ?.let { FaultTarget.Drone(it.first) }
        }

    /** What each fault needs and allows, so a typo in a scenario is caught before it runs. */
    private fun compatibility(
        kind: FaultKind,
        target: FaultTarget,
        duration: Long?,
        value: Double?,
        relay: DroneId?,
    ): List<String> {
        val problems = mutableListOf<String>()
        val name = kind.jsonName
        val linkFault = kind in setOf(FaultKind.LinkDown, FaultKind.UplinkDown, FaultKind.DownlinkDown)
        if (duration != null && !linkFault) problems += "durationMs is only used by linkDown, uplinkDown and downlinkDown, not '$name'"
        val needsValue = kind in VALUE_KINDS
        if (needsValue && value == null) problems += "'$name' needs a 'value'"
        if (!needsValue && value != null) problems += "'value' is only used by ${VALUE_KINDS.joinToString { it.jsonName }}, not '$name'"
        if (kind == FaultKind.LossRate &&
            value != null &&
            value !in 0.0..1.0
        ) {
            problems += "lossRate value must be between 0 and 1, got $value"
        }
        if (kind == FaultKind.Latency && value != null && value !in 0.0..MAX_LATENCY_MS) {
            problems += "latency value must be between 0 and ${MAX_LATENCY_MS.toLong()} ms, got $value"
        }
        if (kind == FaultKind.Jitter &&
            value != null &&
            value !in 0.0..MAX_JITTER_MS
        ) {
            problems += "jitter value must be between 0 and ${MAX_JITTER_MS.toLong()} ms"
        }
        if (kind == FaultKind.DuplicateRate &&
            value != null &&
            value !in 0.0..1.0
        ) {
            problems += "duplicateRate value must be between 0 and 1"
        }
        if (kind == FaultKind.ClockOffset && value != null && value !in -MAX_LATENCY_MS..MAX_LATENCY_MS) {
            problems += "clockOffset value must be between -${MAX_LATENCY_MS.toLong()} and ${MAX_LATENCY_MS.toLong()} ms"
        }
        val areaOnly = kind == FaultKind.GnssJam || kind == FaultKind.GnssJamClear
        if (areaOnly && target != FaultTarget.Area) problems += "'$name' affects the whole area: use target 'area'"
        if (!areaOnly &&
            target == FaultTarget.Area &&
            kind != FaultKind.Note
        ) {
            problems += "target 'area' is only for gnssJam and gnssJamClear"
        }
        if (kind == FaultKind.Reset && target != FaultTarget.All) problems += "'reset' clears everything: use target 'all'"
        val routing = kind == FaultKind.RouteViaRelay || kind == FaultKind.RouteDirect
        if (routing && (target == FaultTarget.Relay || (target as? FaultTarget.Drone)?.id == relay)) {
            problems += "the relay cannot route through itself"
        }
        return problems
    }

    // ---------------- a small JSON reader ----------------

    private sealed interface Json {
        data class Obj(
            val fields: Map<String, Json>,
        ) : Json

        data class Arr(
            val items: List<Json>,
        ) : Json

        data class Str(
            val value: String,
        ) : Json

        data class Num(
            val text: String,
        ) : Json

        data class Bool(
            val value: Boolean,
        ) : Json

        data object Null : Json
    }

    private fun Json.Obj.string(
        key: String,
        errors: MutableList<String>,
        required: Boolean,
    ): String? =
        when (val v = fields[key]) {
            null -> null.also { if (required) errors += "missing field '$key'" }
            is Json.Str -> v.value
            else -> null.also { errors += "'$key' must be a string" }
        }

    private fun Json.Obj.long(
        key: String,
        errors: MutableList<String>,
        required: Boolean,
    ): Long? =
        when (val v = fields[key]) {
            null -> null.also { if (required) errors += "missing field '$key'" }
            is Json.Num -> v.text.toLongOrNull() ?: null.also { errors += "'$key' must be a whole number of milliseconds, got ${v.text}" }
            else -> null.also { errors += "'$key' must be a number" }
        }

    private fun Json.Obj.double(
        key: String,
        errors: MutableList<String>,
        required: Boolean,
    ): Double? =
        when (val v = fields[key]) {
            null -> null.also { if (required) errors += "missing field '$key'" }
            is Json.Num -> v.text.toDouble()
            else -> null.also { errors += "'$key' must be a number" }
        }

    private class JsonSyntaxError(
        message: String,
    ) : Exception(message)

    /** Recursive descent over the text, tracking line and column for every error. */
    private class JsonReader(
        private val text: String,
    ) {
        private var pos = 0

        fun document(): Json {
            val v = value()
            skipSpace()
            if (pos < text.length) fail("unexpected '${text[pos]}' after the end of the document")
            return v
        }

        private fun value(): Json {
            skipSpace()
            if (pos >= text.length) fail("unexpected end of input, expected a value")
            return when (val c = text[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> Json.Str(str())
                't' -> literal("true", Json.Bool(true))
                'f' -> literal("false", Json.Bool(false))
                'n' -> literal("null", Json.Null)
                else -> if (c == '-' || c.isDigit()) num() else fail("unexpected '$c', expected a value")
            }
        }

        private fun obj(): Json.Obj {
            pos++
            val fields = linkedMapOf<String, Json>()
            skipSpace()
            if (peek() == '}') return Json.Obj(fields).also { pos++ }
            while (true) {
                skipSpace()
                if (peek() != '"') fail("expected a field name in double quotes")
                val key = str()
                if (key in fields) fail("duplicate field '$key'")
                skipSpace()
                expect(':')
                fields[key] = value()
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> return Json.Obj(fields).also { pos++ }
                    else -> fail("expected ',' or '}' after field '$key'")
                }
            }
        }

        private fun arr(): Json.Arr {
            pos++
            val items = mutableListOf<Json>()
            skipSpace()
            if (peek() == ']') return Json.Arr(items).also { pos++ }
            while (true) {
                items += value()
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> return Json.Arr(items).also { pos++ }
                    else -> fail("expected ',' or ']' in an array")
                }
            }
        }

        private fun str(): String {
            pos++
            val sb = StringBuilder()
            while (true) {
                if (pos >= text.length) fail("unterminated string")
                when (val c = text[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) fail("unterminated escape")
                        when (val e = text[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                val hex = text.substring(pos, minOf(pos + 4, text.length))
                                val code = hex.takeIf { it.length == 4 }?.toIntOrNull(16) ?: fail("bad \\u escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("unknown escape '\\$e'")
                        }
                    }
                    '\n' -> fail("line break inside a string")
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Json.Num {
            val start = pos
            if (peek() == '-') pos++
            while (pos < text.length && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
            val raw = text.substring(start, pos)
            if (raw.toDoubleOrNull() == null) fail("'$raw' is not a number")
            return Json.Num(raw)
        }

        private fun literal(
            word: String,
            v: Json,
        ): Json {
            if (!text.startsWith(word, pos)) fail("unexpected '${text[pos]}', expected a value")
            pos += word.length
            return v
        }

        private fun expect(c: Char) {
            if (peek() != c) fail("expected '$c'")
            pos++
        }

        private fun peek(): Char? = text.getOrNull(pos)

        private fun skipSpace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun fail(message: String): Nothing {
            val before = text.substring(0, minOf(pos, text.length))
            val line = before.count { it == '\n' } + 1
            val column = before.length - (before.lastIndexOf('\n') + 1) + 1
            throw JsonSyntaxError("line $line, column $column: $message")
        }
    }
}
