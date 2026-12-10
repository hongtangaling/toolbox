package com.al.jmsearcher.feature.tool

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.al.jmsearcher.R
import com.al.jmsearcher.core.tool.LocalToolBackInterceptor
import com.al.jmsearcher.core.tool.ToolBackInterceptorState
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.tool.ToolRegistry

/**
 * 所有工具共用的页面骨架：统一的标题栏、返回键与错误兜底。
 * 具体工具只需要实现 [com.al.jmsearcher.core.tool.Tool.Content]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreen(
    toolId: String?,
    onBack: () -> Unit,
    onOpenTool: (String) -> Unit,
) {
    val tool = remember(toolId) { toolId?.let(ToolRegistry::find) }
    // 每个工具页持有自己的拦截状态：工具内部有子页面时，左上角返回先退回子页面上级。
    val backInterceptor = remember(toolId) { ToolBackInterceptorState() }

    CompositionLocalProvider(LocalToolBackInterceptor provides backInterceptor) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = tool?.metadata?.name ?: stringResource(R.string.app_name),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                val intercept = backInterceptor.onBack
                                if (intercept != null) intercept() else onBack()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
        ) { innerPadding ->
            if (tool == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.tool_not_found),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                tool.Content(
                    modifier = Modifier.padding(innerPadding),
                    navigator = ToolNavigator(onOpenTool),
                )
            }
        }
    }
}