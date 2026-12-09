package com.al.jmsearcher.tools.entertainment.fireworks

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** 上升中的烟花弹，到达 [explodeY] 或速度归零时炸开。 */
internal class FireworkRocket(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val explodeY: Float,
    val color: Color,
    val trailColor: Color,
)

/** 爆炸后的单个火星，带上一帧位置用于绘制拖尾。 */
internal class FireworkSpark(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    val maxLife: Float,
    val color: Color,
    val sizePx: Float,
    val gravity: Float,
    val drag: Float,
    val phase: Float,
) {
    var previousX: Float = x
    var previousY: Float = y
}

/** 爆炸瞬间扩散的冲击波圆环。 */
internal class FireworkRing(
    val x: Float,
    val y: Float,
    var radius: Float,
    var life: Float,
    val maxLife: Float,
    val color: Color,
)

/** 固定夜空中的背景星点，按帧缓慢闪烁。 */
internal class FireworkStar(
    val x: Float,
    val y: Float,
    val radiusPx: Float,
    val alpha: Float,
    val phase: Float,
)

/**
 * 烟花的物理与粒子管理。
 *
 * 只负责位置、速度与生命周期，绘制交给 Compose 的 DrawScope；
 * 所有粒子都限制在内存中，不依赖任何图片或音频素材。
 */
internal class FireworksEngine(
    private val random: Random = Random.Default,
) {

    var width: Float = 0f
        private set
    var height: Float = 0f
        private set
    var density: Float = 1f
        private set
    var autoEnabled: Boolean = true

    val rockets = mutableListOf<FireworkRocket>()
    val sparks = mutableListOf<FireworkSpark>()
    val rings = mutableListOf<FireworkRing>()
    val stars = mutableListOf<FireworkStar>()

    private var autoTimer = 0f
    private var autoInterval = 0.9f

    private val minDim: Float
        get() = minOf(width, height).takeIf { it > 0f } ?: 1f

    private val rocketGravity: Float
        get() = minDim * ROCKET_GRAVITY_FACTOR

    /**
     * 画布尺寸变化时同步坐标系。
     *
     * 首次布局只生成星空；之后（例如旋转屏幕）会清空旧粒子，
     * 避免它们停留在已经失效的坐标上。
     */
    fun resize(width: Float, height: Float, density: Float = this.density) {
        val changed = width != this.width || height != this.height
        if (!changed) {
            this.density = density
            return
        }
        if (this.width > 0f && this.height > 0f) {
            rockets.clear()
            sparks.clear()
            rings.clear()
        }
        this.width = width
        this.height = height
        this.density = density
        seedStars()
        if (autoEnabled) autoTimer = autoInterval * 0.35f
    }

    /** 从底部发射一枚烟花，在点击位置附近炸开。 */
    fun launchAt(targetX: Float, targetY: Float) {
        if (width <= 0f || height <= 0f) return
        val color = PALETTE[random.nextInt(PALETTE.size)]
        val startX = (targetX + (random.nextFloat() - 0.5f) * width * 0.10f)
            .coerceIn(width * 0.06f, width * 0.94f)
        val startY = height + density * 12f
        val explodeY = targetY.coerceIn(height * 0.08f, height * 0.78f)
        val gravity = rocketGravity
        val rise = (startY - explodeY).coerceAtLeast(height * 0.15f)
        val vy = -sqrt(2f * gravity * rise) * (0.97f + random.nextFloat() * 0.06f)
        val duration = (-vy / gravity).coerceAtLeast(0.2f)
        val vx = (targetX - startX) / duration

        rockets += FireworkRocket(
            x = startX,
            y = startY,
            vx = vx,
            vy = vy,
            explodeY = explodeY,
            color = color,
            trailColor = lerp(color, Color.White, 0.65f),
        )
        if (rockets.size > MAX_ROCKETS) rockets.removeAt(0)
    }

    /** 自动模式：随机位置发射，偶尔追加一枚形成双响。 */
    fun launchAuto() {
        if (width <= 0f) return
        val x = width * (0.12f + random.nextFloat() * 0.76f)
        val y = height * (0.10f + random.nextFloat() * 0.52f)
        launchAt(x, y)
        if (random.nextFloat() < 0.25f) {
            launchAt(
                (x + (random.nextFloat() - 0.5f) * width * 0.30f).coerceIn(0f, width),
                y * 0.8f,
            )
        }
    }

    /** 齐放：横向铺开连续发射多枚，作为一次小型压轴。 */
    fun launchFinale() {
        if (width <= 0f) return
        repeat(FINALE_ROCKETS) { index ->
            val x = width * (
                0.08f + (index + 0.5f) / FINALE_ROCKETS * 0.84f +
                    (random.nextFloat() - 0.5f) * 0.06f
                )
            val y = height * (0.10f + random.nextFloat() * 0.45f)
            launchAt(x, y)
        }
    }

    /** 打开自动模式时调用，让下一帧立即发射，而不是等满一个间隔。 */
    fun requestAutoLaunch() {
        autoTimer = autoInterval
    }

    fun clear() {
        rockets.clear()
        sparks.clear()
        rings.clear()
        autoTimer = 0f
    }

    /** 推进一帧，[dtSeconds] 会被限制在 0–50ms，避免切回前台时粒子瞬移。 */
    fun update(dtSeconds: Float) {
        if (width <= 0f || height <= 0f) return
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        if (dt <= 0f) return

        if (autoEnabled) {
            autoTimer += dt
            if (autoTimer >= autoInterval) {
                autoTimer = 0f
                autoInterval = 0.65f + random.nextFloat() * 0.85f
                launchAuto()
            }
        } else {
            autoTimer = 0f
        }

        updateRockets(dt)
        updateSparks(dt)
        updateRings(dt)
        trimSparks()
    }

    private fun updateRockets(dt: Float) {
        val iterator = rockets.iterator()
        while (iterator.hasNext()) {
            val rocket = iterator.next()
            rocket.x += rocket.vx * dt
            rocket.y += rocket.vy * dt
            rocket.vy += rocketGravity * dt

            // 尾焰：每帧在弹体附近留下一点火星。
            if (sparks.size < MAX_FIREWORK_SPARKS) {
                sparks += FireworkSpark(
                    x = rocket.x + (random.nextFloat() - 0.5f) * density * 1.4f,
                    y = rocket.y + (random.nextFloat() - 0.5f) * density * 1.4f,
                    vx = (random.nextFloat() - 0.5f) * density * 6f,
                    vy = density * (4f + random.nextFloat() * 10f),
                    life = 0.22f + random.nextFloat() * 0.16f,
                    maxLife = 0.38f,
                    color = rocket.trailColor,
                    sizePx = density * (0.7f + random.nextFloat() * 0.7f),
                    gravity = 0f,
                    drag = 1.4f,
                    phase = random.nextFloat() * TWO_PI,
                )
            }

            val exploded = rocket.y <= rocket.explodeY || rocket.vy >= 0f
            if (exploded) {
                iterator.remove()
                explode(rocket.x, rocket.y, rocket.color)
            } else if (rocket.y < -height * 0.15f) {
                iterator.remove()
            }
        }
    }

    private fun updateSparks(dt: Float) {
        val iterator = sparks.iterator()
        while (iterator.hasNext()) {
            val spark = iterator.next()
            spark.previousX = spark.x
            spark.previousY = spark.y
            val damping = exp(-spark.drag * dt)
            spark.vx *= damping
            spark.vy = spark.vy * damping + spark.gravity * dt
            spark.x += spark.vx * dt
            spark.y += spark.vy * dt
            spark.life -= dt
            if (spark.life <= 0f) iterator.remove()
        }
    }

    private fun updateRings(dt: Float) {
        val iterator = rings.iterator()
        while (iterator.hasNext()) {
            val ring = iterator.next()
            ring.radius += minDim * 0.55f * dt
            ring.life -= dt
            if (ring.life <= 0f) iterator.remove()
        }
    }

    private fun trimSparks() {
        if (sparks.size > MAX_FIREWORK_SPARKS) {
            sparks.subList(0, sparks.size - MAX_FIREWORK_SPARKS).clear()
        }
    }

    private fun explode(x: Float, y: Float, color: Color) {
        rings += FireworkRing(
            x = x,
            y = y,
            radius = density * 2f,
            life = RING_LIFE,
            maxLife = RING_LIFE,
            color = color,
        )

        val baseSpeed = minDim * (0.13f + random.nextFloat() * 0.05f)
        val gravity = minDim * 0.16f
        when (random.nextInt(4)) {
            0 -> ringBurst(x, y, color, baseSpeed, gravity)
            1 -> peonyBurst(x, y, color, baseSpeed, gravity)
            2 -> willowBurst(x, y)
            else -> dualBurst(x, y, color, baseSpeed, gravity)
        }
    }

    /** 整齐的圆环：所有火星速度接近一致。 */
    private fun ringBurst(x: Float, y: Float, color: Color, baseSpeed: Float, gravity: Float) {
        repeat(64) { index ->
            val angle = index / 64f * TWO_PI
            val speed = baseSpeed * (0.96f + random.nextFloat() * 0.08f)
            addSpark(
                x = x,
                y = y,
                angle = angle,
                speed = speed,
                life = 1.5f + random.nextFloat() * 0.5f,
                color = color,
                sizeDp = 1.5f,
                gravity = gravity,
                drag = 1.0f,
            )
        }
    }

    /** 经典牡丹：速度随机，炸成一个饱满的球。 */
    private fun peonyBurst(x: Float, y: Float, color: Color, baseSpeed: Float, gravity: Float) {
        repeat(92) {
            val angle = random.nextFloat() * TWO_PI
            val speed = baseSpeed * (0.25f + 0.75f * sqrt(random.nextFloat()))
            addSpark(
                x = x,
                y = y,
                angle = angle,
                speed = speed,
                life = 1.2f + random.nextFloat() * 0.8f,
                color = color,
                sizeDp = 1.3f + random.nextFloat() * 1.1f,
                gravity = gravity,
                drag = 1.1f,
            )
        }
    }

    /** 垂柳：金色、下落更明显、停留更久。 */
    private fun willowBurst(x: Float, y: Float) {
        repeat(58) {
            val angle = random.nextFloat() * TWO_PI
            val speed = minDim * (0.06f + random.nextFloat() * 0.06f)
            addSpark(
                x = x,
                y = y,
                angle = angle,
                speed = speed,
                life = 2.0f + random.nextFloat() * 0.8f,
                color = WILLOW_GOLD,
                sizeDp = 1.6f,
                gravity = minDim * 0.26f,
                drag = 0.7f,
            )
        }
    }

    /** 双色环：颜色交错，层次更丰富。 */
    private fun dualBurst(x: Float, y: Float, color: Color, baseSpeed: Float, gravity: Float) {
        val second = PALETTE[(PALETTE.indexOf(color) + 3) % PALETTE.size]
        repeat(2) { ring ->
            val ringColor = if (ring == 0) color else second
            val offset = if (ring == 0) 0f else TWO_PI / 96f
            repeat(48) { index ->
                val angle = index / 48f * TWO_PI + offset
                addSpark(
                    x = x,
                    y = y,
                    angle = angle,
                    speed = baseSpeed * (0.85f + ring * 0.18f),
                    life = 1.4f + random.nextFloat() * 0.6f,
                    color = ringColor,
                    sizeDp = 1.5f,
                    gravity = gravity,
                    drag = 1.0f,
                )
            }
        }
    }

    private fun addSpark(
        x: Float,
        y: Float,
        angle: Float,
        speed: Float,
        life: Float,
        color: Color,
        sizeDp: Float,
        gravity: Float,
        drag: Float,
    ) {
        sparks += FireworkSpark(
            x = x,
            y = y,
            vx = cos(angle) * speed,
            vy = sin(angle) * speed,
            life = life,
            maxLife = life,
            color = color,
            sizePx = density * sizeDp,
            gravity = gravity,
            drag = drag,
            phase = random.nextFloat() * TWO_PI,
        )
    }

    private fun seedStars() {
        stars.clear()
        if (width <= 0f || height <= 0f) return
        repeat(88) {
            stars += FireworkStar(
                x = random.nextFloat() * width,
                y = random.nextFloat() * height * 0.86f,
                radiusPx = density * (0.5f + random.nextFloat() * 1.1f),
                alpha = 0.14f + random.nextFloat() * 0.48f,
                phase = random.nextFloat() * TWO_PI,
            )
        }
    }

    companion object {
        const val MAX_FIREWORK_SPARKS = 1800
        private const val MAX_ROCKETS = 18
        private const val FINALE_ROCKETS = 7
        private const val ROCKET_GRAVITY_FACTOR = 1.25f
        private const val RING_LIFE = 0.42f
        private const val TWO_PI = (Math.PI * 2).toFloat()
        private val WILLOW_GOLD = Color(0xFFFFD98A)
        private val PALETTE = listOf(
            Color(0xFFFFD166),
            Color(0xFFFF6B6B),
            Color(0xFF4ECDC4),
            Color(0xFF7BDFF2),
            Color(0xFFB39DDB),
            Color(0xFFFFB347),
            Color(0xFFFF8FAB),
            Color(0xFFF9F871),
            Color(0xFF9AE6B4),
            Color(0xFFE0AAFF),
        )
    }
}