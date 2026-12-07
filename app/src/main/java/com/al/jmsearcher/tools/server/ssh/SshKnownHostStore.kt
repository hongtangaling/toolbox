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

private val Context.sshKnownHostsDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "ssh_known_hosts")

/**
 * 本机保存的 SSH 主机公钥（known_hosts）。
 *
 * 这里只保存公钥和指纹，不保存密码、私钥或口令；登录凭据始终留在内存里。
 */
internal class SshKnownHostStore(context: Context) {

    private val dataStore = context.applicationContext.sshKnownHostsDataStore

    val knownHosts: Flow<List<SshKnownHost>> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> decodeKnownHosts(preferences[knownHostsKey]) }

    suspend fun upsert(host: SshKnownHost) {
        dataStore.edit { preferences ->
            val current = decodeKnownHosts(preferences[knownHostsKey])
            preferences[knownHostsKey] = encodeKnownHosts(
                (listOf(host) + current.filterNot { it.identity == host.identity })
                    .sortedBy { it.identity },
            )
        }
    }

    suspend fun remove(host: String, port: Int) {
        dataStore.edit { preferences ->
            val current = decodeKnownHosts(preferences[knownHostsKey])
            preferences[knownHostsKey] = encodeKnownHosts(
                current.filterNot { it.identity == identityOf(host, port) },
            )
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(knownHostsKey) }
    }

    private companion object {
        val knownHostsKey = stringPreferencesKey("ssh_known_hosts_json")
    }
}

internal fun encodeKnownHosts(entries: List<SshKnownHost>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(
            JSONObject().apply {
                put("host", entry.host)
                put("port", entry.port)
                put("algorithm", entry.algorithm)
                put("key", entry.keyBase64)
                put("addedAt", entry.addedAt)
            },
        )
    }
    return array.toString()
}

internal fun decodeKnownHosts(raw: String?): List<SshKnownHost> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val host = item.optString("host").trim()
                val algorithm = item.optString("algorithm").trim()
                val key = item.optString("key").trim()
                val port = item.optInt("port", 0)
                if (host.isEmpty() || algorithm.isEmpty() || key.isEmpty()) continue
                if (port !in 1..65535) continue
                add(
                    SshKnownHost(
                        host = host,
                        port = port,
                        algorithm = algorithm,
                        keyBase64 = key,
                        addedAt = item.optLong("addedAt", 0L).coerceAtLeast(0L),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}