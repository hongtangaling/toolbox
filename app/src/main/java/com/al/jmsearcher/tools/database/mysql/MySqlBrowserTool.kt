package com.al.jmsearcher.tools.database.mysql

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 数据库浏览：只读连接 MySQL / MariaDB，列出表并分页查看数据。
 *
 * 所有 SQL 都由应用生成，不提供任意语句输入；密码只保存在内存中。
 */
object MySqlBrowserTool : Tool {

    override val metadata = ToolMetadata(
        id = "mysql-browser",
        name = "数据库浏览",
        description = "只读连接 MySQL / MariaDB，查看表结构与数据",
        category = ToolCategory.DEVELOPER,
        icon = Icons.Outlined.Storage,
        keywords = listOf(
            "mysql", "mariadb", "database", "db", "sql", "jdbc", "table", "schema",
            "数据库", "只读", "表", "数据", "字段", "查看", "远程",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: MySqlBrowserViewModel = viewModel()
        BackHandler(enabled = viewModel.selectedTable != null) {
            if (viewModel.schemaOpen) viewModel.closeSchema() else viewModel.closeTable()
        }

        ToolBody(modifier) {
            IntroCard()

            if (viewModel.isConnected) {
                ConnectedCard(viewModel)
                val table = viewModel.selectedTable
                if (table == null) {
                    TablesCard(viewModel)
                } else {
                    TablePageCard(viewModel, table)
                }
            } else {
                if (viewModel.history.isNotEmpty()) {
                    HistoryCard(viewModel)
                }
                ConnectionFormCard(viewModel)
            }

            NotesCard()
        }
    }
}

@Composable
private fun IntroCard() {
    CardSurface {
        Text(
            text = "只读浏览远程数据库",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "使用只读账号连接 MySQL / MariaDB，查看表结构与数据。" +
                "连接信息可保存在本机，选择历史记录即可重连；密码默认不保存，" +
                "开启「记住密码」后使用系统 Keystore 加密存储。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryCard(viewModel: MySqlBrowserViewModel) {
    var showClearConfirm by remember { mutableStateOf(false) }
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "历史连接",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${viewModel.history.size} 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { showClearConfirm = true }) {
                Text("清空")
            }
        }
        Text(
            text = "点击记录可填入连接信息；已记住密码的记录会直接连接。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        viewModel.history.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            HistoryRow(
                entry = entry,
                onOpen = { viewModel.openHistory(entry) },
                onDelete = { viewModel.removeHistory(entry) },
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空历史连接？") },
            text = { Text("会删除本机保存的连接信息与已记住的密码，不影响数据库本身。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearHistory()
                        showClearConfirm = false
                    },
                ) {
                    Text("清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun HistoryRow(
    entry: MySqlConnectionHistory,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Storage,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.database,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val time = remember(entry.lastConnectedAt) {
                formatHistoryTime(entry.lastConnectedAt)
            }
            val detail = buildString {
                append(entry.user)
                append('@')
                append(entry.host)
                append(':')
                append(entry.port)
                append(if (entry.useSsl) " · SSL" else " · 未加密")
                if (entry.encryptedPassword != null) append(" · 已记住密码")
                if (time.isNotEmpty()) append(" · 上次 $time")
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "删除这条历史连接",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConnectionFormCard(viewModel: MySqlBrowserViewModel) {
    var showPassword by remember { mutableStateOf(false) }
    val passwordFocusRequester = remember { FocusRequester() }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(viewModel.passwordFocusRequest) {
        if (viewModel.passwordFocusRequest > 0) {
            passwordFocusRequester.requestFocus()
            bringIntoViewRequester.bringIntoView()
        }
    }
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Storage,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "连接 MySQL / MariaDB",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            OutlinedTextField(
                value = viewModel.host,
                onValueChange = viewModel::updateHost,
                modifier = Modifier.weight(1f),
                label = { Text("主机") },
                placeholder = { Text("192.168.1.10") },
                singleLine = true,
                enabled = !viewModel.connecting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
            )
            OutlinedTextField(
                value = viewModel.port,
                onValueChange = viewModel::updatePort,
                modifier = Modifier.width(104.dp),
                label = { Text("端口") },
                singleLine = true,
                enabled = !viewModel.connecting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
            )
        }

        OutlinedTextField(
            value = viewModel.database,
            onValueChange = viewModel::updateDatabase,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("数据库名") },
            placeholder = { Text("例如 toolbox_demo") },
            singleLine = true,
            enabled = !viewModel.connecting,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )

        OutlinedTextField(
            value = viewModel.user,
            onValueChange = viewModel::updateUser,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("账号") },
            placeholder = { Text("建议使用只有 SELECT 权限的账号") },
            singleLine = true,
            enabled = !viewModel.connecting,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )

        OutlinedTextField(
            value = viewModel.password,
            onValueChange = viewModel::updatePassword,
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoViewRequester)
                .focusRequester(passwordFocusRequester),
            label = { Text("密码") },
            singleLine = true,
            enabled = !viewModel.connecting,
            visualTransformation = if (showPassword) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        imageVector = if (showPassword) {
                            Icons.Outlined.VisibilityOff
                        } else {
                            Icons.Outlined.Visibility
                        },
                        contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { viewModel.connect() }),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "使用 SSL",
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = if (viewModel.useSsl) {
                        "加密传输；默认不校验证书链。"
                    } else {
                        "明文传输，密码可能被网络中的其他人窃听。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (viewModel.useSsl) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
            Switch(
                checked = viewModel.useSsl,
                onCheckedChange = viewModel::updateUseSsl,
                enabled = !viewModel.connecting,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "记住密码",
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = if (viewModel.rememberPassword) {
                        "使用 Android Keystore 加密后保存在本机；仅建议在个人设备上开启。"
                    } else {
                        "只保存连接信息，密码每次重新输入。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = viewModel.rememberPassword,
                onCheckedChange = viewModel::updateRememberPassword,
                enabled = !viewModel.connecting,
            )
        }

        Button(
            onClick = viewModel::connect,
            enabled = !viewModel.connecting && viewModel.host.isNotBlank() &&
                viewModel.database.isNotBlank() && viewModel.user.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (viewModel.connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text("正在连接…")
            } else {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("连接并读取表列表")
            }
        }

        viewModel.connectionError?.let { message ->
            ErrorCard(message)
        }
    }
}

@Composable
private fun ConnectedCard(viewModel: MySqlBrowserViewModel) {
    val info = viewModel.serverInfo ?: return
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "已连接",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = viewModel::disconnect) {
                Text("断开")
            }
        }
        Text(
            text = "服务器 ${info.version} · 数据库 ${info.database}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "账号 ${info.user} · " + if (info.usesSsl) "SSL 已加密" else "连接未加密",
            style = MaterialTheme.typography.bodySmall,
            color = if (info.usesSsl) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
}

@Composable
private fun TablesCard(viewModel: MySqlBrowserViewModel) {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.TableChart,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "表与视图",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (viewModel.tables.isNotEmpty()) {
                Text(
                    text = "${viewModel.tables.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = viewModel::refreshTables,
                enabled = !viewModel.loadingTables,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "刷新表列表",
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (viewModel.tables.isNotEmpty()) {
            OutlinedTextField(
                value = viewModel.tableFilter,
                onValueChange = viewModel::updateTableFilter,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("筛选表名或注释") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                singleLine = true,
            )
        }

        when {
            viewModel.loadingTables && viewModel.tables.isEmpty() -> {
                BusyRow("正在读取表列表…")
            }

            viewModel.tablesError != null -> {
                ErrorCard(viewModel.tablesError ?: "读取表列表失败")
                TextButton(onClick = viewModel::refreshTables) {
                    Text("重试")
                }
            }

            viewModel.filteredTables.isEmpty() -> {
                Text(
                    text = if (viewModel.tables.isEmpty()) {
                        "这个数据库里还没有表或视图。"
                    } else {
                        "没有匹配「${viewModel.tableFilter.trim()}」的表。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> {
                viewModel.filteredTables.forEachIndexed { index, table ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    TableListRow(
                        table = table,
                        onClick = { viewModel.openTable(table) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TableListRow(table: MySqlTable, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (table.isView) {
                Icons.Outlined.Visibility
            } else {
                Icons.Outlined.TableChart
            },
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = table.name,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = buildString {
                append(if (table.isView) "视图" else "表")
                table.estimatedRows?.let { append(" · 约 ${formatRowCount(it)} 行") }
                table.comment?.let { append(" · $it") }
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TablePageCard(viewModel: MySqlBrowserViewModel, table: MySqlTable) {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::closeTable) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回表列表",
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = table.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (table.isView) "视图 · 只读" else "表 · 只读",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = viewModel::toggleSchema) {
                Text(if (viewModel.schemaOpen) "数据" else "结构")
            }
            IconButton(
                onClick = {
                    if (viewModel.schemaOpen) viewModel.retrySchema() else viewModel.retryPage()
                },
                enabled = if (viewModel.schemaOpen) {
                    !viewModel.schemaLoading
                } else {
                    !viewModel.pageLoading
                },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = if (viewModel.schemaOpen) "刷新表结构" else "刷新当前页",
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (viewModel.schemaOpen) {
            SchemaContent(viewModel)
        } else {
            if (viewModel.pageLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            val page = viewModel.page
            when {
                page == null && viewModel.pageError != null -> {
                    ErrorCard(viewModel.pageError ?: "读取表数据失败")
                    TextButton(onClick = viewModel::retryPage) {
                        Text("重试")
                    }
                }

                page == null -> {
                    BusyRow("正在读取数据…")
                }

                else -> {
                    PageContent(
                        page = page,
                        onPrevious = viewModel::previousPage,
                        onNext = viewModel::nextPage,
                        onPageSizeChange = viewModel::updatePageSize,
                    )
                }
            }

            if (viewModel.page == null && viewModel.pageError == null && !viewModel.pageLoading) {
                Text(
                    text = "没有可展示的数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SchemaContent(viewModel: MySqlBrowserViewModel) {
    if (viewModel.schemaLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    when {
        viewModel.schemaError != null -> {
            ErrorCard(viewModel.schemaError ?: "读取表结构失败")
            TextButton(onClick = viewModel::retrySchema) {
                Text("重试")
            }
        }

        viewModel.schemaLoading && viewModel.schema.isEmpty() -> {
            BusyRow("正在读取表结构…")
        }

        viewModel.schema.isEmpty() -> {
            Text(
                text = "没有读取到字段信息。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        else -> {
            val primaryKey = viewModel.schema
                .filter { it.isPrimaryKey }
                .joinToString(", ") { it.name }
            Text(
                text = "${viewModel.schema.size} 列" +
                    if (primaryKey.isNotEmpty()) " · 主键 $primaryKey" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            viewModel.schema.forEachIndexed { index, column ->
                if (index > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                }
                SchemaRow(column)
            }
        }
    }
}

@Composable
private fun SchemaRow(column: MySqlSchemaColumn) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = column.name,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            when (column.key.uppercase(Locale.ROOT)) {
                "PRI" -> KeyBadge("PK")
                "UNI" -> KeyBadge("UNI")
                "MUL" -> KeyBadge("IDX")
            }
        }
        Text(
            text = column.typeName.lowercase(Locale.ROOT) +
                if (column.nullable) " · 可空" else " · 非空",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val details = buildList {
            column.defaultValue?.let { add("默认 ${it.ifEmpty { "''" }}") }
            column.extra?.let { add(it) }
            column.comment?.let { add(it) }
        }
        if (details.isNotEmpty()) {
            Text(
                text = details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun KeyBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun PageContent(
    page: MySqlPage,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPageSizeChange: (Int) -> Unit,
) {
    val rangeText = if (page.rows.isEmpty()) {
        "0 行"
    } else {
        "第 ${page.offset + 1}–${page.offset + page.rows.size} 行"
    }
    Text(
        text = "${page.columns.size} 列 · $rangeText" + if (page.hasMore) " · 还有更多" else "",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    PageSizeSelector(selected = page.pageSize, onSelect = onPageSizeChange)

    if (page.rows.isEmpty()) {
        Text(
            text = "这张表暂无数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        val tableWidth = (CELL_WIDTH_DP * page.columns.size).dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Row(modifier = Modifier.width(tableWidth)) {
                page.columns.forEach { column -> HeaderCell(column) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            page.rows.forEachIndexed { index, row ->
                Row(modifier = Modifier.width(tableWidth)) {
                    row.forEach { cell -> DataCell(cell) }
                }
                if (index != page.rows.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = page.offset > 0,
        ) {
            Text("上一页")
        }
        Text(
            text = "第 ${page.offset / page.pageSize + 1} 页",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = onNext,
            enabled = page.hasMore,
        ) {
            Text("下一页")
        }
    }
}

@Composable
private fun PageSizeSelector(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "每页",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PAGE_SIZE_OPTIONS.forEach { size ->
            FilterChip(
                selected = selected == size,
                onClick = { onSelect(size) },
                label = {
                    Text(
                        text = size.toString(),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
        }
    }
}

@Composable
private fun HeaderCell(column: MySqlColumn) {
    Column(
        modifier = Modifier
            .width(CELL_WIDTH)
            .heightIn(min = 40.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = column.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = column.typeName.lowercase(Locale.ROOT),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DataCell(cell: MySqlCell) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .width(CELL_WIDTH)
            .heightIn(min = 36.dp)
            .clickable { copyCellToClipboard(context, cell) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = cell.text,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontStyle = if (cell.isNull) FontStyle.Italic else FontStyle.Normal,
            color = if (cell.isNull) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun copyCellToClipboard(context: Context, cell: MySqlCell) {
    if (cell.isBinary) {
        Toast.makeText(context, "二进制内容不能作为文本复制", Toast.LENGTH_SHORT).show()
        return
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    if (clipboard == null) {
        Toast.makeText(context, "当前系统不支持剪贴板", Toast.LENGTH_SHORT).show()
        return
    }
    clipboard.setPrimaryClip(ClipData.newPlainText("单元格内容", cell.text))
    // Android 13 起系统会自己显示复制提示，避免重复弹两次。
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun BusyRow(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun NotesCard() {
    CardSurface {
        Text(
            text = "说明",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• 应用只执行 SHOW、SELECT 与 information_schema 查询，不提供任意 SQL 输入，" +
                "不会修改数据库内容。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 点击数据单元格可复制文本；二进制列只显示大小，不能作为文本复制。" +
                "表卡片右上角可在「数据」与「结构」之间切换，结构页显示字段类型、可空、" +
                "主键、默认值与注释。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 密码默认只保存在当前页面内存中，不会写入磁盘或日志；" +
                "开启「记住密码」后会用 Android Keystore 加密，随历史记录保存在本机。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 历史连接最多保留 8 条，只保存主机、端口、库名、账号与 SSL 选项；" +
                "可在历史记录里逐条删除或一键清空。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 建议使用只有 SELECT 权限的账号，并启用 SSL、通过内网或 VPN 访问；" +
                "不要把数据库端口直接暴露到公网。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• SSL 只加密传输，默认不校验证书链；表行数来自 information_schema，" +
                "InnoDB 大表为估算值。分页期间数据变化可能导致少量重复或遗漏。",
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

private fun formatRowCount(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.CHINA).format(value)

private fun formatHistoryTime(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
}

private val CELL_WIDTH = 148.dp
private const val CELL_WIDTH_DP = 148
private val PAGE_SIZE_OPTIONS = listOf(30, 50, 100)