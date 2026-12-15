package dev.linklost.core

import dev.linklost.core.console.BuiltInScenarios
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.console.ScenarioJson
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScenarioJsonTest {
    private fun errors(json: String): List<String> =
        (ScenarioJson.parse(json) as? ScenarioJson.Result.Invalid)?.errors ?: error("expected invalid: $json")

    private fun scenario(events: String) = """{ "name": "t", "title": "T", "events": [ $events ] }"""

    private fun oneError(
        events: String,
        contains: String,
    ) {
        val e = errors(scenario(events))
        assertTrue(e.any { contains in it }, "expected an error containing '$contains', got $e")
    }

    @Test
    fun everyBuiltInScenarioIsValid() {
        assertEquals(listOf("guided", "relay-outage", "sensor-faults"), BuiltInScenarios.all.map { it.name })
    }

    @Test
    fun theGuidedScenarioStillDrivesTheSameChaosActions() {
        val actions = BuiltInScenarios.guided.events.flatMap { it.toActions() }
        assertEquals(
            listOf(ConsoleAction.ResetChaos, ConsoleAction.DropLink, ConsoleAction.SetGnssJammed(true), ConsoleAction.SetGnssJammed(false)),
            actions,
        )
        assertEquals(ChaosDefaults.LINK_DROP_MS, BuiltInScenarios.guided.events[1].durationMs)
    }

    @Test
    fun targetsResolveByNameNumberOrRole() {
        val r =
            ScenarioJson.parse(
                scenario(
                    """{ "atMs": 0, "target": "SWIFT", "fault": "gnssLost" }, { "atMs": 1, "target": "2", "fault": "cameraFailed" },
                       { "atMs": 2, "target": "relay", "fault": "linkDown" }, { "atMs": 3, "target": "area", "fault": "gnssJam" }""",
                ),
            ) as ScenarioJson.Result.Ok
        assertEquals(
            listOf(FaultTarget.Drone(DroneId(3)), FaultTarget.Drone(DroneId(2)), FaultTarget.Relay, FaultTarget.Area),
            r.script.events.map { it.target },
        )
        assertEquals(
            FaultKind.GnssLost,
            r.script.events
                .first()
                .kind,
        )
    }

    @Test
    fun syntaxErrorsSayWhere() {
        val e = errors("{\n  \"name\": \"t\",\n  \"title\" \"T\" }")
        assertEquals(listOf("line 3, column 11: expected ':'"), e)
        assertTrue(errors("""{ "name": "t", }""").single().contains("expected a field name"))
        assertTrue(errors("""[1, 2""").single().contains("expected ',' or ']'"))
        assertTrue(errors("").single().contains("unexpected end of input"))
    }

    @Test
    fun badFieldsAreAllReportedTogether() {
        val e = errors("""{ "name": "Bad Name", "events": [], "colour": "red" }""")
        assertTrue(e.any { "unknown field 'colour'" in it }, e.toString())
        assertTrue(e.any { "missing field 'title'" in it }, e.toString())
        assertTrue(e.any { "lowercase words" in it }, e.toString())
        assertTrue(e.any { "at least one event" in it }, e.toString())
    }

    @Test
    fun eventProblemsNameTheEvent() {
        oneError("""{ "atMs": 0, "target": "all", "fault": "linkDwn" }""", "event 1: unknown fault 'linkDwn'")
        oneError("""{ "atMs": 0, "target": "hawk", "fault": "linkDown" }""", "unknown target 'hawk'")
        oneError("""{ "atMs": -5, "target": "all", "fault": "note" }""", "atMs must be between")
        oneError("""{ "atMs": 1.5, "target": "all", "fault": "note" }""", "whole number")
        oneError("""{ "target": "all", "fault": "note" }""", "missing field 'atMs'")
        oneError("""{ "atMs": 0, "target": "all", "fault": "note", "extra": 1 }""", "unknown field 'extra'")
        oneError("""{ "atMs": 0, "target": "all", "fault": "note", "hint": "${"x".repeat(71)}" }""", "one line of at most 70")
    }

    @Test
    fun eventsMustBeInTimeOrder() {
        oneError(
            """{ "atMs": 3000, "target": "all", "fault": "note" }, { "atMs": 2000, "target": "all", "fault": "note" }""",
            "event 2: atMs 2000 comes before 3000",
        )
    }

    @Test
    fun eachFaultChecksWhatItNeeds() {
        oneError("""{ "atMs": 0, "target": "kestrel", "fault": "gnssJam" }""", "use target 'area'")
        oneError("""{ "atMs": 0, "target": "area", "fault": "linkDown" }""", "only for gnssJam")
        oneError("""{ "atMs": 0, "target": "kestrel", "fault": "reset" }""", "use target 'all'")
        oneError("""{ "atMs": 0, "target": "all", "fault": "lossRate" }""", "needs a 'value'")
        oneError("""{ "atMs": 0, "target": "all", "fault": "lossRate", "value": 1.5 }""", "between 0 and 1")
        oneError("""{ "atMs": 0, "target": "all", "fault": "latency", "value": 90000 }""", "latency value must be")
        oneError("""{ "atMs": 0, "target": "all", "fault": "gnssLost", "durationMs": 100 }""", "durationMs is only used")
        oneError("""{ "atMs": 0, "target": "all", "fault": "linkDown", "durationMs": 0 }""", "durationMs must be positive")
        oneError("""{ "atMs": 0, "target": "heron", "fault": "routeViaRelay" }""", "relay cannot route through itself")
        oneError("""{ "atMs": 0, "target": "all", "fault": "note", "value": 1 }""", "'value' is only used")
    }
}
