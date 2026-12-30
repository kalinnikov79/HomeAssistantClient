package ru.kalinnikov.homeassistantclient.data.source.homeassistant

/** Состояние сущности Home Assistant: то, что нужно виджетам и списку выбора. */
data class EntityState(
    val entityId: String,
    val state: String,
    val friendlyName: String?,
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
                "Ответ на /api/states не похож на ответ Home Assistant.",
            )
        return items.size
    }

    /** `GET /api/states` — все сущности. */
    fun listStates(url: HomeAssistantUrl, accessToken: String, tls: TlsConfig): List<EntityState> {
        val response = transport.execute(get(url.endpoint("/api/states"), accessToken), tls)
        response.requireSuccess()
        return parseEntityStates(response.body)
    }

    /** `GET /api/states/{entity_id}` — состояние одной сущности. */
    fun getState(
        url: HomeAssistantUrl,
        accessToken: String,
        tls: TlsConfig,
        entityId: String,
    ): EntityState {
        require(EntityIds.isValid(entityId)) { "Некорректный идентификатор сущности." }
        val response = transport.execute(get(url.endpoint("/api/states/$entityId"), accessToken), tls)
        response.requireSuccess()
        val item = asObject(HaJson.parse(response.body))
            ?: throw ConnectionException(FailureKind.UNEXPECTED, "Неожиданный ответ состояния сущности.")
        return parseEntityState(item)
            ?: throw ConnectionException(FailureKind.UNEXPECTED, "Неожиданный ответ состояния сущности.")
    }

    /**
     * `POST /api/services/homeassistant/toggle` — переключает сущность (вкл ↔ выкл).
     * Сервис `homeassistant.toggle` работает и для `switch`, и для `input_boolean`.
     */
    fun toggle(url: HomeAssistantUrl, accessToken: String, tls: TlsConfig, entityId: String) {
        require(EntityIds.isValid(entityId)) { "Некорректный идентификатор сущности." }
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
            "Ответ на /api/states не похож на ответ Home Assistant.",
        )
    return list.mapNotNull { asObject(it)?.let(::parseEntityState) }
}

internal fun parseEntityState(item: Map<String, Any?>): EntityState? {
    val entityId = item["entity_id"] as? String ?: return null
    val state = item["state"] as? String ?: return null
    val friendlyName = asObject(item["attributes"])?.get("friendly_name") as? String
    return EntityState(entityId, state, friendlyName)
}
