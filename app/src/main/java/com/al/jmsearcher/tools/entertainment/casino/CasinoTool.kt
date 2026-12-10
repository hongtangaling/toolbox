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
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Style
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
 * 金币娱乐场：用农场金币体验 7 种桌面游戏。
 *
 * 所有结果都由本地随机数生成，不联网、不涉及真实货币，也没有任何充值、
 * 提现或兑换入口。金币余额直接读写农场存档，玩法本身不新增存档字段。
 */
object CasinoTool : Tool {

    override val metadata = ToolMetadata(
        id = "casino",
        name = "金币娱乐场",
        description = "用农场金币体验百家乐、21 点、轮盘、骰宝等 7 种桌面游戏",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.Casino,
        keywords = listOf(
            "casino", "baccarat", "blackjack", "roulette", "sicbo", "poker", "slot",
            "赌场", "娱乐场", "百家乐", "21点", "二十一点", "轮盘", "骰宝", "牌九",
            "扑克", "老虎机", "金币", "娱乐",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val farmStore = remember(context) { FarmStore(context) }
        val scope = rememberCoroutineScope()
        val cashMutex = remember { Mutex() }
        var coins by remember { mutableStateOf<Int?>(null) }
        var selectedGame by remember { mutableStateOf<CasinoGame?>(null) }
        var sessionNet by remember { mutableIntStateOf(0) }

        LaunchedEffect(Unit) {
            coins = farmStore.load().coins
        }

        /**
         * 先乐观更新界面，再按最新农场存档落盘，避免覆盖作物生长进度。
         * 所有玩法都通过这一个入口结算，金币不会被重复扣加。
         */
        fun applyCashDelta(delta: Int) {
            if (delta == 0) return
            val current = coins ?: return
            coins = (current + delta).coerceAtLeast(0)
            sessionNet += delta
            scope.launch {
                cashMutex.withLock {
                    val farm = farmStore.load()
                    val next = (farm.coins + delta).coerceAtLeast(0)
                    farmStore.save(farm.copy(coins = next))
                    coins = next
                }
            }
        }

        // 游戏内按返回先回大厅；大厅再按返回才退出工具。标题栏左上角与系统返回键保持一致。
        ToolBackInterceptor(enabled = selectedGame != null) {
            selectedGame = null
        }
        BackHandler(enabled = selectedGame != null) {
            selectedGame = null
        }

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
                if (game == null) {
                    CasinoHub(
                        coins = available,
                        sessionNet = sessionNet,
                        onOpenGame = { selectedGame = it },
                        onOpenFarm = { navigator.openTool("farm") },
                    )
                } else {
                    CasinoGameHost(
                        game = game,
                        coins = available,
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
) {
    BACCARAT("百家乐", "押庄、闲或和，两张牌比点数", Icons.Outlined.Casino),
    BLACKJACK("21 点", "要牌、停牌、加倍，别超过 21", Icons.Outlined.Style),
    ROULETTE("轮盘", "红黑、单双、大小或单个数字", Icons.Outlined.DonutLarge),
    SICBO("骰宝", "三颗骰子猜大小、豹子和单点", Icons.Outlined.Grain),
    PAI_GAO("牌九", "闲庄各两张，比牌型与点数", Icons.Outlined.GridView),
    POKER("三张牌扑克", "对庄家三张牌，弃牌或跟注", Icons.Outlined.FilterVintage),
    SLOT("老虎机", "拉杆转动三个转轮凑图案", Icons.Outlined.SportsEsports),
}

@Composable
private fun CasinoGameHost(
    game: CasinoGame,
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    when (game) {
        CasinoGame.BACCARAT -> BaccaratScreen(coins, onCashDelta)
        CasinoGame.BLACKJACK -> BlackjackScreen(coins, onCashDelta)
        CasinoGame.ROULETTE -> RouletteScreen(coins, onCashDelta)
        CasinoGame.SICBO -> SicBoScreen(coins, onCashDelta)
        CasinoGame.PAI_GAO -> PaiGaoScreen(coins, onCashDelta)
        CasinoGame.POKER -> PokerScreen(coins, onCashDelta)
        CasinoGame.SLOT -> SlotScreen(coins, onCashDelta)
    }
}

@Composable
private fun CasinoHub(
    coins: Int,
    sessionNet: Int,
    onOpenGame: (CasinoGame) -> Unit,
    onOpenFarm: () -> Unit,
) {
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
                            text = "7 种桌面游戏，全部使用农场金币",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                    CoinPill(coins)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (sessionNet >= 0) "本次娱乐 +$sessionNet" else "本次娱乐 $sessionNet",
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            sessionNet > 0 -> CasinoColors.Win
                            sessionNet < 0 -> CasinoColors.Lose
                            else -> Color.White.copy(alpha = 0.65f)
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "金币输光就回农场种一轮",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                }
            }
        }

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