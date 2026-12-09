package com.al.jmsearcher.core.tool

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 工具分类。枚举顺序即首页分组顺序，新增分类只需在此追加。
 *
 * 分类没有工具时会自动隐藏，不会出现空分组。
 */
enum class ToolCategory(
    val label: String,
    val icon: ImageVector,
) {
    TEXT("文本", Icons.Outlined.TextFields),
    CODEC("编码转换", Icons.Outlined.SwapHoriz),
    DEVELOPER("开发", Icons.Outlined.Code),
    TIME("时间", Icons.Outlined.Schedule),
    NETWORK("网络", Icons.Outlined.Language),
    DEVICE("设备", Icons.Outlined.Devices),
    ENTERTAINMENT("娱乐", Icons.Outlined.AutoAwesome),
    OTHER("其他", Icons.Outlined.Widgets),
}