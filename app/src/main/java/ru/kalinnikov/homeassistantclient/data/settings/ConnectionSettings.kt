package ru.kalinnikov.homeassistantclient.data.settings

import ru.kalinnikov.homeassistantclient.data.source.homeassistant.AuthMode
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.TlsConfig

/**
 * Несекретные настройки подключения. Хранятся в SharedPreferences.
 * Секреты (токен, refresh token) сюда не входят, см. [SecretStore].
 */
data class ConnectionSettings(
    val baseUrl: String = "",
    val authMode: AuthMode = AuthMode.TOKEN,
    val username: String = "",
    val tls: TlsConfig = TlsConfig(),
)
