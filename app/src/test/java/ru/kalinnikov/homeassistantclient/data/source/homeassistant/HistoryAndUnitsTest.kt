package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryAndUnitsTest {

    @Test
    fun `history groups are flattened and keep entity id only when present`() {
        val body = """
            [[
              {"entity_id":"sensor.t","state":"21.5","last_changed":"2026-12-26T10:00:00+00:00"},
              {"state":"22.0","last_changed":"2026-12-26T11:00:00+00:00"}
            ]]
        """.trimIndent()

        val states = parseHistory(body)

        assertEquals(2, states.size)
        assertEquals("sensor.t", states[0].entityId)
        assertEquals("21.5", states[0].state)
        assertNull(states[1].entityId)
        assertEquals("2026-12-26T11:00:00+00:00", states[1].lastChanged)
    }

    @Test
    fun `empty history is an empty list`() {
        assertEquals(emptyList<HomeAssistantHistoryState>(), parseHistory("[[]]"))
        assertEquals(emptyList<HomeAssistantHistoryState>(), parseHistory("[]"))
    }

    @Test
    fun `entity unit and device class come from attributes`() {
        val states = parseEntityStates(
            """
            [{"entity_id":"sensor.t","state":"21.5",
              "attributes":{"friendly_name":"Комната","unit_of_measurement":"°C","device_class":"temperature"}}]
            """.trimIndent(),
        )

        assertEquals(EntityState("sensor.t", "21.5", "Комната", "°C", "temperature"), states[0])
        assertEquals("Комната", states[0].title)
    }
}
