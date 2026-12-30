package ru.kalinnikov.homeassistantclient.data.source.homeassistant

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
        val message: String,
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
        ConnectionCheckResult.Failure(e.kind, e.message.orEmpty())
    } catch (e: IllegalArgumentException) {
        ConnectionCheckResult.Failure(FailureKind.INVALID_URL, e.message ?: "Некорректный адрес.")
    } catch (e: SSLException) {
        ConnectionCheckResult.Failure(
            FailureKind.TLS,
            "Ошибка TLS: ${e.message}. Импортируйте сертификат сервера или включите игнорирование ошибок сертификата (только для отладки).",
        )
    } catch (e: CertificateException) {
        ConnectionCheckResult.Failure(FailureKind.TLS, "Ошибка сертификата: ${e.message}")
    } catch (e: SocketTimeoutException) {
        ConnectionCheckResult.Failure(FailureKind.NETWORK, "Сервер не ответил вовремя. Проверьте адрес и сеть.")
    } catch (e: UnknownHostException) {
        ConnectionCheckResult.Failure(FailureKind.NETWORK, "Хост не найден. Проверьте адрес.")
    } catch (e: ConnectException) {
        ConnectionCheckResult.Failure(
            FailureKind.NETWORK,
            "Соединение отклонено. Проверьте адрес, порт и доступность сервера.",
        )
    } catch (e: IOException) {
        ConnectionCheckResult.Failure(FailureKind.NETWORK, "Ошибка сети: ${e.message ?: e.javaClass.simpleName}")
    }

    private fun checkWithToken(url: HomeAssistantUrl, request: ConnectionCheckRequest): ConnectionCheckResult {
        val typed = request.longLivedToken.trim()
        val token = typed.ifEmpty { request.storedLongLivedToken?.takeIf { it.isNotBlank() } }
            ?: throw ConnectionException(FailureKind.MISSING_CREDENTIALS, "Введите долгосрочный токен доступа.")
        val count = api.countEntities(url, token, request.tls)
        return ConnectionCheckResult.Success(count, newRefreshToken = null)
    }

    private fun checkWithLogin(url: HomeAssistantUrl, request: ConnectionCheckRequest): ConnectionCheckResult {
        val username = request.username.trim()
        if (username.isEmpty()) {
            throw ConnectionException(FailureKind.MISSING_CREDENTIALS, "Введите логин.")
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
                "Введите пароль: сохранённой сессии для этого адреса нет.",
            )
        val access = try {
            auth.refresh(url, refresh, request.tls).accessToken
        } catch (e: ConnectionException) {
            if (e.kind == FailureKind.INVALID_CREDENTIALS) {
                throw ConnectionException(
                    FailureKind.MISSING_CREDENTIALS,
                    "Сессия истекла. Введите пароль ещё раз.",
                    e,
                )
            }
            throw e
        }
        val count = api.countEntities(url, access, request.tls)
        return ConnectionCheckResult.Success(count, newRefreshToken = null)
    }
}
