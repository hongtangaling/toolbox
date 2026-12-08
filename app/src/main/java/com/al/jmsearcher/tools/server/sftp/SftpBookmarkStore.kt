package com.al.jmsearcher.tools.server.sftp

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

private val Context.sftpBookmarksDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "sftp_bookmarks")

/**
 * 本机保存的常用目录书签。
 *
 * 书签只记录服务器地址、端口和远程路径，不包含密码、私钥或任何文件内容；
 * 同一服务器上的相同路径只保留一条记录。
 */
internal class SftpBookmarkStore(context: Context) {

    private val dataStore = context.applicationContext.sftpBookmarksDataStore

    val bookmarks: Flow<List<SftpBookmark>> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> decodeSftpBookmarks(preferences[bookmarksKey]) }

    suspend fun add(bookmark: SftpBookmark) {
        dataStore.edit { preferences ->
            val current = decodeSftpBookmarks(preferences[bookmarksKey])
            val remaining = current.filterNot { it.sameTarget(bookmark) }
            preferences[bookmarksKey] = encodeSftpBookmarks(listOf(bookmark) + remaining)
        }
    }

    suspend fun remove(bookmark: SftpBookmark) {
        dataStore.edit { preferences ->
            val current = decodeSftpBookmarks(preferences[bookmarksKey])
            preferences[bookmarksKey] = encodeSftpBookmarks(
                current.filterNot { it.sameTarget(bookmark) },
            )
        }
    }

    private fun SftpBookmark.sameTarget(other: SftpBookmark): Boolean =
        host.equals(other.host, ignoreCase = true) &&
            port == other.port &&
            normalizeRemotePath(path) == normalizeRemotePath(other.path)

    private companion object {
        val bookmarksKey = stringPreferencesKey("sftp_bookmarks_json")
    }
}

internal fun encodeSftpBookmarks(entries: List<SftpBookmark>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(
            JSONObject().apply {
                put("host", entry.host)
                put("port", entry.port)
                put("path", entry.path)
                put("addedAt", entry.addedAt)
            },
        )
    }
    return array.toString()
}

internal fun decodeSftpBookmarks(raw: String?): List<SftpBookmark> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val host = item.optString("host").trim()
                val path = item.optString("path").trim()
                val port = item.optInt("port", 0)
                if (host.isEmpty() || path.isEmpty()) continue
                if (port !in 1..65535) continue
                add(
                    SftpBookmark(
                        host = host,
                        port = port,
                        path = normalizeRemotePath(path),
                        addedAt = item.optLong("addedAt", 0L).coerceAtLeast(0L),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}