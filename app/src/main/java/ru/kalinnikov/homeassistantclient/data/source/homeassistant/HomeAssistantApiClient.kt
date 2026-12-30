package ru.kalinnikov.homeassistantclient.data.source.homeassistant

/**
 * Минимальный клиент REST API Home Assistant.
 * Пока есть только `GET /api/states`, который используется для проверки подключения.
 */
class HomeAssistantApiClient(private val transport: HttpTransport) {

    /**
     * Возвращает количество сущностей. Заодно проверяет, что адрес — это Home Assistant
     * и токен действителен: без этого `/api/states` вернёт 401 или не-JSON.
     */
    fun countEntities(url: HomeAssistantUrl, accessToken: String, tls: TlsConfig): Int {
        val response = transport.execute(
            HttpRequest(
                method = "GET",
                url = url.endpoint("/api/states"),
                headers = mapOf("Authorization" to "Bearer $accessToken"),
            ),
            tls,
        )
        response.requireSuccess()
        val states = HaJson.parse(response.body) as? List<*>
            ?: throw ConnectionException(
                FailureKind.NOT_HOME_ASSISTANT,
                "Ответ на /api/states не похож на ответ Home Assistant.",
            )
        return states.size
    }
}
