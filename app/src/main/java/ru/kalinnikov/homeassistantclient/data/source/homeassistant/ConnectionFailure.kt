package ru.kalinnikov.homeassistantclient.data.source.homeassistant

/**
 * Категория ошибки подключения. UI выбирает по ней подсказку для пользователя,
 * а сообщение (message) содержит текст без секретов.
 */
enum class FailureKind {
    /** Адрес не прошёл проверку (схема, хост, порт, userinfo/query/fragment). */
    INVALID_URL,

    /** Не хватает данных для входа: токена, логина, пароля или сохранённой сессии. */
    MISSING_CREDENTIALS,

    /** Токен или пара логин/пароль отвергнуты сервером. */
    INVALID_CREDENTIALS,

    /** Сервер попросил шаг, который приложение пока не поддерживает (например, MFA). */
    UNSUPPORTED_AUTH,

    /** Ошибка TLS/сертификата. */
    TLS,

    /** Сеть недоступна, таймаут, хост не найден, соединение отклонено. */
    NETWORK,

    /** Сервер ответил 3xx. Редиректы не выполняются, чтобы не отправить токен на другой адрес. */
    REDIRECT,

    /** Адрес отвечает, но это не похоже на API Home Assistant (например, 404 или не JSON). */
    NOT_HOME_ASSISTANT,

    /** Ошибка на стороне сервера (HTTP 5xx). */
    SERVER_ERROR,

    /** Прочие неожиданные ответы. */
    UNEXPECTED,
}

/** Исключение слоя подключения. Сообщение — безопасный для показа текст. */
class ConnectionException(
    val kind: FailureKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Проверяет HTTP-статус. Для 2xx ничего не делает, остальные статусы
 * превращаются в [ConnectionException] с понятным текстом.
 */
internal fun HttpResponse.requireSuccess(
    unauthorizedKind: FailureKind = FailureKind.INVALID_CREDENTIALS,
    unauthorizedMessage: String = "Токен недействителен или отозван (HTTP 401).",
) {
    when (code) {
        in 200..299 -> Unit
        401 -> throw ConnectionException(unauthorizedKind, unauthorizedMessage)
        403 -> throw ConnectionException(
            FailureKind.INVALID_CREDENTIALS,
            "Доступ запрещён (HTTP 403). Проверьте права пользователя или токен.",
        )
        404 -> throw ConnectionException(
            FailureKind.NOT_HOME_ASSISTANT,
            "Сервер ответил 404: по этому адресу нет API Home Assistant. Проверьте адрес.",
        )
        in 300..399 -> throw ConnectionException(
            FailureKind.REDIRECT,
            "Сервер перенаправляет запрос (HTTP $code). Укажите в адресе конечный URL без перенаправлений.",
        )
        in 500..599 -> throw ConnectionException(
            FailureKind.SERVER_ERROR,
            "Ошибка на стороне Home Assistant (HTTP $code).",
        )
        else -> throw ConnectionException(
            FailureKind.UNEXPECTED,
            "Неожиданный ответ сервера (HTTP $code).",
        )
    }
}
