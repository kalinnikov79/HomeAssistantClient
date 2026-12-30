package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import java.io.IOException

/** HTTP-запрос без привязки к конкретной библиотеке. */
data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

/** HTTP-ответ: код и тело как текст (UTF-8). */
data class HttpResponse(
    val code: Int,
    val body: String,
)

/**
 * Точка подмены сети. В приложении реализация — [HttpUrlConnectionTransport];
 * в тестах — заглушка, которая отдаёт заранее заданные ответы.
 */
interface HttpTransport {
    /** @throws IOException при ошибках сети и TLS (SSLException — наследник IOException). */
    @Throws(IOException::class)
    fun execute(request: HttpRequest, tls: TlsConfig): HttpResponse
}
