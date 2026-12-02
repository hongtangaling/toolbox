package com.al.jmsearcher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.toolboxDataStore: DataStore<Preferences> by preferencesDataStore(name = "toolbox")

/**
 * 工具的本地偏好：收藏与最近使用。
 *
 * 只存工具 id，不存工具本体，因此新增/删除工具时数据不会失配；
 * 已删除工具的 id 在展示时会被 ToolRegistry 自动过滤掉。
 */
class ToolPreferences(context: Context) {

    private val dataStore = context.applicationContext.toolboxDataStore

    private val favoriteKey = stringSetPreferencesKey("favorite_tool_ids")
    private val recentKey = stringPreferencesKey("recent_tool_ids")

    private val safeData: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val favoriteIds: Flow<Set<String>> = safeData.map { prefs ->
        prefs[favoriteKey] ?: emptySet()
    }

    val recentIds: Flow<List<String>> = safeData.map { prefs ->
        decodeIds(prefs[recentKey])
    }

    suspend fun toggleFavorite(toolId: String) {
        dataStore.edit { prefs ->
            val current = prefs[favoriteKey] ?: emptySet()
            prefs[favoriteKey] = if (toolId in current) current - toolId else current + toolId
        }
    }

    /** 记录一次打开，去重后置顶，最多保留 [MAX_RECENT] 条。 */
    suspend fun markOpened(toolId: String) {
        dataStore.edit { prefs ->
            val current = decodeIds(prefs[recentKey])
            val updated = (listOf(toolId) + current.filterNot { it == toolId }).take(MAX_RECENT)
            prefs[recentKey] = updated.joinToString(SEPARATOR)
        }
    }

    private fun decodeIds(raw: String?): List<String> =
        raw?.split(SEPARATOR)?.filter { it.isNotBlank() } ?: emptyList()

    private companion object {
        const val MAX_RECENT = 8
        const val SEPARATOR = ","
    }
}