package com.paulolevill.listen.mobile.data.settings

import android.content.Context

data class UserSettings(
    val defaultVolume: Float = DEFAULT_VOLUME,
    val reduceMotion: Boolean = DEFAULT_REDUCE_MOTION
) {
    companion object {
        const val DEFAULT_VOLUME = 1f
        const val DEFAULT_REDUCE_MOTION = false
    }
}

class SettingsRepository(context: Context) {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun getSettings(): UserSettings {
        val storedVolume = preferences.getFloat(
            KEY_DEFAULT_VOLUME,
            UserSettings.DEFAULT_VOLUME
        ).coerceIn(0f, 1f)

        val reduceMotion = preferences.getBoolean(
            KEY_REDUCE_MOTION,
            UserSettings.DEFAULT_REDUCE_MOTION
        )

        return UserSettings(
            defaultVolume = storedVolume,
            reduceMotion = reduceMotion
        )
    }

    fun setDefaultVolume(volume: Float): UserSettings {
        val clamped = volume.coerceIn(0f, 1f)

        preferences.edit()
            .putFloat(KEY_DEFAULT_VOLUME, clamped)
            .apply()

        return getSettings()
    }

    fun setReduceMotion(enabled: Boolean): UserSettings {
        preferences.edit()
            .putBoolean(KEY_REDUCE_MOTION, enabled)
            .apply()

        return getSettings()
    }

    companion object {
        private const val PREFS_NAME = "listen_settings"
        private const val KEY_DEFAULT_VOLUME = "default_volume"
        private const val KEY_REDUCE_MOTION = "reduce_motion"
    }
}
