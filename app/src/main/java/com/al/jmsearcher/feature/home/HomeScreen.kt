package com.al.jmsearcher.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.al.jmsearcher.R
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolRegistry
import com.al.jmsearcher.ui.components.ToolCard

/**
 * 首页：搜索 + 最近使用 + 收藏 + 按分类分组的工具网格。
 *
 * 工具全部来自 [ToolRegistry]，本文件不包含任何具体工具的知识。
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenTool: (String) -> Unit,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val recentIds by viewModel.recentIds.collectAsStateWithLifecycle()

    val normalizedQuery = query.trim()
    val searchResults = remember(normalizedQuery) {
        if (normalizedQuery.isEmpty()) emptyList() else ToolRegistry.search(normalizedQuery)
    }
    val recentTools = remember(recentIds) { recentIds.mapNotNull(ToolRegistry::find) }
    val favoriteTools = remember(favoriteIds) {
        ToolRegistry.all.filter { it.metadata.id in favoriteIds }
    }

    val recentTitle = stringResource(R.string.section_recent)
    val favoritesTitle = stringResource(R.string.section_favorites)
    val searchTitle = stringResource(R.string.section_search_results)
    val emptyResultsText = stringResource(R.string.empty_search_results)

    LazyVerticalGrid(
        // 132dp 可保证 360dp 宽度下稳定两列，宽屏自动增加列数
        columns = GridCells.Adaptive(minSize = 132.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "home_header") {
            HomeHeader(query = query, onQueryChange = viewModel::setQuery)
        }

        if (normalizedQuery.isNotEmpty()) {
            if (searchResults.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty_results") {
                    EmptyState(emptyResultsText)
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }, key = "search_header") {
                    SectionHeader(title = searchTitle, count = searchResults.size)
                }
                toolItems(
                    tools = searchResults,
                    keyPrefix = "search",
                    favoriteIds = favoriteIds,
                    onOpenTool = onOpenTool,
                    onToggleFavorite = viewModel::toggleFavorite,
                )
            }
        } else {
            if (recentTools.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "recent_header") {
                    SectionHeader(title = recentTitle, count = recentTools.size)
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "recent_row") {
                    HorizontalToolRow(
                        tools = recentTools,
                        favoriteIds = favoriteIds,
                        onOpenTool = onOpenTool,
                        onToggleFavorite = viewModel::toggleFavorite,
                    )
                }
            }

            if (favoriteTools.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "favorite_header") {
                    SectionHeader(title = favoritesTitle, count = favoriteTools.size)
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "favorite_row") {
                    HorizontalToolRow(
                        tools = favoriteTools,
                        favoriteIds = favoriteIds,
                        onOpenTool = onOpenTool,
                        onToggleFavorite = viewModel::toggleFavorite,
                    )
                }
            }

            ToolCategory.entries.forEach { category ->
                toolSection(
                    title = category.label,
                    tools = ToolRegistry.all.filter { it.metadata.category == category },
                    keyPrefix = category.name,
                    favoriteIds = favoriteIds,
                    onOpenTool = onOpenTool,
                    onToggleFavorite = viewModel::toggleFavorite,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(query: String, onQueryChange: (String) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Build,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.home_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        SearchField(query = query, onQueryChange = onQueryChange)
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = {
            Text(
                text = stringResource(R.string.search_hint),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        leadingIcon = {
            Icon(Icons.Outlined.Search, contentDescription = null)
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_clear_search),
                    )
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(20.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun SectionHeader(title: String, count: Int? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun HorizontalToolRow(
    tools: List<Tool>,
    favoriteIds: Set<String>,
    onOpenTool: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        tools.forEach { tool ->
            item(key = tool.metadata.id) {
                ToolCard(
                    tool = tool,
                    isFavorite = tool.metadata.id in favoriteIds,
                    onClick = { onOpenTool(tool.metadata.id) },
                    onToggleFavorite = { onToggleFavorite(tool.metadata.id) },
                    modifier = Modifier
                        .width(156.dp)
                        .height(156.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun LazyGridScope.toolSection(
    title: String,
    tools: List<Tool>,
    keyPrefix: String,
    favoriteIds: Set<String>,
    onOpenTool: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    if (tools.isEmpty()) return

    item(span = { GridItemSpan(maxLineSpan) }, key = "${keyPrefix}_header") {
        SectionHeader(title = title, count = tools.size)
    }
    toolItems(
        tools = tools,
        keyPrefix = keyPrefix,
        favoriteIds = favoriteIds,
        onOpenTool = onOpenTool,
        onToggleFavorite = onToggleFavorite,
    )
}

private fun LazyGridScope.toolItems(
    tools: List<Tool>,
    keyPrefix: String,
    favoriteIds: Set<String>,
    onOpenTool: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    items(
        items = tools,
        key = { tool -> "${keyPrefix}_${tool.metadata.id}" },
    ) { tool ->
        ToolCard(
            tool = tool,
            isFavorite = tool.metadata.id in favoriteIds,
            onClick = { onOpenTool(tool.metadata.id) },
            onToggleFavorite = { onToggleFavorite(tool.metadata.id) },
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp),
        )
    }
}