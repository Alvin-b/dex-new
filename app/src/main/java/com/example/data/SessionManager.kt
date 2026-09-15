package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.UserRole
import com.example.domain.UserSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "dex_session")

class SessionManager(private val context: Context) {

    companion object {
        private val KEY_USER_ID = stringPreferencesKey("user_id")
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_USER_EMAIL = stringPreferencesKey("user_email")
        private val KEY_USER_ROLE = stringPreferencesKey("user_role")
        private val KEY_ACCESS_TOKEN = stringPreferencesKey("access_token")
        private val KEY_REFRESH_TOKEN = stringPreferencesKey("refresh_token")
    }

    val sessionFlow: Flow<UserSession?> = context.dataStore.data.map { preferences ->
        val userId = preferences[KEY_USER_ID]
        val email = preferences[KEY_USER_EMAIL]
        val token = preferences[KEY_ACCESS_TOKEN]
        if (userId != null && email != null && token != null) {
            UserSession(
                id = userId,
                name = preferences[KEY_USER_NAME] ?: email.substringBefore("@"),
                email = email,
                role = UserRole.fromString(preferences[KEY_USER_ROLE]),
                accessToken = token,
                refreshToken = preferences[KEY_REFRESH_TOKEN]
            )
        } else {
            null
        }
    }

    suspend fun saveSession(session: UserSession) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USER_ID] = session.id
            prefs[KEY_USER_NAME] = session.name
            prefs[KEY_USER_EMAIL] = session.email
            prefs[KEY_USER_ROLE] = session.role.name
            prefs[KEY_ACCESS_TOKEN] = session.accessToken
            session.refreshToken?.let { prefs[KEY_REFRESH_TOKEN] = it }
        }
    }

    suspend fun updateAccessToken(newToken: String, newRefreshToken: String? = null) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ACCESS_TOKEN] = newToken
            if (newRefreshToken != null) {
                prefs[KEY_REFRESH_TOKEN] = newRefreshToken
            }
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
