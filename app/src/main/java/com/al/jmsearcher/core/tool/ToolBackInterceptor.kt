package com.al.jmsearcher.core.tool

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * 工具标题栏返回键的拦截状态。
 *
 * 工具内部有自己的子页面时（例如娱乐场大厅进入某个游戏），
 * 通过 [ToolBackInterceptor] 注册回调，标题栏左上角返回会先回到子页面的上一级，
 * 而不是直接退出工具。
 */
class ToolBackInterceptorState {
    /** 非 null 表示子页面拦截返回；由 ToolScreen 在点击时读取。 */
    internal var onBack: (() -> Unit)? = null
}

internal val LocalToolBackInterceptor = compositionLocalOf<ToolBackInterceptorState?> { null }

/**
 * 在当前工具内注册标题栏返回拦截。
 *
 * [enabled] 为 true 时，左上角返回先执行 [onBack]；为 false 时恢复默认的退出工具行为。
 * 状态由所在工具的 ToolScreen 持有，离开该工具后自动失效。
 */
@Composable
fun ToolBackInterceptor(enabled: Boolean, onBack: () -> Unit) {
    val state = LocalToolBackInterceptor.current ?: return
    val latestOnBack by rememberUpdatedState(onBack)
    SideEffect {
        state.onBack = if (enabled) latestOnBack else null
    }
}