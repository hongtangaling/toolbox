package com.al.jmsearcher.tools.database.mysql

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

private val Context.mySqlHistoryDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "mysql_connections")

/** 在本机保存最近成功连接过的数据库配置，密码只会以密文形式出现。 */
internal class MySqlHistoryStore(context: Context) {

    private val dataStore = context.applicationContext.mySqlHistoryDataStore

    val history: Flow<List<MySqlConnectionHistory>> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> decodeHistory(preferences[historyKey]) }

    suspend fun upsert(entry: MySqlConnectionHistory) {
        dataStore.edit { preferences ->
            val current = decodeHistory(preferences[historyKey])
            preferences[historyKey] = encodeHistory(mergeHistory(current, entry))
        }
    }

    suspend fun remove(entry: MySqlConnectionHistory) {
        dataStore.edit { preferences ->
            val current = decodeHistory(preferences[historyKey])
            preferences[historyKey] = encodeHistory(
                current.filterNot { it.identity == entry.identity },
            )
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(historyKey) }
    }

    private companion object {
        val historyKey = stringPreferencesKey("mysql_connection_history_json")
    }
}

internal const val MY_SQL_HISTORY_LIMIT = 8

/** 新记录置顶，同一 host/port/database/user 只保留最新一条。 */
internal fun mergeHistory(
    current: List<MySqlConnectionHistory>,
    entry: MySqlConnectionHistory,
    maxEntries: Int = MY_SQL_HISTORY_LIMIT,
): List<MySqlConnectionHistory> =
    (listOf(entry) + current.filterNot { it.identity == entry.identity })
        .sortedByDescending { it.lastConnectedAt }
        .take(maxEntries.coerceAtLeast(1))

internal fun encodeHistory(entries: List<MySqlConnectionHistory>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(
            JSONObject().apply {
                put("host", entry.host)
                put("port", entry.port)
                put("database", entry.database)
                put("user", entry.user)
                put("useSsl", entry.useSsl)
                entry.encryptedPassword?.let { put("encryptedPassword", it) }
                put("lastConnectedAt", entry.lastConnectedAt)
            },
        )
    }
    return array.toString()
}

internal fun decodeHistory(raw: String?): List<MySqlConnectionHistory> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val host = item.optString("host").trim()
                val database = item.optString("database").trim()
                val user = item.optString("user").trim()
                val port = item.optInt("port", 0)
                if (host.isEmpty() || database.isEmpty() || user.isEmpty()) continue
                if (port !in 1..65535) continue
                add(
                    MySqlConnectionHistory(
                        host = host,
                        port = port,
                        database = database,
                        user = user,
                        useSsl = item.optBoolean("useSsl", true),
                        encryptedPassword = item.optString("encryptedPassword")
                            .takeIf { it.isNotBlank() },
                        lastConnectedAt = item.optLong("lastConnectedAt", 0L)
                            .coerceAtLeast(0L),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}