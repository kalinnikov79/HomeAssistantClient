package ru.kalinnikov.homeassistantclient.ui.i18n

import android.content.Context
import androidx.activity.ComponentActivity

/** Базовая активность, которая показывает интерфейс на языке, выбранном в настройках. */
abstract class LocalizedActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageSettings.wrap(newBase))
    }
}
