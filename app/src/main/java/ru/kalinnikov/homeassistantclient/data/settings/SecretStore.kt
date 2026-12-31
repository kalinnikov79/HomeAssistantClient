package ru.kalinnikov.homeassistantclient.data.settings

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.requireUser
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Зашифрованное хранилище секретов.
 *
 * - Значения шифруются AES/GCM ключом из Android Keystore. Ключ не покидает аппаратный
 *   или доверенный модуль устройства и не хранится в файлах приложения.
 * - Файл лежит в `noBackupFilesDir`, поэтому не попадает в облачный бэкап.
 * - Формат строки: Base64(IV[12 байт] || ciphertext). Файл — обычный `.properties`.
 * - Если ключ потерян (например, после сброса), значение не расшифровывается,
 *   и [get] возвращает null: пользователь введёт секрет заново.
 */
class SecretStore(context: Context) {

    private val file = File(context.noBackupFilesDir, FILE_NAME)

    /** Возвращает значение или null, если его нет или его не удалось расшифровать. */
    @Synchronized
    fun get(key: String): String? {
        val encoded = load().getProperty(key) ?: return null
        return try {
            decrypt(encoded)
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    @Synchronized
    fun put(key: String, value: String) {
        val props = load()
        props.setProperty(key, encrypt(value))
        save(props)
    }

    @Synchronized
    fun remove(key: String) {
        val props = load()
        if (props.remove(key) != null) save(props)
    }

    /** Удаляет все секреты. */
    @Synchronized
    fun clear() {
        file.delete()
    }

    private fun load(): Properties {
        val props = Properties()
        if (file.exists()) {
            file.inputStream().use { props.load(it) }
        }
        return props
    }

    /** Пишет во временный файл и переименовывает, чтобы не потерять данные при сбое записи. */
    private fun save(props: Properties) {
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.outputStream().use { props.store(it, null) }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + cipherText, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        requireUser(bytes.size > IV_SIZE) { UserMessage(R.string.err_corrupted_value) }
        val iv = bytes.copyOfRange(0, IV_SIZE)
        val cipherText = bytes.copyOfRange(IV_SIZE, bytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    /** Возвращает ключ из Keystore, при первом обращении создаёт его. */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val FILE_NAME = "connection_secrets.properties"
        const val KEY_ALIAS = "ha_client_secrets_aes"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
        const val KEY_SIZE_BITS = 256
    }
}
