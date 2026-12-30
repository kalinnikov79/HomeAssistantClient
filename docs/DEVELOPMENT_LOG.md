# Журнал разработки

Хронологический журнал действий. Новые записи добавляются **сверху**. Каждая запись: дата, что сделано, коммит, что проверено и что не проверено. Так коллега может восстановить ход работы без чтения истории чата.

Ветка разработки: `arena/6511c5b1-homeassistantclient` (база — `main` @ `77fb9d7`).

---

## 2026-12-30 — Старт проекта

### Изучение референса
- Распакован `ha-sensor-widget.zip` во временный каталог (вне репозитория). Состав и выводы — в [`REFERENCE_WIDGET.md`](REFERENCE_WIDGET.md).
- Выбран стек архива: AGP 8.7.3, Kotlin 2.0.21, Gradle 8.9, JDK 17, compileSdk/targetSdk 35, minSdk 28, Compose Material 3.
- Изучены документация Home Assistant по аутентификации (`/auth/login_flow`, `/auth/token`) и REST API (`/api/states`, Bearer-токен).

### Окружение
- В песочнице нет JDK, Gradle и Android SDK; сеть ограничена GitHub, npm, PyPI. **Сборка и unit-тесты в этой сессии не запускались**, поэтому их результат в журнале не утверждается, пока не будет выполнен локально.

### Каркас приложения (коммит: «feat: пустой каркас приложения с кнопкой настроек»)
- Gradle Kotlin DSL: `settings.gradle.kts` (`rootProject.name = HomeAssistantClient`, модуль `:app`), корневой `build.gradle.kts`, `app/build.gradle.kts`.
- Версии зависимостей — в `gradle/libs.versions.toml`: AGP 8.7.3, Kotlin 2.0.21 (+ plugin Compose), Compose BOM 2024.12.01, Moshi 1.15.1, coroutines 1.9.0. Взято из референса; лишние зависимости (Retrofit, Espresso, Lifecycle) не перенесены.
- Gradle Wrapper 8.9 скопирован из `ha-sensor-widget` (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`).
- `namespace` и `applicationId` = `ru.kalinnikov.homeassistantclient`, `minSdk 28`, `targetSdk/compileSdk 35`, Java 17.
- Манифест: `INTERNET`, `allowBackup=false`, `usesCleartextTraffic=true` (нужно для http://), `MainActivity` (launcher), `SettingsActivity` (не экспортируется).
- `MainActivity` — заглушка с текстом и кнопкой «Настройки подключения», открывает `SettingsActivity`.
- `SettingsActivity` — временная заглушка; форма будет на следующем шаге.
- Тема Material 3 (`ui/theme/Theme.kt`): динамические цвета на Android 12+.
- `.gitignore` (в т.ч. `local.properties`), `gradle.properties`, `local.properties.example`.
- **Проверка:** сборка не запускалась (нет JDK/Android SDK в песочнице; `services.gradle.org` недоступен). Нужно выполнить `./gradlew :app:assembleDebug` локально.

### План проверки подключения на реальном сервере
- **Сценарий:** Home Assistant за HTTPS с доверенным сертификатом (внешний доступ, без импорта CA и без режима «игнорировать ошибки»). Проверяются оба способа входа: сначала долгосрочный токен, затем логин и пароль.
- **Ожидаемое поведение:** адрес `https://...` проходит валидацию; TLS работает через системное хранилище доверия; «Проверить подключение» возвращает число сущностей из `/api/states`; для логина и пароля сохраняется только refresh token.
- **Статус сборки:** чистый прогон `gradlew.bat clean :app:testDebugUnitTest :app:assembleDebug` у пользователя: `BUILD SUCCESSFUL in 14s`, 42 задачи выполнены. Предупреждение `Unable to strip libandroidx.graphics.path.so` — штатное (AGP оставляет библиотеку без strip), на сборку не влияет. Источник Android SDK: по сообщению пользователя, `local.properties` с правильным путём или `ANDROID_HOME`; точный источник не выяснен.
- **Что сделать пользователю:** указать `sdk.dir` на Android SDK (обычно `C:/Users/ИМЯ/AppData/Local/Android/Sdk`), затем запустить `gradlew.bat :app:testDebugUnitTest :app:assembleDebug` и прислать результат.
- **Результаты:** сборка и тесты пройдены. APK установлен на устройство.
  - Вход по долгосрочному токену на HTTPS-сервере: работает.
  - Вход по логину и паролю: работает.
  - Неверные данные: для токена получена ошибка 401 (ожидаемо). Для логина и пароля получено сообщение «Неверный логин или пароль» (ожидаемо: HTTP 200 с `invalid_auth`).
  - Самоподписанный сертификат и режим «игнорировать ошибки» не проверялись (сценарий был с доверенным сертификатом).

### Блокировка повторного тапа на 5 секунд (коммит: «feat(widget): блокировка тапа 5 с с вибрацией»)
- Запрос пользователя: после команды клавиша 5 секунд не принимает нажатия; при нажатии в это время телефон вибрирует.
- Реализация: `TapLock` (в памяти процесса, на каждую клавишу отдельно, `LOCK_MS = 5000`). `SwitchToggleReceiver` проверяет и занимает блокировку до `goAsync`. Если блокировка занята, команда не отправляется и вызывается вибрация 80 мс (`VibrationEffect`, для Android 12+ через `VibratorManager`).
- Если команда не ушла (нет настроек или ошибка связи), блокировка снимается сразу, чтобы пользователь мог повторить.
- Добавлено разрешение `android.permission.VIBRATE`.
- **Проверка на Samsung S25 Ultra (Android 17):** задержка 5 с работала, вибрации не было. Причина: вибрация шла без назначения (`USAGE_UNKNOWN`), а Android 13+ отбрасывает такие вибрации из фонового процесса. Исправлено: вибрация с назначением «уведомление» (`VibrationAttributes.USAGE_NOTIFICATION` на Android 13+, `AudioAttributes.USAGE_NOTIFICATION_EVENT` на Android 12 и ниже). Вибрация подчиняется настройке вибрации уведомлений и беззвучному режиму. Если при беззвучном режиме вибрация нужна, назначение меняется на «будильник».
- Тесты: `TapLockTest` (пять сценариев). Сборка и тесты в песочнице не запускались.
- Окружение: песочница пересоздавалась. Рабочее дерево восстановлено через `git fetch origin` и `git reset --mixed FETCH_HEAD` на `20fa2bf`, файлы совпали с origin.

### Правки виджетов после проверки на устройстве (коммит: «feat(widget): квадратные 1x1, общая подпись, обновление через 3 с»)
- Пользователь подтвердил: виджет работает.
- Запросы пользователя:
  1. **1x1 — квадратный без скругления.** Фон выбирается по размеру: `widget_background_square` для 1x1 и `widget_background` для 2x1. Размер определяется по имени провайдера (`WidgetLogic.isSquare`), фон задаётся через `setInt(root, "setBackgroundResource", ...)`.
  2. **Два выключателя в 1x1 — одна подпись.** Новый макет `widget_switch_two_square`: ряд из двух клавиш и одна общая подпись `shared_caption`. В окне настройки для этого варианта одно поле «Подпись под выключателями»; вторая клавиша хранит пустую подпись.
  3. **Запрос состояния через 3 секунды после тапа.** Тап только переключает (`homeassistant.toggle`), затем `SwitchWorkScheduler.refreshWidgetAfter` ставит одноразовую задачу WorkManager с задержкой 3 с (`REPLACE` по виджету, поэтому повторные тапы не дублируют запрос).
  4. **Принудительный запрос при создании виджета.** После «Сохранить» вызывается `WidgetStateUpdater.refreshAsync`, которое не проверяет интервал.
- Рефакторинг: все запросы состояния собраны в `WidgetStateUpdater.refresh`. Раньше было два пути (периодика и тап), теперь один.
- Удалено: `SwitchWorkScheduler.refreshNow` и `SwitchStateWorker.KEY_FORCE`; заменены на `refreshAsync` и `KEY_WIDGET_ID`.
- Тесты: добавлен `WidgetLogicTest.squareIsOnlyOneByOne`.
- **Проверка:** сборка и тесты в песочнице не запускались. Ожидается подтверждение на устройстве: квадратный фон у 1x1, одна подпись у 1x1 с двумя клавишами, обновление через 3 с, обновление сразу после создания.

### Исправление трёх упавших тестов (коммит: «fix: countEntities считает элементы /api/states без разбора полей»)
- **Симптом (у пользователя):** упали `ConnectionTesterTest.tokenCheckSucceedsAndCountsEntities`, `loginWithPasswordRunsFullFlowAndReturnsRefreshToken`, `loginWithoutPasswordUsesStoredRefreshToken`.
- **Причина:** в предыдущем коммите `countEntities` стал вызывать `listStates`, который разбирает сущности и отбрасывает элементы без полей `entity_id` и `state`. Тестовый ответ содержит только `entity_id`, поэтому счётчик давал 0 вместо 2.
- **Исправление:** `countEntities` снова считает элементы JSON-списка. Добавлен регрессионный тест `EntityStatesTest.countEntitiesCountsItemsEvenWithoutStateField`.
- **Проверка:** сборка и тесты в песочнице не запускались. Ожидается, что три теста пройдут; подтверждение — повторный прогон `gradlew.bat clean :app:testDebugUnitTest` на машине пользователя.

### Виджеты-выключатели (коммит: «feat: виджеты-выключатели 1/2 клавиши, 1x1 и 2x1»)
- Задача пользователя: виджет-выключатель, 1 и 2 клавиши, размеры 1x1 и 2x1. Тап отправляет вкл/выкл. Под выключателем подпись. Окно настройки при добавлении: сущность (только switch и input_boolean), подпись, интервал проверки в минутах.
- Решения, согласованные с пользователем: все четыре варианта доступны в 1x1 и 2x1; интервал не меньше 15 минут (ограничение WorkManager).
- Сделано:
  - `data/source/homeassistant/HomeAssistantApiClient.kt`: `listStates`, `getState`, `toggle` (сервис `homeassistant.toggle`), `EntityIds` для проверки entity_id.
  - `data/settings/ConnectionAccess.kt`: токен для фоновых задач (токен или refresh по логину).
  - `widget/`: `WidgetLogic` (чистая логика), `WidgetConfigStore`, `SwitchWidgetRenderer`, `SwitchWidgetProviders` (4 варианта), `SwitchToggleReceiver` (нажатие в фоне через goAsync), `SwitchStateWorker` (WorkManager, шаг 15 минут, интервал каждого виджета учитывается отдельно), `SwitchWidgetConfigActivity` (Compose-окно настройки).
  - Ресурсы: `switch_on`/`switch_off` (векторы), `widget_background`, макеты `widget_switch_one`/`widget_switch_two`, четыре `appwidget-provider` XML, строки.
  - Манифест: 4 ресsiver-провайдера, `SwitchToggleReceiver` (не экспортируется), окно настройки с `APPWIDGET_CONFIGURE`.
  - Зависимость `androidx.work:work-runtime-ktx:2.9.1`.
  - Тесты: `WidgetLogicTest`, `EntityStatesTest`.
  - `docs/WIDGET.md` — описание для коллеги.
- **Проверка:** сборка и тесты в песочнице не запускались. Не проверено на устройстве: отрисовка, нажатие, фоновое обновление, окно настройки.
- **Открытые вопросы:** интервал ниже 15 минут невозможен через WorkManager; AlarmManager даст точность ценой батареи, по решению пользователя.

### Имена APK (коммит: «build: имена APK HAClient.apk и HAClient-Debug.apk»)
- Задача пользователя: файл на выходе называется `HAClient.apk`, debug-вариант — `HAClient-Debug.apk`.
- Сделано: в `app/build.gradle.kts` после `assembleDebug`/`assembleRelease` файл переименовывается: debug → `HAClient-Debug.apk`, release → `HAClient.apk`.
- Первая попытка через `androidComponents { onVariants { output.outputFileName } }` дала `Unresolved reference: outputFileName` у пользователя (AGP 8.7). Исправлено переходом на `doLast` у assemble-задач, без Variant API.
- `docs/BUILD.md` обновлён: пути к APK для debug и release, отмечено, что release без подписи.
- **Проверка:** пока не выполнена. Нужно `gradlew.bat :app:assembleDebug` и убедиться, что в `app\build\outputs\apk\debug\` появился `HAClient-Debug.apk`.
- **Риск:** подписи для release нет (signingConfig не задан), поэтому `HAClient.apk` будет неподписанным. Для установки на телефон используйте debug-вариант.

### Исправление сборки на Windows (коммит: «docs: инструкция по сборке на Windows, local.properties и окончания строк»)
- **Симптом:** `SDK location not found ... local.properties`. Пользователь указал путь к JDK (`C:\Java\jdk-17.0.16.8-hotspot\`), но Gradle ищет **Android SDK**.
- **Причина:** JDK и Android SDK — разные компоненты. `sdk.dir` в `local.properties` должен указывать на каталог Android SDK. В проекте он не был задан, а в инструкции это не было разделено.
- **Что сделано:**
  - `docs/BUILD.md` — пошагово: установка Android SDK (API 35, Build-Tools), `local.properties` (пример пути для Windows), Gradle JVM = JDK 17, команды `gradlew.bat`, таблица типичных ошибок.
  - `local.properties.example` переписан: явно сказано про SDK и JDK, даны варианты путей (Windows, macOS, Linux), плейсхолдер в ASCII.
  - `README.md` — быстрый старт для Windows со ссылкой на `BUILD.md`.
  - `.gitattributes`: при checkout `gradlew.bat` и `*.bat` получают CRLF, `gradlew` и `*.kts`/`*.properties` — LF; `gradle-wrapper.jar` помечен бинарным. В самом репозитории (индекс) файлы хранятся с LF, как и раньше; для уже существующих клонов CRLF появится после пересоздания checkout.
- **Не сделано:** `local.properties` не создан в репозитории: путь к SDK у каждого свой и файл не коммитится.
- **Проверка:** сборка не запускалась (нет SDK в песочнице). Первый запуск `gradlew.bat :app:assembleDebug` на машине пользователя — следующий шаг.
- **Заметка о ветке:** после сессии локальная ветка в песочнице откатилась к `77fb9d7`, а файлы остались неотслеженными. Ветка сверена с `origin/arena/6511c5b1-homeassistantclient` (`2a23444`) через `git reset --mixed` без смены ветки; дальнейшие коммиты идут поверх `2a23444`.

### Экран настроек и документация подключения (коммит: «feat: экран настроек подключения и проверка»)
- `ui/settings/SettingsScreen.kt` — Compose-форма: адрес с предупреждением про HTTP; переключатель «Долгосрочный токен» / «Логин и пароль»; TLS-переключатель «Игнорировать ошибки сертификата» с предупреждением; импорт сертификата (`OpenDocument`), удаление импортированных; «Сохранить», «Проверить подключение», «Забыть токен и сессию».
- `ui/settings/SettingsActivity.kt` — создаёт `ConnectionSettingsRepository`, показывает форму.
- Токен и пароль не сохраняются в `rememberSaveable`. Значения состояния читаются в основном потоке до перехода в `Dispatchers.IO`.
- `docs/CONNECTION.md` — подробное описание подключения: адрес, TLS, оба способа входа, категории ошибок, хранение, ручная проверка.
- `docs/ARCHITECTURE.md` переписан по факту кода (раньше содержал планы, которые изменились: `AuthMode` живёт в слое источника, `ConnectionTester` без побочных эффектов).
- **Проверка:** сборка и тесты не запускались (нет JDK/Android SDK). Ручная проверка на устройстве не проводилась.

### Слой подключения к Home Assistant (коммит: «feat: слой подключения к Home Assistant и тесты»)
- `data/source/homeassistant/`: `HomeAssistantUrl` (проверка и нормализация адреса), `TlsConfig` + `TlsSupport` (системное доверие, импорт PEM/DER, режим «игнорировать ошибки»), `HttpTransport` + `HttpUrlConnectionTransport` (сеть без редиректов, таймауты 5/10 с), `HomeAssistantAuth` (login_flow → token → refresh), `HomeAssistantApiClient` (`GET /api/states`), `ConnectionTester` (оркестрация «проверить»), `ConnectionFailure` (категории ошибок), `HaJson` (разбор JSON и экранирование).
- `data/settings/`: `ConnectionSettings` (несекретные поля), `SecretStore` (AES/GCM + Android Keystore, файл в `noBackupFilesDir`), `ConnectionSettingsRepository` (SharedPreferences + секреты; refresh token привязан к адресу).
- Решение: `ConnectionTester` ничего не сохраняет. Он возвращает `newRefreshToken`, а сохраняет вызывающий код. Пароль не сохраняется никогда.
- Решение: TLS-доверие для самоподписанного сертификата — импорт его PEM/DER в дополнение к системным CA. Флаг «игнорировать ошибки» отключает проверку полностью и помечен как только для отладки.
- Тесты (JVM, без сети): `HomeAssistantUrlTest`, `ConnectionTesterTest` (токен, логин/пароль, MFA, refresh, 401, 404/не-JSON, редирект, TLS, сеть, отсутствие секретов в toString), `HaJsonAndTlsTest`.
- **Проверка:** тесты не запускались (нет JDK в песочнице). Запустить: `./gradlew :app:testDebugUnitTest`.

### Документация (коммит: «docs: README, архитектура, журнал и описание референса»)
- `README.md` — цель, статус, быстрый старт, список документов, раздел безопасности.
- `docs/ARCHITECTURE.md` — слои (`ui`, `data/settings`, `data/source/homeassistant`), принципы, ключевые решения, точки расширения.
- `docs/REFERENCE_WIDGET.md` — разбор референсного архива.
- `docs/DEVELOPMENT_LOG.md` — этот файл.

### Решения, принятые на старте
- Application ID: `ru.kalinnikov.homeassistantclient` (отличается от `ru.kalinnikov.hasensors` из архива, чтобы приложения не конфликтовали).
- Вход по логину/паролю — через `login_flow` и `/auth/token`; `grant_type=password` в Home Assistant не поддерживается.
- Самоподписанные сертификаты: импорт пользовательского CA/сертификата (PEM/DER); «игнорировать ошибки сертификата» — отдельный явный переключатель с предупреждением.
- Секреты — в зашифрованном хранилище (Android Keystore + AES/GCM), в Git не попадают.

### Дальше по плану
1. ~~Gradle-каркас~~ и ~~пустой `MainActivity`~~ — сделано.
2. ~~Модели, валидация URL, TLS, авторизация, `ConnectionTester`~~ — сделано, с unit-тестами.
3. ~~Экран настроек~~ — сделано.
4. Первая сборка и тесты на машине пользователя (JDK 17 + Android SDK 35); исправление найденных ошибок.

### Виджет датчиков с графиками (коммит: «feat(sensor): виджет датчиков 2x1 с графиками»)
- Задача: виджет 2x1 для до трёх параметров Home Assistant, тап по строке открывает график. Настройки — как в `ha-sensor-widget.zip`, в стиле проекта.
- Перенесено из референса без изменения логики: `data/history/WeatherChartData.kt`, `widget/sensor/HomeAssistantHistoryChartData.kt`, `widget/sensor/SensorNavigation.kt`, тело диалога и график `SensorHistoryActivity.kt`, форматирование и категории величин (`SensorWidgetFormatting.kt`).
- Написано для нашего проекта: шапка и загрузка диалога (через `ConnectionAccess` и `HomeAssistantApiClient.loadHistory`), хранилище `sensor_widgets`, окно настройки на Compose, провайдер, обновление через один `GET /api/states`, WorkManager вместо alarm.
- Решения: до 3 датчиков; интервал фиксированный 15 минут (в настройках не выбирается), отказ от 5-минутного alarm референса; при показе виджета запрос, если данные старше 15 минут.
- Для `EntityState` добавлены `unit`, `deviceClass`, `title`; в разборе групп истории исправлен `orEmpty` (`?: emptyList()`).
- Файл `ha-sensor-widget.zip` не менялся и в код не коммитился.
- Проверка: сборка и тесты не запускались (нет JDK и SDK в песочнице). Запустить: `gradlew.bat clean :app:testDebugUnitTest :app:assembleDebug`.

### Виджет датчиков: фон, нижняя панель, полупрозрачная панель графика
- Цвет фона виджета датчиков настраивается; по умолчанию чёрный (`w{id}.bg`). Палитра в окне настройки.
- RemoteViews не меняет фон с сохранением скругления, поэтому фон рисуется растром (`SensorWidgetBitmaps`). Иконки и цвет текста статуса/времени подбираются по яркости фона.
- Нижняя панель: шестерёнка слева от времени последнего обновления, обновление справа. Раньше иконки были белыми на белом фоне и не были видны; теперь они окрашиваются под фон.
- Панель выбранной точки на графике: фон и прозрачность такие же, как у панели мин/макс (`0xAA07111B`).
- Тесты: `SensorWidgetBitmapsTest`. Сборка и тесты не запускались.

### Кнопка «Обновить» виджета датчиков не обновляла данные
- Симптом: по кнопке «Обновить» виджет не менял значения и время, хотя график после тапа по строке показывал свежие данные.
- Что проверено по коду: маршрут `ACTION_REFRESH` и регистрация приёмника в манифесте корректны; запрос и кеш совпадают с путём графика.
- Вероятная причина: запрос шёл внутри широковещательного приёмника через `goAsync()`. Бюджет приёмника короткий, а процесс в фоне может быть заморожен или убит до ответа; при сбое ошибка не сохранялась. Выключатели для отложенного обновления используют WorkManager.
- Сделано: кнопка и обновление по устаревшим данным в `onUpdate` ставят одноразовую задачу WorkManager (`SensorWorkScheduler.refreshNow` → `SensorStateWorker`, входные данные — список `widget_ids`).
- Не подтверждено на устройстве: причина по коду не воспроизведена. Если кнопка всё ещё не работает, нужен logcat на нажатии (фильтр `SensorStateWorker`, `SensorWidgetUpdater`, `WorkManager`).

### Один из двух виджетов датчиков не обновлялся
- Симптом (со слов пользователя): у второго виджета не меняются ни значения, ни время обновления. Датчики при этом в Home Assistant меняются нормально, датчики у виджетов разные. Работающий виджет обновляется.
- Вывод: проблема в самом виджете (его настройки или отрисовка), а не в датчике и не в сети. Задача WorkManager у каждого виджета своя, и сбой отрисовки одного виджета молча обрывал его обновление.
- Сделано: отрисовка каждого виджета изолирована; при сбое виджет показывает «Ошибка отображения: <тип>»; `SensorStateWorker` пишет ошибку в logcat.
- Причина не установлена. Нужно: текст ошибки на виджете и logcat с тегом `SensorWidgetUpdater` или `SensorStateWorker`.

