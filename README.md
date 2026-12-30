# Home Assistant Client (Android, Kotlin)

Приложение-компаньон для Home Assistant. Сейчас это **каркас проекта**: пустой главный экран с кнопкой вызова настроек подключения и экран настроек, где задаются адрес сервера, способ авторизации, параметры TLS и выполняется проверка связи.

Язык: Kotlin. Среда: GigaIDE (форк IntelliJ IDEA) / Android Studio. Система сборки: Gradle Kotlin DSL + Gradle Wrapper.

## Текущий статус

- [x] Изучен референсный архив `ha-sensor-widget.zip` (см. [`docs/REFERENCE_WIDGET.md`](docs/REFERENCE_WIDGET.md)).
- [x] Документация: README, архитектура, подключение, журнал действий.
- [x] Gradle-каркас проекта (Kotlin DSL, Gradle Wrapper 8.9), открываемый в GigaIDE.
- [x] Главный экран-заглушка с кнопкой «Настройки подключения».
- [x] Слой подключения: адрес (HTTP/HTTPS), TLS (импорт сертификата, игнорирование ошибок), вход по токену или по логину/паролю (login_flow → token, refresh token), проверка через `GET /api/states`.
- [x] Экран настроек: форма, «Сохранить», «Проверить подключение», импорт сертификатов.
- [x] Чистая сборка `gradlew.bat clean :app:testDebugUnitTest :app:assembleDebug` проходит на машине пользователя (Windows, JDK 17, Android SDK 35): BUILD SUCCESSFUL, 42 задачи, тесты зелёные.
- [x] Проверка подключения к реальному Home Assistant по HTTPS (доверенный сертификат): вход по токену и по логину/паролю работает; неверные данные дают ошибку.
- [ ] Самоподписанный сертификат и режим «игнорировать ошибки сертификата» — не проверены.
- [ ] Виджеты, сущности, автоматизация, история — отложены до следующих этапов.

## Быстрый старт

Подробная инструкция для Windows и разбор ошибок — в [`docs/BUILD.md`](docs/BUILD.md).

Коротко:

1. Установите **JDK 17** (у вас: `C:\Java\jdk-17.0.16.8-hotspot\`) и **Android SDK** (Platform API 35, Build-Tools 35.x). JDK и SDK — это разные вещи.
2. В GigaIDE: **Settings → Languages & Frameworks → Android SDK** — скопируйте путь к SDK.
3. Создайте в корне проекта файл `local.properties` (шаблон — `local.properties.example`) и укажите путь к SDK:
   ```properties
   sdk.dir=C:/Users/ВАШЕ_ИМЯ/AppData/Local/Android/Sdk
   ```
   Файл не попадает в Git.
4. В GigaIDE: **Settings → Build Tools → Gradle → Gradle JVM** → JDK 17. Затем **Sync Project with Gradle Files**.
5. Соберите и проверьте в терминале IDE:
   ```bat
   gradlew.bat :app:testDebugUnitTest
   gradlew.bat :app:assembleDebug
   ```
6. Запустите приложение, нажмите «Настройки подключения», введите адрес и учётные данные, нажмите «Проверить подключение».

## Документация

| Файл | Содержание |
| --- | --- |
| [`docs/DEVELOPMENT_LOG.md`](docs/DEVELOPMENT_LOG.md) | Хронологический журнал действий и коммитов — начинайте с него, чтобы понять, как строился код |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Пакеты, слои, поток проверки подключения, ключевые решения, технический долг |
| [`docs/BUILD.md`](docs/BUILD.md) | Сборка на Windows: JDK и Android SDK, `local.properties`, типичные ошибки сборки |
| [`docs/CONNECTION.md`](docs/CONNECTION.md) | Адрес, HTTP/HTTPS, сертификаты, токен и логин/пароль, категории ошибок, хранение, ручная проверка |
| [`docs/REFERENCE_WIDGET.md`](docs/REFERENCE_WIDGET.md) | Что было в `ha-sensor-widget.zip` и что из этого взято |

## Безопасность (важно)

- Секреты (долгосрочный токен, логин/пароль, полученные OAuth-токены) шифруются AES/GCM ключом Android Keystore и хранятся отдельно от обычных настроек; в логи и UI они не выводятся.
- Адрес сервера, способ авторизации, настройки TLS и импортированные публичные сертификаты хранятся в `SharedPreferences`.
- HTTP разрешён намеренно (для локальной сети), но токен и пароль при этом передаются **без шифрования**. Для доступа извне используйте HTTPS.
- Переключатель «Игнорировать ошибки сертификатов» отключает проверку цепочки и имени хоста — включайте только для отладки на доверенном сервере. Правильный путь для самоподписанного сертификата — импорт его CA/сертификата в список доверенных.
- `android:allowBackup="false"` и `noBackupFilesDir` не позволяют секретам уйти в облачную резервную копию; при сбросе/переносе устройства ключ Keystore может измениться, тогда секреты нужно ввести заново.

## Структура проекта

```
app/src/main/java/ru/kalinnikov/homeassistantclient/
  MainActivity.kt                       # экран-заглушка, кнопка настроек
  data/settings/                        # модель, репозиторий настроек, зашифрованное хранилище секретов
  data/source/homeassistant/            # URL, TLS, HTTP-транспорт, авторизация, API, проверка связи
  ui/theme/                             # Material 3 тема
  ui/settings/                          # экран настроек подключения (Activity + Compose)
app/src/test/java/...                   # JVM unit-тесты (без Android-эмулятора)
docs/                                   # журнал и проектная документация
```
