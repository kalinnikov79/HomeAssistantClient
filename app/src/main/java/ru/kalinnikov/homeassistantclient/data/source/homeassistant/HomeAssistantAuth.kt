package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import java.net.URLEncoder

/** Пара токенов, которую отдаёт `/auth/token`. */
data class TokenPair(
    val accessToken: String,
    /** Приходит только при обмене authorization code, при обновлении обычно отсутствует. */
    val refreshToken: String?,
)

/**
 * Вход по логину и паролю через Auth API Home Assistant, без браузера.
 *
 * Последовательность (см. docs/CONNECTION.md):
 * 1. `POST /auth/login_flow` — начинаем поток, получаем `flow_id`;
 * 2. `POST /auth/login_flow/{flow_id}` — отправляем логин и пароль, получаем `code`;
 * 3. `POST /auth/token` (`grant_type=authorization_code`) — меняем code на токены.
 * Дальше access token обновляется через `grant_type=refresh_token`.
 *
 * `grant_type=password` в Home Assistant не поддерживается, поэтому такого пути нет.
 */
class HomeAssistantAuth(private val transport: HttpTransport) {

    /**
     * client_id для нативного клиента: origin сервера с завершающим `/`.
     * Тот же адрес используется как redirect_uri. Сервер проверяет его при обмене токенов,
     * поэтому его нужно передавать одинаково на всех шагах.
     */
    fun clientId(url: HomeAssistantUrl): String = url.baseUrl + "/"

    /** Шаг 1. Возвращает `flow_id`. */
    fun startLoginFlow(url: HomeAssistantUrl, tls: TlsConfig): String {
        val clientId = clientId(url)
        val body = "{" +
            "\"client_id\":${HaJson.quote(clientId)}," +
            "\"handler\":[\"homeassistant\",null]," +
            "\"redirect_uri\":${HaJson.quote(clientId)}" +
            "}"
        val response = transport.execute(
            jsonPost(url.endpoint("/auth/login_flow"), body),
            tls,
        )
        response.requireSuccess()
        val json = HaJson.parseObject(response.body)
        return json["flow_id"] as? String
            ?: throw ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_no_flow_id))
    }

    /**
     * Шаг 2. Возвращает authorization code.
     * @throws ConnectionException с [FailureKind.INVALID_CREDENTIALS] при неверном логине или пароле.
     */
    fun submitCredentials(
        url: HomeAssistantUrl,
        flowId: String,
        username: String,
        password: String,
        tls: TlsConfig,
    ): String {
        val body = "{" +
            "\"client_id\":${HaJson.quote(clientId(url))}," +
            "\"username\":${HaJson.quote(username)}," +
            "\"password\":${HaJson.quote(password)}" +
            "}"
        val response = transport.execute(
            jsonPost(url.endpoint("/auth/login_flow/${encode(flowId)}"), body),
            tls,
        )
        response.requireSuccess()
        val json = HaJson.parseObject(response.body)

        if (json["type"] == "create_entry") {
            return json["result"] as? String
                ?: throw ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_no_auth_code))
        }
        throw loginStepError(json)
    }

    /** Шаг 3. Меняет authorization code на access и refresh токены. */
    fun exchangeCode(url: HomeAssistantUrl, code: String, tls: TlsConfig): TokenPair =
        parseTokens(
            transport.execute(
                formPost(
                    url.endpoint("/auth/token"),
                    mapOf(
                        "grant_type" to "authorization_code",
                        "code" to code,
                        "client_id" to clientId(url),
                    ),
                ),
                tls,
            ),
        )

    /**
     * Получает новый access token по refresh token.
     * @throws ConnectionException с [FailureKind.INVALID_CREDENTIALS], если refresh token истёк или отозван.
     */
    fun refresh(url: HomeAssistantUrl, refreshToken: String, tls: TlsConfig): TokenPair =
        parseTokens(
            transport.execute(
                formPost(
                    url.endpoint("/auth/token"),
                    mapOf(
                        "grant_type" to "refresh_token",
                        "refresh_token" to refreshToken,
                        "client_id" to clientId(url),
                    ),
                ),
                tls,
            ),
        )

    private fun parseTokens(response: HttpResponse): TokenPair {
        if (response.code == 400) {
            val error = runCatching { HaJson.parseObject(response.body)["error"] }.getOrNull()
            if (error == "invalid_grant") {
                throw ConnectionException(
                    FailureKind.INVALID_CREDENTIALS,
                    UserMessage(R.string.err_session_revoked),
                )
            }
        }
        response.requireSuccess()
        val json = HaJson.parseObject(response.body)
        val access = json["access_token"] as? String
            ?: throw ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_no_access_token))
        return TokenPair(access, json["refresh_token"] as? String)
    }

    /** Преобразует неуспешный шаг входа в понятную ошибку. */
    @Suppress("UNCHECKED_CAST")
    private fun loginStepError(json: Map<String, Any?>): ConnectionException {
        val errors = json["errors"] as? Map<String, Any?>
        return when {
            json["type"] == "form" && errors?.get("base") == "invalid_auth" ->
                ConnectionException(FailureKind.INVALID_CREDENTIALS, UserMessage(R.string.err_invalid_login))
            json["type"] == "form" && json["step_id"] == "mfa" ->
                ConnectionException(
                    FailureKind.UNSUPPORTED_AUTH,
                    UserMessage(R.string.err_mfa),
                )
            json["type"] == "form" ->
                ConnectionException(
                    FailureKind.UNSUPPORTED_AUTH,
                    UserMessage(R.string.err_extra_step, listOf(json["step_id"].toString())),
                )
            json["type"] == "abort" ->
                ConnectionException(FailureKind.UNSUPPORTED_AUTH, UserMessage(R.string.err_login_aborted, listOf(json["reason"].toString())))
            else ->
                ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_unexpected_step))
        }
    }

    private fun jsonPost(url: String, body: String) = HttpRequest(
        method = "POST",
        url = url,
        headers = mapOf("Content-Type" to "application/json"),
        body = body,
    )

    private fun formPost(url: String, params: Map<String, String>) = HttpRequest(
        method = "POST",
        url = url,
        headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
        body = params.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" },
    )

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
