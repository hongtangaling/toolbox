package com.al.jmsearcher.tools.entertainment.farm

import kotlin.math.abs

/**
 * 等距（isometric）农场布局。
 *
 * 地块按 [columns] × [rows] 排成菱形网格：列号增大向右下，行号增大向左下，
 * 屏幕坐标由 `column - row` 与 `column + row` 两个方向决定。
 * 绘制与点击共用同一套换算，保证看到哪块地就点到哪块地。
 *
 * 农场扩展时边长变大，地块会相应缩小；画布宽高比保持不变，
 * 顶部预留作物贴图的高度，底部预留土层厚度与投影。
 */
internal class FarmIsoLayout(
    val width: Float,
    val height: Float,
    val columns: Int = FarmState.MIN_GRID_SIZE,
    val rows: Int = columns,
) {

    /** 单块地顶面菱形的宽度；3×3 时整片农场的宽度正好是它的 3 倍。 */
    val tileWidth: Float = width * 2f / (columns + rows)

    val tileHeight: Float get() = tileWidth / 2f

    /** 顶面菱形相对中心的半宽与半高。 */
    val halfTileWidth: Float get() = tileWidth / 2f
    val halfTileHeight: Float get() = tileHeight / 2f

    /** 土层厚度，用来画出侧面，形成立体感。 */
    val blockDepth: Float = tileWidth * 0.12f

    /** 作物贴图的边长：以正方形绘制，底边对齐地块顶面中心。 */
    val cropSize: Float = tileWidth * 0.58f

    /** 顶面之间留出的缝隙比例，让每块地看起来是独立的土块。 */
    val tileGapRatio: Float = 0.045f

    /** 最靠后一块地的中心到画布顶部的距离。 */
    val topMargin: Float = height -
        (tileWidth * (columns + rows - 1) / 4f + blockDepth) -
        tileWidth * 0.04f

    fun centerX(column: Int, row: Int): Float =
        width / 2f + (column - row) * halfTileWidth

    fun centerY(column: Int, row: Int): Float =
        topMargin + (column + row) * halfTileHeight

    /**
     * 由远到近的绘制顺序：`column + row` 越小越靠后。
     *
     * 直接按斜线生成，避免大农场每次重绘都做一次 O(n log n) 排序。
     */
    fun drawOrder(): List<Int> {
        val order = ArrayList<Int>(columns * rows)
        for (sum in 0..(columns + rows - 2)) {
            val firstRow = maxOf(0, sum - columns + 1)
            val lastRow = minOf(rows - 1, sum)
            for (row in firstRow..lastRow) {
                order += row * columns + (sum - row)
            }
        }
        return order
    }

    /**
     * 找到点击位置对应的地块下标；没有命中时返回 null。
     *
     * 先检查所有地块的顶面菱形，再检查有作物地块上方的贴图区域：
     * 这样点作物的上半部分也能命中，同时作物的点击区域不会盖住相邻地块。
     * 两轮都按由近到远检查，重叠时前景地块优先。
     */
    fun tileAt(
        x: Float,
        y: Float,
        hasCrop: (Int) -> Boolean = { true },
    ): Int? {
        val order = drawOrder()
        order.asReversed().forEach { index ->
            if (isInsideTopFace(index, x, y)) return index
        }
        order.asReversed().forEach { index ->
            if (hasCrop(index) && isInsideCropArea(index, x, y)) return index
        }
        return null
    }

    private fun isInsideTopFace(index: Int, x: Float, y: Float): Boolean {
        val dx = x - centerX(index % columns, index / columns)
        val dy = y - centerY(index % columns, index / columns)
        return abs(dx) / halfTileWidth + abs(dy) / halfTileHeight <= 1f
    }

    private fun isInsideCropArea(index: Int, x: Float, y: Float): Boolean {
        val dx = x - centerX(index % columns, index / columns)
        val dy = y - centerY(index % columns, index / columns)
        return abs(dx) <= cropSize * 0.34f && dy in -cropSize..(tileHeight * 0.5f)
    }

    companion object {
        /** 画布宽高比：宽度 / 高度。数值由地块尺寸与作物高度推算而来。 */
        const val ASPECT_RATIO = 1.46f
    }
}