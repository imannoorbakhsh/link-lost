package dev.linklost.core.console

/**
 * Scripted scenarios shipped with the console, as data. Each is parsed and validated by [ScenarioJson] like any other
 * scenario; a mistake here fails at startup and in tests, not halfway through a demo.
 */
object BuiltInScenarios {
    val GUIDED_JSON =
        """
        {
          "name": "guided",
          "title": "Guided scenario",
          "description": "50 s walk through a link loss and GNSS jamming.",
          "events": [
            { "atMs": 0, "target": "all", "fault": "reset", "hint": "The link drops in 3 seconds. Watch the drone badges." },
            { "atMs": 3000, "target": "all", "fault": "linkDown", "durationMs": 30000,
              "hint": "Link lost. Pick a drone and press Hold position: it will queue." },
            { "atMs": 10000, "target": "area", "fault": "gnssJam", "hint": "GNSS jammed too. Blue rings show where each drone could be." },
            { "atMs": 23000, "target": "all", "fault": "note", "hint": "A command queued for 20 s times out instead of firing late." },
            { "atMs": 34000, "target": "all", "fault": "note", "hint": "Link is back. Retry anything that timed out from Decisions." },
            { "atMs": 50000, "target": "area", "fault": "gnssJamClear", "hint": "Scenario done. Run it again, or open Chaos to try your own." }
          ]
        }
        """.trimIndent()

    val RELAY_OUTAGE_JSON =
        """
        {
          "name": "relay-outage",
          "title": "Relay outage",
          "description": "Swift and Plover route through Heron; Heron loses its link and takes them with it.",
          "events": [
            { "atMs": 0, "target": "all", "fault": "reset", "hint": "Swift and Plover route through Heron, the relay." },
            { "atMs": 0, "target": "swift", "fault": "routeViaRelay" },
            { "atMs": 0, "target": "plover", "fault": "routeViaRelay" },
            { "atMs": 5000, "target": "relay", "fault": "linkDown", "durationMs": 40000,
              "hint": "Heron is down: Swift and Plover go silent with it. Kestrel is fine." },
            { "atMs": 36000, "target": "all", "fault": "note", "hint": "One card names the relay: one cause, three drones." },
            { "atMs": 46000, "target": "all", "fault": "reset", "hint": "Relay back. Scenario done." }
          ]
        }
        """.trimIndent()

    val SENSOR_FAULTS_JSON =
        """
        {
          "name": "sensor-faults",
          "title": "Sensor faults",
          "description": "Faults inside drones while their links work: each field keeps its own trust state.",
          "events": [
            { "atMs": 0, "target": "all", "fault": "reset", "hint": "Three drones are about to lose one sensor each." },
            { "atMs": 3000, "target": "swift", "fault": "gnssLost", "hint": "Swift lost GNSS; its link is fine, its position is estimated." },
            { "atMs": 3000, "target": "kestrel", "fault": "batterySensorStale" },
            { "atMs": 3000, "target": "plover", "fault": "cameraFailed" },
            { "atMs": 6000, "target": "heron", "fault": "uplinkDown", "durationMs": 20000,
              "hint": "Heron still reports, but commands to it queue: uplink only." },
            { "atMs": 6000, "target": "kestrel", "fault": "lossRate", "value": 0.3 },
            { "atMs": 40000, "target": "all", "fault": "reset", "hint": "All sensors back. Scenario done." }
          ]
        }
        """.trimIndent()

    val guided: ScenarioScript by lazy { load(GUIDED_JSON) }

    /** Every built-in scenario, guided first. */
    val all: List<ScenarioScript> by lazy { listOf(guided, load(RELAY_OUTAGE_JSON), load(SENSOR_FAULTS_JSON)) }

    private fun load(json: String): ScenarioScript =
        when (val r = ScenarioJson.parse(json)) {
            is ScenarioJson.Result.Ok -> r.script
            is ScenarioJson.Result.Invalid -> error("Built-in scenario is invalid:\n" + r.errors.joinToString("\n"))
        }
}
