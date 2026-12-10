package com.al.jmsearcher.tools.entertainment.farm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FarmModelsTest {

    private val start = 1_000_000L
    private val turnip = CropType.TURNIP
    private val grow = turnip.growMillis

    private fun planted(): FarmState =
        FarmState().plant(index = 0, crop = turnip, now = start)

    @Test
    fun `初始农场有九块空地和五十金币`() {
        val state = FarmState()
        assertEquals(FarmState.PLOT_COUNT, state.plots.size)
        assertEquals(50, state.coins)
        assertTrue(state.plots.all { it.isEmpty })
    }

    @Test
    fun `播种扣除种子费用并记录时间`() {
        val state = planted()
        val plot = state.plot(0)
        assertEquals(turnip, plot.crop)
        assertEquals(start, plot.plantedAt)
        assertFalse(plot.watered)
        assertEquals(40, state.coins)
        assertTrue(state.plot(1).isEmpty)
    }

    @Test
    fun `金币不足或地块已占用时不能播种`() {
        val broke = FarmState(coins = 5)
        assertEquals(broke, broke.plant(0, turnip, start))

        val occupied = planted()
        assertEquals(occupied, occupied.plant(0, CropType.CORN, start))
    }

    @Test
    fun `作物按真实时间推进六个生长帧`() {
        val plot = planted().plot(0)
        assertEquals(0, plot.frameIndex(start))
        assertEquals(1, plot.frameIndex(start + grow * 18 / 100))
        assertEquals(2, plot.frameIndex(start + grow * 38 / 100))
        assertEquals(3, plot.frameIndex(start + grow * 58 / 100))
        assertEquals(4, plot.frameIndex(start + grow * 78 / 100))
        assertEquals(5, plot.frameIndex(start + grow))
        assertTrue(plot.isMature(start + grow))
        assertFalse(plot.isMature(start + grow - 1_000L))
    }

    @Test
    fun `浇水缩短两成生长时间`() {
        val state = planted().water(0, start)
        val plot = state.plot(0)
        assertTrue(plot.watered)
        // 浇过水后只要长到八成时间即可成熟。
        val wateredMature = start + grow * 80 / 100
        assertFalse(plot.isMature(wateredMature - 1_000L))
        assertTrue(plot.isMature(wateredMature))
        assertEquals(0L, plot.remainingMillis(start + grow))
    }

    @Test
    fun `浇水只生效一次且成熟后无效`() {
        val once = planted().water(0, start)
        assertEquals(once, once.water(0, start))

        val mature = planted().water(0, start + grow)
        assertFalse(mature.plot(0).watered)
    }

    @Test
    fun `收获成熟作物增加金币和次数并清空地块`() {
        val state = planted()
            .water(0, start)
            .harvest(0, start + grow)
        assertEquals(40 + turnip.sellPrice, state.coins)
        assertEquals(1, state.harvests)
        assertTrue(state.plot(0).isEmpty)
    }

    @Test
    fun `开启自动补种后收获会原地种回同种作物`() {
        val harvestedAt = start + grow
        val state = FarmState(autoReplant = true)
            .plant(0, turnip, start)
            .harvest(0, harvestedAt)
        assertEquals(40 + turnip.sellPrice - turnip.seedCost, state.coins)
        assertEquals(1, state.harvests)
        assertEquals(turnip, state.plot(0).crop)
        assertEquals(harvestedAt, state.plot(0).plantedAt)
        assertFalse(state.plot(0).watered)
    }

    @Test
    fun `自动补种只处理刚刚收获的地块`() {
        val state = FarmState(coins = 50, autoReplant = true)
            .plant(0, turnip, start)
            .plant(1, turnip, start + grow / 2)
            .harvestAll(start + grow)
        assertEquals(turnip, state.plot(0).crop)
        assertEquals(start + grow, state.plot(0).plantedAt)
        // 1 号还没成熟，不会被收获，也不会被补种逻辑改写。
        assertEquals(turnip, state.plot(1).crop)
        assertEquals(start + grow / 2, state.plot(1).plantedAt)
        assertEquals(50 - 20 + turnip.sellPrice - turnip.seedCost, state.coins)
        assertEquals(1, state.harvests)
    }

    @Test
    fun `未成熟不能收获`() {
        val state = planted()
        assertEquals(state, state.harvest(0, start + grow / 2))
        assertEquals(40, state.coins)
        assertEquals(0, state.harvests)
    }

    @Test
    fun `全部收获只收成熟的地块`() {
        val state = FarmState()
            .plant(0, CropType.TURNIP, start)
            .plant(1, CropType.TURNIP, start + grow / 2)
            .harvestAll(start + grow)
        assertTrue(state.plot(0).isEmpty)
        assertEquals(CropType.TURNIP, state.plot(1).crop)
        assertEquals(1, state.harvests)
        assertEquals(50 - 10 - 10 + turnip.sellPrice, state.coins)
    }

    @Test
    fun `全部浇水跳过成熟和已浇水地块`() {
        val state = FarmState()
            .plant(0, CropType.TURNIP, start)
            .plant(1, CropType.TURNIP, start)
            .water(1, start)
            .waterAll(start + grow + 5_000L)
        // 0 号已经自然成熟，1 号此前已浇过水，二者都不会被再次修改。
        assertFalse(state.plot(0).watered)
        assertTrue(state.plot(1).watered)
    }

    @Test
    fun `存档编码解码保持一致`() {
        val state = FarmState(coins = 321, harvests = 7, autoReplant = true)
            .plant(0, CropType.TOMATO, start)
            .plant(4, CropType.CORN, start + 5_000L)
            .water(0, start + 10_000L)
            .applyEvent(FarmEventType.HARVEST_BOON, start + 20_000L)
        assertEquals(state, decodeFarmState(encodeFarmState(state)))
    }

    @Test
    fun `损坏的存档回退到默认农场`() {
        assertEquals(FarmState(), decodeFarmState("not json"))
        assertEquals(FarmState(), decodeFarmState(null))
        assertEquals(FarmState(), decodeFarmState(""))

        val negativeCoins = decodeFarmState("""{"coins":-5,"plots":[]}""")
        assertEquals(0, negativeCoins.coins)
        assertTrue(negativeCoins.plots.all { it.isEmpty })
    }

    @Test
    fun `重置恢复初始状态`() {
        val state = planted().harvest(0, start + grow)
        assertEquals(FarmState(), state.reset())
    }

    @Test
    fun `开垦土地扣除金币并扩大网格`() {
        val state = FarmState(coins = 1_000).expand()
        assertEquals(4, state.gridSize)
        assertEquals(16, state.plots.size)
        assertEquals(1_000 - 150, state.coins)
        assertFalse(state.isFullyExpanded)
    }

    @Test
    fun `开垦保留原有作物位置`() {
        val before = FarmState(coins = 1_000)
            .plant(0, CropType.TURNIP, start)
            .plant(4, CropType.TOMATO, start)
            .expand()
        // 旧网格第 1 行第 1 列（下标 4）在新 4×4 网格里是下标 5。
        assertEquals(CropType.TURNIP, before.plot(0).crop)
        assertTrue(before.plot(4).isEmpty)
        assertEquals(CropType.TOMATO, before.plot(5).crop)
    }

    @Test
    fun `金币不足不能开垦`() {
        val state = FarmState(coins = 149)
        assertEquals(state, state.expand())
        assertEquals(3, state.gridSize)
    }

    @Test
    fun `开垦不再止步于五乘五`() {
        var state = FarmState(coins = 30_000)
        repeat(5) { state = state.expand() }
        assertEquals(8, state.gridSize)
        assertEquals(64, state.plots.size)
        assertFalse(state.isFullyExpanded)
        // 3→4 150、4→5 600、5→6 1350、6→7 2400、7→8 3750，与旧版前两级一致。
        assertEquals(30_000 - 8_250, state.coins)
        assertEquals(150 * 36, state.expansionCost)
    }

    @Test
    fun `达到安全上限后不再开垦`() {
        val max = FarmState.MAX_GRID_SIZE
        val state = FarmState(
            coins = 1_000_000,
            gridSize = max,
            plots = List(max * max) { FarmPlot() },
        )
        assertTrue(state.isFullyExpanded)
        assertEquals(0, state.expansionCost)
        assertEquals(state, state.expand())
    }

    @Test
    fun `存档编码解码保留开垦后的网格`() {
        val state = FarmState(coins = 1_000)
            .plant(4, CropType.CORN, start)
            .expand()
        val restored = decodeFarmState(encodeFarmState(state))
        assertEquals(4, restored.gridSize)
        assertEquals(16, restored.plots.size)
        assertEquals(state, restored)
        assertEquals(CropType.CORN, restored.plot(5).crop)
    }

    @Test
    fun `旧版存档没有网格尺寸时按三乘三读取`() {
        val legacy = decodeFarmState(
            """{"coins":120,"harvests":2,"plots":[null,null,null,null,null,null,null,null,null]}""",
        )
        assertEquals(3, legacy.gridSize)
        assertEquals(9, legacy.plots.size)
        assertEquals(120, legacy.coins)
        assertFalse(legacy.autoReplant)
    }

    @Test
    fun `作物净收益与每小时收益按售价和生长时间计算`() {
        CropType.entries.forEach { crop ->
            assertEquals(crop.sellPrice - crop.seedCost, crop.netProfit)
            assertEquals(
                crop.netProfit / (crop.growMillis / 3_600_000f),
                crop.profitPerHour,
                0.001f,
            )
        }
        assertEquals(26, turnip.netProfit)
        assertEquals(26f, turnip.profitPerHour, 0.001f)
        assertEquals(68.888f, CropType.SUNFLOWER.profitPerHour, 0.01f)
    }

    @Test
    fun `每种作物都有六帧且资源有效`() {
        CropType.entries.forEach { crop ->
            assertEquals("${crop.displayName}应有六帧贴图", 6, crop.frames.size)
            assertTrue("${crop.displayName}的贴图资源不能为 0", crop.frames.all { it != 0 })
            assertEquals(crop.frames.size, crop.frames.distinct().size)
            assertEquals(crop.frames.last(), crop.matureFrame)
        }
        assertNull(CropType.fromId("unknown"))
        assertEquals(CropType.TURNIP, CropType.fromId("turnip"))
    }

    @Test
    fun `生长时间按挂机节奏设计为一到四十五小时`() {
        val crops = CropType.entries
        crops.forEach { crop ->
            assertTrue(
                "${crop.displayName}至少生长 1 小时",
                crop.growMillis >= 60L * 60_000L,
            )
            assertTrue(
                "${crop.displayName}最多生长 45 小时",
                crop.growMillis <= 45L * 60L * 60_000L,
            )
        }
        // 越贵的作物长得越慢，避免出现高价却更快回本的情况。
        val durations = crops.map { it.growMillis }
        assertEquals(durations.sorted(), durations)
        assertEquals("1 小时", formatGrowthTime(turnip.growMillis))
        assertEquals("45 小时", formatGrowthTime(CropType.SUNFLOWER.growMillis))
    }

    @Test
    fun `长时间未登录的作物直接显示成熟`() {
        val plot = planted().water(0, start).plot(0)
        assertEquals(5, plot.frameIndex(start + 24 * 60 * 60_000L))
        assertEquals("0 秒", formatGrowthTime(0L))
        assertEquals("1 分钟", formatGrowthTime(60_000L))
        assertEquals("2 小时", formatGrowthTime(7_200_000L))
        assertEquals("1 小时 30 分", formatGrowthTime(5_400_000L))
    }

    @Test
    fun `一键播种把选中的种子种满可负担的空地`() {
        val state = FarmState(coins = 50).plantAll(CropType.TURNIP, start)
        assertEquals(5, state.plots.count { !it.isEmpty })
        assertEquals(0, state.coins)
        assertTrue(state.plots.take(5).all { it.crop == CropType.TURNIP })
        assertTrue(state.plots.take(5).all { it.plantedAt == start })
        assertTrue(state.plots.drop(5).all { it.isEmpty })
    }

    @Test
    fun `一键播种不会覆盖已有作物`() {
        val state = FarmState(coins = 100)
            .plant(0, CropType.TOMATO, start)
            .plantAll(CropType.TURNIP, start + 1_000L)
        assertEquals(CropType.TOMATO, state.plot(0).crop)
        assertEquals(start, state.plot(0).plantedAt)
        assertTrue(state.plots.drop(1).take(4).all { it.crop == CropType.TURNIP })
        assertEquals(0, state.coins)
    }

    @Test
    fun `金币不足时一键播种只种得下的数量`() {
        val state = FarmState(coins = 25).plantAll(CropType.TURNIP, start)
        assertEquals(2, state.plots.count { !it.isEmpty })
        assertEquals(5, state.coins)
    }

    @Test
    fun `破产且农场全空时补到最便宜的种子`() {
        assertEquals(FarmState.MIN_SEED_COST, FarmState(coins = 3).starterGrantIfNeeded().coins)

        val hasCrop = FarmState(coins = 10).plant(0, CropType.TURNIP, start)
        assertEquals(hasCrop, hasCrop.starterGrantIfNeeded())

        val enoughCoins = FarmState(coins = 20)
        assertEquals(enoughCoins, enoughCoins.starterGrantIfNeeded())

        // 150 金币刚好花完开垦，此时农场全空，必须补一笔起步金币。
        val expandedBroke = FarmState(coins = 150).expand()
        assertEquals(0, expandedBroke.coins)
        assertEquals(FarmState.MIN_SEED_COST, expandedBroke.starterGrantIfNeeded().coins)
    }

    @Test
    fun `首次进入就能抽事件且冷却两小时`() {
        val first = FarmState().rollEvent(start, Random(7))
        assertTrue(first != null)
        assertEquals(start, first!!.state.lastEventAt)

        assertNull(first.state.rollEvent(start + FarmState.EVENT_INTERVAL_MILLIS - 1, Random(7)))

        val second = first.state.rollEvent(
            start + FarmState.EVENT_INTERVAL_MILLIS,
            Random(7),
        )
        assertTrue(second != null)
        assertEquals(
            start + FarmState.EVENT_INTERVAL_MILLIS,
            second!!.state.lastEventAt,
        )
    }

    @Test
    fun `地里没有生长中的作物时不会抽到及时雨`() {
        val types = (0 until 20).map { index ->
            FarmState()
                .rollEvent(start + index * FarmState.EVENT_INTERVAL_MILLIS, Random(index))
                ?.type
        }
        assertTrue(types.all { it != null })
        assertTrue(types.none { it == FarmEventType.RAIN })
    }

    @Test
    fun `及时雨缩短生长中作物四分之一的剩余时间`() {
        val stateAt = start + 10_000L
        val before = planted().plot(0).remainingMillis(stateAt)
        val rained = planted().applyEvent(FarmEventType.RAIN, stateAt)
        val after = rained.plot(0).remainingMillis(stateAt)
        assertEquals(before * 0.75, after.toDouble(), 1.0)
        assertEquals(stateAt, rained.lastEventAt)
    }

    @Test
    fun `及时雨不会改动已成熟或空着的地块`() {
        val mature = FarmState().plant(0, CropType.TURNIP, start)
        val rained = mature.applyEvent(FarmEventType.RAIN, start + grow)
        assertEquals(mature.plot(0).plantedAt, rained.plot(0).plantedAt)

        val empty = FarmState(coins = 100)
        assertEquals(
            empty.plots,
            empty.applyEvent(FarmEventType.RAIN, start).plots,
        )
    }

    @Test
    fun `丰收祭期间收获多五成且两小时后失效`() {
        val boon = FarmState()
            .plant(0, CropType.TURNIP, start)
            .applyEvent(FarmEventType.HARVEST_BOON, start)
        assertTrue(boon.harvestBonusActive(start + FarmState.HARVEST_BONUS_MILLIS - 1))
        assertEquals((turnip.sellPrice * 1.5f).toInt(), boon.harvestPrice(turnip, start))

        val boosted = boon.harvest(0, start + grow)
        assertEquals(40 + (turnip.sellPrice * 1.5f).toInt(), boosted.coins)

        val expired = boon.harvest(0, start + FarmState.HARVEST_BONUS_MILLIS)
        assertFalse(expired.harvestBonusActive(start + FarmState.HARVEST_BONUS_MILLIS))
        assertEquals(40 + turnip.sellPrice, expired.coins)
    }

    @Test
    fun `旅行商人赠送金币并记录事件时间`() {
        val before = FarmState()
        assertEquals(FarmState.MERCHANT_BONUS, before.merchantBonus)
        val state = before.applyEvent(FarmEventType.MERCHANT, start)
        assertEquals(50 + before.merchantBonus, state.coins)
        assertEquals(start, state.lastEventAt)
    }

    @Test
    fun `旅行商人奖励随农场规模增长`() {
        val small = FarmState()
        val medium = FarmState(gridSize = 5, plots = List(25) { FarmPlot() })
        val large = FarmState(gridSize = 20, plots = List(400) { FarmPlot() })
        val maxed = FarmState(
            gridSize = FarmState.MAX_GRID_SIZE,
            plots = List(FarmState.MAX_GRID_SIZE * FarmState.MAX_GRID_SIZE) { FarmPlot() },
        )

        assertEquals(60, small.merchantBonus)
        assertTrue(medium.merchantBonus > small.merchantBonus)
        assertTrue(large.merchantBonus > medium.merchantBonus)
        assertTrue(maxed.merchantBonus > large.merchantBonus)
        assertEquals(132_540, maxed.merchantBonus)

        val settled = large.applyEvent(FarmEventType.MERCHANT, start)
        assertEquals(large.coins + large.merchantBonus, settled.coins)
    }

    @Test
    fun `存档编码解码保留事件冷却与丰收祭`() {
        val state = FarmState()
            .plant(0, CropType.TURNIP, start)
            .applyEvent(FarmEventType.HARVEST_BOON, start + 5_000L)
        val restored = decodeFarmState(encodeFarmState(state))
        assertEquals(state, restored)
        assertTrue(restored.harvestBonusActive(start + 5_000L))
        assertEquals(
            start + 5_000L + FarmState.HARVEST_BONUS_MILLIS,
            restored.harvestBonusExpiresAt,
        )
    }
}