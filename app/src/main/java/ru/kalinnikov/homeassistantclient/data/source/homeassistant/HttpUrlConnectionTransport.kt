package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection

/**
 * Реализация [HttpTransport] на стандартном [HttpURLConnection].
 * Без внешних библиотек, поэтому её легко понять и отлаживать.
 *
 * Особенности:
 * - редиректы не выполняются: токен не должен уйти на другой адрес;
 * - нет кеша;
 * - таймауты: соединение 5 с, чтение 10 с;
 * - TLS-настройки применяются только к HTTPS-соединениям.
 */
class HttpUrlConnectionTransport : HttpTransport {

    override fun execute(request: HttpRequest, tls: TlsConfig): HttpResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }

            if (connection is HttpsURLConnection) {
                connection.sslSocketFactory = TlsSupport.socketFactory(tls)
                if (tls.ignoreCertificateErrors) {
                    connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
            }

            val body = request.body
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }

            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return HttpResponse(code, text)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 10_000
    }
}
