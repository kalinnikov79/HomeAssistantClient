package ru.kalinnikov.homeassistantclient.data.source.homeassistant

import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.UserMessage
import ru.kalinnikov.homeassistantclient.data.requireUser
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant

/**
 * Состояние сущности Home Assistant: то, что нужно виджетам и списку выбора.
 * [unit] и [deviceClass] берутся из атрибутов; нужны виджету датчиков для группировки.
 */
data class EntityState(
    val entityId: String,
    val state: String,
    val friendlyName: String?,
    val unit: String? = null,
    val deviceClass: String? = null,
) {
    /** Имя для показа: понятное название или entity_id, если названия нет. */
    val title: String get() = friendlyName?.takeIf { it.isNotBlank() } ?: entityId
}

/** Одна запись истории сущности: состояние и время изменения (ISO-8601). */
data class HomeAssistantHistoryState(
    val entityId: String? = null,
    val state: String,
    val lastChanged: String? = null,
    val lastUpdated: String? = null,
)

/** Проверка формата entity_id вида `switch.kitchen`, чтобы в путь запроса не попадала произвольная строка. */
object EntityIds {
    private val pattern = Regex("^[a-z_]+\\.[a-z0-9_]+$")

    fun isValid(entityId: String): Boolean = pattern.matches(entityId)
}

/**
 * Клиент REST API Home Assistant.
 * `countEntities` используется при проверке подключения, остальные методы — виджетами.
 */
class HomeAssistantApiClient(private val transport: HttpTransport) {

    /**
     * Возвращает количество сущностей. Заодно проверяет, что адрес — это Home Assistant
     * и токен действителен: без этого `/api/states` вернёт 401 или не-JSON.
     */
    fun countEntities(url: HomeAssistantUrl, accessToken: String, tls: TlsConfig): Int {
        val response = transport.execute(get(url.endpoint("/api/states"), accessToken), tls)
        response.requireSuccess()
        // Считаем элементы списка как есть: разбор отдельных сущностей здесь не нужен,
        // и неполная запись не должна обнулять счётчик.
        val items = HaJson.parse(response.body) as? List<*>
            ?: throw ConnectionException(
                FailureKind.NOT_HOME_ASSISTANT,
                UserMessage(R.string.err_states_not_ha),
            )
        return items.size
    }

    /** `GET /api/states` — все сущности. */
    fun listStates(url: HomeAssistantUrl, accessToken: String, tls: TlsConfig): List<EntityState> {
        val response = transport.execute(get(url.endpoint("/api/states"), accessToken), tls)
        response.requireSuccess()
        return parseEntityStates(response.body)
    }

    /**
     * `GET /api/history/period/{start}` — история одной сущности за промежуток [start]..[end].
     * Записи без entity_id (minimal_response) относятся к запрошенной сущности.
     */
    fun loadHistory(
        url: HomeAssistantUrl,
        accessToken: String,
        tls: TlsConfig,
        entityId: String,
        start: Instant,
        end: Instant,
    ): List<HomeAssistantHistoryState> {
        requireUser(EntityIds.isValid(entityId)) { UserMessage(R.string.err_bad_entity_id) }
        requireUser(start < end) { UserMessage(R.string.err_bad_period) }
        val response = transport.execute(get(url.endpoint(historyPath(entityId, start, end)), accessToken), tls)
        response.requireSuccess()
        return parseHistory(response.body).filter { it.entityId == null || it.entityId == entityId }
    }

    /** `GET /api/states/{entity_id}` — состояние одной сущности. */
    fun getState(
        url: HomeAssistantUrl,
        accessToken: String,
        tls: TlsConfig,
        entityId: String,
    ): EntityState {
        requireUser(EntityIds.isValid(entityId)) { UserMessage(R.string.err_bad_entity_id) }
        val response = transport.execute(get(url.endpoint("/api/states/$entityId"), accessToken), tls)
        response.requireSuccess()
        val item = asObject(HaJson.parse(response.body))
            ?: throw ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_entity_state_unexpected))
        return parseEntityState(item)
            ?: throw ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_entity_state_unexpected))
    }

    /**
     * `POST /api/services/homeassistant/toggle` — переключает сущность (вкл ↔ выкл).
     * Сервис `homeassistant.toggle` работает и для `switch`, и для `input_boolean`.
     */
    fun toggle(url: HomeAssistantUrl, accessToken: String, tls: TlsConfig, entityId: String) {
        requireUser(EntityIds.isValid(entityId)) { UserMessage(R.string.err_bad_entity_id) }
        val body = "{\"entity_id\":${HaJson.quote(entityId)}}"
        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = url.endpoint("/api/services/homeassistant/toggle"),
                headers = mapOf(
                    "Authorization" to "Bearer $accessToken",
                    "Content-Type" to "application/json",
                ),
                body = body,
            ),
            tls,
        )
        response.requireSuccess()
    }

    private fun get(url: String, accessToken: String) = HttpRequest(
        method = "GET",
        url = url,
        headers = mapOf("Authorization" to "Bearer $accessToken"),
    )
}

@Suppress("UNCHECKED_CAST")
private fun asObject(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

/** Разбирает ответ `/api/states`. Элементы, которые не похожи на сущность, пропускаются. */
internal fun parseEntityStates(body: String): List<EntityState> {
    val list = HaJson.parse(body) as? List<*>
        ?: throw ConnectionException(
            FailureKind.NOT_HOME_ASSISTANT,
            UserMessage(R.string.err_states_not_ha),
        )
    return list.mapNotNull { asObject(it)?.let(::parseEntityState) }
}

internal fun parseEntityState(item: Map<String, Any?>): EntityState? {
    val entityId = item["entity_id"] as? String ?: return null
    val state = item["state"] as? String ?: return null
    val attributes = asObject(item["attributes"])
    val friendlyName = attributes?.get("friendly_name") as? String
    val unit = attributes?.get("unit_of_measurement") as? String
    val deviceClass = attributes?.get("device_class") as? String
    return EntityState(entityId, state, friendlyName, unit, deviceClass)
}

/**
 * Разбирает ответ `/api/history/period`: массив массивов записей, по одному массиву на сущность.
 * Записи без состояния пропускаются.
 */
internal fun parseHistory(body: String): List<HomeAssistantHistoryState> {
    val groups = HaJson.parse(body) as? List<*>
        ?: throw ConnectionException(FailureKind.UNEXPECTED, UserMessage(R.string.err_history_unexpected))
    return groups.flatMap { group ->
        (group as? List<*>)?.mapNotNull { item -> asObject(item)?.let(::parseHistoryState) } ?: emptyList()
    }
}

private fun parseHistoryState(item: Map<String, Any?>): HomeAssistantHistoryState? {
    val state = item["state"] as? String ?: return null
    return HomeAssistantHistoryState(
        entityId = item["entity_id"] as? String,
        state = state,
        lastChanged = item["last_changed"] as? String,
        lastUpdated = item["last_updated"] as? String,
    )
}

/** Путь истории с параметрами; значения в query кодируются, чтобы символы времени не ломали URL. */
private fun historyPath(entityId: String, start: Instant, end: Instant): String {
    val encodedStart = URLEncoder.encode(start.toString(), StandardCharsets.UTF_8.name())
    val encodedEntity = URLEncoder.encode(entityId, StandardCharsets.UTF_8.name())
    val encodedEnd = URLEncoder.encode(end.toString(), StandardCharsets.UTF_8.name())
    return "/api/history/period/$encodedStart" +
        "?filter_entity_id=$encodedEntity&end_time=$encodedEnd&minimal_response&no_attributes"
}
