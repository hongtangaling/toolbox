package com.al.jmsearcher.tools.network.wake

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.wakeTargetDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "wake_targets")

/** 持久化用户保存的唤醒目标，只存名称、MAC、IP 与端口。 */
internal class WakeTargetStore(context: Context) {

    private val dataStore = context.applicationContext.wakeTargetDataStore

    val targets: Flow<List<WakeTarget>> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> decodeTargets(preferences[targetsKey]) }

    suspend fun save(targets: List<WakeTarget>) {
        dataStore.edit { preferences ->
            preferences[targetsKey] = encodeTargets(targets)
        }
    }

    private companion object {
        val targetsKey = stringPreferencesKey("wake_targets_json")
    }
}

internal fun encodeTargets(targets: List<WakeTarget>): String {
    val array = JSONArray()
    targets.forEach { target ->
        array.put(
            JSONObject().apply {
                put("name", target.name)
                put("mac", target.mac)
                put("address", target.address)
                put("port", target.port)
            },
        )
    }
    return array.toString()
}

internal fun decodeTargets(raw: String?): List<WakeTarget> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val mac = normalizeMac(item.optString("mac")) ?: continue
                add(
                    WakeTarget(
                        mac = mac,
                        name = item.optString("name").ifBlank { mac },
                        address = item.optString("address"),
                        port = item.optInt("port", WakeTarget.DEFAULT_WOL_PORT)
                            .coerceIn(1, 65535),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}