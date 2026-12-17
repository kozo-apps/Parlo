package com.kozo.parlo.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kozo.parlo.domain.model.Language
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.parloSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "parlo_settings",
)

data class UserSettings(
    val userLanguage: Language = Language.ENGLISH,
    val localLanguage: Language = Language.CHINESE,
    val autoSpeakEnabled: Boolean = true,
    val accentBoostEnabled: Boolean = true,
    val firstRunPromptDismissed: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<UserSettings>
    suspend fun setUserLanguage(language: Language)
    suspend fun setLocalLanguage(language: Language)
    suspend fun swapLanguages()
    suspend fun setAutoSpeakEnabled(enabled: Boolean)
    suspend fun setAccentBoostEnabled(enabled: Boolean)
    suspend fun setFirstRunPromptDismissed(dismissed: Boolean)
}

class DataStoreSettingsRepository(context: Context) : SettingsRepository {
    private val dataStore = context.applicationContext.parloSettingsDataStore

    private object Keys {
        val USER_LANGUAGE = stringPreferencesKey("user_language")
        val LOCAL_LANGUAGE = stringPreferencesKey("local_language")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val ACCENT_BOOST = booleanPreferencesKey("accent_boost")
        val FIRST_RUN_DISMISSED = booleanPreferencesKey("first_run_dismissed")
    }

    override val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        val userLang = Language.fromCodeOrDefault(prefs[Keys.USER_LANGUAGE], Language.ENGLISH)
        val localLang = Language.fromCodeOrDefault(prefs[Keys.LOCAL_LANGUAGE], Language.CHINESE)
        UserSettings(
            userLanguage = userLang,
            localLanguage = if (localLang == userLang) {
                Language.entries.first { it != userLang }
            } else {
                localLang
            },
            autoSpeakEnabled = prefs[Keys.AUTO_SPEAK] ?: true,
            accentBoostEnabled = prefs[Keys.ACCENT_BOOST] ?: true,
            firstRunPromptDismissed = prefs[Keys.FIRST_RUN_DISMISSED] ?: false,
        )
    }

    override suspend fun setUserLanguage(language: Language) {
        dataStore.edit { prefs ->
            val currentLocal = Language.fromCodeOrDefault(prefs[Keys.LOCAL_LANGUAGE], Language.CHINESE)
            val currentUser = Language.fromCodeOrDefault(prefs[Keys.USER_LANGUAGE], Language.ENGLISH)
            prefs[Keys.USER_LANGUAGE] = language.code
            if (currentLocal == language) {
                prefs[Keys.LOCAL_LANGUAGE] = currentUser.code
            }
        }
    }

    override suspend fun setLocalLanguage(language: Language) {
        dataStore.edit { prefs ->
            val currentUser = Language.fromCodeOrDefault(prefs[Keys.USER_LANGUAGE], Language.ENGLISH)
            val currentLocal = Language.fromCodeOrDefault(prefs[Keys.LOCAL_LANGUAGE], Language.CHINESE)
            prefs[Keys.LOCAL_LANGUAGE] = language.code
            if (currentUser == language) {
                prefs[Keys.USER_LANGUAGE] = currentLocal.code
            }
        }
    }

    override suspend fun swapLanguages() {
        dataStore.edit { prefs ->
            val currentUser = Language.fromCodeOrDefault(prefs[Keys.USER_LANGUAGE], Language.ENGLISH)
            val currentLocal = Language.fromCodeOrDefault(prefs[Keys.LOCAL_LANGUAGE], Language.CHINESE)
            prefs[Keys.USER_LANGUAGE] = currentLocal.code
            prefs[Keys.LOCAL_LANGUAGE] = currentUser.code
        }
    }

    override suspend fun setAutoSpeakEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    override suspend fun setAccentBoostEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ACCENT_BOOST] = enabled }
    }

    override suspend fun setFirstRunPromptDismissed(dismissed: Boolean) {
        dataStore.edit { it[Keys.FIRST_RUN_DISMISSED] = dismissed }
    }
}
