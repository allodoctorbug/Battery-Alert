package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PreferencesManager private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settingsFlow = MutableStateFlow(loadSettings())
    val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    private fun loadSettings(): AppSettings {
        // Ensure existing installs migrate once to the requested 10-minute (600s) default
        if (!prefs.getBoolean(KEY_MIGRATED_10M_DEFAULT, false)) {
            prefs.edit()
                .putInt(KEY_INTERVAL_SEC, AppSettings.DEFAULT_INTERVAL_SECONDS)
                .putBoolean(KEY_MIGRATED_10M_DEFAULT, true)
                .apply()
        }

        val threshold = prefs.getInt(KEY_THRESHOLD, 10).coerceIn(3, 20)
        val duration = prefs.getInt(KEY_DURATION_MS, 800).coerceIn(200, 2000)
        val interval = prefs.getInt(KEY_INTERVAL_SEC, AppSettings.DEFAULT_INTERVAL_SECONDS).coerceIn(60, 900)
        val alertTypeName = prefs.getString(KEY_ALERT_SOUND_TYPE, AlertSoundType.SENSUAL_VOICE.name)
        val alertType = try {
            AlertSoundType.valueOf(alertTypeName ?: AlertSoundType.SENSUAL_VOICE.name)
        } catch (_: Exception) {
            AlertSoundType.SENSUAL_VOICE
        }
        val serviceEnabled = prefs.getBoolean(KEY_SERVICE_ENABLED, true)
        val vibration = prefs.getBoolean(KEY_VIBRATION, true)
        val ignoreCharging = prefs.getBoolean(KEY_IGNORE_CHARGING, true)

        return AppSettings(
            thresholdPercent = threshold,
            beepDurationMs = duration,
            beepIntervalSeconds = interval,
            alertSoundType = alertType,
            backgroundServiceEnabled = serviceEnabled,
            vibrationEnabled = vibration,
            ignoreWhenCharging = ignoreCharging
        )
    }

    fun updateSettings(newSettings: AppSettings) {
        val sanitized = newSettings.copy(
            thresholdPercent = newSettings.thresholdPercent.coerceIn(3, 20),
            beepDurationMs = newSettings.beepDurationMs.coerceIn(200, 2000),
            beepIntervalSeconds = newSettings.beepIntervalSeconds.coerceIn(60, 900)
        )

        prefs.edit()
            .putInt(KEY_THRESHOLD, sanitized.thresholdPercent)
            .putInt(KEY_DURATION_MS, sanitized.beepDurationMs)
            .putInt(KEY_INTERVAL_SEC, sanitized.beepIntervalSeconds)
            .putString(KEY_ALERT_SOUND_TYPE, sanitized.alertSoundType.name)
            .putBoolean(KEY_SERVICE_ENABLED, sanitized.backgroundServiceEnabled)
            .putBoolean(KEY_VIBRATION, sanitized.vibrationEnabled)
            .putBoolean(KEY_IGNORE_CHARGING, sanitized.ignoreWhenCharging)
            .apply()

        _settingsFlow.value = sanitized
    }

    var lastAlertTimestamp: Long
        get() = prefs.getLong(KEY_LAST_ALERT_TIMESTAMP, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_ALERT_TIMESTAMP, value).apply()

    companion object {
        private const val PREFS_NAME = "battery_alert_prefs"
        private const val KEY_THRESHOLD = "threshold_percent"
        private const val KEY_DURATION_MS = "beep_duration_ms"
        private const val KEY_INTERVAL_SEC = "beep_interval_sec"
        private const val KEY_MIGRATED_10M_DEFAULT = "migrated_10m_default_v1"
        private const val KEY_ALERT_SOUND_TYPE = "alert_sound_type"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_VIBRATION = "vibration_enabled"
        private const val KEY_IGNORE_CHARGING = "ignore_charging"
        private const val KEY_LAST_ALERT_TIMESTAMP = "last_alert_timestamp"

        @Volatile
        private var instance: PreferencesManager? = null

        fun getInstance(context: Context): PreferencesManager {
            return instance ?: synchronized(this) {
                instance ?: PreferencesManager(context).also { instance = it }
            }
        }
    }
}
