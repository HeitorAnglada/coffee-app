package com.heitoranglada.coffeeapp.brewing

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Como o app avisa durante o preparo. */
data class AlertSettings(
    val voice: Boolean = true,
    val beep: Boolean = true,
    val vibrate: Boolean = true,
    /** Antecedência do aviso, em segundos. */
    val leadSeconds: Int = 5,
) {
    val anySound: Boolean get() = voice || beep

    companion object {
        val leads = listOf(3, 5, 10)
    }
}

class AlertSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("alert_prefs", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        AlertSettings().let { d ->
            AlertSettings(
                voice = prefs.getBoolean("voice", d.voice),
                beep = prefs.getBoolean("beep", d.beep),
                vibrate = prefs.getBoolean("vibrate", d.vibrate),
                leadSeconds = prefs.getInt("lead", d.leadSeconds),
            )
        },
    )
    val state: StateFlow<AlertSettings> = _state.asStateFlow()

    fun set(value: AlertSettings) {
        _state.value = value
        prefs.edit()
            .putBoolean("voice", value.voice)
            .putBoolean("beep", value.beep)
            .putBoolean("vibrate", value.vibrate)
            .putInt("lead", value.leadSeconds)
            .apply()
    }
}
