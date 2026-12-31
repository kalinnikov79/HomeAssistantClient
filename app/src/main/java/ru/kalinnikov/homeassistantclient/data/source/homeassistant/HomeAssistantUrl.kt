package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.requireUser
import ru.kalinnikov.homeassistantclient.data.UserInputException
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
        requireUser(path.startsWith("/")) { UserMessage(R.string.err_path_slash) }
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
            requireUser(trimmed.isNotEmpty()) { UserMessage(R.string.err_enter_address) }

            val uri = try {
                URI(trimmed)
            } catch (e: URISyntaxException) {
                throw UserInputException(UserMessage(R.string.err_address_chars), e)
            }

            val scheme = uri.scheme?.lowercase()
            requireUser(scheme == "http" || scheme == "https") {
                UserMessage(R.string.err_address_scheme)
            }
            val host = uri.host
            requireUser(!host.isNullOrBlank()) { UserMessage(R.string.err_no_host) }
            requireUser(uri.rawUserInfo == null) {
                UserMessage(R.string.err_userinfo)
            }
            requireUser(uri.rawQuery == null && uri.rawFragment == null) {
                UserMessage(R.string.err_query_fragment)
            }
            val port = uri.port
            requireUser(port == -1 || port in 1..65535) { UserMessage(R.string.err_bad_port) }

            val portPart = if (port == -1) "" else ":$port"
            val path = uri.rawPath.orEmpty().trimEnd('/')
            return HomeAssistantUrl("$scheme://$host$portPart$path")
        }
    }
}
