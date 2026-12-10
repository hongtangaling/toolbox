package com.al.jmsearcher.tools.entertainment.farm

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.farmDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "farm_state")

/**
 * 农场存档。
 *
 * 只保存金币、收获次数与每块地的状态；作物生长进度由种植时间推算，
 * 因此关掉应用期间作物也会继续生长。
 */
internal class FarmStore(context: Context) {

    private val dataStore = context.applicationContext.farmDataStore

    suspend fun load(): FarmState = decodeFarmState(
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()[stateKey],
    )

    suspend fun save(state: FarmState) {
        dataStore.edit { preferences ->
            preferences[stateKey] = encodeFarmState(state)
        }
    }

    private companion object {
        val stateKey = stringPreferencesKey("farm_state_json")
    }
}

internal fun encodeFarmState(state: FarmState): String {
    val plots = JSONArray()
    state.plots.forEach { plot ->
        val crop = plot.crop
        if (crop == null) {
            plots.put(JSONObject.NULL)
        } else {
            plots.put(
                JSONObject().apply {
                    put("crop", crop.id)
                    put("plantedAt", plot.plantedAt)
                    put("watered", plot.watered)
                },
            )
        }
    }
    return JSONObject().apply {
        put("coins", state.coins)
        put("harvests", state.harvests)
        put("gridSize", state.gridSize)
        put("lastEventAt", state.lastEventAt)
        put("harvestBonusExpiresAt", state.harvestBonusExpiresAt)
        put("autoReplant", state.autoReplant)
        put("plots", plots)
    }.toString()
}

internal fun decodeFarmState(raw: String?): FarmState {
    if (raw.isNullOrBlank()) return FarmState()
    return runCatching {
        val json = JSONObject(raw)
        val array = json.optJSONArray("plots")
        val gridSize = json.optInt(
            "gridSize",
            inferGridSize(array?.length() ?: 0),
        ).coerceIn(FarmState.MIN_GRID_SIZE, FarmState.MAX_GRID_SIZE)
        val plots = MutableList(gridSize * gridSize) { FarmPlot() }
        if (array != null) {
            val count = minOf(array.length(), plots.size)
            for (index in 0 until count) {
                val item = array.optJSONObject(index) ?: continue
                val crop = CropType.fromId(item.optString("crop")) ?: continue
                val plantedAt = item.optLong("plantedAt", 0L)
                if (plantedAt <= 0L) continue
                plots[index] = FarmPlot(
                    crop = crop,
                    plantedAt = plantedAt,
                    watered = item.optBoolean("watered", false),
                )
            }
        }
        FarmState(
            coins = json.optInt("coins", FarmState.STARTING_COINS).coerceAtLeast(0),
            harvests = json.optInt("harvests", 0).coerceAtLeast(0),
            gridSize = gridSize,
            lastEventAt = json.optLong("lastEventAt", 0L).coerceAtLeast(0L),
            harvestBonusExpiresAt =
                json.optLong("harvestBonusExpiresAt", 0L).coerceAtLeast(0L),
            autoReplant = json.optBoolean("autoReplant", false),
            plots = plots,
        )
    }.getOrDefault(FarmState())
}

/** 旧版存档没有网格尺寸，用已保存的地块数反推；不足九块按三乘三处理。 */
private fun inferGridSize(plotCount: Int): Int {
    val side = kotlin.math.sqrt(plotCount.toDouble()).toInt()
    return side.coerceIn(FarmState.MIN_GRID_SIZE, FarmState.MAX_GRID_SIZE)
}