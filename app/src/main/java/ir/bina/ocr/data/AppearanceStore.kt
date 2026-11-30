package ir.bina.ocr.data

import android.content.Context
import ir.bina.ocr.ui.AppLanguage

/** Small store for the two UI-level preferences: language and Material You colours. */
class AppearanceStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("bina_ocr_appearance", Context.MODE_PRIVATE)

    fun language(): AppLanguage = prefs.getString(KEY_LANGUAGE, null)
        ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
        ?: AppLanguage.SYSTEM

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.name).apply()
    }

    /** Dynamic colour is on by default: Material You on Android 12+, the app palette otherwise. */
    fun dynamicColors(): Boolean = prefs.getBoolean(KEY_DYNAMIC_COLORS, true)

    fun setDynamicColors(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLORS, enabled).apply()
    }

    private companion object {
        const val KEY_LANGUAGE = "language"
        const val KEY_DYNAMIC_COLORS = "dynamic_colors"
    }
}
