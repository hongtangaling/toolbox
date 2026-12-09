package com.al.jmsearcher.tools.entertainment.tarot

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import kotlin.random.Random

/**
 * 塔罗牌：从 22 张大阿卡纳中随机抽一张，带翻牌动画与正 / 逆位解读。
 *
 * 牌面使用随应用打包的 Tarot Cats 插画，离线可用；解读文字为本应用原创，
 * 仅用于娱乐和自我反思，不构成任何专业建议。
 */
object TarotTool : Tool {

    override val metadata = ToolMetadata(
        id = "tarot",
        name = "塔罗牌",
        description = "抽取猫咪主题大阿卡纳牌，查看正位与逆位解读，仅供娱乐",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.AutoAwesome,
        keywords = listOf(
            "tarot", "card", "divination", "fortune", "oracle", "draw", "cats",
            "塔罗", "塔罗牌", "占卜", "抽牌", "牌阵", "运势", "娱乐", "大阿卡纳", "猫",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: TarotViewModel = viewModel()

        ToolBody(modifier) {
            IntroCard()

            TarotCardStage(
                draw = viewModel.draw,
                revealSeed = viewModel.revealSeed,
            )

            ControlsCard(
                allowReversed = viewModel.allowReversed,
                hasDraw = viewModel.draw != null,
                onToggleReversed = viewModel::updateAllowReversed,
                onDraw = viewModel::drawCard,
            )

            viewModel.draw?.let { draw ->
                ReadingCard(draw)
            }

            DisclaimerCard()
        }
    }
}

/** 抽牌状态只保存在内存中，离开工具页即释放。 */
internal class TarotViewModel : ViewModel() {

    var draw: TarotDraw? by mutableStateOf(null)
        private set

    var allowReversed: Boolean by mutableStateOf(true)
        private set

    /** 每次抽牌自增，作为翻牌动画的触发信号。 */
    var revealSeed: Int by mutableIntStateOf(0)
        private set

    fun drawCard() {
        draw = drawTarot(Random.Default, allowReversed)
        revealSeed++
    }

    fun updateAllowReversed(value: Boolean) {
        allowReversed = value
    }
}

@Composable
private fun IntroCard() {
    CardSurface {
        Text(
            text = "抽一张大阿卡纳",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "22 张大阿卡纳代表不同的人生主题。抽牌结果随机生成，" +
                "正位与逆位只是两种观察角度；牌面为猫咪主题的 Tarot Cats 插画。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TarotCardStage(
    draw: TarotDraw?,
    revealSeed: Int,
) {
    val rotation = remember { Animatable(0f) }
    val density = LocalDensity.current.density

    LaunchedEffect(revealSeed) {
        if (revealSeed == 0) return@LaunchedEffect
        rotation.snapTo(0f)
        rotation.animateTo(
            targetValue = 180f,
            animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        )
    }
    val progress = rotation.value
    val showFace = draw != null && progress > 90f

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(CARD_WIDTH)
                .height(CARD_HEIGHT)
                .graphicsLayer {
                    rotationY = progress
                    cameraDistance = 12f * density
                },
            contentAlignment = Alignment.Center,
        ) {
            if (showFace && draw != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationY = 180f },
                ) {
                    TarotCardFace(draw)
                }
            } else {
                TarotCardBack()
            }
        }

        if (draw != null) {
            CardCaption(draw)
        } else {
            Text(
                text = "点击下方按钮抽牌",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CardCaption(draw: TarotDraw) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = draw.card.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "  ·  ${draw.card.englishName}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TarotCardBack() {
    val shape = RoundedCornerShape(22.dp)
    val gold = Color(0xFFE8C36A)
    val cream = Color(0xFFF7EFDD)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(elevation = 20.dp, shape = shape, clip = false)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1C1A35), Color(0xFF123538), Color(0xFF0A2427)),
                ),
            )
            .border(2.dp, gold.copy(alpha = 0.55f), shape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stars = Random(2024)
            repeat(56) {
                val x = stars.nextFloat() * size.width
                val y = stars.nextFloat() * size.height
                val radius = (0.5f + stars.nextFloat() * 1.5f) * density
                val alpha = 0.16f + stars.nextFloat() * 0.5f
                drawCircle(cream.copy(alpha = alpha), radius, Offset(x, y))
            }

            // 用两个圆的差集画一弯月，避免依赖任何图片素材。
            val radius = size.minDimension * 0.20f
            val center = Offset(size.width * 0.5f, size.height * 0.36f)
            val moon = Path().apply {
                addOval(Rect(center = center, radius = radius))
            }
            val bite = Path().apply {
                addOval(
                    Rect(
                        center = Offset(
                            center.x + radius * 0.52f,
                            center.y - radius * 0.16f,
                        ),
                        radius = radius * 0.92f,
                    ),
                )
            }
            moon.op(moon, bite, PathOperation.Difference)
            drawPath(moon, gold)
            drawCircle(cream, radius * 0.07f, Offset(center.x + radius * 0.86f, center.y - radius * 0.9f))
        }

        // 内层细框，让牌背更有层次。
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(10.dp)
                .border(1.dp, gold.copy(alpha = 0.30f), RoundedCornerShape(16.dp)),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "TAROT",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 7.sp,
                color = cream,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "CATS",
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 5.sp,
                color = gold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "✦   ✦   ✦",
                fontSize = 11.sp,
                color = gold.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun TarotCardFace(draw: TarotDraw) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(elevation = 20.dp, shape = shape, clip = false)
            .clip(shape),
    ) {
        Image(
            painter = painterResource(draw.card.imageRes),
            contentDescription = "${draw.card.name}，${draw.orientation.label}",
            modifier = Modifier
                .fillMaxSize()
                // 逆位时把牌面倒转 180°，与实体塔罗的阅读方式一致；
                // 角标保持正向，避免文字也一起倒过来。
                .graphicsLayer {
                    rotationZ = if (draw.orientation == TarotOrientation.Reversed) 180f else 0f
                },
            contentScale = ContentScale.Crop,
        )

        // 顶部压暗一点，保证角标在浅色插画上也清晰。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.30f), Color.Transparent),
                    ),
                ),
        )
        OrientationBadge(
            orientation = draw.orientation,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            onArtwork = true,
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, Color.White.copy(alpha = 0.18f), shape),
        )
    }
}

@Composable
private fun OrientationBadge(
    orientation: TarotOrientation,
    modifier: Modifier = Modifier,
    onArtwork: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val accent = when (orientation) {
        TarotOrientation.Upright -> if (onArtwork) Color(0xFFE8C36A) else colors.primary
        TarotOrientation.Reversed -> if (onArtwork) Color(0xFFBDB7FF) else colors.tertiary
    }
    val background = if (onArtwork) {
        Color.Black.copy(alpha = 0.50f)
    } else {
        accent.copy(alpha = 0.14f)
    }
    val labelColor = if (onArtwork) Color(0xFFF7EFDD) else accent

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = background,
        border = if (onArtwork) {
            BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(accent, CircleShape),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = orientation.label,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
        }
    }
}

@Composable
private fun ControlsCard(
    allowReversed: Boolean,
    hasDraw: Boolean,
    onToggleReversed: (Boolean) -> Unit,
    onDraw: () -> Unit,
) {
    CardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "包含逆位",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "开启后每次抽牌有约一半概率得到逆位",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = allowReversed,
                onCheckedChange = onToggleReversed,
            )
        }

        Button(
            onClick = onDraw,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (hasDraw) "再抽一张" else "抽一张牌")
        }
    }
}

@Composable
private fun ReadingCard(draw: TarotDraw) {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(draw.card.imageRes),
                contentDescription = null,
                modifier = Modifier
                    .width(READING_THUMB_WIDTH)
                    .height(READING_THUMB_HEIGHT)
                    .clip(RoundedCornerShape(8.dp))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(8.dp),
                    ),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = draw.card.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(8.dp))
                    OrientationBadge(draw.orientation)
                }
                Text(
                    text = "${draw.card.roman} · ${draw.card.englishName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "第 ${draw.card.number} 张",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            draw.card.keywords.forEach { keyword ->
                KeywordChip(keyword)
            }
        }

        MeaningBlock(
            label = TarotOrientation.Upright.label,
            text = draw.card.upright,
            active = draw.orientation == TarotOrientation.Upright,
        )
        MeaningBlock(
            label = TarotOrientation.Reversed.label,
            text = draw.card.reversed,
            active = draw.orientation == TarotOrientation.Reversed,
        )
    }
}

@Composable
private fun KeywordChip(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun MeaningBlock(
    label: String,
    text: String,
    active: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (active) colors.primaryContainer else colors.surfaceContainerLow,
        border = if (active) null else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
                if (active) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "本次",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                    )
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (active) colors.onPrimaryContainer else colors.onSurface,
            )
        }
    }
}

@Composable
private fun DisclaimerCard() {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "仅供娱乐",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = "塔罗解读仅供娱乐与自我反思，不构成医疗、心理、法律、投资等任何专业建议。" +
                "请勿据此做出重大决定，也不要让随机结果影响你的判断。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "抽牌完全在本机随机生成，不上传任何数据；牌面为 Tarot Cats 插画，随应用离线打包。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CardSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

// 牌面原图比例为 1664:2880，这里保持同样的宽高比，避免插画被裁切。
private val CARD_WIDTH = 216.dp
private val CARD_HEIGHT = 374.dp
private val READING_THUMB_WIDTH = 46.dp
private val READING_THUMB_HEIGHT = 80.dp