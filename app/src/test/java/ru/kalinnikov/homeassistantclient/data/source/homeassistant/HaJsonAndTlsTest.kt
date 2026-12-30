package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertificateException

class HaJsonAndTlsTest {

    @Test
    fun quoteEscapesSpecialCharacters() {
        assertEquals("\"a\\\"b\\\\c\\n\\t\"", HaJson.quote("a\"b\\c\n\t"))
        assertEquals("\"\\u0001\"", HaJson.quote("\u0001"))
    }

    @Test
    fun parseObjectReadsFieldsAndRejectsNonObjects() {
        val json = HaJson.parseObject("""{"flow_id":"abc","n":1}""")
        assertEquals("abc", json["flow_id"])

        val error = assertThrows(ConnectionException::class.java) { HaJson.parseObject("[1,2]") }
        assertEquals(FailureKind.UNEXPECTED, error.kind)
    }

    @Test
    fun parseReportsBrokenJsonAsConnectionException() {
        val error = assertThrows(ConnectionException::class.java) { HaJson.parse("<html>") }
        assertEquals(FailureKind.UNEXPECTED, error.kind)
    }

    @Test
    fun blankCertificateListIsEmpty() {
        assertTrue(TlsSupport.parseCertificates("   ").isEmpty())
    }

    @Test
    fun importRejectsFileThatIsNotCertificate() {
        assertThrows(CertificateException::class.java) {
            TlsSupport.importToPem("not a certificate".toByteArray())
        }
    }

    @Test
    fun ignoreModeBuildsTrustManagersWithoutCertificates() {
        val managers = TlsSupport.trustManagers(TlsConfig(ignoreCertificateErrors = true))
        assertEquals(1, managers.size)
    }
}
