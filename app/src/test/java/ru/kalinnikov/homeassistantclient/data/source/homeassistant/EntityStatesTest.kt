package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityStatesTest {

    private val sample = """
        [
          {"entity_id":"switch.kitchen","state":"on","attributes":{"friendly_name":"Кухня"}},
          {"entity_id":"input_boolean.guest","state":"off","attributes":{}},
          {"entity_id":"sensor.temp","state":"21.5"},
          {"state":"broken"}
        ]
    """.trimIndent()

    @Test
    fun parsesEntitiesAndSkipsBrokenItems() {
        val states = parseEntityStates(sample)

        assertEquals(3, states.size)
        assertEquals(EntityState("switch.kitchen", "on", "Кухня"), states[0])
        assertEquals(EntityState("input_boolean.guest", "off", null), states[1])
        assertNull(states[2].friendlyName)
    }

    @Test
    fun countEntitiesCountsItemsEvenWithoutStateField() {
        // Регрессия: раньше счётчик брал только полностью разобранные сущности и давал 0.
        val transport = object : HttpTransport {
            override fun execute(request: HttpRequest, tls: TlsConfig): HttpResponse =
                HttpResponse(200, "[{\"entity_id\":\"sensor.a\"},{\"entity_id\":\"light.b\"}]")
        }
        val url = HomeAssistantUrl.parse("http://ha.local:8123")

        assertEquals(2, HomeAssistantApiClient(transport).countEntities(url, "tok", TlsConfig()))
    }

    @Test
    fun nonListAnswerIsNotHomeAssistant() {
        val error = assertThrows(ConnectionException::class.java) { parseEntityStates("{\"message\":\"ok\"}") }
        assertEquals(FailureKind.NOT_HOME_ASSISTANT, error.kind)
    }

    @Test
    fun toggleSendsEntityIdAsJsonBody() {
        val transport = object : HttpTransport {
            var captured: HttpRequest? = null
            override fun execute(request: HttpRequest, tls: TlsConfig): HttpResponse {
                captured = request
                return HttpResponse(200, "[]")
            }
        }
        val url = HomeAssistantUrl.parse("https://ha.example.com")

        HomeAssistantApiClient(transport).toggle(url, "tok", TlsConfig(), "switch.kitchen")

        val request = transport.captured!!
        assertEquals("POST", request.method)
        assertEquals("https://ha.example.com/api/services/homeassistant/toggle", request.url)
        assertEquals("{\"entity_id\":\"switch.kitchen\"}", request.body)
        assertEquals("Bearer tok", request.headers["Authorization"])
    }

    @Test
    fun invalidEntityIdIsRejectedBeforeRequest() {
        val transport = object : HttpTransport {
            override fun execute(request: HttpRequest, tls: TlsConfig): HttpResponse =
                throw AssertionError("запрос не должен уйти")
        }
        val url = HomeAssistantUrl.parse("https://ha.example.com")

        assertThrows(IllegalArgumentException::class.java) {
            HomeAssistantApiClient(transport).toggle(url, "tok", TlsConfig(), "switch/../x")
        }
        assertTrue(EntityIds.isValid("switch.kitchen"))
    }
}
