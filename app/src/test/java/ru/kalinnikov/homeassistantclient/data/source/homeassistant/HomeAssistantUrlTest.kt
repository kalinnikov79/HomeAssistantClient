package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAssistantUrlTest {

    @Test
    fun acceptsHttpWithPortAndTrimsTrailingSlash() {
        val url = HomeAssistantUrl.parse("  http://192.168.1.10:8123/  ")
        assertEquals("http://192.168.1.10:8123", url.baseUrl)
        assertFalse(url.isHttps)
    }

    @Test
    fun normalizesSchemeCaseAndAcceptsHttpsWithoutPort() {
        val url = HomeAssistantUrl.parse("HTTPS://ha.example.com")
        assertEquals("https://ha.example.com", url.baseUrl)
        assertTrue(url.isHttps)
    }

    @Test
    fun keepsPathPrefixForReverseProxy() {
        val url = HomeAssistantUrl.parse("https://example.com/ha/")
        assertEquals("https://example.com/ha", url.baseUrl)
        assertEquals("https://example.com/ha/api/states", url.endpoint("/api/states"))
    }

    @Test
    fun rejectsEmptyInput() {
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("   ") }
    }

    @Test
    fun requiresExplicitScheme() {
        // Без схемы не угадываем протокол: это было бы тихим понижением до http.
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("192.168.1.10:8123") }
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("ha.local") }
    }

    @Test
    fun rejectsOtherSchemes() {
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("ftp://ha.local") }
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("ws://ha.local:8123") }
    }

    @Test
    fun rejectsMissingHost() {
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("http://:8123") }
    }

    @Test
    fun rejectsUserInfoQueryAndFragment() {
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("http://user:pass@ha.local") }
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("http://ha.local?x=1") }
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("http://ha.local#top") }
    }

    @Test
    fun rejectsPortOutOfRange() {
        assertThrows(IllegalArgumentException::class.java) { HomeAssistantUrl.parse("http://ha.local:99999") }
    }

    @Test
    fun endpointRequiresLeadingSlash() {
        val url = HomeAssistantUrl.parse("http://ha.local")
        assertThrows(IllegalArgumentException::class.java) { url.endpoint("api/states") }
    }
}
