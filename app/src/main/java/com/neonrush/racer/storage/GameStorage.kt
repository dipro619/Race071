package com.neonrush.racer.storage

import android.content.Context
import com.neonrush.racer.engine.QualityPreset

/**
 * Local persistence backed by SharedPreferences (a private XML file on the device).
 * Nothing is ever sent anywhere; the app does not even request the INTERNET permission.
 */
class GameStorage(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var bestScore: Int
        get() = prefs.getInt(KEY_BEST, 0)
        set(value) = prefs.edit().putInt(KEY_BEST, value).apply()

    var totalCoins: Int
        get() = prefs.getInt(KEY_COINS, 0)
        set(value) = prefs.edit().putInt(KEY_COINS, value).apply()

    var quality: QualityPreset
        get() = QualityPreset.fromName(prefs.getString(KEY_QUALITY, null))
        set(value) = prefs.edit().putString(KEY_QUALITY, value.name).apply()

    var soundOn: Boolean
        get() = prefs.getBoolean(KEY_SOUND, true)
        set(value) = prefs.edit().putBoolean(KEY_SOUND, value).apply()

    companion object {
        private const val FILE = "neon_rush_prefs"
        private const val KEY_BEST = "bestScore"
        private const val KEY_COINS = "totalCoins"
        private const val KEY_QUALITY = "quality"
        private const val KEY_SOUND = "soundOn"
    }
}
