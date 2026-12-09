package com.al.jmsearcher.tools.entertainment.stock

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

private val Context.stockDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "stock_state")

/**
 * 模拟股市的持仓存档。
 *
 * 只保存持仓、成交统计与最近成交记录；现金就是农场金币，存在农场自己的
 * DataStore 里，两个工具读写同一笔钱，不需要额外对账。
 */
internal class StockStore(context: Context) {

    private val dataStore = context.applicationContext.stockDataStore

    suspend fun load(): StockState = decodeStockState(
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()[stateKey],
    )

    suspend fun save(state: StockState) {
        dataStore.edit { preferences ->
            preferences[stateKey] = encodeStockState(state)
        }
    }

    private companion object {
        val stateKey = stringPreferencesKey("stock_state_json")
    }
}

internal fun encodeStockState(state: StockState): String {
    val holdings = JSONArray()
    state.holdings.values.forEach { holding ->
        holdings.put(
            JSONObject().apply {
                put("asset", holding.assetId)
                put("quantity", holding.quantity)
                put("avgPrice", holding.avgPrice)
                put("todayBought", holding.todayBought)
                put("boughtDay", holding.boughtDay)
            },
        )
    }
    val history = JSONArray()
    state.history.take(MAX_TRADE_HISTORY).forEach { trade ->
        history.put(
            JSONObject().apply {
                put("time", trade.timeMillis)
                put("asset", trade.assetId)
                put("buy", trade.isBuy)
                put("quantity", trade.quantity)
                put("price", trade.price)
                put("amount", trade.amount)
                put("fee", trade.fee)
                put("tax", trade.tax)
            },
        )
    }
    return JSONObject().apply {
        put("trades", state.trades)
        put("realizedCoins", state.realizedCoins)
        put("holdings", holdings)
        put("history", history)
    }.toString()
}

internal fun decodeStockState(raw: String?): StockState {
    if (raw.isNullOrBlank()) return StockState()
    return runCatching {
        val json = JSONObject(raw)
        val holdings = LinkedHashMap<String, StockHolding>()
        val holdingArray = json.optJSONArray("holdings")
        if (holdingArray != null) {
            for (index in 0 until holdingArray.length()) {
                val item = holdingArray.optJSONObject(index) ?: continue
                val asset = StockAsset.fromId(item.optString("asset")) ?: continue
                val quantity = item.optInt("quantity", 0)
                val avgPrice = item.optDouble("avgPrice", 0.0)
                if (quantity <= 0 || avgPrice <= 0.0) continue
                holdings[asset.id] = StockHolding(
                    assetId = asset.id,
                    quantity = quantity,
                    avgPrice = avgPrice,
                    todayBought = item.optInt("todayBought", 0)
                        .coerceIn(0, quantity),
                    boughtDay = item.optLong("boughtDay", Long.MIN_VALUE),
                )
            }
        }
        val history = ArrayList<StockTrade>()
        val historyArray = json.optJSONArray("history")
        if (historyArray != null) {
            for (index in 0 until historyArray.length()) {
                if (history.size >= MAX_TRADE_HISTORY) break
                val item = historyArray.optJSONObject(index) ?: continue
                val asset = StockAsset.fromId(item.optString("asset")) ?: continue
                val quantity = item.optInt("quantity", 0)
                val price = item.optDouble("price", 0.0)
                if (quantity <= 0 || price <= 0.0) continue
                history += StockTrade(
                    timeMillis = item.optLong("time", 0L),
                    assetId = asset.id,
                    isBuy = item.optBoolean("buy", true),
                    quantity = quantity,
                    price = price,
                    amount = item.optInt("amount", 0).coerceAtLeast(0),
                    fee = item.optInt("fee", 0).coerceAtLeast(0),
                    tax = item.optInt("tax", 0).coerceAtLeast(0),
                )
            }
        }
        StockState(
            holdings = holdings,
            trades = json.optInt("trades", 0).coerceAtLeast(0),
            realizedCoins = json.optInt("realizedCoins", 0),
            history = history,
        )
    }.getOrDefault(StockState())
}