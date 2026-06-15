package com.disaster.classifier

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import java.util.Locale

class SettingsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("disaster_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_LANG = "lang"
        const val DEFAULT_URL = "https://dinojunior-disaster-classifier.hf.space/"

        @Suppress("DEPRECATION")
        fun applyLanguage(context: Context, lang: String) {
            val locale = if (lang == "en") Locale.ENGLISH else Locale("ko")
            Locale.setDefault(locale)
            val config = Configuration(context.resources.configuration)
            config.setLocale(locale)
            context.resources.updateConfiguration(config, context.resources.displayMetrics)
        }
    }

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, DEFAULT_URL) ?: DEFAULT_URL
        set(value) = prefs.edit().putString(KEY_SERVER_URL, value).apply()

    var lang: String
        get() = prefs.getString(KEY_LANG, "ko") ?: "ko"
        set(value) = prefs.edit().putString(KEY_LANG, value).apply()
}
