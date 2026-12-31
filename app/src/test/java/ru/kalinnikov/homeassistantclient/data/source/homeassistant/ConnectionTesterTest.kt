package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import javax.net.ssl.SSLHandshakeException

/**
 * Проверки «подключение — проверить» без сети: транспорт подменён заранее заданными ответами.
 */
class ConnectionTesterTest {

    private val statesOk = HttpResponse(200, """[{"entity_id":"sensor.a"},{"entity_id":"light.b"}]""")

    /** Возвращает ответы по пути запроса и запоминает все запросы. */
    private class FakeTransport(
        private val handler: (HttpRequest) -> HttpResponse,
    ) : HttpTransport {
        val requests = mutableListOf<HttpRequest>()

        override fun execute(request: HttpRequest, tls: TlsConfig): HttpResponse {
            requests += request
            return handler(request)
        }

        fun last(path: String): HttpRequest = requests.last { it.url.endsWith(path) }
    }

    private fun tokenRequest(token: String = "", stored: String? = null) = ConnectionCheckRequest(
        baseUrl = "http://ha.local:8123/",
        authMode = AuthMode.TOKEN,
        longLivedToken = token,
        storedLongLivedToken = stored,
    )

    private fun loginRequest(password: String = "", stored: String? = null) = ConnectionCheckRequest(
        baseUrl = "https://ha.example.com",
        authMode = AuthMode.USERNAME_PASSWORD,
        username = " alice ",
        password = password,
        storedRefreshToken = stored,
    )

    @Test
    fun tokenCheckSucceedsAndCountsEntities() {
        val transport = FakeTransport { statesOk }
        val result = ConnectionTester(transport).check(tokenRequest(token = "secret-token"))

        assertEquals(ConnectionCheckResult.Success(entityCount = 2, newRefreshToken = null), result)
        val request = transport.last("/api/states")
        assertEquals("GET", request.method)
        assertEquals("Bearer secret-token", request.headers["Authorization"])
    }

    @Test
    fun tokenCheckUsesStoredTokenWhenFormIsEmpty() {
        val transport = FakeTransport { statesOk }
        ConnectionTester(transport).check(tokenRequest(token = "  ", stored = "stored-token"))

        assertEquals("Bearer stored-token", transport.last("/api/states").headers["Authorization"])
    }

    @Test
    fun tokenCheckWithoutAnyTokenReportsMissingCredentials() {
        val result = ConnectionTester(FakeTransport { statesOk }).check(tokenRequest())

        assertEquals(FailureKind.MISSING_CREDENTIALS, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun unauthorizedTokenReportsInvalidCredentials() {
        val transport = FakeTransport { HttpResponse(401, """{"message":"401: Unauthorized"}""") }
        val result = ConnectionTester(transport).check(tokenRequest(token = "bad"))

        val failure = result as ConnectionCheckResult.Failure
        assertEquals(FailureKind.INVALID_CREDENTIALS, failure.kind)
        assertFalse("Сообщение не должно содержать токен", failure.message.args.any { it.contains("bad") })
    }

    @Test
    fun nonJsonAnswerMeansNotHomeAssistant() {
        val result = ConnectionTester(FakeTransport { HttpResponse(200, "<html>proxy</html>") })
            .check(tokenRequest(token = "t"))

        assertEquals(FailureKind.UNEXPECTED, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun jsonObjectInsteadOfStatesListIsRejected() {
        val result = ConnectionTester(FakeTransport { HttpResponse(200, """{"ok":true}""") })
            .check(tokenRequest(token = "t"))

        assertEquals(FailureKind.NOT_HOME_ASSISTANT, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun redirectIsReportedNotFollowed() {
        val result = ConnectionTester(FakeTransport { HttpResponse(301, "") })
            .check(tokenRequest(token = "t"))

        assertEquals(FailureKind.REDIRECT, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun loginWithPasswordRunsFullFlowAndReturnsRefreshToken() {
        val transport = FakeTransport { request ->
            when {
                request.url.endsWith("/auth/login_flow") ->
                    HttpResponse(200, """{"type":"form","flow_id":"flow-1","step_id":"init"}""")
                request.url.endsWith("/auth/login_flow/flow-1") ->
                    HttpResponse(200, """{"type":"create_entry","result":"code-123"}""")
                request.url.endsWith("/auth/token") ->
                    HttpResponse(200, """{"access_token":"access-1","refresh_token":"refresh-1","expires_in":1800}""")
                request.url.endsWith("/api/states") -> statesOk
                else -> HttpResponse(500, "")
            }
        }

        val result = ConnectionTester(transport).check(loginRequest(password = "pa ss\"word"))

        assertEquals(ConnectionCheckResult.Success(2, newRefreshToken = "refresh-1"), result)

        val clientId = "https://ha.example.com/"
        val start = transport.requests.first { it.url.endsWith("/auth/login_flow") }
        assertTrue(start.body!!.contains("\"client_id\":\"$clientId\""))
        assertTrue(start.body!!.contains("\"handler\":[\"homeassistant\",null]"))

        val submit = transport.last("/auth/login_flow/flow-1")
        assertTrue(submit.body!!.contains("\"username\":\"alice\""))
        assertTrue(submit.body!!.contains("\"password\":\"pa ss\\\"word\""))

        val exchange = transport.last("/auth/token")
        assertEquals("grant_type=authorization_code&code=code-123&client_id=https%3A%2F%2Fha.example.com%2F", exchange.body)

        assertEquals("Bearer access-1", transport.last("/api/states").headers["Authorization"])
    }

    @Test
    fun wrongPasswordReportsInvalidCredentials() {
        val transport = FakeTransport { request ->
            when {
                request.url.endsWith("/auth/login_flow") ->
                    HttpResponse(200, """{"type":"form","flow_id":"f","step_id":"init"}""")
                else ->
                    HttpResponse(200, """{"type":"form","step_id":"init","errors":{"base":"invalid_auth"}}""")
            }
        }

        val result = ConnectionTester(transport).check(loginRequest(password = "wrong"))

        assertEquals(FailureKind.INVALID_CREDENTIALS, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun mfaStepIsReportedAsUnsupported() {
        val transport = FakeTransport { request ->
            if (request.url.endsWith("/auth/login_flow")) {
                HttpResponse(200, """{"type":"form","flow_id":"f","step_id":"init"}""")
            } else {
                HttpResponse(200, """{"type":"form","flow_id":"f","step_id":"mfa"}""")
            }
        }

        val result = ConnectionTester(transport).check(loginRequest(password = "pw"))

        assertEquals(FailureKind.UNSUPPORTED_AUTH, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun loginWithoutPasswordUsesStoredRefreshToken() {
        val transport = FakeTransport { request ->
            when {
                request.url.endsWith("/auth/token") -> HttpResponse(200, """{"access_token":"access-2","expires_in":1800}""")
                else -> statesOk
            }
        }

        val result = ConnectionTester(transport).check(loginRequest(stored = "refresh-old"))

        assertEquals(ConnectionCheckResult.Success(2, newRefreshToken = null), result)
        val refresh = transport.last("/auth/token")
        assertTrue(refresh.body!!.contains("grant_type=refresh_token"))
        assertTrue(refresh.body!!.contains("refresh_token=refresh-old"))
        assertEquals("Bearer access-2", transport.last("/api/states").headers["Authorization"])
    }

    @Test
    fun expiredRefreshTokenAsksForPassword() {
        val transport = FakeTransport { HttpResponse(400, """{"error":"invalid_grant"}""") }
        val result = ConnectionTester(transport).check(loginRequest(stored = "old"))

        assertEquals(FailureKind.MISSING_CREDENTIALS, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun loginWithoutPasswordAndWithoutSessionReportsMissingCredentials() {
        val result = ConnectionTester(FakeTransport { statesOk }).check(loginRequest())

        assertEquals(FailureKind.MISSING_CREDENTIALS, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun invalidAddressIsReportedBeforeAnyRequest() {
        val transport = FakeTransport { statesOk }
        val request = ConnectionCheckRequest(baseUrl = "ha.local", authMode = AuthMode.TOKEN, longLivedToken = "t")
        val result = ConnectionTester(transport).check(request)

        assertEquals(FailureKind.INVALID_URL, (result as ConnectionCheckResult.Failure).kind)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun tlsErrorIsReportedAsTls() {
        val transport = FakeTransport { throw SSLHandshakeException("PKIX path building failed") }
        val result = ConnectionTester(transport).check(tokenRequest(token = "t"))

        assertEquals(FailureKind.TLS, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun connectionRefusedIsReportedAsNetwork() {
        val transport = FakeTransport { throw ConnectException("refused") }
        val result = ConnectionTester(transport).check(tokenRequest(token = "t"))

        assertEquals(FailureKind.NETWORK, (result as ConnectionCheckResult.Failure).kind)
    }

    @Test
    fun requestToStringHidesSecrets() {
        val request = tokenRequest(token = "very-secret")
        assertFalse(request.toString().contains("very-secret"))
    }
}
