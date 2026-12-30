# Изучение референсного архива `ha-sensor-widget.zip`

Архив лежит в корне репозитория с первого коммита (`77fb9d7`). Распакован во временный каталог для изучения, **в состав нового проекта исходники архива не переносятся целиком**: это отдельное приложение с другим application ID и другим набором экранов.

## Что внутри

73 файла, корневая папка `ha-sensor-widget/`. Самостоятельный Android-проект **HA Sensor Widget** (`ru.kalinnikov.hasensors`), выделенный из приложения Weather Station.

### Стек и конфигурация

| Параметр | Значение |
| --- | --- |
| AGP | 8.7.3 |
| Gradle Wrapper | 8.9 (`gradle-8.9-bin.zip`) |
| Kotlin | 2.0.21 + `org.jetbrains.kotlin.plugin.compose` |
| Compose BOM | 2024.12.01, Material 3 |
| compileSdk / targetSdk / minSdk | 35 / 35 / 28 |
| Java | 17 |
| Сеть | `android.permission.INTERNET`, `android:usesCleartextTraffic="true"` |
| Зависимости сети/данных | `kotlinx-coroutines-android`, `moshi-kotlin` (`HttpURLConnection` без Retrofit/OkHttp) |

### Ключевые исходники

- `MainActivity.kt` — launcher-экран: URL + long-lived token, кнопки «Сохранить подключение» и «Проверить подключение»; проверка вызывает `GET /api/states` и показывает количество сущностей.
- `data/source/homeassistant/HomeAssistantUrl.kt` — валидация URL: только `http`/`https`, обязателен host, запрещены `userInfo`/`query`/`fragment`.
- `data/source/homeassistant/HomeAssistantApiClient.kt` — `GET /api/states` и `GET /api/history/period/...`, Bearer-авторизация, connect 5 с / read 8 с, `instanceFollowRedirects = false`, парсинг через Moshi.
- `data/source/homeassistant/HomeAssistantTokenStore.kt` — токен в `noBackupFilesDir` (`.properties`), шифрование AES/GCM, ключ `weather_station_home_assistant_token` в Android Keystore.
- `data/settings/StationConfigRepository.kt` — одно подключение в `SharedPreferences` (`ha_companion_connection`), `SOURCE_ID = "standalone-home-assistant"`.
- `widget/` — AppWidget 2×1, конфигуратор датчиков, экран истории с графиками, хранение настроек виджета.
- `docs/DEVELOPMENT_NOTES.md`, `prompts/START_HERE.md` — ценный список поведенческих решений и ограничений (stale data guard, inexact alarm, форматирование чисел с учётом locale и др.).

## Что полезно взять в новый проект

1. **Версии инструментов и Gradle Wrapper** — проверенная связка AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.9 / JDK 17 / SDK 35; wrapper-файлы (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`) скопированы как есть.
2. **Правила валидации базового URL** — только HTTP/HTTPS, обязательный host, запрет userinfo/query/fragment, нормализация завершающего `/`.
3. **Идея раздельного хранения секретов** — `SharedPreferences` для настроек + зашифрованный файл в `noBackupFilesDir` с ключом Android Keystore (AES/GCM, случайный IV 12 байт, тег 128 бит). В новом проекте хранилище расширено до нескольких секретов (токен, логин, пароль, OAuth-токены).
4. **Подход к HTTP-клиенту** — `HttpURLConnection`, отключённые редиректы, явные таймауты, понятные сообщения для 401/403, разбор JSON через Moshi. В новом проекте добавлен слой `HttpTransport`, чтобы тестировать клиент без сети и подменять TLS-настройки.
5. **Стиль документации** — отдельный журнал решений/ограничений и честная фиксация того, какие проверки реально запускались.

## Что нового / отличается от архива

- **Новый package и application ID**: `ru.kalinnikov.homeassistantclient` — данные и настройки не пересекаются с `ru.kalinnikov.hasensors`.
- **Авторизация по логину/паролю** через `/auth/login_flow` + `/auth/token` с обновлением короткоживущего access token (в архиве только long-lived token).
- **TLS**: импорт самоподписанного/CA-сертификата (PEM/DER) и опциональное игнорирование ошибок сертификата (в архиве стандартный trust store без настроек).
- **Пока нет виджета и экранов сущностей** — текущая задача только каркас + настройки подключения.

## Вопросы, которые сохраняем из архива на будущее

- Ошибки сети не должны «обнулять» удачные подключения и метки успешного обновления.
- Никогда не логировать токены/пароли и не класть их в тестовые фикстуры.
- Bearer-токен по HTTP передаётся открыто: это допустимо только в доверенной LAN и должно проговариваться в UI/документации.
