package ru.kalinnikov.homeassistantclient.data

import java.security.cert.CertificateException

/**
 * Текст для пользователя: id строки ресурса и аргументы для форматирования (%1$s, %2$s, ...).
 * Слой данных не хранит строки на языке интерфейса: перевод делает UI (см. ui/i18n/UserTexts.kt).
 */
data class UserMessage(val resId: Int, val args: List<String> = emptyList())

/** IllegalArgumentException с текстом для пользователя. */
class UserInputException(val userMessage: UserMessage, cause: Throwable? = null) :
    IllegalArgumentException(userMessage.resId.toString(), cause)

/** CertificateException с текстом для пользователя. */
class UserCertificateException(val userMessage: UserMessage) :
    CertificateException(userMessage.resId.toString())

/** Как require, но бросает [UserInputException] с текстом для пользователя. */
internal inline fun requireUser(condition: Boolean, message: () -> UserMessage) {
    if (!condition) throw UserInputException(message())
}
