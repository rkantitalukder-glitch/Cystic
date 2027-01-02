package com.example.data

import android.content.Context
import com.example.model.AppSettings
import com.example.model.Country2Fa
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("meta_auto_pro_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        password = prefs.getString(KEY_PASSWORD, "") ?: "",
        selectedCountry = Country2Fa.normalize(prefs.getString(KEY_COUNTRY, "US")),
        blockMedia = prefs.getBoolean(KEY_BLOCK_MEDIA, true),
        autoExportXlsx = prefs.getBoolean(KEY_AUTO_EXPORT_XLSX, true),
        desktopUserAgent = prefs.getBoolean(KEY_DESKTOP_UA, false),
        keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false),
    )

    fun setPassword(password: String) {
        prefs.edit().putString(KEY_PASSWORD, password).apply()
        _settings.value = _settings.value.copy(password = password)
    }

    fun setCountry(country: Country2Fa) {
        prefs.edit().putString(KEY_COUNTRY, country.code).apply()
        _settings.value = _settings.value.copy(selectedCountry = country)
    }

    fun setBlockMedia(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_MEDIA, enabled).apply()
        _settings.value = _settings.value.copy(blockMedia = enabled)
    }

    fun setAutoExportXlsx(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_EXPORT_XLSX, enabled).apply()
        _settings.value = _settings.value.copy(autoExportXlsx = enabled)
    }

    fun setDesktopUserAgent(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DESKTOP_UA, enabled).apply()
        _settings.value = _settings.value.copy(desktopUserAgent = enabled)
    }

    fun setKeepScreenOn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
        _settings.value = _settings.value.copy(keepScreenOn = enabled)
    }

    fun getUsedGmails(): Set<String> =
        prefs.getStringSet(KEY_USED_GMAILS, emptySet())?.toSet().orEmpty()

    fun saveUsedGmails(emails: Set<String>) {
        prefs.edit().putStringSet(KEY_USED_GMAILS, emails.toList().takeLast(MAX_SAVED_EMAILS).toSet()).apply()
    }

    fun getUsedTempMails(): Set<String> =
        prefs.getStringSet(KEY_USED_TEMP_MAILS, emptySet())?.toSet().orEmpty()

    fun saveUsedTempMails(emails: Set<String>) {
        prefs.edit().putStringSet(KEY_USED_TEMP_MAILS, emails.toList().takeLast(MAX_SAVED_EMAILS).toSet()).apply()
    }

    companion object {
        private const val KEY_PASSWORD = "account_password"
        private const val KEY_COUNTRY = "selected_country"
        private const val KEY_BLOCK_MEDIA = "block_media"
        private const val KEY_AUTO_EXPORT_XLSX = "auto_export_xlsx"
        private const val KEY_DESKTOP_UA = "desktop_user_agent"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_USED_GMAILS = "used_gmails_history"
        private const val KEY_USED_TEMP_MAILS = "used_tempmails_history"
        private const val MAX_SAVED_EMAILS = 500
    }
}
