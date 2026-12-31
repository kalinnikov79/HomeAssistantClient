package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.UserInputException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/** Способ авторизации. */
enum class AuthMode {
    /** Долгосрочный токен доступа из профиля Home Assistant. */
    TOKEN,

    /** Логин и пароль через Auth API; сохраняется только refresh token. */
    USERNAME_PASSWORD,
}

/**
 * Входные данные для проверки подключения. Собираются из формы и хранилища.
 *
 * Секреты (токен, пароль, refresh token) не выводятся в toString, чтобы их не попали в логи.
 */
class ConnectionCheckRequest(
    val baseUrl: String,
    val authMode: AuthMode,
    val username: String = "",
    /** Пароль из формы. Не сохраняется; если пустой, используется refresh token. */
    val password: String = "",
    /** Токен из формы. Если пустой, используется сохранённый. */
    val longLivedToken: String = "",
    val storedLongLivedToken: String? = null,
    /** Refresh token, привязанный к этому же адресу сервера. */
    val storedRefreshToken: String? = null,
    val tls: TlsConfig = TlsConfig(),
) {
    override fun toString(): String =
        "ConnectionCheckRequest(baseUrl=$baseUrl, authMode=$authMode, secrets=<hidden>)"
}

/** Результат проверки подключения. */
sealed interface ConnectionCheckResult {
    /**
     * @property entityCount количество сущностей, которое вернул сервер.
     * @property newRefreshToken refresh token, полученный при входе по паролю.
     *   Его нужно сохранить, иначе при следующей проверке понадобится пароль.
     */
    data class Success(
        val entityCount: Int,
        val newRefreshToken: String?,
    ) : ConnectionCheckResult

    data class Failure(
        val kind: FailureKind,
        val message: UserMessage,
    ) : ConnectionCheckResult
}

/**
 * Оркестратор «подключение — проверить». Не имеет побочных эффектов: ничего не сохраняет,
 * только возвращает результат. Сохранение делает вызывающий код.
 */
class ConnectionTester(transport: HttpTransport) {

    private val auth = HomeAssistantAuth(transport)
    private val api = HomeAssistantApiClient(transport)

    fun check(request: ConnectionCheckRequest): ConnectionCheckResult = try {
        val url = HomeAssistantUrl.parse(request.baseUrl)
        when (request.authMode) {
            AuthMode.TOKEN -> checkWithToken(url, request)
            AuthMode.USERNAME_PASSWORD -> checkWithLogin(url, request)
        }
    } catch (e: ConnectionException) {
        ConnectionCheckResult.Failure(e.kind, e.userMessage)
    } catch (e: IllegalArgumentException) {
        ConnectionCheckResult.Failure(
            FailureKind.INVALID_URL,
            (e as? UserInputException)?.userMessage ?: UserMessage(R.string.err_invalid_address),
        )
    } catch (e: SSLException) {
        ConnectionCheckResult.Failure(
            FailureKind.TLS,
            UserMessage(R.string.err_tls, listOf(e.message.orEmpty())),
        )
    } catch (e: CertificateException) {
        ConnectionCheckResult.Failure(FailureKind.TLS, UserMessage(R.string.err_cert, listOf(e.message.orEmpty())))
    } catch (e: SocketTimeoutException) {
        ConnectionCheckResult.Failure(FailureKind.NETWORK, UserMessage(R.string.err_timeout))
    } catch (e: UnknownHostException) {
        ConnectionCheckResult.Failure(FailureKind.NETWORK, UserMessage(R.string.err_host_not_found))
    } catch (e: ConnectException) {
        ConnectionCheckResult.Failure(
            FailureKind.NETWORK,
            UserMessage(R.string.err_connection_refused),
        )
    } catch (e: IOException) {
        ConnectionCheckResult.Failure(
            FailureKind.NETWORK,
            UserMessage(R.string.err_network, listOf(e.message ?: e.javaClass.simpleName)),
        )
    }

    private fun checkWithToken(url: HomeAssistantUrl, request: ConnectionCheckRequest): ConnectionCheckResult {
        val typed = request.longLivedToken.trim()
        val token = typed.ifEmpty { request.storedLongLivedToken?.takeIf { it.isNotBlank() } }
            ?: throw ConnectionException(FailureKind.MISSING_CREDENTIALS, UserMessage(R.string.err_enter_token))
        val count = api.countEntities(url, token, request.tls)
        return ConnectionCheckResult.Success(count, newRefreshToken = null)
    }

    private fun checkWithLogin(url: HomeAssistantUrl, request: ConnectionCheckRequest): ConnectionCheckResult {
        val username = request.username.trim()
        if (username.isEmpty()) {
            throw ConnectionException(FailureKind.MISSING_CREDENTIALS, UserMessage(R.string.err_enter_login))
        }

        // Вход по паролю: полный поток, в результате получаем новый refresh token.
        if (request.password.isNotEmpty()) {
            val flowId = auth.startLoginFlow(url, request.tls)
            val code = auth.submitCredentials(url, flowId, username, request.password, request.tls)
            val tokens = auth.exchangeCode(url, code, request.tls)
            val count = api.countEntities(url, tokens.accessToken, request.tls)
            return ConnectionCheckResult.Success(count, newRefreshToken = tokens.refreshToken)
        }

        // Пароля нет: пробуем сохранённую сессию.
        val refresh = request.storedRefreshToken?.takeIf { it.isNotBlank() }
            ?: throw ConnectionException(
                FailureKind.MISSING_CREDENTIALS,
                UserMessage(R.string.err_enter_password_no_session),
            )
        val access = try {
            auth.refresh(url, refresh, request.tls).accessToken
        } catch (e: ConnectionException) {
            if (e.kind == FailureKind.INVALID_CREDENTIALS) {
                throw ConnectionException(
                    FailureKind.MISSING_CREDENTIALS,
                    UserMessage(R.string.err_session_expired),
                    e,
                )
            }
            throw e
        }
        val count = api.countEntities(url, access, request.tls)
        return ConnectionCheckResult.Success(count, newRefreshToken = null)
    }
}
