package com.al.jmsearcher.tools.entertainment.casino

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Grain
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.FilterVintage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolBackInterceptor
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.tools.entertainment.farm.FarmStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 金币娱乐场：用农场金币体验 8 种桌面游戏。
 *
 * 所有结果都由本地随机数生成，不联网、不涉及真实货币，也没有任何充值、
 * 提现或兑换入口。金币余额直接读写农场存档，玩法本身不新增存档字段。
 */
object CasinoTool : Tool {

    override val metadata = ToolMetadata(
        id = "casino",
        name = "金币娱乐场",
        description = "用农场金币体验百家乐、21 点、轮盘、骰宝、视频扑克等 8 种桌面游戏",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.Casino,
        keywords = listOf(
            "casino", "baccarat", "blackjack", "roulette", "sicbo", "poker", "slot", "videopoker",
            "赌场", "娱乐场", "百家乐", "21点", "二十一点", "轮盘", "骰宝", "牌九",
            "扑克", "老虎机", "视频扑克", "换牌", "金币", "娱乐",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val farmStore = remember(context) { FarmStore(context) }
        val ledgerStore = remember(context) { CasinoLedgerStore(context) }
        val scope = rememberCoroutineScope()
        val cashMutex = remember { Mutex() }
        var coins by remember { mutableStateOf<Int?>(null) }
        var ledger by remember { mutableStateOf<List<LedgerEntry>>(emptyList()) }
        var selectedGame by remember { mutableStateOf<CasinoGame?>(null) }
        var showStats by remember { mutableStateOf(false) }
        var showHistory by remember { mutableStateOf(false) }
        var sessionNet by remember { mutableIntStateOf(0) }

        LaunchedEffect(Unit) {
            coins = farmStore.load().coins
            ledger = ledgerStore.load()
        }

        /**
         * 先乐观更新界面，再按最新农场存档落盘，避免覆盖作物生长进度。
         * 所有玩法都通过这一个入口结算，金币不会被重复扣加，一局也只产生一条流水。
         */
        fun applyCashDelta(source: LedgerSource, delta: Int, detail: String? = null) {
            if (delta == 0) return
            val current = coins ?: return
            val next = (current + delta).coerceAtLeast(0)
            // 余额被夹到 0 时，实际输掉的比传入的少，账本按真实变动记。
            val applied = next - current
            if (applied == 0) return
            coins = next
            sessionNet += applied
            val nextLedger = (
                ledger + LedgerEntry(
                    timeMillis = System.currentTimeMillis(),
                    source = source,
                    net = applied,
                    balanceAfter = next,
                    detail = detail,
                )
                ).takeLast(LEDGER_CAPACITY)
            ledger = nextLedger
            scope.launch {
                cashMutex.withLock {
                    val farm = farmStore.load()
                    val saved = (farm.coins + delta).coerceAtLeast(0)
                    farmStore.save(farm.copy(coins = saved))
                    coins = saved
                    ledgerStore.save(nextLedger)
                }
            }
        }

        // 游戏页、战绩页、流水页按返回逐层退回大厅；大厅再按返回才退出工具。
        // 标题栏左上角与系统返回键走同一套顺序。
        val hasOverlay = selectedGame != null || showStats || showHistory
        fun leaveOverlay() {
            when {
                showHistory -> showHistory = false
                showStats -> showStats = false
                selectedGame != null -> selectedGame = null
            }
        }
        ToolBackInterceptor(enabled = hasOverlay) { leaveOverlay() }
        BackHandler(enabled = hasOverlay) { leaveOverlay() }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            CasinoColors.FeltDark,
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                ),
        ) {
            val available = coins
            if (available == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val game = selectedGame
                if (showHistory) {
                    CasinoHistoryScreen(entries = ledger, onBack = { showHistory = false })
                } else if (showStats) {
                    CasinoStatsScreen(
                        entries = ledger,
                        onBack = { showStats = false },
                        onOpenHistory = { showHistory = true },
                    )
                } else if (game == null) {
                    CasinoHub(
                        coins = available,
                        sessionNet = sessionNet,
                        ledger = ledger,
                        onOpenGame = { selectedGame = it },
                        onOpenStats = { showStats = true },
                        onOpenFarm = { navigator.openTool("farm") },
                    )
                } else {
                    CasinoGameHost(
                        game = game,
                        coins = available,
                        rouletteNumbers = remember(ledger) { rouletteHistory(ledger) },
                        onCashDelta = ::applyCashDelta,
                    )
                }
            }
        }
    }
}

private enum class CasinoGame(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val source: LedgerSource,
) {
    BACCARAT("百家乐", "押庄、闲或和，两张牌比点数", Icons.Outlined.Casino, LedgerSource.BACCARAT),
    BLACKJACK("21 点", "要牌、停牌、加倍，别超过 21", Icons.Outlined.Style, LedgerSource.BLACKJACK),
    ROULETTE("轮盘", "红黑、单双、大小或单个数字", Icons.Outlined.DonutLarge, LedgerSource.ROULETTE),
    SICBO("骰宝", "三颗骰子猜大小、豹子和单点", Icons.Outlined.Grain, LedgerSource.SICBO),
    PAI_GAO("牌九", "闲庄各两张，比牌型与点数", Icons.Outlined.GridView, LedgerSource.PAI_GAO),
    POKER("三张牌扑克", "对庄家三张牌，弃牌或跟注", Icons.Outlined.FilterVintage, LedgerSource.POKER),
    SLOT("老虎机", "拉杆转动三个转轮凑图案", Icons.Outlined.SportsEsports, LedgerSource.SLOT),
    VIDEO_POKER(
        "视频扑克",
        "发五张牌，自己决定换哪几张",
        Icons.Outlined.VideoLibrary,
        LedgerSource.VIDEO_POKER,
    ),
}

@Composable
private fun CasinoGameHost(
    game: CasinoGame,
    coins: Int,
    rouletteNumbers: List<Int>,
    onCashDelta: (LedgerSource, Int, String?) -> Unit,
) {
    // 轮盘把开奖号码一并记下，珠盘路才能跨会话恢复。
    if (game == CasinoGame.ROULETTE) {
        RouletteScreen(coins, rouletteNumbers) { net, number ->
            onCashDelta(LedgerSource.ROULETTE, net, number.toString())
        }
        return
    }
    val report: (Int) -> Unit = { onCashDelta(game.source, it, null) }
    when (game) {
        CasinoGame.BACCARAT -> BaccaratScreen(coins, report)
        CasinoGame.BLACKJACK -> BlackjackScreen(coins, report)
        CasinoGame.SICBO -> SicBoScreen(coins, report)
        CasinoGame.PAI_GAO -> PaiGaoScreen(coins, report)
        CasinoGame.POKER -> PokerScreen(coins, report)
        CasinoGame.SLOT -> SlotScreen(coins, report)
        CasinoGame.VIDEO_POKER -> VideoPokerScreen(coins, report)
        CasinoGame.ROULETTE -> Unit
    }
}

@Composable
private fun CasinoHub(
    coins: Int,
    sessionNet: Int,
    ledger: List<LedgerEntry>,
    onOpenGame: (CasinoGame) -> Unit,
    onOpenStats: () -> Unit,
    onOpenFarm: () -> Unit,
) {
    val today = remember(ledger) { todayNet(ledger, System.currentTimeMillis()) }
    val rounds = remember(ledger) { todayRounds(ledger, System.currentTimeMillis()) }
    val stats = remember(ledger) { summarizeLedger(ledger) }
    val series = remember(ledger) { balanceSeries(ledger) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = CasinoColors.Felt,
            border = BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.28f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(CasinoColors.Gold.copy(alpha = 0.16f), RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Casino,
                            contentDescription = null,
                            tint = CasinoColors.Gold,
                            modifier = Modifier.size(23.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "金币娱乐场",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "8 种桌面游戏 · 农场金币",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                    CoinPill(coins)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when {
                            rounds == 0 -> "今天还没开过局"
                            today > 0 -> "今日 ${signedCoins(today)}"
                            today < 0 -> "今日 ${signedCoins(today)}"
                            else -> "今日不输不赢"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            today > 0 -> CasinoColors.Win
                            today < 0 -> CasinoColors.Lose
                            else -> Color.White.copy(alpha = 0.75f)
                        },
                    )
                    if (rounds > 0) {
                        Text(
                            text = "  ·  $rounds 局",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // 本次与今日相同时只留一个，省得两行同样的数字打架。
                    if (sessionNet != 0 && sessionNet != today) {
                        Text(
                            text = "本次 ${signedCoins(sessionNet)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.55f),
                        )
                    }
                }
                CoinSparkline(series)
            }
        }

        StatsEntryCard(ledger = ledger, onOpen = onOpenStats)

        OutlinedButton(
            onClick = onOpenFarm,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("去农场赚金币")
        }

        CasinoGame.entries.forEach { game ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenGame(game) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(CasinoColors.Gold.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = game.icon,
                            contentDescription = null,
                            tint = CasinoColors.Gold,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = game.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = game.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val stat = stats[game.source]
                    if (stat != null && stat.rounds > 0) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${stat.rounds} 局 · ${(stat.winRate * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = signedCoins(stat.net),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    stat.net > 0 -> CasinoColors.Win
                                    stat.net < 0 -> CasinoColors.Lose
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        RuleNote(
            "说明：所有玩法均为本地随机模拟，只使用农场虚拟金币，不涉及真实货币，" +
                "没有充值、提现、兑换或任何真实博彩服务；结果仅供娱乐。",
        )
        Text(
            text = "概率游戏请量力而行，别把种地的本钱也押上。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 大厅里的战绩入口。右侧直接给出累计净额，不必进页面才看到手气如何。 */
@Composable
private fun StatsEntryCard(ledger: List<LedgerEntry>, onOpen: () -> Unit) {
    val totals = remember(ledger) { totalsOf(ledger) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.2f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(CasinoColors.Gold.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Leaderboard,
                    contentDescription = null,
                    tint = CasinoColors.Gold,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "生涯战绩",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (totals.hasData) {
                        "${totals.rounds} 局 · 胜率 ${(totals.winRate * 100).toInt()}%"
                    } else {
                        "胜率、玩法盈亏与近 7 天走势"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (totals.hasData) {
                Text(
                    text = signedCoins(totals.net),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        totals.net > 0 -> CasinoColors.Win
                        totals.net < 0 -> CasinoColors.Lose
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(Modifier.width(6.dp))
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}