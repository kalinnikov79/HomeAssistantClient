package ru.kalinnikov.homeassistantclient.ui.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.ui.theme.HomeAssistantClientTheme

/** Экран настроек подключения. Вся логика формы — в [SettingsScreen]. */
class SettingsActivity : ComponentActivity() {

    private lateinit var repository: ConnectionSettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = ConnectionSettingsRepository(applicationContext)
        setContent {
            HomeAssistantClientTheme {
                SettingsScreen(repository = repository)
            }
        }
    }
}
