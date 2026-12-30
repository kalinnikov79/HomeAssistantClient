# Архитектура проекта

Описание построено по факту текущего кода. Если код меняется, обновляйте этот файл в том же коммите.

## Принципы

1. **Одна ветка, частые коммиты.** Каждый логический шаг — отдельный коммит, запись в [`DEVELOPMENT_LOG.md`](DEVELOPMENT_LOG.md) — в том же коммите.
2. **Чистый Kotlin отделён от Android.** Всё, что можно проверить без устройства (URL, TLS-настройки, разбор JSON, авторизация, API, проверка подключения), лежит в `data/source/homeassistant` и тестируется на JVM. Android-части (Keystore, SharedPreferences, Compose, Activity) лежат рядом, но тонкие.
3. **Направление зависимостей:** `ui → data/settings → data/source/homeassistant`. Слой источника ничего не знает о хранилище и UI.
4. **Секреты изолированы.** UI получает секреты только в момент запроса; пароль не сохраняется; `toString()` не выводит секреты.
5. **Сеть без сюрпризов.** Нет редиректов, нет кеша, явные таймауты, ошибки превращаются в категории `FailureKind` с понятным текстом.

## Дерево пакетов

```
app/src/main/java/ru/kalinnikov/homeassistantclient/
  MainActivity.kt                      # главный экран-заглушка, кнопка настроек
  ui/theme/Theme.kt                    # Material 3, динамические цвета на Android 12+
  ui/settings/SettingsActivity.kt      # Activity настроек, хранит репозиторий
  ui/settings/SettingsScreen.kt        # форма: адрес, авторизация, TLS, сохранение, проверка
  data/settings/                       # хранение настроек и секретов (Android)
    ConnectionSettings.kt              #   несекретные настройки (модель)
    ConnectionSettingsRepository.kt    #   SharedPreferences + секреты, привязка refresh token к адресу
    SecretStore.kt                     #   AES/GCM + Android Keystore, файл в noBackupFilesDir
  data/source/homeassistant/           # сеть и протокол (чистый Kotlin)
    HomeAssistantUrl.kt                #   валидация и нормализация адреса
    TlsConfig.kt                       #   TlsConfig + TlsSupport (доверие, PEM/DER, trust-all)
    HttpTransport.kt                   #   интерфейс транспорта и модели запроса/ответа
    HttpUrlConnectionTransport.kt      #   реализация на HttpURLConnection
    HomeAssistantAuth.kt               #   login_flow, token (code / refresh)
    HomeAssistantApiClient.kt          #   GET /api/states
    ConnectionTester.kt                #   AuthMode, запрос и результат проверки, оркестрация
    ConnectionFailure.kt               #   FailureKind, ConnectionException, разбор HTTP-статусов
    HaJson.kt                          #   разбор JSON через Moshi, экранирование строк
  data/history/
    WeatherChartData.kt                #   периоды и тренд графика (перенесён без изменений)
  widget/                              # виджеты-выключатели (см. docs/WIDGET.md)
    WidgetLogic.kt                     #   чистая логика: интервалы, домены, число клавиш
    WidgetConfigStore.kt               #   настройки виджетов и кеш состояний (SharedPreferences)
    SwitchWidgetRenderer.kt            #   RemoteViews и обработчики нажатий
    SwitchWidgetProviders.kt           #   базовый провайдер и четыре варианта (1/2 клавиши, 1x1/2x1)
    SwitchToggleReceiver.kt            #   нажатие: homeassistant.toggle и обновление
    SwitchStateWorker.kt               #   фоновая проверка (WorkManager, шаг 15 минут)
    SwitchWidgetConfigActivity.kt      #   окно настройки при добавлении виджета
    sensor/                            # виджет датчиков с графиками (см. docs/WIDGET.md, раздел «Датчики»)
      SensorWidgetProvider.kt          #   провайдер 2x1, ACTION_REFRESH, очистка при удалении
      SensorWidgetConfigActivity.kt    #   окно настройки (Compose): до 3 датчиков, цвета, размеры
      SensorWidgetConfigStore.kt       #   настройки и кеш значений (SharedPreferences sensor_widgets)
      SensorWidgetFormatting.kt        #   категории величин, форматирование значений
      SensorWidgetRenderer.kt          #   RemoteViews, строки, тап по строке открывает график
      SensorWidgetBitmaps.kt           #   растровый фон со скруглением и окрашенные иконки, цвета текста
      SensorWidgetUpdater.kt           #   один GET /api/states на все виджеты
      SensorWorkScheduler.kt           #   WorkManager, периодика 15 минут
      SensorHistoryActivity.kt         #   диалог с графиком (перенесён из референса)
      HomeAssistantHistoryChartData.kt #   построение данных графика (перенесён без изменений)
      SensorNavigation.kt              #   навигация из виджета в график
app/src/test/java/...                  # JVM unit-тесты
docs/                                  # документация
```

## Слои

### `data/source/homeassistant` — протокол

- **`HomeAssistantUrl`** — `parse(input)` возвращает нормализованный адрес или бросает `IllegalArgumentException` с текстом для пользователя. `endpoint("/api/states")` склеивает путь.
- **`TlsConfig` и `TlsSupport`** — `TlsConfig(ignoreCertificateErrors, trustedCertificatesPem)`. `TlsSupport.socketFactory()` строит `SSLSocketFactory`:
  - по умолчанию системное хранилище;
  - с импортированными сертификатами — системные CA + импортированные в одном `KeyStore`;
  - при `ignoreCertificateErrors` — trust-all (вместе с hostname verifier в транспорте).
  - `importToPem()` принимает PEM или DER и возвращает PEM.
- **`HttpTransport`** — интерфейс `execute(HttpRequest, TlsConfig): HttpResponse`. Единственная точка подмены сети в тестах.
- **`HttpUrlConnectionTransport`** — реализация. Таймауты 5/10 с, `instanceFollowRedirects = false`, `useCaches = false`, TLS-настройки только для HTTPS.
- **`HomeAssistantAuth`** — три операции: `startLoginFlow`, `submitCredentials` (возвращает authorization code), `exchangeCode` / `refresh` (возвращают `TokenPair`). Подробности — [CONNECTION.md](CONNECTION.md).
- **`HomeAssistantApiClient`** — `countEntities()` делает `GET /api/states` с Bearer-токеном и проверяет, что ответ — JSON-массив.
- **`ConnectionTester`** — единая точка входа «проверить»: `check(ConnectionCheckRequest): ConnectionCheckResult`. Ловит все исключения и превращает их в `Failure(kind, message)`. Ничего не сохраняет.
- **`ConnectionFailure`** — `FailureKind` (категории ошибок), `ConnectionException`, и `HttpResponse.requireSuccess()` для стандартного разбора статусов 401/403/404/3xx/5xx.
- **`HaJson`** — Moshi без моделей: объекты как `Map`, массивы как `List`. `quote()` экранирует строки для ручной сборки JSON.

### `data/settings` — хранение (Android)

- **`ConnectionSettings`** — несекретная модель: адрес, `AuthMode`, логин, `TlsConfig`.
- **`SecretStore`** — зашифрованный key-value файл. `get`, `put`, `remove`, `clear`. Значения — Base64(IV || ciphertext). Если ключ потерян, `get` возвращает `null`.
- **`ConnectionSettingsRepository`** — фасад. `loadSettings()`, `save(settings, token)` (пустой токен не затирает сохранённый), `storedLongLivedToken()`, `storedRefreshToken(url)` (только для того же адреса), `saveRefreshToken()`, `clearSecrets()`.

### `ui`

- **`MainActivity`** — заглушка с текстом и кнопкой «Настройки подключения» (запускает `SettingsActivity`).
- **`SettingsActivity`** — создаёт `ConnectionSettingsRepository` и показывает `SettingsScreen`.
- **`SettingsScreen`** — Compose-форма:
  - состояние несекретных полей через `rememberSaveable`;
  - токен и пароль через `remember` (не попадают в `savedInstanceState`);
  - «Сохранить» → `repository.save()`;
  - «Проверить подключение» → `ConnectionTester.check()` в `Dispatchers.IO`, значения из состояния читаются заранее в основном потоке;
  - импорт сертификата через `ActivityResultContracts.OpenDocument`.
- **`ui/theme`** — `HomeAssistantClientTheme` (Material 3).

Строки интерфейса экрана настроек пока написаны прямо в коде. Перенос в `strings.xml` — в списке технического долга.

## Поток «Проверить подключение»

```
SettingsScreen.onCheck()
  └─ (main) собрать копии значений формы
  └─ (IO)  ConnectionCheckRequest(..., storedLongLivedToken, storedRefreshToken(url), tls)
        └─ ConnectionTester.check()
              ├─ HomeAssistantUrl.parse()           → INVALID_URL
              ├─ TOKEN:  Bearer → HomeAssistantApiClient.countEntities()
              └─ LOGIN:  login_flow → token(code) → countEntities()   (пароль в форме)
                          или refresh → countEntities()               (пароля нет)
        └─ Success(count, newRefreshToken?)
  └─ если newRefreshToken → repository.saveRefreshToken(url, token)
  └─ статус в UI
```

## Ключевые решения

| Решение | Почему |
| --- | --- |
| Gradle Kotlin DSL + Wrapper 8.9, версии из референса | GigaIDE открывает стандартный Gradle-проект; версии проверены в архиве |
| Compose Material 3 | Современный UI, совместимость Kotlin 2.0.21 + Compose plugin |
| `HttpURLConnection`, без OkHttp/Retrofit | Меньше зависимостей; TLS-настройки задаются прямо на соединении |
| `HttpTransport` как интерфейс | Тесты проверки подключения идут без сети и без Android |
| Moshi без моделей (`Any`) | Для проверки подключения достаточно `Map`/`List`; меньше кода |
| Проверка через `/api/states` | Тот же endpoint, что в референсе: подтверждает сервер, токен и даёт число сущностей |
| Refresh token привязан к адресу | `client_id` = адрес; при смене адреса токен не должен использоваться |
| Пароль не сохраняется | Меньше секретов на устройстве; сессия (refresh token) покрывает повторные проверки |
| Редиректы не выполняются | Токен не должен уйти на другой адрес |
| `usesCleartextTraffic="true"` | Нужен для `http://` в локальной сети; риск показывается в UI и здесь |
| `ConnectionTester` без побочных эффектов | Проверка ничего не меняет, сохранение явное и предсказуемое |

## Технический долг

- Строки экрана настроек — в коде, не в `strings.xml`.
- `SettingsScreen` большой (около 350 строк): при росте вынести секции в отдельные composable и перейти на ViewModel.
- Нет `network_security_config.xml`: cleartext разрешён для всего приложения.
- Не реализован MFA-шаг входа.
- Refresh выполняется при каждой проверке; фонового обновления токена пока нет.
