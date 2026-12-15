package dev.linklost.ui

import dev.linklost.core.console.CompassPoint
import dev.linklost.core.console.DroneReconnect
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals

class ReconnectLabelsTest {
    private fun drone(
        driftM: Double,
        direction: CompassPoint?,
        before: Double,
        after: Double,
    ) = DroneReconnect(DroneId(1), "Kestrel", driftM, direction, before, after)

    @Test
    fun driftNamesDistanceAndDirection() {
        assertEquals("120 m NE of estimate", drone(119.6, CompassPoint.NE, 90.0, 90.0).driftLabel())
        assertEquals("As estimated", drone(0.4, null, 90.0, 90.0).driftLabel())
    }

    @Test
    fun batteryAlwaysWritesItsSign() {
        assertEquals("−2 %", drone(0.0, null, 92.0, 90.0).batteryLabel())
        assertEquals("+1 %", drone(0.0, null, 80.0, 81.0).batteryLabel())
        assertEquals("±0 %", drone(0.0, null, 81.0, 81.2).batteryLabel())
    }
}
