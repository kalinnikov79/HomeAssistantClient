package ru.kalinnikov.homeassistantclient.ui.settings

import android.content.Intent
import android.os.Bundle
import ru.kalinnikov.homeassistantclient.MainActivity
import ru.kalinnikov.homeassistantclient.ui.i18n.LocalizedActivity
import androidx.activity.compose.setContent
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.ui.theme.HomeAssistantClientTheme

/** Экран настроек подключения. Вся логика формы — в [SettingsScreen]. */
class SettingsActivity : LocalizedActivity() {

    private lateinit var repository: ConnectionSettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = ConnectionSettingsRepository(applicationContext)
        setContent {
            HomeAssistantClientTheme {
                SettingsScreen(repository = repository, onLanguageChanged = { restartFromMain() })
            }
        }
    }

    /** Смена языка: открываем главный экран заново, чтобы все экраны показали новый язык. */
    private fun restartFromMain() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }
}
