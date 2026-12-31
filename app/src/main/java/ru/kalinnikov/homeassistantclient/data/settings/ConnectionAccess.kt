package ru.kalinnikov.homeassistantclient.data.settings

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.UserInputException
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.AuthMode
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionException
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.FailureKind
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantAuth
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantUrl
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpTransport
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.TlsConfig

/**
 * Даёт готовые параметры для запроса к Home Assistant: адрес, TLS и действующий access token.
 *
 * Используется фоновыми задачами (виджеты), которым нужен токен без участия пользователя:
 * - режим «токен»: берётся сохранённый долгосрочный токен;
 * - режим «логин и пароль»: по сохранённому refresh token получается новый access token.
 *
 * Если данных нет, бросает [ConnectionException] с текстом для показа пользователю.
 */
class ConnectionAccess(
    private val repository: ConnectionSettingsRepository,
    private val transport: HttpTransport = HttpUrlConnectionTransport(),
) {

    data class Resolved(
        val url: HomeAssistantUrl,
        val tls: TlsConfig,
        val accessToken: String,
    )

    fun resolve(): Resolved {
        val settings = repository.loadSettings()
        if (settings.baseUrl.isBlank()) {
            throw ConnectionException(
                FailureKind.MISSING_CREDENTIALS,
                UserMessage(R.string.err_set_address_first),
            )
        }
        val url = try {
            HomeAssistantUrl.parse(settings.baseUrl)
        } catch (e: IllegalArgumentException) {
            throw ConnectionException(
                FailureKind.INVALID_URL,
                (e as? UserInputException)?.userMessage ?: UserMessage(R.string.err_invalid_address),
                e,
            )
        }

        val accessToken = when (settings.authMode) {
            AuthMode.TOKEN -> repository.storedLongLivedToken()?.takeIf { it.isNotBlank() }
                ?: throw ConnectionException(
                    FailureKind.MISSING_CREDENTIALS,
                    UserMessage(R.string.err_save_token_first),
                )
            AuthMode.USERNAME_PASSWORD -> {
                val refresh = repository.storedRefreshToken(settings.baseUrl)
                    ?: throw ConnectionException(
                        FailureKind.MISSING_CREDENTIALS,
                        UserMessage(R.string.err_no_session),
                    )
                HomeAssistantAuth(transport).refresh(url, refresh, settings.tls).accessToken
            }
        }
        return Resolved(url, settings.tls, accessToken)
    }
}
