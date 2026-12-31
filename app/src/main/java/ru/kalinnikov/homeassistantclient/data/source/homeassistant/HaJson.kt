package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import java.io.IOException

/**
 * Работа с JSON без привязки к моделям: Moshi читает объекты как Map, массивы как List.
 * Такой подход достаточен для проверки подключения и не требует кодогенерации.
 */
internal object HaJson {

    private val adapter = Moshi.Builder().build().adapter(Any::class.java)

    /** Разбирает JSON. Любая ошибка разбора превращается в [ConnectionException]. */
    fun parse(body: String): Any? = try {
        adapter.fromJson(body)
    } catch (e: IOException) {
        throw invalid(e)
    } catch (e: JsonDataException) {
        throw invalid(e)
    }

    /** Разбирает JSON-объект; если в ответе не объект, бросает исключение. */
    @Suppress("UNCHECKED_CAST")
    fun parseObject(body: String): Map<String, Any?> =
        parse(body) as? Map<String, Any?> ?: throw invalid(null)

    /**
     * Экранирует строку как JSON-строку, включая кавычки. Нужен, потому что тела запросов
     * к Auth API собираются вручную, без сериализатора.
     */
    fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2).append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        return sb.append('"').toString()
    }

    private fun invalid(cause: Throwable?) = ConnectionException(
        FailureKind.UNEXPECTED,
        UserMessage(R.string.err_bad_json),
        cause,
    )
}
