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
                if (holding.expiry > 0L) put("expiry", holding.expiry)
                if (holding.openedDay > Long.MIN_VALUE) {
                    put("openedDay", holding.openedDay)
                }
                if (holding.dividendDay > 0L) put("dividendDay", holding.dividendDay)
                if (holding.settleDay > 0L) put("settleDay", holding.settleDay)
                if (holding.settlePrice > 0.0) put("settlePrice", holding.settlePrice)
                if (holding.contractExpiry > 0L) {
                    put("contractExpiry", holding.contractExpiry)
                }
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
                if (trade.note.isNotBlank()) put("note", trade.note)
                if (trade.realizedPnl != null) put("realizedPnl", trade.realizedPnl)
                if (trade.holdingDays != null) put("holdingDays", trade.holdingDays)
            },
        )
    }
    val orders = JSONArray()
    state.orders.take(MAX_PENDING_ORDERS).forEach { order ->
        orders.put(
            JSONObject().apply {
                put("id", order.id)
                put("asset", order.assetId)
                put("buy", order.isBuy)
                put("quantity", order.quantity)
                put("limitPrice", order.limitPrice)
                put("placedAt", order.placedAt)
                put("validUntil", order.validUntil)
                put("frozenCoins", order.frozenCoins)
                if (order.lastFillAt > 0L) put("lastFillAt", order.lastFillAt)
                if (order.triggerPrice > 0.0) {
                    put("triggerPrice", order.triggerPrice)
                    put("triggerAbove", order.triggerAbove)
                    if (order.triggeredAt > 0L) put("triggeredAt", order.triggeredAt)
                }
                if (order.trailingPercent > 0.0) {
                    put("trailingPercent", order.trailingPercent)
                    put("extremePrice", order.extremePrice)
                    if (order.lastTrailAt > 0L) put("lastTrailAt", order.lastTrailAt)
                }
            },
        )
    }
    val shorts = JSONArray()
    state.shorts.values.forEach { position ->
        shorts.put(
            JSONObject().apply {
                put("asset", position.assetId)
                put("quantity", position.quantity)
                put("avgPrice", position.avgPrice)
                put("marginCoins", position.marginCoins)
                put("openedAt", position.openedAt)
                if (position.dividendDay > 0L) put("dividendDay", position.dividendDay)
                if (position.feeCoins > 0) put("feeCoins", position.feeCoins)
                if (position.feeDay > 0L) put("feeDay", position.feeDay)
                if (position.settleDay > 0L) put("settleDay", position.settleDay)
                if (position.settlePrice > 0.0) put("settlePrice", position.settlePrice)
                if (position.contractExpiry > 0L) {
                    put("contractExpiry", position.contractExpiry)
                }
            },
        )
    }
    val watchlist = JSONArray()
    state.watchlist.takeLast(MAX_WATCHLIST).forEach { id -> watchlist.put(id) }
    val equity = JSONArray()
    state.equity.takeLast(MAX_EQUITY_POINTS).forEach { point ->
        equity.put(
            JSONObject().apply {
                put("day", point.day)
                put("total", point.total)
            },
        )
    }
    val cbEvents = JSONArray()
    state.cbEvents.values.forEach { event ->
        cbEvents.put(
            JSONObject().apply {
                put("asset", event.assetId)
                put("kind", event.kind.name)
                put("announced", event.announcedDay)
                put("deadline", event.deadlineDay)
                put("price", event.price)
            },
        )
    }
    val cbCooldown = JSONObject()
    state.cbCooldown.forEach { (id, day) -> cbCooldown.put(id, day) }
    val activeBet = state.activeBet?.let { bet ->
        JSONObject().apply {
            put("day", bet.dayIndex)
            put("close", bet.closeTime)
            put("up", bet.directionUp)
            put("stake", bet.stake)
        }
    }
    val lastBetResult = state.lastBetResult?.let { result ->
        JSONObject().apply {
            put("day", result.dayIndex)
            put("up", result.directionUp)
            put("stake", result.stake)
            put("change", result.changePercent)
            put("won", result.won)
            put("flat", result.flat)
            put("payout", result.payout)
        }
    }
    val betHistory = JSONArray()
    state.betHistory.take(MAX_BET_HISTORY).forEach { result ->
        betHistory.put(
            JSONObject().apply {
                put("day", result.dayIndex)
                put("up", result.directionUp)
                put("stake", result.stake)
                put("change", result.changePercent)
                put("won", result.won)
                put("flat", result.flat)
                put("payout", result.payout)
            },
        )
    }
    val alerts = JSONArray()
    state.alerts.take(MAX_PRICE_ALERTS).forEach { alert ->
        alerts.put(
            JSONObject().apply {
                put("id", alert.id)
                put("asset", alert.assetId)
                put("target", alert.targetPrice)
                put("above", alert.above)
                put("placedAt", alert.placedAt)
            },
        )
    }
    val ipo = state.ipo?.let { item ->
        JSONObject().apply {
            put("code", item.code)
            put("name", item.name)
            put("issuePrice", item.issuePrice)
            put("lotSize", item.lotSize)
            put("lots", item.lots)
            put("cost", item.cost)
            put("day", item.dayIndex)
            put("listingDay", item.listingDay)
            put("listingTime", item.listingTime)
        }
    }
    val ipoHistory = JSONArray()
    state.ipoHistory.take(MAX_IPO_HISTORY).forEach { item ->
        ipoHistory.put(
            JSONObject().apply {
                put("code", item.code)
                put("name", item.name)
                put("issuePrice", item.issuePrice)
                put("lotSize", item.lotSize)
                put("lots", item.lots)
                put("allocated", item.allocated)
                put("cost", item.cost)
                put("salePrice", item.salePrice)
                put("proceeds", item.proceeds)
                put("day", item.dayIndex)
                put("listingDay", item.listingDay)
                put("listingTime", item.listingTime)
            },
        )
    }
    return JSONObject().apply {
        put("trades", state.trades)
        put("realizedCoins", state.realizedCoins)
        put("holdings", holdings)
        put("history", history)
        put("orders", orders)
        put("shorts", shorts)
        put("marginDebt", state.marginDebt)
        put("marginDay", state.marginDay)
        put("repoAccruedDay", state.repoAccruedDay)
        put("repoCarry", state.repoCarry)
        if (state.riskWarnDay > 0L) put("riskWarnDay", state.riskWarnDay)
        if (watchlist.length() > 0) put("watchlist", watchlist)
        if (equity.length() > 0) put("equity", equity)
        if (state.winTrades > 0) put("winTrades", state.winTrades)
        if (state.lossTrades > 0) put("lossTrades", state.lossTrades)
        if (cbEvents.length() > 0) put("cbEvents", cbEvents)
        if (state.cbCheckDay > 0L) put("cbCheckDay", state.cbCheckDay)
        if (cbCooldown.length() > 0) put("cbCooldown", cbCooldown)
        if (activeBet != null) put("activeBet", activeBet)
        if (lastBetResult != null) put("lastBetResult", lastBetResult)
        if (state.betWins > 0) put("betWins", state.betWins)
        if (state.betLosses > 0) put("betLosses", state.betLosses)
        if (betHistory.length() > 0) put("betHistory", betHistory)
        if (alerts.length() > 0) put("alerts", alerts)
        if (ipo != null) put("ipo", ipo)
        if (ipoHistory.length() > 0) put("ipoHistory", ipoHistory)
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
                    expiry = item.optLong("expiry", 0L).coerceAtLeast(0L),
                    openedDay = item.optLong("openedDay", Long.MIN_VALUE),
                    dividendDay = item.optLong("dividendDay", 0L).coerceAtLeast(0L),
                    settleDay = item.optLong("settleDay", 0L).coerceAtLeast(0L),
                    settlePrice = item.optDouble("settlePrice", 0.0).coerceAtLeast(0.0),
                    contractExpiry = item.optLong("contractExpiry", 0L)
                        .coerceAtLeast(0L),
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
                    note = item.optString("note").take(24),
                    realizedPnl = if (item.has("realizedPnl")) {
                        item.optInt("realizedPnl", 0)
                    } else {
                        null
                    },
                    holdingDays = if (item.has("holdingDays")) {
                        item.optInt("holdingDays", 0).coerceAtLeast(0)
                    } else {
                        null
                    },
                )
            }
        }
        val orders = ArrayList<StockOrder>()
        val orderArray = json.optJSONArray("orders")
        if (orderArray != null) {
            for (index in 0 until orderArray.length()) {
                if (orders.size >= MAX_PENDING_ORDERS) break
                val item = orderArray.optJSONObject(index) ?: continue
                val asset = StockAsset.fromId(item.optString("asset")) ?: continue
                val quantity = item.optInt("quantity", 0)
                val limitPrice = item.optDouble("limitPrice", 0.0)
                val placedAt = item.optLong("placedAt", 0L)
                val validUntil = item.optLong("validUntil", 0L)
                if (quantity <= 0 || limitPrice <= 0.0) continue
                if (placedAt <= 0L || validUntil <= placedAt) continue
                val isBuy = item.optBoolean("buy", true)
                orders += StockOrder(
                    id = item.optLong("id", placedAt),
                    assetId = asset.id,
                    isBuy = isBuy,
                    quantity = quantity,
                    limitPrice = limitPrice,
                    placedAt = placedAt,
                    validUntil = validUntil,
                    frozenCoins = if (isBuy) {
                        item.optInt("frozenCoins", 0).coerceAtLeast(0)
                    } else {
                        0
                    },
                    lastFillAt = item.optLong("lastFillAt", 0L).coerceAtLeast(0L),
                    triggerPrice = item.optDouble("triggerPrice", 0.0)
                        .coerceAtLeast(0.0),
                    triggerAbove = item.optBoolean("triggerAbove", false),
                    triggeredAt = item.optLong("triggeredAt", 0L)
                        .coerceAtLeast(0L),
                    trailingPercent = item.optDouble("trailingPercent", 0.0)
                        .coerceIn(0.0, 50.0),
                    extremePrice = item.optDouble("extremePrice", 0.0)
                        .coerceAtLeast(0.0),
                    lastTrailAt = item.optLong("lastTrailAt", 0L)
                        .coerceAtLeast(0L),
                )
            }
        }
        val shorts = LinkedHashMap<String, ShortPosition>()
        val shortArray = json.optJSONArray("shorts")
        if (shortArray != null) {
            for (index in 0 until shortArray.length()) {
                val item = shortArray.optJSONObject(index) ?: continue
                val asset = StockAsset.fromId(item.optString("asset")) ?: continue
                val quantity = item.optInt("quantity", 0)
                val avgPrice = item.optDouble("avgPrice", 0.0)
                val marginCoins = item.optInt("marginCoins", 0)
                if (quantity <= 0 || avgPrice <= 0.0 || marginCoins <= 0) continue
                shorts[asset.id] = ShortPosition(
                    assetId = asset.id,
                    quantity = quantity,
                    avgPrice = avgPrice,
                    marginCoins = marginCoins,
                    openedAt = item.optLong("openedAt", 0L),
                    dividendDay = item.optLong("dividendDay", 0L).coerceAtLeast(0L),
                    feeCoins = item.optInt("feeCoins", 0).coerceAtLeast(0),
                    feeDay = item.optLong("feeDay", 0L).coerceAtLeast(0L),
                    settleDay = item.optLong("settleDay", 0L).coerceAtLeast(0L),
                    settlePrice = item.optDouble("settlePrice", 0.0).coerceAtLeast(0.0),
                    contractExpiry = item.optLong("contractExpiry", 0L)
                        .coerceAtLeast(0L),
                )
            }
        }
        val watchlist = ArrayList<String>()
        val watchArray = json.optJSONArray("watchlist")
        if (watchArray != null) {
            for (index in 0 until watchArray.length()) {
                if (watchlist.size >= MAX_WATCHLIST) break
                val id = watchArray.optString(index)
                if (StockAsset.fromId(id) == null || id in watchlist) continue
                watchlist += id
            }
        }
        val equity = ArrayList<EquityPoint>()
        val equityArray = json.optJSONArray("equity")
        if (equityArray != null) {
            for (index in 0 until equityArray.length()) {
                if (equity.size >= MAX_EQUITY_POINTS) break
                val item = equityArray.optJSONObject(index) ?: continue
                val day = item.optLong("day", 0L)
                val total = item.optInt("total", 0)
                if (day <= 0L) continue
                equity += EquityPoint(day, total.coerceAtLeast(0))
            }
        }
        val cbEvents = LinkedHashMap<String, CbEvent>()
        val cbEventArray = json.optJSONArray("cbEvents")
        if (cbEventArray != null) {
            for (index in 0 until cbEventArray.length()) {
                val item = cbEventArray.optJSONObject(index) ?: continue
                val asset = StockAsset.fromId(item.optString("asset")) ?: continue
                if (!asset.isConvertible) continue
                val kind = runCatching {
                    CbEventKind.valueOf(item.optString("kind"))
                }.getOrNull() ?: continue
                val announcedDay = item.optLong("announced", 0L)
                val deadlineDay = item.optLong("deadline", 0L)
                val price = item.optDouble("price", 0.0)
                if (announcedDay <= 0L || deadlineDay <= announcedDay || price <= 0.0) {
                    continue
                }
                cbEvents[asset.id] = CbEvent(
                    assetId = asset.id,
                    kind = kind,
                    announcedDay = announcedDay,
                    deadlineDay = deadlineDay,
                    price = price,
                )
            }
        }
        val cbCooldown = LinkedHashMap<String, Long>()
        val cbCooldownObject = json.optJSONObject("cbCooldown")
        if (cbCooldownObject != null) {
            cbCooldownObject.keys().forEach { id ->
                if (StockAsset.fromId(id)?.isConvertible != true) return@forEach
                val day = cbCooldownObject.optLong(id, 0L)
                if (day > 0L) cbCooldown[id] = day
            }
        }
        val activeBet = json.optJSONObject("activeBet")?.let { item ->
            val stake = item.optInt("stake", 0)
            val closeTime = item.optLong("close", 0L)
            val dayIndex = item.optLong("day", 0L)
            if (stake <= 0 || closeTime <= 0L || dayIndex <= 0L) {
                null
            } else {
                IndexBet(
                    dayIndex = dayIndex,
                    closeTime = closeTime,
                    directionUp = item.optBoolean("up", true),
                    stake = stake,
                )
            }
        }
        val lastBetResult = json.optJSONObject("lastBetResult")?.let { item ->
            val stake = item.optInt("stake", 0)
            val dayIndex = item.optLong("day", 0L)
            if (stake <= 0 || dayIndex <= 0L) {
                null
            } else {
                IndexBetResult(
                    dayIndex = dayIndex,
                    directionUp = item.optBoolean("up", true),
                    stake = stake,
                    changePercent = item.optDouble("change", 0.0),
                    won = item.optBoolean("won", false),
                    flat = item.optBoolean("flat", false),
                    payout = item.optInt("payout", 0).coerceAtLeast(0),
                )
            }
        }
        val betHistory = ArrayList<IndexBetResult>()
        val betHistoryArray = json.optJSONArray("betHistory")
        if (betHistoryArray != null) {
            for (index in 0 until betHistoryArray.length()) {
                if (betHistory.size >= MAX_BET_HISTORY) break
                val item = betHistoryArray.optJSONObject(index) ?: continue
                val stake = item.optInt("stake", 0)
                val dayIndex = item.optLong("day", 0L)
                if (stake <= 0 || dayIndex <= 0L) continue
                betHistory += IndexBetResult(
                    dayIndex = dayIndex,
                    directionUp = item.optBoolean("up", true),
                    stake = stake,
                    changePercent = item.optDouble("change", 0.0)
                        .coerceIn(-100.0, 100.0),
                    won = item.optBoolean("won", false),
                    flat = item.optBoolean("flat", false),
                    payout = item.optInt("payout", 0).coerceAtLeast(0),
                )
            }
        }
        val alerts = ArrayList<PriceAlert>()
        val alertArray = json.optJSONArray("alerts")
        if (alertArray != null) {
            for (index in 0 until alertArray.length()) {
                if (alerts.size >= MAX_PRICE_ALERTS) break
                val item = alertArray.optJSONObject(index) ?: continue
                val asset = StockAsset.fromId(item.optString("asset")) ?: continue
                val target = item.optDouble("target", 0.0)
                val placedAt = item.optLong("placedAt", 0L)
                if (target <= 0.0 || placedAt <= 0L) continue
                alerts += PriceAlert(
                    id = item.optLong("id", placedAt),
                    assetId = asset.id,
                    targetPrice = target,
                    above = item.optBoolean("above", true),
                    placedAt = placedAt,
                )
            }
        }
        val ipo = json.optJSONObject("ipo")?.let { item ->
            val issuePrice = item.optDouble("issuePrice", 0.0)
            val lotSize = item.optInt("lotSize", 100)
            val lots = item.optInt("lots", 0)
            val cost = item.optInt("cost", 0)
            val dayIndex = item.optLong("day", 0L)
            val listingDay = item.optLong("listingDay", 0L)
            val listingTime = item.optLong("listingTime", 0L)
            if (issuePrice <= 0.0 || lotSize <= 0 || lots <= 0 || cost <= 0) {
                null
            } else if (dayIndex <= 0L || listingDay <= dayIndex || listingTime <= 0L) {
                null
            } else {
                IpoSubscription(
                    code = item.optString("code").take(12),
                    name = item.optString("name").take(24),
                    issuePrice = issuePrice,
                    lotSize = lotSize.coerceIn(1, 10_000),
                    lots = lots.coerceIn(1, MAX_IPO_LOTS),
                    cost = cost.coerceAtLeast(0),
                    dayIndex = dayIndex,
                    listingDay = listingDay,
                    listingTime = listingTime,
                )
            }
        }
        val ipoHistory = ArrayList<IpoResult>()
        val ipoHistoryArray = json.optJSONArray("ipoHistory")
        if (ipoHistoryArray != null) {
            for (index in 0 until ipoHistoryArray.length()) {
                if (ipoHistory.size >= MAX_IPO_HISTORY) break
                val item = ipoHistoryArray.optJSONObject(index) ?: continue
                val issuePrice = item.optDouble("issuePrice", 0.0)
                val lots = item.optInt("lots", 0)
                val cost = item.optInt("cost", 0)
                val listingDay = item.optLong("listingDay", 0L)
                if (issuePrice <= 0.0 || lots <= 0 || cost <= 0 || listingDay <= 0L) {
                    continue
                }
                ipoHistory += IpoResult(
                    code = item.optString("code").take(12),
                    name = item.optString("name").take(24),
                    issuePrice = issuePrice,
                    lotSize = item.optInt("lotSize", 100).coerceIn(1, 10_000),
                    lots = lots.coerceIn(1, MAX_IPO_LOTS),
                    allocated = item.optInt("allocated", 0).coerceIn(0, lots),
                    cost = cost,
                    salePrice = item.optDouble("salePrice", 0.0).coerceAtLeast(0.0),
                    proceeds = item.optInt("proceeds", 0).coerceAtLeast(0),
                    dayIndex = item.optLong("day", 0L).coerceAtLeast(0L),
                    listingDay = listingDay,
                    listingTime = item.optLong("listingTime", 0L).coerceAtLeast(0L),
                )
            }
        }
        val marginDebt = json.optInt("marginDebt", 0).coerceAtLeast(0)
        StockState(
            holdings = holdings,
            trades = json.optInt("trades", 0).coerceAtLeast(0),
            realizedCoins = json.optInt("realizedCoins", 0),
            history = history,
            orders = orders,
            marginDebt = marginDebt,
            marginDay = if (marginDebt > 0) {
                json.optLong("marginDay", 0L).coerceAtLeast(0L)
            } else {
                0L
            },
            shorts = shorts,
            repoAccruedDay = json.optLong("repoAccruedDay", 0L).coerceAtLeast(0L),
            repoCarry = json.optDouble("repoCarry", 0.0).coerceIn(0.0, 1.0),
            riskWarnDay = json.optLong("riskWarnDay", 0L).coerceAtLeast(0L),
            watchlist = watchlist,
            equity = equity.sortedBy { it.day }.takeLast(MAX_EQUITY_POINTS),
            winTrades = json.optInt("winTrades", 0).coerceAtLeast(0),
            lossTrades = json.optInt("lossTrades", 0).coerceAtLeast(0),
            cbEvents = cbEvents,
            cbCheckDay = json.optLong("cbCheckDay", 0L).coerceAtLeast(0L),
            cbCooldown = cbCooldown,
            activeBet = activeBet,
            lastBetResult = lastBetResult,
            betWins = json.optInt("betWins", 0).coerceAtLeast(0),
            betLosses = json.optInt("betLosses", 0).coerceAtLeast(0),
            betHistory = betHistory,
            alerts = alerts,
            ipo = ipo,
            ipoHistory = ipoHistory,
        )
    }.getOrDefault(StockState())
}