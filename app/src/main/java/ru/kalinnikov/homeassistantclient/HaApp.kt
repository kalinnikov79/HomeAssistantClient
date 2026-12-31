package ru.kalinnikov.homeassistantclient

import android.app.Application
import android.content.Context
import ru.kalinnikov.homeassistantclient.ui.i18n.AppLanguageSettings

/**
 * Точка входа процесса. Оборачивает контекст приложения выбранным языком, поэтому
 * виджеты, тосты и фоновые задачи получают строки на нужном языке.
 */
class HaApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguageSettings.wrap(base))
    }
}
