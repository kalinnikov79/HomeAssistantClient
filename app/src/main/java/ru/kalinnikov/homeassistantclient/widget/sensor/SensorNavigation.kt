package ru.kalinnikov.homeassistantclient.widget.sensor

import android.app.Activity
import android.content.Intent

/** Close widget-owned screens by explicitly returning to the device launcher. */
internal fun Activity.returnToLauncher() {
    startActivity(
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    finish()
}
