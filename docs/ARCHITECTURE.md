# Архитектура проекта

## Принципы

1. **Одна ветка, частые коммиты.** Каждый логический слой фиксируется отдельным коммитом; журнал коммитов и [`DEVELOPMENT_LOG.md`](DEVELOPMENT_LOG.md) идут синхронно.
2. **Разделение чистого Kotlin и Android.** Модели, валидация URL, авторизация, API-клиент и проверка подключения не зависят от `android.*` и тестируются JVM-юнит-тестами с подменным транспортом. Android-специфичные части (`Keystore`, `SharedPreferences`, `HttpsURLConnection`, Compose) вынесены на границу слоя `data`.
3. **Направление зависимостей — только вниз:** `ui → data/settings → data/source/homeassistant`; слой источника не знает об UI и хранилище настроек.
4. **Секреты изолированы.** `ConnectionSettingsRepository` отдаёт в UI только несекретную часть + флаги «секрет задан/не задан», а `SecretStore` читается только при выполнении сетевого запроса.

## Слои

### `data/settings`

- `ConnectionSettings.kt` — `AuthMode` (`TOKEN`, `USERNAME_PASSWORD`), `TlsSettings`, `ConnectionSettings` (только несекретные поля), `ConnectionSecrets` (токен, логин, пароль, OAuth-токены), `ImportedCertificate` (имя + PEM).
- `SecretStore.kt` — AES/GCM-шифрование файла `secrets.properties` в `context.noBackupFilesDir`, ключ в Android Keystore. Формат совместим по духу с референсным `HomeAssistantTokenStore`: Base64(`IV || ciphertext`) на каждую строку properties.
- `ConnectionSettingsRepository.kt` — `SharedPreferences` для URL, режима авторизации, флага `ignoreCertificateErrors` и списка PEM-сертификатов; фасад для `SecretStore` (методы `hasToken()`, `saveSecrets()`, `secrets()` и т. д.).

### `data/source/homeassistant`

- `HomeAssistantUrl.kt` — валидация и нормализация базового URL.
- `HomeAssistantTls.kt` — построение `SSLSocketFactory` / `X509TrustManager`:
  - по умолчанию — системное хранилище доверия;
  - при импортированных сертификатах — системные CA + пользовательские сертификаты в одном `KeyStore`, передаваемом в `TrustManagerFactory`;
  - при `ignoreCertificateErrors = true` — trust-all + `hostnameVerifier` принимающий любое имя (только для отладки).
  - парсинг PEM (поддерживается несколько блоков в одном файле) и DER.
- `HttpTransport.kt` — интерфейс `execute(HttpRequest, TlsSettings): HttpResponse` + модели запроса/ответа. Точка подмены для тестов.
- `UrlConnectionTransport.kt` — реализация на `HttpURLConnection` / `HttpsURLConnection`: таймауты (connect 5 с, read 10 с), `instanceFollowRedirects = false`, `useCaches = false`, чтение тела при ошибке для разбора JSON Home Assistant, применение TLS-конфигурации.
- `HomeAssistantAuth.kt` — два сценария:
  - `TOKEN`: напрямую используется long-lived access token;
  - `USERNAME_PASSWORD`: `POST /auth/login_flow` → `POST /auth/login_flow/{flow_id}` → `POST /auth/token` (`grant_type=authorization_code`), затем `grant_type=refresh_token` при истечении access token.
- `HomeAssistantApiClient.kt` — `GET /api/states`, возвращает список сущностей (модель `HomeAssistantEntity` по образцу архива) и проверяет HTTP 2xx.
- `ConnectionTester.kt` — оркестрация: валидация URL → получение access token → `GET /api/states` → `ConnectionCheckResult` (`Success(entityCount, newTokens)` / `Failure(message)`).

### `ui`

- `MainActivity.kt` — экран-заглушка: название, статус подключения и кнопка «Настройки подключения» (запуск `SettingsActivity`).
- `ui/settings/SettingsActivity.kt` — форма настроек на Jetpack Compose / Material 3: URL, переключатель способа авторизации, поля токена или логина/пароля, TLS-настройки, импорт/удаление сертификатов через SAF (`ActivityResultContracts.OpenDocument`), кнопки «Сохранить» и «Проверить подключение», текстовый статус результата.
- `ui/theme/` — цвета, типографика и тема Material 3 (тёмная схема, в духе референсного приложения).

## Ключевые решения

| Решение | Почему |
| --- | --- |
| Gradle Wrapper + Kotlin DSL, без Android Studio-specific плагинов | GigaIDE (форк IDEA) открывает стандартный Gradle-проект так же, как IDEA |
| Compose Material 3, версии из референсного архива | Проверенная совместимость Kotlin 2.0.21 + Compose plugin + BOM 2024.12.01 |
| `HttpURLConnection` вместо OkHttp/Retrofit | Меньше зависимостей; динамический `SSLSocketFactory` на каждый запрос конфигурируется напрямую |
| `HttpTransport` как интерфейс | Позволяет покрыть авторизацию, API и проверку подключения юнит-тестами без сети и без Android |
| `usesCleartextTraffic="true"` | Требуется для HTTP-адресов локального Home Assistant; компенсируется предупреждениями в UI и документации |
| Проверка по `/api/states` | Тот же endpoint, что в референсном приложении: подтверждает и доступность сервера, и валидность токена, и отдаёт количество сущностей |
| Сохранение настроек после успешной проверки | Не нужно дважды вводить пароль: при успешном `login_flow` полученные токены сразу пишутся в `SecretStore` |

## Точки расширения (следующие этапы)

- Экран выбора сущностей и виджет AppWidget — по образцу `widget/` из `ha-sensor-widget.zip`.
- Автоматическое обновление OAuth access token в фоновых запросах: `ConnectionTester.resolveAccessToken()` уже умеет рефрешить, останется вызывать его из фонового слоя.
- `network_security_config.xml` с доменными исключениями, если в будущем потребуется запретить cleartext для внешних хостов.
