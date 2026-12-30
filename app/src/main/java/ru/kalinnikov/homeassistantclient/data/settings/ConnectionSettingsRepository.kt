package ru.kalinnikov.homeassistantclient.data.settings

import android.content.Context
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.AuthMode
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantUrl
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.TlsConfig

/**
 * Единая точка доступа к настройкам подключения.
 *
 * Что где хранится:
 * - адрес, режим авторизации, логин, флаги TLS, PEM сертификатов — SharedPreferences;
 * - долгосрочный токен и refresh token — [SecretStore] (зашифровано);
 * - пароль не хранится никогда.
 *
 * Refresh token привязан к адресу сервера (client_id = адрес). Поэтому он
 * сохраняется вместе с адресом и не используется, если адрес поменялся.
 */
class ConnectionSettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)

    fun loadSettings(): ConnectionSettings = ConnectionSettings(
        baseUrl = prefs.getString(KEY_BASE_URL, "").orEmpty(),
        authMode = AuthMode.entries.firstOrNull { it.name == prefs.getString(KEY_AUTH_MODE, null) }
            ?: AuthMode.TOKEN,
        username = prefs.getString(KEY_USERNAME, "").orEmpty(),
        tls = TlsConfig(
            ignoreCertificateErrors = prefs.getBoolean(KEY_IGNORE_TLS, false),
            trustedCertificatesPem = prefs.getString(KEY_TRUSTED_PEM, "").orEmpty(),
        ),
    )

    fun hasLongLivedToken(): Boolean = storedLongLivedToken() != null

    fun storedLongLivedToken(): String? = secrets.get(KEY_LONG_LIVED_TOKEN)

    /**
     * Refresh token для указанного адреса, или null, если он привязан к другому адресу.
     * Адрес нормализуется так же, как при сохранении.
     */
    fun storedRefreshToken(rawBaseUrl: String): String? {
        val normalized = runCatching { HomeAssistantUrl.parse(rawBaseUrl).baseUrl }.getOrNull() ?: return null
        if (prefs.getString(KEY_REFRESH_BASE_URL, null) != normalized) return null
        return secrets.get(KEY_REFRESH_TOKEN)
    }

    /**
     * Сохраняет настройки. Адрес нормализуется; при ошибке бросает
     * [IllegalArgumentException] с текстом для пользователя.
     *
     * @param longLivedToken введённый токен; пустая строка означает «не менять сохранённый».
     */
    fun save(settings: ConnectionSettings, longLivedToken: String) {
        val normalized = HomeAssistantUrl.parse(settings.baseUrl).baseUrl
        val previousBaseUrl = prefs.getString(KEY_BASE_URL, null)

        prefs.edit()
            .putString(KEY_BASE_URL, normalized)
            .putString(KEY_AUTH_MODE, settings.authMode.name)
            .putString(KEY_USERNAME, settings.username.trim())
            .putBoolean(KEY_IGNORE_TLS, settings.tls.ignoreCertificateErrors)
            .putString(KEY_TRUSTED_PEM, settings.tls.trustedCertificatesPem)
            .apply()

        if (longLivedToken.isNotBlank()) {
            secrets.put(KEY_LONG_LIVED_TOKEN, longLivedToken.trim())
        }
        if (previousBaseUrl != null && previousBaseUrl != normalized) {
            clearRefreshToken()
        }
    }

    /** Сохраняет refresh token, полученный при входе, вместе с адресом, для которого он выдан. */
    fun saveRefreshToken(rawBaseUrl: String, refreshToken: String) {
        val normalized = HomeAssistantUrl.parse(rawBaseUrl).baseUrl
        secrets.put(KEY_REFRESH_TOKEN, refreshToken)
        prefs.edit().putString(KEY_REFRESH_BASE_URL, normalized).apply()
    }

    fun clearRefreshToken() {
        secrets.remove(KEY_REFRESH_TOKEN)
        prefs.edit().remove(KEY_REFRESH_BASE_URL).apply()
    }

    /** Удаляет все секреты (токен и сессию). Настройки адреса остаются. */
    fun clearSecrets() {
        secrets.clear()
        prefs.edit().remove(KEY_REFRESH_BASE_URL).apply()
    }

    private companion object {
        const val PREFS_NAME = "ha_connection"
        const val KEY_BASE_URL = "base_url"
        const val KEY_AUTH_MODE = "auth_mode"
        const val KEY_USERNAME = "username"
        const val KEY_IGNORE_TLS = "ignore_certificate_errors"
        const val KEY_TRUSTED_PEM = "trusted_certificates_pem"
        const val KEY_REFRESH_BASE_URL = "refresh_token_base_url"
        const val KEY_LONG_LIVED_TOKEN = "long_lived_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
    }
}
