package com.smartfilemaster.pro.util

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class AppLanguage(val tag: String) {
    ARABIC("ar"),
    ENGLISH("en");

    companion object {
        private const val PREFERENCES = "app_language"
        private const val LANGUAGE_KEY = "language"

        fun current(context: Context): AppLanguage {
            val saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(LANGUAGE_KEY, null)
            val tag = saved ?: context.resources.configuration.locales[0].language
            return if (tag == ENGLISH.tag) ENGLISH else ARABIC
        }

        fun select(context: Context, language: AppLanguage) {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString(LANGUAGE_KEY, language.tag).apply()
        }

        fun localizedContext(context: Context): Context {
            val locale = Locale.forLanguageTag(current(context).tag)
            val configuration = Configuration().apply { setLocale(locale) }
            return context.createConfigurationContext(configuration)
        }
    }
}
