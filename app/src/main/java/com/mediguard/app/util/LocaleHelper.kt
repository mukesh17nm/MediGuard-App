package com.mediguard.app.util

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

object LocaleHelper {
    private const val PREFS_NAME = "mediguard_locale_prefs"
    private const val KEY_LANGUAGE = "app_language"

    const val LANGUAGE_ENGLISH = "en"
    const val LANGUAGE_TAMIL = "ta"
    const val LANGUAGE_HINDI = "hi"

    fun initLocale(context: Context) {
        val savedLang = getSavedLanguage(context)
        applyLocale(savedLang)
    }

    fun setLocale(context: Context, languageCode: String) {
        saveLanguage(context, languageCode)
        applyLocale(languageCode)
    }

    fun getSavedLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LANGUAGE, null)
        if (!saved.isNullOrBlank()) return saved

        // Detect device default locale for initial launch (only ta, hi, or default to en)
        val deviceLang = Locale.getDefault().language.lowercase()
        return when (deviceLang) {
            LANGUAGE_TAMIL -> LANGUAGE_TAMIL
            LANGUAGE_HINDI -> LANGUAGE_HINDI
            else -> LANGUAGE_ENGLISH
        }
    }

    private fun saveLanguage(context: Context, languageCode: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LANGUAGE, languageCode).apply()
    }

    private fun applyLocale(languageCode: String) {
        val appLocale = LocaleListCompat.forLanguageTags(languageCode)
        AppCompatDelegate.setApplicationLocales(appLocale)
    }

    fun wrapContext(context: Context): Context {
        val lang = getSavedLanguage(context)
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
