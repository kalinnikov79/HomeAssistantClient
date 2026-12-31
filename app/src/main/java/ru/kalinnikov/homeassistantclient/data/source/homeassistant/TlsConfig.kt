package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.UserCertificateException
import ru.kalinnikov.homeassistantclient.R
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Настройки доверия к серверу.
 *
 * @property ignoreCertificateErrors отключает проверку цепочки и имени хоста. Только для отладки.
 * @property trustedCertificatesPem дополнительные доверенные сертификаты (PEM, может быть несколько
 *   блоков подряд). Нужны для самоподписанных сертификатов и собственных CA.
 */
data class TlsConfig(
    val ignoreCertificateErrors: Boolean = false,
    val trustedCertificatesPem: String = "",
)

/** Построение TLS-настроек из [TlsConfig] и разбор импортированных сертификатов. */
object TlsSupport {

    /** Фабрика сокетов с нужным доверием. Создаётся на каждый запрос, кеша нет. */
    fun socketFactory(config: TlsConfig): SSLSocketFactory {
        val context = SSLContext.getInstance("TLS")
        context.init(null, trustManagers(config), null)
        return context.socketFactory
    }

    /**
     * Менеджеры доверия:
     * - по умолчанию — системное хранилище;
     * - при импортированных сертификатах — системные CA плюс импортированные;
     * - при [TlsConfig.ignoreCertificateErrors] — принимает любой сертификат.
     */
    fun trustManagers(config: TlsConfig): Array<TrustManager> {
        if (config.ignoreCertificateErrors) {
            return arrayOf(TrustAllManager)
        }
        val custom = parseCertificates(config.trustedCertificatesPem)
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        if (custom.isEmpty()) {
            factory.init(null as KeyStore?)
            return factory.trustManagers
        }
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        systemIssuers().forEachIndexed { index, cert -> store.setCertificateEntry("system-$index", cert) }
        custom.forEachIndexed { index, cert -> store.setCertificateEntry("custom-$index", cert) }
        factory.init(store)
        return factory.trustManagers
    }

    /** Разбирает PEM (один или несколько блоков). Пустая строка даёт пустой список. */
    fun parseCertificates(pem: String): List<X509Certificate> {
        if (pem.isBlank()) return emptyList()
        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificates(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8)))
            .filterIsInstance<X509Certificate>()
    }

    /**
     * Приводит содержимое выбранного файла к PEM. Принимает PEM-текст или DER (бинарный .crt/.cer).
     * @throws CertificateException если в файле нет сертификата X.509.
     */
    fun importToPem(bytes: ByteArray): String {
        val text = String(bytes, Charsets.UTF_8)
        if (text.contains("-----BEGIN CERTIFICATE-----")) {
            val pem = text.trim() + "\n"
            if (parseCertificates(pem).isEmpty()) throw UserCertificateException(UserMessage(R.string.err_no_x509))
            return pem
        }
        // DER: сначала проверяем, что это действительно сертификат, затем оборачиваем в PEM.
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes))
        val base64 = java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(bytes)
        return "-----BEGIN CERTIFICATE-----\n$base64\n-----END CERTIFICATE-----\n"
    }

    private fun systemIssuers(): List<X509Certificate> {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        return factory.trustManagers
            .filterIsInstance<X509TrustManager>()
            .flatMap { it.acceptedIssuers.toList() }
    }

    /** Принимает любой сертификат. Используется только при явном включении в настройках. */
    private object TrustAllManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
