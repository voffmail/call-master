package space.csky.callmaster.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore("call_master")

data class Prefs(
    val defaultDurationMin: Int = 30,
    val idleTimeoutMin: Int = 10,
    val extendOnEvent: Boolean = true,
    val onlyScreenOff: Boolean = false,
    val hideText: Boolean = false,
    val quietEnabled: Boolean = false,
    val quietFrom: Int = 23 * 60,
    val quietTo: Int = 8 * 60,
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val endpoints = stringPreferencesKey("endpoints")
        val activeId = stringPreferencesKey("active_endpoint")
        val defaultDuration = intPreferencesKey("default_duration")
        val idleTimeout = intPreferencesKey("idle_timeout")
        val extendOnEvent = booleanPreferencesKey("extend_on_event")
        val onlyScreenOff = booleanPreferencesKey("only_screen_off")
        val hideText = booleanPreferencesKey("hide_text")
        val quietEnabled = booleanPreferencesKey("quiet_enabled")
        val quietFrom = intPreferencesKey("quiet_from")
        val quietTo = intPreferencesKey("quiet_to")
    }

    val endpoints: Flow<List<Endpoint>> = store.data.map { decode(it[Keys.endpoints]) }

    val activeEndpoint: Flow<Endpoint?> = store.data.map { prefs ->
        val list = decode(prefs[Keys.endpoints])
        list.firstOrNull { it.id == prefs[Keys.activeId] } ?: list.firstOrNull()
    }

    val prefs: Flow<Prefs> = store.data.map { p ->
        Prefs(
            defaultDurationMin = p[Keys.defaultDuration] ?: 30,
            idleTimeoutMin = p[Keys.idleTimeout] ?: 10,
            extendOnEvent = p[Keys.extendOnEvent] ?: true,
            onlyScreenOff = p[Keys.onlyScreenOff] ?: false,
            hideText = p[Keys.hideText] ?: false,
            quietEnabled = p[Keys.quietEnabled] ?: false,
            quietFrom = p[Keys.quietFrom] ?: 23 * 60,
            quietTo = p[Keys.quietTo] ?: 8 * 60,
        )
    }

    suspend fun endpointsValue(): List<Endpoint> = endpoints.first()

    suspend fun activeEndpointValue(): Endpoint? = activeEndpoint.first()

    suspend fun prefsValue(): Prefs = prefs.first()

    suspend fun saveEndpoint(endpoint: Endpoint) {
        store.edit { p ->
            val list = decode(p[Keys.endpoints]).filterNot { it.id == endpoint.id } + endpoint
            p[Keys.endpoints] = encode(list)
            if (p[Keys.activeId].isNullOrBlank()) p[Keys.activeId] = endpoint.id
        }
    }

    suspend fun removeEndpoint(id: String) {
        store.edit { p ->
            val list = decode(p[Keys.endpoints]).filterNot { it.id == id }
            p[Keys.endpoints] = encode(list)
            if (p[Keys.activeId] == id) {
                p[Keys.activeId] = list.firstOrNull()?.id ?: ""
            }
        }
    }

    suspend fun setActive(id: String) {
        store.edit { it[Keys.activeId] = id }
    }

    suspend fun setDefaultDuration(min: Int) = store.edit { it[Keys.defaultDuration] = min }
    suspend fun setIdleTimeout(min: Int) = store.edit { it[Keys.idleTimeout] = min }
    suspend fun setExtendOnEvent(value: Boolean) = store.edit { it[Keys.extendOnEvent] = value }
    suspend fun setOnlyScreenOff(value: Boolean) = store.edit { it[Keys.onlyScreenOff] = value }
    suspend fun setHideText(value: Boolean) = store.edit { it[Keys.hideText] = value }
    suspend fun setQuietEnabled(value: Boolean) = store.edit { it[Keys.quietEnabled] = value }
    suspend fun setQuietFrom(min: Int) = store.edit { it[Keys.quietFrom] = min }
    suspend fun setQuietTo(min: Int) = store.edit { it[Keys.quietTo] = min }

    private fun decode(raw: String?): List<Endpoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { Endpoint.fromJson(it) }
            }.filter { it.host.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun encode(list: List<Endpoint>): String {
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        return array.toString()
    }
}

fun isQuietAt(prefs: Prefs, minutesOfDay: Int): Boolean {
    if (!prefs.quietEnabled) return false
    val from = prefs.quietFrom % (24 * 60)
    val to = prefs.quietTo % (24 * 60)
    val now = minutesOfDay % (24 * 60)
    return if (from <= to) now in from until to else now >= from || now < to
}
