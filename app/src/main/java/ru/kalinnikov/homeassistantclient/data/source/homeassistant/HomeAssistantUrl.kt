package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import java.net.URI
import java.net.URISyntaxException

/**
 * Проверенный базовый адрес Home Assistant, например `http://192.168.1.10:8123`
 * или `https://ha.example.com/ha` (с префиксом пути при работе через обратный прокси).
 *
 * Правила:
 * - схема обязательна и только `http` или `https`;
 * - хост обязателен;
 * - нельзя указывать логин/пароль в адресе, query и fragment;
 * - порт, если указан, должен быть в диапазоне 1..65535;
 * - завершающие `/` убираются, поэтому `endpoint()` всегда склеивает пути корректно.
 */
class HomeAssistantUrl private constructor(val baseUrl: String) {

    val isHttps: Boolean
        get() = baseUrl.startsWith("https://")

    /** Полный адрес для пути вида `/api/states`. */
    fun endpoint(path: String): String {
        require(path.startsWith("/")) { "Путь должен начинаться с /" }
        return baseUrl + path
    }

    override fun toString(): String = baseUrl

    companion object {
        /**
         * Разбирает введённый пользователем адрес.
         * @throws IllegalArgumentException с сообщением для показа пользователю.
         */
        fun parse(input: String): HomeAssistantUrl {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "Укажите адрес сервера." }

            val uri = try {
                URI(trimmed)
            } catch (e: URISyntaxException) {
                throw IllegalArgumentException("Адрес содержит недопустимые символы.", e)
            }

            val scheme = uri.scheme?.lowercase()
            require(scheme == "http" || scheme == "https") {
                "Адрес должен начинаться с http:// или https://"
            }
            val host = uri.host
            require(!host.isNullOrBlank()) { "В адресе не указан хост." }
            require(uri.rawUserInfo == null) {
                "Не указывайте логин и пароль в адресе. Используйте поля авторизации."
            }
            require(uri.rawQuery == null && uri.rawFragment == null) {
                "Адрес не должен содержать параметры (?...) или фрагмент (#...)."
            }
            val port = uri.port
            require(port == -1 || port in 1..65535) { "Некорректный порт." }

            val portPart = if (port == -1) "" else ":$port"
            val path = uri.rawPath.orEmpty().trimEnd('/')
            return HomeAssistantUrl("$scheme://$host$portPart$path")
        }
    }
}
