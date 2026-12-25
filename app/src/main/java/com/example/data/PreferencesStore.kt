package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PREFS_NAME = "praqni_prefs"
private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_DEFAULT_LANGUAGE = "default_language"

class PreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(
        ThemeMode.fromCode(prefs.getString(KEY_THEME_MODE, ThemeMode.DARK.code))
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _defaultLanguage = MutableStateFlow(
        ReplyLanguage.fromCode(prefs.getString(KEY_DEFAULT_LANGUAGE, ReplyLanguage.AUTO.code))
    )
    val defaultLanguage: StateFlow<ReplyLanguage> = _defaultLanguage.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.code).apply()
        _themeMode.value = mode
    }

    fun setDefaultLanguage(language: ReplyLanguage) {
        prefs.edit().putString(KEY_DEFAULT_LANGUAGE, language.code).apply()
        _defaultLanguage.value = language
    }
}
