package com.example.platform

import android.content.Context
import com.example.data.local.AppSettingsEntity

/**
 * Lightweight synchronous SharedPreferences mirror for strictly visual startup appearance
 * (font, theme mode, dark mode, high contrast, background preset) so the branded startup
 * screen renders Frame 1 with the user's actual font and theme before Room emits.
 */
object StartupAppearanceCache {
    private const val PREFS_NAME = "mawaqeet_startup_appearance"
    private const val KEY_FONT = "font_key"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_IS_DARK = "is_dark_mode"
    private const val KEY_HIGH_CONTRAST = "high_contrast"
    private const val KEY_BG_MODE = "app_bg_mode"
    private const val KEY_BG_HEX = "app_bg_hex"

    fun save(context: Context, settings: AppSettingsEntity) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_FONT, settings.fontKey)
                .putString(KEY_THEME_MODE, settings.themeMode)
                .putBoolean(KEY_IS_DARK, settings.isDarkMode)
                .putBoolean(KEY_HIGH_CONTRAST, settings.highContrast)
                .putString(KEY_BG_MODE, settings.appBgMode)
                .putString(KEY_BG_HEX, settings.appBgColorHex)
                .apply()
        }
    }

    fun applyTo(context: Context, base: AppSettingsEntity): AppSettingsEntity {
        return runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.contains(KEY_FONT) && !prefs.contains(KEY_THEME_MODE)) return base
            base.copy(
                fontKey = prefs.getString(KEY_FONT, base.fontKey) ?: base.fontKey,
                themeMode = prefs.getString(KEY_THEME_MODE, base.themeMode) ?: base.themeMode,
                isDarkMode = prefs.getBoolean(KEY_IS_DARK, base.isDarkMode),
                highContrast = prefs.getBoolean(KEY_HIGH_CONTRAST, base.highContrast),
                appBgMode = prefs.getString(KEY_BG_MODE, base.appBgMode) ?: base.appBgMode,
                appBgColorHex = prefs.getString(KEY_BG_HEX, base.appBgColorHex) ?: base.appBgColorHex
            )
        }.getOrDefault(base)
    }
}
