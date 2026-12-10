package com.al.jmsearcher.tools.entertainment.farm

import androidx.annotation.DrawableRes
import com.al.jmsearcher.R
import kotlin.random.Random

/**
 * 作物种类。
 *
 * 生长时间按真实时间计算，离开页面或退出应用后仍会继续生长。
 * 时长按挂机节奏设计：短作物 1 小时，长作物 45 小时，
 * 适合一天打开一两次收一轮，而不是一直盯着屏幕。
 * 售价约为种子成本的 3.6~4.9 倍，收一轮就能明显看到金币增长。
 *
 * [frames] 是从种子到成熟的 6 帧像素图，来自 CC0 素材 Crop Spritesheet。
 */
internal enum class CropType(
    val id: String,
    val displayName: String,
    val seedCost: Int,
    val sellPrice: Int,
    val growMillis: Long,
    @DrawableRes val frames: List<Int>,
) {
    TURNIP(
        id = "turnip",
        displayName = "萝卜",
        seedCost = 10,
        sellPrice = 36,
        growMillis = 3_600_000L,
        frames = listOf(
            R.drawable.farm_turnip_0,
            R.drawable.farm_turnip_1,
            R.drawable.farm_turnip_2,
            R.drawable.farm_turnip_3,
            R.drawable.farm_turnip_4,
            R.drawable.farm_turnip_5,
        ),
    ),
    WHEAT(
        id = "wheat",
        displayName = "小麦",
        seedCost = 25,
        sellPrice = 90,
        growMillis = 10_800_000L,
        frames = listOf(
            R.drawable.farm_wheat_0,
            R.drawable.farm_wheat_1,
            R.drawable.farm_wheat_2,
            R.drawable.farm_wheat_3,
            R.drawable.farm_wheat_4,
            R.drawable.farm_wheat_5,
        ),
    ),
    TOMATO(
        id = "tomato",
        displayName = "番茄",
        seedCost = 60,
        sellPrice = 225,
        growMillis = 21_600_000L,
        frames = listOf(
            R.drawable.farm_tomato_0,
            R.drawable.farm_tomato_1,
            R.drawable.farm_tomato_2,
            R.drawable.farm_tomato_3,
            R.drawable.farm_tomato_4,
            R.drawable.farm_tomato_5,
        ),
    ),
    CORN(
        id = "corn",
        displayName = "玉米",
        seedCost = 120,
        sellPrice = 480,
        growMillis = 36_000_000L,
        frames = listOf(
            R.drawable.farm_corn_0,
            R.drawable.farm_corn_1,
            R.drawable.farm_corn_2,
            R.drawable.farm_corn_3,
            R.drawable.farm_corn_4,
            R.drawable.farm_corn_5,
        ),
    ),
    STRAWBERRY(
        id = "strawberry",
        displayName = "草莓",
        seedCost = 200,
        sellPrice = 840,
        growMillis = 54_000_000L,
        frames = listOf(
            R.drawable.farm_strawberry_0,
            R.drawable.farm_strawberry_1,
            R.drawable.farm_strawberry_2,
            R.drawable.farm_strawberry_3,
            R.drawable.farm_strawberry_4,
            R.drawable.farm_strawberry_5,
        ),
    ),
    GRAPES(
        id = "grapes",
        displayName = "葡萄",
        seedCost = 320,
        sellPrice = 1_380,
        growMillis = 72_000_000L,
        frames = listOf(
            R.drawable.farm_grapes_0,
            R.drawable.farm_grapes_1,
            R.drawable.farm_grapes_2,
            R.drawable.farm_grapes_3,
            R.drawable.farm_grapes_4,
            R.drawable.farm_grapes_5,
        ),
    ),
    PINEAPPLE(
        id = "pineapple",
        displayName = "菠萝",
        seedCost = 500,
        sellPrice = 2_250,
        growMillis = 108_000_000L,
        frames = listOf(
            R.drawable.farm_pineapple_0,
            R.drawable.farm_pineapple_1,
            R.drawable.farm_pineapple_2,
            R.drawable.farm_pineapple_3,
            R.drawable.farm_pineapple_4,
            R.drawable.farm_pineapple_5,
        ),
    ),
    SUNFLOWER(
        id = "sunflower",
        displayName = "向日葵",
        seedCost = 800,
        sellPrice = 3_900,
        growMillis = 162_000_000L,
        frames = listOf(
            R.drawable.farm_sunflower_0,
            R.drawable.farm_sunflower_1,
            R.drawable.farm_sunflower_2,
            R.drawable.farm_sunflower_3,
            R.drawable.farm_sunflower_4,
            R.drawable.farm_sunflower_5,
        ),
    ),
    ;

    /** 成熟时的立绘，也用作种子选择条上的图标。 */
    val matureFrame: Int get() = frames.last()

    /** 收一块地净赚多少金币（售价减种子成本）。 */
    val netProfit: Int get() = sellPrice - seedCost

    /** 平均每小时净赚多少金币，用来比较不同作物的挂机效率。 */
    val profitPerHour: Float
        get() = netProfit / (growMillis.toFloat() / 3_600_000f)

    companion object {
        fun fromId(id: String?): CropType? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 随机农场事件。
 *
 * 事件不是后台定时器：只在页面里按存档的 [FarmState.lastEventAt] 判断冷却是否结束，
 * 玩家点开时才结算，关掉应用期间不会有任何进程在跑。
 */
internal enum class FarmEventType(
    val id: String,
    val title: String,
    val description: String,
) {
    RAIN(
        id = "rain",
        title = "及时雨",
        description = "所有生长中的作物，等待时间缩短 25%",
    ),
    HARVEST_BOON(
        id = "harvest_boon",
        title = "丰收祭",
        description = "接下来 2 小时内收获，金币 +50%",
    ),
    MERCHANT(
        id = "merchant",
        title = "旅行商人",
        description = "路过农场，按农场规模留下一笔金币",
    ),
}

/** 一次事件抽取的结果：事件本身，以及已经应用效果后的农场状态。 */
internal data class FarmEventResult(
    val type: FarmEventType,
    val state: FarmState,
)

/** 一块地：空地时 [crop] 为 null；[watered] 表示这块作物已经浇过水。 */
internal data class FarmPlot(
    val crop: CropType? = null,
    val plantedAt: Long = 0L,
    val watered: Boolean = false,
) {
    val isEmpty: Boolean get() = crop == null
}

/**
 * 整个农场的存档状态。
 *
 * [gridSize] 是当前农场边长：初始 3×3，可以花金币持续开垦到
 * [MAX_GRID_SIZE]×[MAX_GRID_SIZE]。旧存档里的 3×3、4×4、5×5 会原样读取，
 * 开垦费用也从原来的 150 / 600 金币顺延，不影响已有进度。
 * 所有时间都以调用方传入的 [now]（毫秒时间戳）为准，方便单元测试，
 * 也不依赖设备时钟之外的任何服务。
 */
internal data class FarmState(
    val coins: Int = STARTING_COINS,
    val harvests: Int = 0,
    val gridSize: Int = MIN_GRID_SIZE,
    val plots: List<FarmPlot> = List(gridSize * gridSize) { FarmPlot() },
    /** 上一次触发随机事件的时间；0 表示还没有触发过，可以立刻抽一次。 */
    val lastEventAt: Long = 0L,
    /** 丰收祭增益的结束时间；0 或早于当前时间表示没有增益。 */
    val harvestBonusExpiresAt: Long = 0L,
    /** 收获后是否立刻花种子钱补种同一种作物；默认关闭，旧存档按关闭读取。 */
    val autoReplant: Boolean = false,
) {

    val isFullyExpanded: Boolean get() = gridSize >= MAX_GRID_SIZE

    /** 从当前尺寸扩一级需要的金币；已满级时为 0。 */
    val expansionCost: Int get() = expansionCostFor(gridSize)

    fun plot(index: Int): FarmPlot = plots[index]

    fun canPlant(index: Int, crop: CropType): Boolean =
        index in plots.indices && plots[index].isEmpty && coins >= crop.seedCost

    /** 播种：扣掉种子钱并记录种植时间；条件不满足时原样返回。 */
    fun plant(index: Int, crop: CropType, now: Long): FarmState {
        if (!canPlant(index, crop)) return this
        val updated = plots.toMutableList()
        updated[index] = FarmPlot(crop = crop, plantedAt = now)
        return copy(coins = coins - crop.seedCost, plots = updated)
    }

    /** 浇水：一次性为这块作物补上 20% 的生长进度；成熟或已浇过水时无效。 */
    fun water(index: Int, now: Long): FarmState {
        if (index !in plots.indices) return this
        val plot = plots[index]
        if (plot.crop == null || plot.watered || plot.isMature(now)) return this
        val updated = plots.toMutableList()
        updated[index] = plot.copy(watered = true)
        return copy(plots = updated)
    }

    /**
     * 收获：只对成熟作物生效，卖出后金币入账。
     *
     * 开启 [autoReplant] 时，会从这笔收入里扣掉同种作物的种子钱，原地重新种下，
     * 实现「收获并补种」；金币仍不够时地块留空，不会出现负资产。
     */
    fun harvest(index: Int, now: Long): FarmState {
        if (index !in plots.indices) return this
        val plot = plots[index]
        val crop = plot.crop ?: return this
        if (!plot.isMature(now)) return this
        var earned = harvestPrice(crop, now)
        var nextPlot = FarmPlot()
        if (autoReplant && coins + earned >= crop.seedCost) {
            earned -= crop.seedCost
            nextPlot = FarmPlot(crop = crop, plantedAt = now)
        }
        val updated = plots.toMutableList()
        updated[index] = nextPlot
        return copy(
            coins = coins + earned,
            harvests = harvests + 1,
            plots = updated,
        )
    }

    /**
     * 一键播种：按地块顺序，把所有还空着、且金币够付的地块都种上 [crop]。
     *
     * 已有的作物不会被覆盖；金币不够时只种得下的那部分，剩下的保持空地。
     */
    fun plantAll(crop: CropType, now: Long): FarmState {
        var budget = coins
        var changed = false
        val updated = plots.toMutableList()
        updated.indices.forEach { index ->
            if (updated[index].isEmpty && budget >= crop.seedCost) {
                updated[index] = FarmPlot(crop = crop, plantedAt = now)
                budget -= crop.seedCost
                changed = true
            }
        }
        return if (changed) copy(coins = budget, plots = updated) else this
    }

    fun waterAll(now: Long): FarmState {
        var result = this
        plots.indices.forEach { index -> result = result.water(index, now) }
        return result
    }

    fun harvestAll(now: Long): FarmState {
        var result = this
        plots.indices.forEach { index -> result = result.harvest(index, now) }
        return result
    }

    /**
     * 开垦新土地：金币足够时把边长加一，并把已有作物平移到新网格的左上角。
     *
     * 旧地块的行列保持不变，因此扩展后新增的土地出现在农场的前方两侧，
     * 已种下的作物仍然属于原来的行列，不会丢失。扩展不重置存档，3×3 到
     * [MAX_GRID_SIZE]×[MAX_GRID_SIZE] 只是同一个列表按行优先增长。
     */
    fun expand(): FarmState {
        if (isFullyExpanded || coins < expansionCost) return this
        val newSize = gridSize + 1
        val expanded = MutableList(newSize * newSize) { FarmPlot() }
        for (row in 0 until gridSize) {
            for (column in 0 until gridSize) {
                expanded[row * newSize + column] = plots[row * gridSize + column]
            }
        }
        return copy(
            gridSize = newSize,
            coins = coins - expansionCost,
            plots = expanded,
        )
    }

    /**
     * 破产保护：金币不够买最便宜的种子、而且整片农场都空着时，补到刚好能买一颗。
     *
     * 开垦会把金币花到刚好不够买种子的程度（比如 150 金币开垦后剩 0），
     * 这时候如果没有作物可以等它成熟，农场就再也种不出东西了。
     * 补一笔起步金币让挂机循环能继续，不会卡死。
     */
    fun starterGrantIfNeeded(): FarmState =
        if (plots.isNotEmpty() && coins < MIN_SEED_COST && plots.all { it.isEmpty }) {
            copy(coins = MIN_SEED_COST)
        } else {
            this
        }

    /** 下一次事件可以触发的时间；首次进入时为 0，表示马上就能抽。 */
    val nextEventAt: Long
        get() = if (lastEventAt <= 0L) 0L else lastEventAt + EVENT_INTERVAL_MILLIS

    /** 冷却结束、可以抽一次随机事件。 */
    fun canTriggerEvent(now: Long): Boolean =
        lastEventAt <= 0L || now >= lastEventAt + EVENT_INTERVAL_MILLIS

    /** 丰收祭是否仍在生效。 */
    fun harvestBonusActive(now: Long): Boolean = now < harvestBonusExpiresAt

    /**
     * 旅行商人这次留下的金币。
     *
     * 约为下一级开垦费用的 40%，最低 60 金币：农场越大，商人跑一趟给得越多，
     * 后期不会只剩下一个零头。已开垦到上限时按最后一级的费用计算。
     */
    val merchantBonus: Int get() = merchantBonusFor(gridSize)

    /** 这块作物现在收获能卖多少钱，丰收祭期间多加五成。 */
    fun harvestPrice(crop: CropType, now: Long): Int =
        if (harvestBonusActive(now)) {
            (crop.sellPrice * (1f + HARVEST_BONUS_RATIO)).toInt()
        } else {
            crop.sellPrice
        }

    /**
     * 抽一次随机事件并立即结算。
     *
     * 冷却未结束时返回 null；刚开垦、地里什么都没有时不会抽到及时雨，
     * 保证每个事件都能看到效果。
     */
    fun rollEvent(now: Long, random: Random = Random.Default): FarmEventResult? {
        if (!canTriggerEvent(now)) return null
        val type = pickEventType(now, random)
        return FarmEventResult(type = type, state = applyEvent(type, now))
    }

    /** 直接应用指定事件，方便测试和以后加「自选事件」之类的入口。 */
    fun applyEvent(type: FarmEventType, now: Long): FarmState {
        val applied = when (type) {
            FarmEventType.RAIN -> shortenGrowingCrops(now)
            FarmEventType.HARVEST_BOON -> copy(
                harvestBonusExpiresAt =
                    maxOf(now, harvestBonusExpiresAt) + HARVEST_BONUS_MILLIS,
            )
            FarmEventType.MERCHANT -> copy(coins = coins + merchantBonus)
        }
        return applied.copy(lastEventAt = now)
    }

    /** 没有正在生长的作物时跳过及时雨，否则它等于空放。 */
    private fun pickEventType(now: Long, random: Random): FarmEventType {
        val hasGrowing = plots.any { it.crop != null && !it.isMature(now) }
        val options = FarmEventType.entries.filter {
            it != FarmEventType.RAIN || hasGrowing
        }
        return options[random.nextInt(options.size)]
    }

    /** 及时雨：把每块未成熟作物的剩余等待时间缩短四分之一。 */
    private fun shortenGrowingCrops(now: Long): FarmState {
        var changed = false
        val updated = plots.map { plot ->
            if (plot.crop == null || plot.isMature(now)) {
                plot
            } else {
                val shorten = (plot.remainingMillis(now) * RAIN_SHORTEN_RATIO).toLong()
                if (shorten <= 0L) {
                    plot
                } else {
                    changed = true
                    plot.copy(plantedAt = plot.plantedAt - shorten)
                }
            }
        }
        return if (changed) copy(plots = updated) else this
    }

    fun reset(): FarmState = FarmState()

    companion object {
        const val MIN_GRID_SIZE = 3

        /**
         * 农场边长的安全上限。
         *
         * 正常游玩要连续开垦几十轮才能达到；保留上限是为了避免异常存档或
         * 无限增长把地块列表与绘制量撑爆。旧存档的 3×3、4×4、5×5 不受影响。
         */
        const val MAX_GRID_SIZE = 50

        /** 最便宜的种子价格，也是破产保护补发的最低金币数。 */
        val MIN_SEED_COST: Int = CropType.entries.minOf { it.seedCost }

        /** 初始农场的边长与地块数，保留这两个常量方便旧代码与测试引用。 */
        const val COLUMNS = MIN_GRID_SIZE
        const val PLOT_COUNT = MIN_GRID_SIZE * MIN_GRID_SIZE

        const val STARTING_COINS = 50
        const val WATER_BONUS_RATIO = 0.2f

        /** 两次随机事件之间的冷却：两小时，挂机回来基本总能遇到一次。 */
        const val EVENT_INTERVAL_MILLIS = 7_200_000L

        /** 丰收祭持续两小时。 */
        const val HARVEST_BONUS_MILLIS = 7_200_000L

        /** 丰收祭期间收获金币的上浮比例。 */
        const val HARVEST_BONUS_RATIO = 0.5f

        /** 及时雨缩短的剩余等待比例。 */
        const val RAIN_SHORTEN_RATIO = 0.25f

        /** 旅行商人的基础金币，也是 3×3 农场时的奖励。 */
        const val MERCHANT_BONUS = 60

        /**
         * 某个农场规模下旅行商人留下的金币。
         *
         * 取下一级开垦费用的 40%（最低 [MERCHANT_BONUS]）。3×3 时仍是 60，
         * 4×4 为 240、5×5 为 540，之后随开垦费用一起增长；已开垦到上限时
         * 按最后一级的费用计算，因此后期商人依然值得点。
         */
        fun merchantBonusFor(gridSize: Int): Int {
            val side = gridSize.coerceIn(MIN_GRID_SIZE, MAX_GRID_SIZE)
            val billedSide = if (side >= MAX_GRID_SIZE) MAX_GRID_SIZE - 1 else side
            val nextCost = expansionCostFor(billedSide)
            return maxOf(MERCHANT_BONUS, nextCost * 2 / 5)
        }

        /**
         * 从 [gridSize]×[gridSize] 再扩一级的费用。
         *
         * 3→4 仍为 150、4→5 仍为 600，和旧版本完全一致；之后按
         * `150 × (边长 − 2)²` 继续增长（5→6 为 1350、6→7 为 2400……），
         * 每轮新增的地越多、单价越高，但农场总收入也会随地块数增长，
         * 不会出现「开到某一轮就再也攒不够」的死局。
         */
        fun expansionCostFor(gridSize: Int): Int {
            if (gridSize >= MAX_GRID_SIZE) return 0
            val side = gridSize.coerceAtLeast(MIN_GRID_SIZE)
            return 150 * (side - 2) * (side - 2)
        }

        fun waterBonusMillis(crop: CropType): Long =
            (crop.growMillis * WATER_BONUS_RATIO).toLong()
    }
}

/** 生长进度（0–1），浇过水的作物会额外补上 20% 的时长。 */
internal fun FarmPlot.progress(now: Long): Float {
    val crop = crop ?: return 0f
    if (plantedAt <= 0L) return 0f
    val elapsed = (now - plantedAt).coerceAtLeast(0L) +
        if (watered) FarmState.waterBonusMillis(crop) else 0L
    return (elapsed.toFloat() / crop.growMillis).coerceIn(0f, 1f)
}

internal fun FarmPlot.isMature(now: Long): Boolean =
    crop != null && progress(now) >= 1f

/** 距离成熟还剩多少毫秒；已成熟返回 0。 */
internal fun FarmPlot.remainingMillis(now: Long): Long {
    val crop = crop ?: return 0L
    if (plantedAt <= 0L) return crop.growMillis
    val elapsed = (now - plantedAt).coerceAtLeast(0L) +
        if (watered) FarmState.waterBonusMillis(crop) else 0L
    return (crop.growMillis - elapsed).coerceAtLeast(0L)
}

/**
 * 返回应该显示的贴图帧：0 是刚播下的种子，5 是成熟立绘。
 *
 * 帧图来自 6 列像素精灵（种子→成熟），未成熟时最多显示到第 4 帧。
 */
internal fun FarmPlot.frameIndex(now: Long): Int {
    if (crop == null) return 0
    val value = progress(now)
    return when {
        value >= 1f -> 5
        value >= 0.78f -> 4
        value >= 0.58f -> 3
        value >= 0.38f -> 2
        value >= 0.18f -> 1
        else -> 0
    }
}

/** 把时长格式化成「N 秒 / N 分钟 / N 小时」或「N 小时 M 分」。 */
internal fun formatGrowthTime(millis: Long): String {
    val safe = millis.coerceAtLeast(0L)
    if (safe < 60_000L) {
        return "${(safe + 999L) / 1000L} 秒"
    }
    val totalMinutes = (safe + 59_999L) / 60_000L
    if (totalMinutes < 60L) {
        return "$totalMinutes 分钟"
    }
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (minutes == 0L) "$hours 小时" else "$hours 小时 $minutes 分"
}