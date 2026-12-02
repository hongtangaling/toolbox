package com.al.jmsearcher.core.tool

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 一个工具的静态信息。
 *
 * 新增工具时只需要提供这里的元数据，首页的分类、搜索、收藏都依赖它，
 * 不需要改动首页代码。
 */
@Immutable
data class ToolMetadata(
    /** 全局唯一 id，用于导航、收藏与最近使用记录，建议使用 kebab-case。 */
    val id: String,
    val name: String,
    val description: String,
    val category: ToolCategory,
    val icon: ImageVector,
    /** 额外的搜索关键词（中英文均可），用于首页搜索。 */
    val keywords: List<String> = emptyList(),
)

/**
 * 工具箱中所有工具实现的统一契约。
 *
 * 约定：
 * - [Content] 只负责工具主体，标题栏、返回、内边距由 ToolScreen 提供；
 * - 工具内的业务逻辑尽量拆到独立类/函数中，保持可单元测试；
 * - 跨工具跳转通过 [ToolNavigator] 完成，而不是直接操作 NavController。
 */
interface Tool {
    val metadata: ToolMetadata

    @Composable
    fun Content(modifier: Modifier, navigator: ToolNavigator)
}

/** 工具内部发起跨工具跳转的入口。 */
fun interface ToolNavigator {
    fun openTool(toolId: String)
}