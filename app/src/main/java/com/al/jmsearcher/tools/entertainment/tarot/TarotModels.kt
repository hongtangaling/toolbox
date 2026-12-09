package com.al.jmsearcher.tools.entertainment.tarot

import androidx.annotation.DrawableRes
import com.al.jmsearcher.R
import kotlin.random.Random

/** 抽到的牌的方向；逆位只是把同一张牌的解读换一个角度，不代表坏事。 */
internal enum class TarotOrientation(val label: String) {
    Upright("正位"),
    Reversed("逆位"),
}

/**
 * 大阿卡纳中的一张牌。
 *
 * 编号与罗马数字与 Tarot Cats 牌面一致；[upright] 与 [reversed]
 * 是本工具原创的简短解读，偏向自我反思，不涉及预言或现实决策建议。
 */
internal data class TarotCard(
    val number: Int,
    val roman: String,
    val name: String,
    val englishName: String,
    @DrawableRes val imageRes: Int,
    val keywords: List<String>,
    val upright: String,
    val reversed: String,
)

/** 一次抽牌的结果。 */
internal data class TarotDraw(
    val card: TarotCard,
    val orientation: TarotOrientation,
) {
    /** 当前方向对应的解读。 */
    val meaning: String
        get() = when (orientation) {
            TarotOrientation.Upright -> card.upright
            TarotOrientation.Reversed -> card.reversed
        }

    /** 另一个方向的解读，作为参考展示。 */
    val alternativeMeaning: String
        get() = when (orientation) {
            TarotOrientation.Upright -> card.reversed
            TarotOrientation.Reversed -> card.upright
        }
}

/** 从 22 张大阿卡纳中随机抽一张；[allowReversed] 关闭时只抽正位。 */
internal fun drawTarot(
    random: Random = Random.Default,
    allowReversed: Boolean = true,
): TarotDraw {
    val card = TAROT_MAJOR_ARCANA[random.nextInt(TAROT_MAJOR_ARCANA.size)]
    val reversed = allowReversed && random.nextBoolean()
    return TarotDraw(
        card = card,
        orientation = if (reversed) TarotOrientation.Reversed else TarotOrientation.Upright,
    )
}

/**
 * 大阿卡纳 0–21 号牌，顺序、编号与 Tarot Cats 牌面保持一致。
 *
 * 牌面插画由用户提供，随应用打包，不联网加载。
 */
internal val TAROT_MAJOR_ARCANA: List<TarotCard> = listOf(
    TarotCard(
        number = 0,
        roman = "0",
        name = "愚者",
        englishName = "The Fool",
        imageRes = R.drawable.tarot_the_fool,
        keywords = listOf("开始", "自由", "冒险"),
        upright = "带着好奇心迈出新的一步，不必等到万事俱备。允许自己试错，意外的风景往往在路上。",
        reversed = "冲动可能让你忽略风险。先确认脚下的路，再决定要不要跳。",
    ),
    TarotCard(
        number = 1,
        roman = "I",
        name = "魔术师",
        englishName = "The Magician",
        imageRes = R.drawable.tarot_the_magician,
        keywords = listOf("创造", "行动", "资源"),
        upright = "你拥有完成这件事所需的工具。把想法变成具体行动，机会就在手边。",
        reversed = "想法很多却迟迟不落地，或把精力分散在太多方向。先专注一件事。",
    ),
    TarotCard(
        number = 2,
        roman = "II",
        name = "女祭司",
        englishName = "The High Priestess",
        imageRes = R.drawable.tarot_the_priestess,
        keywords = listOf("直觉", "静观", "秘密"),
        upright = "答案暂时藏在表面之下。安静下来倾听直觉，比急着表态更有帮助。",
        reversed = "你可能在忽略内心的声音，或被表象误导。给自己一点独处的时间。",
    ),
    TarotCard(
        number = 3,
        roman = "III",
        name = "皇后",
        englishName = "The Empress",
        imageRes = R.drawable.tarot_the_empress,
        keywords = listOf("丰盛", "滋养", "创造"),
        upright = "适合培育关系、作品或身体状态。温柔而持续地投入，会看到自然生长。",
        reversed = "过度付出或依赖，让你忘了照顾自己。先把自己的杯子倒满。",
    ),
    TarotCard(
        number = 4,
        roman = "IV",
        name = "皇帝",
        englishName = "The Emperor",
        imageRes = R.drawable.tarot_the_emperor,
        keywords = listOf("秩序", "责任", "掌控"),
        upright = "用规则和计划稳住局面，明确边界与分工，事情会回到可控的轨道。",
        reversed = "控制欲或僵化让你疲惫。适度放手，接受计划之外的变化。",
    ),
    TarotCard(
        number = 5,
        roman = "V",
        name = "教皇",
        englishName = "The Hierophant",
        imageRes = R.drawable.tarot_the_hierophant,
        keywords = listOf("传统", "学习", "指引"),
        upright = "向有经验的人请教，或回到被验证过的方法，会比独自摸索更快。",
        reversed = "旧规则未必适合现在的你。可以质疑惯例，但要为自己的选择负责。",
    ),
    TarotCard(
        number = 6,
        roman = "VI",
        name = "恋人",
        englishName = "The Lovers",
        imageRes = R.drawable.tarot_the_lovers,
        keywords = listOf("选择", "连结", "价值"),
        upright = "一段关系或一个决定，需要你诚实面对真正在意的东西。选择也是一种承诺。",
        reversed = "犹豫不决或价值观冲突，让关系变得紧张。先想清楚你要什么。",
    ),
    TarotCard(
        number = 7,
        roman = "VII",
        name = "战车",
        englishName = "The Chariot",
        imageRes = R.drawable.tarot_the_chariot,
        keywords = listOf("意志", "前进", "胜利"),
        upright = "把注意力收束到一个目标，带着纪律向前推进，阻力会被行动化解。",
        reversed = "方向不明或用力过猛，容易在原地打转。先停下来校准目标。",
    ),
    TarotCard(
        number = 8,
        roman = "VIII",
        name = "正义",
        englishName = "Justice",
        imageRes = R.drawable.tarot_justice,
        keywords = listOf("公平", "真相", "因果"),
        upright = "按事实和原则做判断，该承担的责任不要回避。结果会对得起过程。",
        reversed = "偏见或侥幸心理影响判断。把情绪放到一边，重新审视证据。",
    ),
    TarotCard(
        number = 9,
        roman = "IX",
        name = "隐士",
        englishName = "The Hermit",
        imageRes = R.drawable.tarot_the_hermit,
        keywords = listOf("独处", "内省", "寻找"),
        upright = "暂时离开喧闹，独处会带来清晰的答案。放慢脚步，照亮自己的内心。",
        reversed = "过度封闭或逃避交流。独处之后，记得重新回到人群。",
    ),
    TarotCard(
        number = 10,
        roman = "X",
        name = "命运之轮",
        englishName = "Wheel of Fortune",
        imageRes = R.drawable.tarot_wheel_of_fortune,
        keywords = listOf("转机", "循环", "时机"),
        upright = "局势正在转动，顺势而为比硬扛更有效。抓住眼前的窗口期。",
        reversed = "事情暂时卡住，或重复旧的模式。接受低谷，同时为下一轮准备。",
    ),
    TarotCard(
        number = 11,
        roman = "XI",
        name = "力量",
        englishName = "Strength",
        imageRes = R.drawable.tarot_strength,
        keywords = listOf("勇气", "耐心", "温柔"),
        upright = "真正的力量不是强硬，而是能安住情绪，温和地处理棘手局面。",
        reversed = "自我怀疑或情绪失控。别急着证明自己，先恢复内在的稳定。",
    ),
    TarotCard(
        number = 12,
        roman = "XII",
        name = "倒吊人",
        englishName = "The Hanged Man",
        imageRes = R.drawable.tarot_the_hanged_man,
        keywords = listOf("暂停", "换位", "放下"),
        upright = "暂时停下来不是失败。换个角度看问题，等待会带来新的理解。",
        reversed = "无意义的拖延或自我牺牲。问自己：这份等待真的有必要吗？",
    ),
    TarotCard(
        number = 13,
        roman = "XIII",
        name = "死神",
        englishName = "Death",
        imageRes = R.drawable.tarot_death,
        keywords = listOf("结束", "转变", "新生"),
        upright = "一段阶段正在结束。允许旧的东西离开，腾出的空间会迎来新的开始。",
        reversed = "抗拒改变让痛苦延长。与其紧抓不放，不如承认它已经结束。",
    ),
    TarotCard(
        number = 14,
        roman = "XIV",
        name = "节制",
        englishName = "Temperance",
        imageRes = R.drawable.tarot_temperance,
        keywords = listOf("平衡", "融合", "耐心"),
        upright = "在两种需求之间寻找中间值，循序渐进地调和，比极端更有效。",
        reversed = "节奏失衡，或急于求成。先把生活的基本盘调回稳定。",
    ),
    TarotCard(
        number = 15,
        roman = "XV",
        name = "恶魔",
        englishName = "The Devil",
        imageRes = R.drawable.tarot_the_devil,
        keywords = listOf("束缚", "欲望", "阴影"),
        upright = "某种依赖或执念正在限制你。看清它带来的代价，才能决定是否挣脱。",
        reversed = "你开始意识到束缚并尝试松绑。小步离开旧习惯，就是进展。",
    ),
    TarotCard(
        number = 16,
        roman = "XVI",
        name = "高塔",
        englishName = "The Tower",
        imageRes = R.drawable.tarot_the_tower,
        keywords = listOf("突变", "瓦解", "真相"),
        upright = "突如其来的变化打破旧结构。虽然不舒服，但它会暴露真正需要重建的部分。",
        reversed = "你在勉强维持一个已经不稳固的局面。主动调整，胜过被动崩塌。",
    ),
    TarotCard(
        number = 17,
        roman = "XVII",
        name = "星星",
        englishName = "The Star",
        imageRes = R.drawable.tarot_the_star,
        keywords = listOf("希望", "疗愈", "指引"),
        upright = "经历低谷后，希望正在回来。保持柔软与信任，慢慢朝光的方向走。",
        reversed = "暂时失去信心或感到疲惫。先照顾好自己，希望不必一次点燃。",
    ),
    TarotCard(
        number = 18,
        roman = "XVIII",
        name = "月亮",
        englishName = "The Moon",
        imageRes = R.drawable.tarot_the_moon,
        keywords = listOf("迷雾", "潜意识", "不安"),
        upright = "信息并不完整，直觉和情绪都在放大。别急着下结论，等雾散一些。",
        reversed = "误解正在解除，或你选择面对一直回避的情绪。真相会让人轻松。",
    ),
    TarotCard(
        number = 19,
        roman = "XIX",
        name = "太阳",
        englishName = "The Sun",
        imageRes = R.drawable.tarot_the_sun,
        keywords = listOf("喜悦", "清晰", "成功"),
        upright = "状态明朗，事情有机会顺利推进。大方地享受成果，也把光分享出去。",
        reversed = "快乐被暂时遮住，或期待过高。降低一点标准，仍能找到值得高兴的事。",
    ),
    TarotCard(
        number = 20,
        roman = "XX",
        name = "审判",
        englishName = "Judgement",
        imageRes = R.drawable.tarot_judgement,
        keywords = listOf("觉醒", "复盘", "召唤"),
        upright = "适合回顾过去、做出总结，并回应内心真正的召唤。该翻篇的翻篇。",
        reversed = "沉溺于后悔或害怕评价。原谅当时的自己，才能走向下一步。",
    ),
    TarotCard(
        number = 21,
        roman = "XXI",
        name = "世界",
        englishName = "The World",
        imageRes = R.drawable.tarot_the_world,
        keywords = listOf("完成", "圆满", "整合"),
        upright = "一个周期走到终点。你有资格为完成的部分感到骄傲，然后准备新的旅程。",
        reversed = "收尾还差一步，或不愿结束。把最后的事情做完，比急着开启下一段更重要。",
    ),
)