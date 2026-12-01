package com.medibrief.patient.data

import android.content.Context
import com.medibrief.patient.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Session(val token: String, val fullName: String)

/**
 * Remembers the login token and the backend address between app launches.
 * The UI observes [session]: when it becomes null, the login screen is shown.
 */
class SessionStore(context: Context) {

    private val prefs = context.getSharedPreferences("medibrief", Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(load())
    val session: StateFlow<Session?> = _session.asStateFlow()

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER, null) ?: BuildConfig.DEFAULT_SERVER_URL
        set(value) {
            val clean = value.trim().let { if (it.endsWith("/")) it else "$it/" }
            prefs.edit().putString(KEY_SERVER, clean).apply()
        }

    val token: String? get() = _session.value?.token

    fun save(auth: AuthResponse) {
        prefs.edit().putString(KEY_TOKEN, auth.token).putString(KEY_NAME, auth.fullName).apply()
        _session.value = Session(auth.token, auth.fullName)
    }

    fun clear() {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_NAME).apply()
        _session.value = null
    }

    private fun load(): Session? {
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        return Session(token, prefs.getString(KEY_NAME, "") ?: "")
    }

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_NAME = "fullName"
        const val KEY_SERVER = "serverUrl"
    }
}
