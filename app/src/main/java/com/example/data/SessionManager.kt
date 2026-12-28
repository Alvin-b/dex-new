package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.UserRole
import com.example.domain.UserSession
import com.example.domain.PermissionCatalog
import com.example.domain.PermissionGrant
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
        private val KEY_EMPLOYEE_ID = stringPreferencesKey("employee_id")
        private val KEY_PERMISSIONS = stringPreferencesKey("permissions_json")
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
                refreshToken = preferences[KEY_REFRESH_TOKEN],
                employeeId = preferences[KEY_EMPLOYEE_ID] ?: ""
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
            if (session.employeeId.isNotBlank()) {
                prefs[KEY_EMPLOYEE_ID] = session.employeeId
            }
        }
    }

    /** Cached staff_permissions grant (desktop dexPerm:<uid> equivalent). */
    val permissionsFlow: Flow<PermissionGrant?> = context.dataStore.data.map { preferences ->
        val raw = preferences[KEY_PERMISSIONS] ?: return@map null
        parsePermissions(raw)
    }

    suspend fun savePermissions(grant: PermissionGrant) {
        val stored = PermissionCatalog.toStored(grant)
        val json = buildString {
            append("{\"screens\":[")
            append(grant.screens.joinToString(",") { "\"$it\"" })
            append("],\"actions\":[")
            append(grant.actions.joinToString(",") { "\"$it\"" })
            append("],\"pages\":[")
            append((stored["pages"] as? List<*>)?.joinToString(",") { "\"$it\"" }.orEmpty())
            append("]}")
        }
        context.dataStore.edit { prefs -> prefs[KEY_PERMISSIONS] = json }
    }

    private fun parsePermissions(raw: String): PermissionGrant? {
        fun extractList(key: String): List<String> {
            val start = raw.indexOf("\"$key\"")
            if (start < 0) return emptyList()
            val open = raw.indexOf('[', start)
            val close = raw.indexOf(']', open)
            if (open < 0 || close < 0) return emptyList()
            return Regex("\"([^\"]+)\"").findAll(raw.substring(open + 1, close)).map { it.groupValues[1] }.toList()
        }
        val screens = extractList("screens")
        val actions = extractList("actions")
        val pages = extractList("pages")
        return if (screens.isNotEmpty() || pages.isNotEmpty()) {
            PermissionCatalog.fromStored(
                mapOf("screens" to screens, "actions" to actions, "pages" to pages)
            )
        } else null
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
