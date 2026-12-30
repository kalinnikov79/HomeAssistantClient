package ru.kalinnikov.homeassistantclient.widget

/**
 * Блокировка повторного нажатия на клавишу виджета.
 *
 * После отправки команды клавиша [LOCK_MS] миллисекунд не принимает новые нажатия.
 * Блокировка действует отдельно на каждую клавишу: нажатие на вторую клавишу
 * двухклавишного виджета не блокируется первой.
 *
 * Состояние только в памяти процесса. Этого достаточно: блокировка короткая,
 * а после перезапуска процесса нажатия и так начнутся заново.
 */
object TapLock {

    /** Длительность блокировки после нажатия. */
    const val LOCK_MS = 5_000L

    private val lock = Any()
    private val lockedUntil = HashMap<String, Long>()

    /**
     * Пытается занять клавишу. Возвращает true, если нажатие разрешено и клавиша
     * теперь заблокирована. Возвращает false, если клавиша ещё заблокирована.
     */
    fun tryAcquire(widgetId: Int, keyIndex: Int, nowMs: Long = System.currentTimeMillis()): Boolean =
        synchronized(lock) {
            val key = keyOf(widgetId, keyIndex)
            val until = lockedUntil[key]
            if (until != null && nowMs < until) return false
            lockedUntil[key] = nowMs + LOCK_MS
            true
        }

    /** Снимает блокировку, например если команда так и не ушла в Home Assistant. */
    fun release(widgetId: Int, keyIndex: Int) {
        synchronized(lock) {
            lockedUntil.remove(keyOf(widgetId, keyIndex))
        }
    }

    private fun keyOf(widgetId: Int, keyIndex: Int) = "$widgetId:$keyIndex"
}
