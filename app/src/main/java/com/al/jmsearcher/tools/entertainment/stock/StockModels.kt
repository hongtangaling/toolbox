package com.al.jmsearcher.tools.entertainment.stock

import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 模拟股市里可以交易的品种类别。
 *
 * 只用于界面分组与筛选，不涉及任何真实交易所接口。
 */
internal enum class AssetCategory(val label: String) {
    STOCK("股票"),
    FUND("基金"),
    BOND("转债"),
    FUTURES("期货"),
    METAL("贵金属"),
    REIT("REITs"),
}

/**
 * 模拟盘品种。
 *
 * 名称、代码与价格全部是虚构的，价格由 [priceAt] 按时间确定性生成，
 * 不接入真实行情，也不会产生任何真实交易。
 *
 * [leverage] 为 1 时按全额买入；期货用保证金交易，例如 3 倍杠杆只占用
 * 三分之一资金，但盈亏按三倍计算，亏损可能亏光保证金。
 */
internal enum class StockAsset(
    val id: String,
    val displayName: String,
    val ticker: String,
    val market: String,
    val category: AssetCategory,
    val basePrice: Double,
    val volatility: Double,
    val riskLabel: String,
    val unit: String,
    val note: String,
    val leverage: Int = 1,
) {
    ETF_300(
        id = "etf300",
        displayName = "沪深300ETF",
        ticker = "SIM300",
        market = "场内ETF",
        category = AssetCategory.FUND,
        basePrice = 4.12,
        volatility = 0.012,
        riskLabel = "中低",
        unit = "份",
        note = "一篮子大盘蓝筹，波动相对平稳",
    ),
    QDII_TECH(
        id = "qdii_tech",
        displayName = "全球科技QDII",
        ticker = "SIMQD1",
        market = "场外QDII",
        category = AssetCategory.FUND,
        basePrice = 1.86,
        volatility = 0.028,
        riskLabel = "中高",
        unit = "份",
        note = "通过基金间接配置海外科技股",
    ),
    A_QINGSHAN(
        id = "a_qingshan",
        displayName = "青山科技",
        ticker = "SIM001",
        market = "A股·深市",
        category = AssetCategory.STOCK,
        basePrice = 18.60,
        volatility = 0.030,
        riskLabel = "中",
        unit = "股",
        note = "虚构的消费电子公司，1 股起买",
    ),
    A_CHANGFENG(
        id = "a_changfeng",
        displayName = "长风制造",
        ticker = "SIM002",
        market = "A股·沪市",
        category = AssetCategory.STOCK,
        basePrice = 9.30,
        volatility = 0.034,
        riskLabel = "中",
        unit = "股",
        note = "虚构的高端制造企业，周期波动明显",
    ),
    STAR_CHIP(
        id = "star_chip",
        displayName = "星海芯片",
        ticker = "SIM688",
        market = "科创板",
        category = AssetCategory.STOCK,
        basePrice = 42.10,
        volatility = 0.055,
        riskLabel = "高",
        unit = "股",
        note = "虚构的半导体题材，涨跌都更剧烈",
    ),
    HK_HARBOR(
        id = "hk_harbor",
        displayName = "维港控股",
        ticker = "SIMHK1",
        market = "港股",
        category = AssetCategory.STOCK,
        basePrice = 26.80,
        volatility = 0.040,
        riskLabel = "中高",
        unit = "股",
        note = "虚构的港股公司，流动性风险更高",
    ),
    US_LIGHTHOUSE(
        id = "us_lighthouse",
        displayName = "灯塔软件",
        ticker = "SIMUS1",
        market = "美股",
        category = AssetCategory.STOCK,
        basePrice = 58.50,
        volatility = 0.045,
        riskLabel = "中高",
        unit = "股",
        note = "虚构的美股公司，模拟盘统一用金币计价",
    ),
    CB_SPRING(
        id = "cb_spring",
        displayName = "春风转债",
        ticker = "SIMCB1",
        market = "可转债",
        category = AssetCategory.BOND,
        basePrice = 118.20,
        volatility = 0.035,
        riskLabel = "高",
        unit = "张",
        note = "兼具债性与股性，波动比普通债券大",
    ),
    FU_OIL(
        id = "fu_oil",
        displayName = "原油期货",
        ticker = "SIMFU1",
        market = "商品期货",
        category = AssetCategory.FUTURES,
        basePrice = 68.90,
        volatility = 0.070,
        riskLabel = "极高",
        unit = "手",
        note = "3 倍杠杆，亏损可能亏光保证金",
        leverage = 3,
    ),
    AU_GOLD(
        id = "au_gold",
        displayName = "黄金ETF",
        ticker = "SIMAU1",
        market = "场内ETF",
        category = AssetCategory.METAL,
        basePrice = 5.45,
        volatility = 0.015,
        riskLabel = "中低",
        unit = "份",
        note = "跟踪金价，通常作为避险配置",
    ),
    REIT_PARK(
        id = "reit_park",
        displayName = "产业园REIT",
        ticker = "SIMRE1",
        market = "公募REITs",
        category = AssetCategory.REIT,
        basePrice = 3.20,
        volatility = 0.018,
        riskLabel = "中低",
        unit = "份",
        note = "偏收租型资产，价格相对平稳",
    ),
    ;

    /** 保证金比例：1 倍杠杆是全额，3 倍杠杆只占用三分之一的资金。 */
    val marginRatio: Double get() = 1.0 / leverage

    /**
     * 按时间计算模拟价格。
     *
     * 用三层不同周期的平滑噪声叠加成一条缓慢的随机曲线：
     * 同一个时间戳永远得到同一个价格，因此退出应用再回来行情是连续的，
     * 也不需要任何后台服务或网络请求。
     */
    fun priceAt(now: Long): Double {
        val minutes = now.coerceAtLeast(0L) / 60_000.0
        val seed = id.hashCode()
        val fast = smoothNoise(seed, minutes / 5.0)
        val mid = smoothNoise(seed + 977, minutes / 45.0)
        val slow = smoothNoise(seed + 1_933, minutes / 420.0)
        val drift = sin(minutes / 2_880.0 + (seed % 17)) * 0.12
        val wave = fast * 0.35 + mid * 0.5 + slow * 0.9 + drift
        return (basePrice * (1.0 + wave * volatility))
            .coerceAtLeast(basePrice * 0.15)
    }

    /** 最近 24 小时的涨跌幅（百分比）。 */
    fun changePercent(now: Long): Double {
        val past = priceAt(now - DAY_MILLIS)
        if (past <= 0.0) return 0.0
        return (priceAt(now) - past) / past * 100.0
    }

    /** 买入 [quantity] 个单位需要的金币，含手续费。 */
    fun buyCost(quantity: Int, price: Double): Int {
        if (quantity <= 0 || price <= 0.0) return 0
        val margin = (price * marginRatio * quantity).roundToInt()
        return margin + tradeFee(margin)
    }

    /** 卖出 [holding] 中 [quantity] 个单位能拿到的金币，已扣手续费。 */
    fun sellProceeds(holding: StockHolding, quantity: Int, price: Double): Int {
        val count = quantity.coerceIn(0, holding.quantity)
        if (count == 0) return 0
        val margin = holding.avgPrice * marginRatio * count
        val pnl = (price - holding.avgPrice) * count * leverage
        val gross = (margin + pnl).roundToInt().coerceAtLeast(0)
        return (gross - tradeFee(gross)).coerceAtLeast(0)
    }

    /** 用 [coins] 最多能买多少个单位。 */
    fun maxBuyQuantity(coins: Int, price: Double): Int {
        if (coins <= 0 || price <= 0.0) return 0
        var quantity = floor(coins / (price * marginRatio)).toInt().coerceAtLeast(0)
        while (quantity > 0 && buyCost(quantity, price) > coins) quantity--
        return quantity
    }

    companion object {
        fun fromId(id: String?): StockAsset? = entries.firstOrNull { it.id == id }
    }
}

/** 一笔持仓：数量与平均成交价（按标的价格计算，与杠杆无关）。 */
internal data class StockHolding(
    val assetId: String,
    val quantity: Int,
    val avgPrice: Double,
) {
    /** 按当前价计算的持仓市值；期货亏损超过保证金时归零。 */
    fun marketValue(asset: StockAsset, price: Double): Int {
        val margin = avgPrice * quantity / asset.leverage
        val pnl = (price - avgPrice) * quantity * asset.leverage
        return (margin + pnl).roundToInt().coerceAtLeast(0)
    }

    /** 浮动盈亏，最多亏掉投入的保证金。 */
    fun unrealizedPnl(asset: StockAsset, price: Double): Int {
        val pnl = ((price - avgPrice) * quantity * asset.leverage).roundToInt()
        val margin = (avgPrice * quantity / asset.leverage).roundToInt()
        return pnl.coerceAtLeast(-margin)
    }

    /** 占用过的本金（期货为保证金）。 */
    fun costBasis(asset: StockAsset): Int =
        (avgPrice * quantity / asset.leverage).roundToInt()
}

/** 一次买卖的结果；[executed] 为 false 时 [state] 与 [coinDelta] 都不变。 */
internal data class TradeResult(
    val state: StockState,
    val coinDelta: Int = 0,
    val quantity: Int = 0,
) {
    val executed: Boolean get() = quantity > 0
}

/**
 * 模拟账户的全部持久化状态。
 *
 * 现金不在这里：可用资金直接就是农场金币，买卖时由界面同步修改农场存档，
 * 这样“钱来自农场”是字面意义上的同一笔钱。
 */
internal data class StockState(
    val holdings: Map<String, StockHolding> = emptyMap(),
    val trades: Int = 0,
    /** 已卖出部分的累计盈亏（已扣手续费）。 */
    val realizedCoins: Int = 0,
) {
    fun holding(asset: StockAsset): StockHolding? = holdings[asset.id]

    fun quantity(asset: StockAsset): Int = holding(asset)?.quantity ?: 0

    fun marketValue(now: Long): Int =
        holdings.values.sumOf { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@sumOf 0
            holding.marketValue(asset, asset.priceAt(now))
        }

    fun costBasis(): Int =
        holdings.values.sumOf { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@sumOf 0
            holding.costBasis(asset)
        }

    fun unrealizedPnl(now: Long): Int = marketValue(now) - costBasis()

    /**
     * 买入 [quantity] 个单位。
     *
     * 买卖只修改持仓，不碰农场金币；调用方根据 [TradeResult.coinDelta]
     * 扣减或增加农场存档里的金币。
     */
    fun buy(
        asset: StockAsset,
        quantity: Int,
        price: Double,
        availableCoins: Int,
    ): TradeResult {
        val count = quantity.coerceAtLeast(0)
        if (count == 0) return TradeResult(this)
        val cost = asset.buyCost(count, price)
        if (cost <= 0 || availableCoins < cost) return TradeResult(this)

        val old = holdings[asset.id]
        val oldQuantity = old?.quantity ?: 0
        val newQuantity = oldQuantity + count
        val avgPrice = if (old == null) {
            price
        } else {
            (old.avgPrice * oldQuantity + price * count) / newQuantity
        }
        val updated = holdings + (
            asset.id to StockHolding(
                assetId = asset.id,
                quantity = newQuantity,
                avgPrice = avgPrice,
            )
            )
        return TradeResult(
            state = copy(holdings = updated, trades = trades + 1),
            coinDelta = -cost,
            quantity = count,
        )
    }

    /** 卖出 [quantity] 个单位；数量超过持仓时按全部持仓处理。 */
    fun sell(asset: StockAsset, quantity: Int, price: Double): TradeResult {
        val holding = holdings[asset.id] ?: return TradeResult(this)
        val count = quantity.coerceIn(0, holding.quantity)
        if (count == 0) return TradeResult(this)

        val proceeds = asset.sellProceeds(holding, count, price)
        val remaining = holding.quantity - count
        val updatedHoldings = if (remaining == 0) {
            holdings - asset.id
        } else {
            holdings + (asset.id to holding.copy(quantity = remaining))
        }
        val marginReleased = (holding.avgPrice * asset.marginRatio * count).roundToInt()
        return TradeResult(
            state = copy(
                holdings = updatedHoldings,
                trades = trades + 1,
                realizedCoins = realizedCoins + proceeds - marginReleased,
            ),
            coinDelta = proceeds,
            quantity = count,
        )
    }
}

/** 一天的毫秒数，用于 24 小时涨跌幅。 */
internal const val DAY_MILLIS = 86_400_000L

/** 手续费比例：0.1%，按金币四舍五入，金额太小时可以为零。 */
internal const val TRADE_FEE_RATE = 0.001

/** 手续费；金额越大越接近千分之一。 */
internal fun tradeFee(amount: Int): Int {
    if (amount <= 0) return 0
    return (amount * TRADE_FEE_RATE).roundToInt()
}

/** 两位小数，统一用点号，避免不同地区格式把逗号当小数点。 */
internal fun formatPrice(price: Double): String =
    String.format(Locale.US, "%.2f", price)

/** 带正负号的百分比，例如 +1.23% / -0.80%。 */
internal fun formatPercent(percent: Double): String =
    String.format(Locale.US, "%+.2f%%", percent)

/** 带正负号的金币数，例如 +18 / -7。 */
internal fun formatSignedCoins(coins: Int): String =
    if (coins > 0) "+$coins" else coins.toString()

/** 0..1 的伪随机噪声，输入相同则输出相同。 */
private fun noise(seed: Int, slot: Long): Double {
    val value = sin(seed * 12.9898 + slot * 78.233) * 43_758.5453
    return (value - floor(value)) * 2.0 - 1.0
}

/** 在相邻两个噪声点之间做平滑插值，得到连续变化的曲线。 */
private fun smoothNoise(seed: Int, position: Double): Double {
    val slot = floor(position).toLong()
    val fraction = position - slot
    val smooth = fraction * fraction * (3.0 - 2.0 * fraction)
    val start = noise(seed, slot)
    val end = noise(seed, slot + 1)
    return start + (end - start) * smooth
}