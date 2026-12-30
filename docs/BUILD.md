# Сборка проекта (Windows, GigaIDE / Android Studio)

Этот документ — пошаговая инструкция «от нуля до APK» и разбор типичных ошибок сборки.

## Что нужно установить

Для сборки нужны **два разных** набора:

| Что | Зачем | Ваш случай |
| --- | --- | --- |
| **JDK 17** | Запускает Gradle и компилирует код | уже установлен: `C:\Java\jdk-17.0.16.8-hotspot\` |
| **Android SDK** | Платформа Android 15 (API 35), build-tools, инструменты | **нужен путь к нему**, JDK его не заменяет |

Ошибка `SDK location not found` означает именно отсутствие Android SDK: Gradle не знает, где он лежит. Путь к JDK из этого сообщения не следует.

## Шаг 1. Установить Android SDK

Самый простой путь — через IDE:

1. Откройте GigaIDE (или Android Studio): **Settings → Languages & Frameworks → Android SDK**.
2. В поле **Android SDK Location** посмотрите путь. Обычно это:
   `C:\Users\ВАШЕ_ИМЯ\AppData\Local\Android\Sdk`
   Если SDK ещё не установлен, IDE предложит установить его в этот каталог.
3. На вкладке **SDK Platforms** отметьте **Android 15.0 (API 35)**.
4. На вкладке **SDK Tools** отметьте **Android SDK Build-Tools** (версия 35.x) и **Android SDK Platform-Tools**. Нажмите **Apply** и дождитесь установки.

Проверьте, что в папке `Sdk` есть каталоги `platforms\android-35` и `build-tools`. Без них сборка упадёт с ошибкой `Failed to find target with hash string 'android-35'`.

## Шаг 2. Указать путь к SDK в `local.properties`

Файл `local.properties` создаётся в **корне проекта**, рядом с `settings.gradle.kts`. Для вас это:
`D:\IdeaProjects\HomeAssistantClient\local.properties`

Содержимое (подставьте своё имя пользователя Windows):

```properties
sdk.dir=C:/Users/YOUR_USER/AppData/Local/Android/Sdk
```

Важно:
- указывается путь к **Android SDK**, а не к `C:\Java\jdk-17...`;
- прямые слэши `/` в пути работают на Windows; можно использовать и `\\`, но тогда нужно экранировать (см. `local.properties.example`);
- файл не коммитится в Git (он в `.gitignore`).

Альтернатива без файла: создать переменную окружения **ANDROID_HOME** со значением `C:\Users\ВАШЕ_ИМЯ\AppData\Local\Android\Sdk` (Панель управления → Система → Дополнительные параметры системы → Переменные среды). После этого перезапустите IDE.

Если GigaIDE сама создала `local.properties` после выбора SDK в настройках, ничего дополнительно делать не нужно.

## Шаг 3. Указать JDK 17 для Gradle

Gradle должен работать на JDK 17. Есть два способа, достаточно одного:

- **В IDE:** **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JVM** → выберите `C:\Java\jdk-17.0.16.8-hotspot`. Затем **Sync Project with Gradle Files**.
- **Через переменную окружения:** `JAVA_HOME=C:\Java\jdk-17.0.16.8-hotspot`. Скрипт `gradlew.bat` использует её, если она задана.

Проверка в терминале:

```bat
C:\Java\jdk-17.0.16.8-hotspot\bin\java -version
```

Должна быть версия 17.

## Шаг 4. Собрать и проверить

В терминале IDE, в корне проекта:

```bat
gradlew.bat :app:testDebugUnitTest
gradlew.bat :app:assembleDebug
```

- Первый запуск скачивает Gradle 8.9 и зависимости. Это может занять несколько минут.
- APK появится в `app\build\outputs\apk\debug\HAClient-Debug.apk` (переименование выполняется в `app/build.gradle.kts` после `assembleDebug`).
- Release-сборка (`gradlew.bat :app:assembleRelease`) даст `app\build\outputs\apk\release\HAClient.apk`. Подписи пока нет, поэтому такой APK не установится на телефон без подписи.
- Тесты: отчёт в `app\build\reports\tests\testDebugUnitTest\index.html`.

Можно собрать и через кнопку **Run** в IDE на подключённом устройстве или эмуляторе (минимум Android 9, API 28).

## Типичные ошибки

| Сообщение | Причина | Что сделать |
| --- | --- | --- |
| `SDK location not found...` | нет `sdk.dir` и `ANDROID_HOME` | шаг 2 |
| `SDK directory ... does not exist` | путь в `sdk.dir` неверный | проверить путь в Settings → Android SDK |
| `Failed to find target with hash string 'android-35'` | не установлена платформа API 35 | шаг 1, пункт 3 |
| `Failed to install the following SDK components` / `licenses` | не приняты лицензии SDK | принять лицензии в IDE или запустить `sdkmanager --licenses` из `Sdk\cmdline-tools\latest\bin` |
| `JAVA_HOME is not set` / `No Java installation` | Gradle не видит JDK | шаг 3 |
| `Unsupported class file major version 6x` | Gradle или IDE работает на другой версии JDK | Gradle JVM = JDK 17 |
| `Could not resolve ...` / `Could not GET ...` | нет доступа к `dl.google.com`, `repo.maven.apache.org`, `services.gradle.org` | проверить сеть, прокси, VPN |
| Ошибки SDK или Gradle только при пути с не-латинскими символами | путь с кириллицей в имени пользователя | указать SDK в ASCII-пути, например `C:\Android\Sdk`, в `sdk.dir` и `ANDROID_HOME` |
| `'gradlew.bat' is not recognized` или странные ошибки в `.bat` | файл сохранён с LF-окончаниями | в репозитории это уже исправлено через `.gitattributes`; при ручной правке сохраняйте CRLF |
| `Unresolved reference: R` или `Compose` в IDE | IDE не синхронизировала проект | **Sync Project with Gradle Files**, затем **File → Invalidate Caches** |

Если ошибка не из таблицы, пришлите полный текст из вкладки **Build** (не только последнюю строку): по нему обычно видно причину.

## Что проверено, а что нет

- В песочнице, где готовился код, JDK, Gradle и Android SDK не установлены, поэтому сборка и тесты **там не запускались**.
- Код и настройки Gradle проверены по чтению и по сравнению с рабочим референсом `ha-sensor-widget.zip`.
- Первый реальный запуск сборки — на машине с установленным SDK. Результат записывается в [`DEVELOPMENT_LOG.md`](DEVELOPMENT_LOG.md).
