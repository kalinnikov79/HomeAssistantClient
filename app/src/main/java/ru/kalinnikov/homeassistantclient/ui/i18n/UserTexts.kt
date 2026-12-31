package ru.kalinnikov.homeassistantclient.ui.i18n

import android.content.Context
import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserCertificateException
import ru.kalinnikov.homeassistantclient.data.UserInputException
import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionException

/** Переведённый текст сообщения из слоя данных. */
fun UserMessage.text(context: Context): String = context.getString(resId, *args.toTypedArray())

/**
 * Текст ошибки для показа пользователю. Для ошибок с готовым сообщением — переведённый текст,
 * для остальных — [fallbackRes].
 */
fun Throwable.userText(context: Context, fallbackRes: Int = R.string.err_unknown): String = when (this) {
    is ConnectionException -> userMessage.text(context)
    is UserInputException -> userMessage.text(context)
    is UserCertificateException -> userMessage.text(context)
    else -> message ?: context.getString(fallbackRes)
}
