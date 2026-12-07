package com.al.jmsearcher.tools.server.ssh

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

private val Context.sshHistoryDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "ssh_connections")

/** 在本机保存最近成功连接过的服务器，凭据只会以 Keystore 密文形式出现。 */
internal class SshHistoryStore(context: Context) {

    private val dataStore = context.applicationContext.sshHistoryDataStore

    val history: Flow<List<SshConnectionHistory>> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> decodeSshHistory(preferences[historyKey]) }

    suspend fun upsert(entry: SshConnectionHistory) {
        dataStore.edit { preferences ->
            val current = decodeSshHistory(preferences[historyKey])
            preferences[historyKey] = encodeSshHistory(mergeSshHistory(current, entry))
        }
    }

    suspend fun remove(entry: SshConnectionHistory) {
        dataStore.edit { preferences ->
            val current = decodeSshHistory(preferences[historyKey])
            preferences[historyKey] = encodeSshHistory(
                current.filterNot { it.identity == entry.identity },
            )
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(historyKey) }
    }

    private companion object {
        val historyKey = stringPreferencesKey("ssh_connection_history_json")
    }
}

internal const val SSH_HISTORY_LIMIT = 8

/** 新记录置顶，同一 host/port/user 只保留最新一条。 */
internal fun mergeSshHistory(
    current: List<SshConnectionHistory>,
    entry: SshConnectionHistory,
    maxEntries: Int = SSH_HISTORY_LIMIT,
): List<SshConnectionHistory> =
    (listOf(entry) + current.filterNot { it.identity == entry.identity })
        .sortedByDescending { it.lastConnectedAt }
        .take(maxEntries.coerceAtLeast(1))

internal fun encodeSshHistory(entries: List<SshConnectionHistory>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(
            JSONObject().apply {
                put("host", entry.host)
                put("port", entry.port)
                put("user", entry.user)
                put(
                    "authMode",
                    when (entry.authMode) {
                        SshAuthMode.Password -> "password"
                        SshAuthMode.PrivateKey -> "privateKey"
                    },
                )
                entry.privateKeyName?.let { put("privateKeyName", it) }
                entry.encryptedPassword?.let { put("encryptedPassword", it) }
                entry.encryptedPrivateKey?.let { put("encryptedPrivateKey", it) }
                entry.encryptedKeyPassphrase?.let { put("encryptedKeyPassphrase", it) }
                put("lastConnectedAt", entry.lastConnectedAt)
            },
        )
    }
    return array.toString()
}

internal fun decodeSshHistory(raw: String?): List<SshConnectionHistory> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val host = item.optString("host").trim()
                val user = item.optString("user").trim()
                val port = item.optInt("port", 0)
                if (host.isEmpty() || user.isEmpty()) continue
                if (port !in 1..65535) continue
                val authMode = when (item.optString("authMode")) {
                    "privateKey" -> SshAuthMode.PrivateKey
                    else -> SshAuthMode.Password
                }
                add(
                    SshConnectionHistory(
                        host = host,
                        port = port,
                        user = user,
                        authMode = authMode,
                        privateKeyName = item.optString("privateKeyName")
                            .takeIf { it.isNotBlank() },
                        encryptedPassword = item.optString("encryptedPassword")
                            .takeIf { it.isNotBlank() },
                        encryptedPrivateKey = item.optString("encryptedPrivateKey")
                            .takeIf { it.isNotBlank() },
                        encryptedKeyPassphrase = item.optString("encryptedKeyPassphrase")
                            .takeIf { it.isNotBlank() },
                        lastConnectedAt = item.optLong("lastConnectedAt", 0L)
                            .coerceAtLeast(0L),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}