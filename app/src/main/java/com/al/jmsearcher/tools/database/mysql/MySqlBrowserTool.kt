package com.al.jmsearcher.tools.database.mysql

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
 * 数据库浏览：连接 MySQL / MariaDB，查看表结构、数据与执行 SQL。
 *
 * 默认只读。写入需要显式开启「允许写入」，且每条 INSERT / UPDATE / DELETE
 * 都要在确认框里再次确认；表数据页的行级编辑只支持有主键的普通表。
 */
object MySqlBrowserTool : Tool {

    override val metadata = ToolMetadata(
        id = "mysql-browser",
        name = "数据库浏览",
        description = "连接 MySQL / MariaDB，查看表结构、数据与执行 SQL；写入需显式开启",
        category = ToolCategory.DEVELOPER,
        icon = Icons.Outlined.Storage,
        keywords = listOf(
            "mysql", "mariadb", "database", "db", "sql", "jdbc", "table", "schema",
            "query", "console", "数据库", "只读", "表", "数据", "字段", "查看", "远程",
            "查询", "命令行", "写入", "编辑", "新增", "修改", "删除", "insert", "update", "delete",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: MySqlBrowserViewModel = viewModel()
        BackHandler(
            enabled = viewModel.sqlConsoleOpen || viewModel.selectedTable != null,
        ) {
            when {
                viewModel.sqlConsoleOpen -> viewModel.closeSqlConsole()
                viewModel.schemaOpen -> viewModel.closeSchema()
                else -> viewModel.closeTable()
            }
        }

        ToolBody(modifier) {
            IntroCard()

            if (viewModel.isConnected) {
                ConnectedCard(viewModel)
                if (viewModel.sqlConsoleOpen) {
                    SqlConsoleCard(viewModel)
                } else {
                    val table = viewModel.selectedTable
                    if (table == null) {
                        TablesCard(viewModel)
                    } else {
                        TablePageCard(viewModel, table)
                    }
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
            text = "浏览远程数据库（默认只读）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "连接 MySQL / MariaDB 查看表结构、数据并执行 SQL。" +
                "写入默认关闭，开启后每条写语句仍需单独确认；表数据页的行级编辑" +
                "只支持有主键的普通表。连接信息可保存在本机，密码默认不保存，" +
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
            placeholder = { Text("只读浏览用 SELECT 账号；写入用最小权限账号") },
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
            val busyWriting = viewModel.rowSaving || viewModel.rowEditorLoading ||
                viewModel.rowEditLoading
            TextButton(
                onClick = viewModel::toggleSqlConsole,
                enabled = !busyWriting && !viewModel.sqlRunning,
            ) {
                Text(if (viewModel.sqlConsoleOpen) "浏览表" else "SQL 命令行")
            }
            TextButton(
                onClick = viewModel::disconnect,
                enabled = !busyWriting && !viewModel.sqlRunning,
            ) {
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
private fun SqlConsoleCard(viewModel: MySqlBrowserViewModel) {
    var showWriteEnableConfirm by remember { mutableStateOf(false) }
    val pending = viewModel.pendingSqlWrite
    var confirmWholeTable by remember(pending) { mutableStateOf(false) }

    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = viewModel::closeSqlConsole,
                enabled = !viewModel.sqlRunning,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "关闭 SQL 命令行",
                    modifier = Modifier.size(18.dp),
                )
            }
            Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "SQL 命令行",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (viewModel.sqlWriteEnabled) "允许写入" else "只读",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (viewModel.sqlWriteEnabled) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "允许写入",
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = if (viewModel.sqlWriteEnabled) {
                        "可执行单条 INSERT / UPDATE / DELETE；每条执行前仍需确认，关闭命令行会立即复位为只读。"
                    } else {
                        "默认关闭。开启后才能执行写语句，且每条写语句都会再次弹出确认。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (viewModel.sqlWriteEnabled) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Switch(
                checked = viewModel.sqlWriteEnabled,
                onCheckedChange = { checked ->
                    if (checked) {
                        showWriteEnableConfirm = true
                    } else {
                        viewModel.updateSqlWriteEnabled(false)
                    }
                },
                enabled = !viewModel.sqlRunning,
            )
        }

        TerminalConsole(viewModel)
    }

    if (showWriteEnableConfirm) {
        AlertDialog(
            onDismissRequest = { showWriteEnableConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("开启 SQL 写入？") },
            text = {
                Text(
                    "开启后可以执行单条 INSERT / UPDATE / DELETE，会真实修改数据库。" +
                        "每条写语句执行前仍会单独确认；关闭命令行、断开连接或关闭开关都会立即复位。" +
                        "请确认已备份数据，并使用只授予必要权限的账号。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSqlWriteEnabled(true)
                        showWriteEnableConfirm = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("开启写入")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWriteEnableConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (pending != null) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelSqlWrite() },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("确认执行${writeKindLabel(pending.kind)}？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "这条语句会真实修改数据库，且写入无法通过本工具撤销。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = pending.sql,
                            modifier = Modifier
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                        )
                    }
                    if (pending.missingWhere) {
                        ErrorCard(
                            "未检测到 WHERE 条件。这条语句可能修改或删除整张表的数据，" +
                                "服务器端的 sql_safe_updates 也可能直接拒绝执行。",
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { confirmWholeTable = !confirmWholeTable }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = confirmWholeTable,
                                onCheckedChange = null,
                            )
                            Text(
                                text = "我确认要对整张表执行此操作",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Text(
                        "执行时使用显式事务；出现错误会回滚。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmSqlWrite,
                    enabled = !pending.missingWhere || confirmWholeTable,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("执行写入")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelSqlWrite) {
                    Text("取消")
                }
            },
        )
    }
}

private fun writeKindLabel(kind: SqlWriteKind): String = when (kind) {
    SqlWriteKind.Insert -> "新增"
    SqlWriteKind.Update -> "修改"
    SqlWriteKind.Delete -> "删除"
}

/**
 * 终端风格的 SQL 命令行。
 *
 * 命令和输出按执行顺序追加在同一个黑色窗口里，像真正的终端一样保留历史；
 * 输入框按 Enter 直接执行，Shift+Enter 换行。右上角可以把整个终端放大成
 * 横屏全屏，退出全屏后恢复原来的屏幕方向。
 */
@Composable
private fun TerminalConsole(viewModel: MySqlBrowserViewModel) {
    var expanded by remember { mutableStateOf(false) }

    TerminalTheme {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = TerminalBackground,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, TerminalBorder),
        ) {
            TerminalPane(
                viewModel = viewModel,
                expanded = false,
                onToggleExpanded = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (expanded) {
        TerminalFullscreenDialog(
            viewModel = viewModel,
            onDismiss = { expanded = false },
        )
    }
}

@Composable
private fun TerminalFullscreenDialog(
    viewModel: MySqlBrowserViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
            ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (activity != null) activity.requestedOrientation = previous
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        TerminalTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = TerminalBackground) {
                TerminalPane(
                    viewModel = viewModel,
                    expanded = true,
                    onToggleExpanded = onDismiss,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun TerminalPane(
    viewModel: MySqlBrowserViewModel,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val database = viewModel.serverInfo?.database.orEmpty()
    val transcript = viewModel.sqlTranscript
    val transcriptScroll = rememberScrollState()
    val promptFontSize = if (expanded) 15.sp else 13.sp
    val promptLineHeight = if (expanded) 22.sp else 19.sp

    // 每次追加命令或结果后滚到底部，保持“最新输出在下方”的终端习惯。
    LaunchedEffect(transcript) {
        withFrameNanos { }
        transcriptScroll.animateScrollTo(transcriptScroll.maxValue)
    }

    Column(
        modifier = modifier.padding(
            horizontal = 12.dp,
            vertical = if (expanded) 8.dp else 10.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (expanded) 6.dp else 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TerminalWindowDot(Color(0xFFFF5F57))
            Spacer(Modifier.width(6.dp))
            TerminalWindowDot(Color(0xFFFEBC2E))
            Spacer(Modifier.width(6.dp))
            TerminalWindowDot(Color(0xFF28C840))
            Spacer(Modifier.weight(1f))
            Text(
                text = "mysql@${database.ifEmpty { "?" }} — SQL 命令行",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = TerminalDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (expanded) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (viewModel.sqlWriteEnabled) "WRITE" else "READ ONLY",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (viewModel.sqlWriteEnabled) TerminalAmber else TerminalDim,
                )
            }
            IconButton(
                onClick = onToggleExpanded,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (expanded) {
                        Icons.Outlined.FullscreenExit
                    } else {
                        Icons.Outlined.Fullscreen
                    },
                    contentDescription = if (expanded) "退出全屏" else "放大横屏显示",
                    modifier = Modifier.size(18.dp),
                    tint = TerminalDim,
                )
            }
        }

        HorizontalDivider(color = TerminalBorder)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (expanded) {
                        Modifier.weight(1f)
                    } else {
                        Modifier.heightIn(max = 340.dp)
                    },
                )
                .verticalScroll(transcriptScroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (transcript.isEmpty()) {
                TerminalLine("-- 已连接 ${database.ifEmpty { "?" }}", TerminalDim)
                TerminalLine("-- 输入 SQL 后按 Enter 运行，Shift+Enter 换行", TerminalDim)
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    transcript.forEach { entry ->
                        TranscriptEntry(entry = entry)
                    }
                }
            }
        }

        HorizontalDivider(color = TerminalBorder)

        if (expanded) {
            // 横屏高度有限：按钮和输入框放在同一行，不再单独占用一整行。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "mysql>",
                    fontFamily = FontFamily.Monospace,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    color = TerminalGreen,
                )
                Spacer(Modifier.width(8.dp))
                TerminalSqlField(
                    viewModel = viewModel,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    minHeight = 40.dp,
                    placeholder = "-- 输入 SQL · Enter 运行 · Shift+Enter 换行",
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                if (viewModel.sqlRunning) {
                    TerminalAction(
                        label = "■ 停止",
                        color = TerminalAmber,
                        enabled = true,
                        onClick = viewModel::stopSql,
                    )
                } else {
                    TerminalAction(
                        label = "▶ 运行",
                        color = TerminalGreen,
                        enabled = viewModel.sqlText.isNotBlank(),
                        onClick = viewModel::runSql,
                    )
                    TerminalAction(
                        label = "清屏",
                        color = TerminalDim,
                        enabled = viewModel.sqlText.isNotEmpty() || transcript.isNotEmpty(),
                        onClick = viewModel::clearSql,
                    )
                }
            }

            viewModel.sqlError?.let { message ->
                TerminalLine("ERROR  $message", TerminalRed)
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "mysql>",
                    fontFamily = FontFamily.Monospace,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    color = TerminalGreen,
                )
                Spacer(Modifier.width(8.dp))
                TerminalSqlField(
                    viewModel = viewModel,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    minHeight = 76.dp,
                    placeholder = "-- Enter 运行 · Shift+Enter 换行\n" +
                        "-- 例：SELECT * FROM users LIMIT 10",
                    modifier = Modifier.weight(1f),
                )
            }

            viewModel.sqlError?.let { message ->
                TerminalLine("ERROR  $message", TerminalRed)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TerminalAction(
                    label = if (viewModel.sqlRunning) "执行中…" else "▶ 运行",
                    color = TerminalGreen,
                    enabled = !viewModel.sqlRunning && viewModel.sqlText.isNotBlank(),
                    onClick = viewModel::runSql,
                )
                if (viewModel.sqlRunning) {
                    TerminalAction(
                        label = "■ 停止",
                        color = TerminalAmber,
                        enabled = true,
                        onClick = viewModel::stopSql,
                    )
                } else {
                    TerminalAction(
                        label = "清屏",
                        color = TerminalDim,
                        enabled = viewModel.sqlText.isNotEmpty() || transcript.isNotEmpty(),
                        onClick = viewModel::clearSql,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (viewModel.sqlWriteEnabled) "WRITE" else "READ ONLY",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (viewModel.sqlWriteEnabled) TerminalAmber else TerminalDim,
                )
            }

            HorizontalDivider(color = TerminalBorder)

            Text(
                text = if (viewModel.sqlWriteEnabled) {
                    "-- Enter 运行 · Shift+Enter 换行 · 右上角放大横屏\n" +
                        "-- 单条 SELECT / SHOW / DESCRIBE / EXPLAIN / INSERT / UPDATE / DELETE\n" +
                        "-- 拒绝 DDL、多语句、IGNORE、ON DUPLICATE KEY UPDATE、系统库、加锁查询和 OUTFILE\n" +
                        "-- UPDATE / DELETE 无 WHERE 需勾选整表确认；服务器启用 sql_safe_updates\n" +
                        "-- 最多 $MY_SQL_QUERY_ROW_LIMIT 行 · $MY_SQL_QUERY_TIMEOUT_SECONDS 秒超时"
                } else {
                    "-- Enter 运行 · Shift+Enter 换行 · 右上角放大横屏\n" +
                        "-- 只读：单条 SELECT / SHOW / DESCRIBE / EXPLAIN，支持 JOIN 与子查询\n" +
                        "-- 最多 $MY_SQL_QUERY_ROW_LIMIT 行 · $MY_SQL_QUERY_TIMEOUT_SECONDS 秒超时"
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 15.sp,
                color = TerminalDim.copy(alpha = 0.75f),
            )
        }
    }
}

/** 终端输入框：Enter 运行、Shift+Enter 换行，软键盘发送键同样可运行。 */
@Composable
private fun TerminalSqlField(
    viewModel: MySqlBrowserViewModel,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    minHeight: Dp,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = viewModel.sqlText,
        onValueChange = viewModel::updateSqlText,
        modifier = modifier
            .heightIn(min = minHeight)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key != Key.Enter && event.key != Key.NumPadEnter) {
                    return@onPreviewKeyEvent false
                }
                // Shift+Enter 交给输入框换行，其余 Enter 直接执行。
                if (event.isShiftPressed) {
                    false
                } else {
                    if (!viewModel.sqlRunning && viewModel.sqlText.isNotBlank()) {
                        viewModel.runSql()
                    }
                    true
                }
            },
        enabled = !viewModel.sqlRunning,
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize,
            lineHeight = lineHeight,
            color = TerminalText,
        ),
        cursorBrush = SolidColor(TerminalGreen),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Send,
        ),
        keyboardActions = KeyboardActions(
            onSend = {
                if (!viewModel.sqlRunning && viewModel.sqlText.isNotBlank()) {
                    viewModel.runSql()
                }
            },
        ),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.fillMaxWidth()) {
                if (viewModel.sqlText.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        color = TerminalDim.copy(alpha = 0.6f),
                    )
                }
                innerTextField()
            }
        },
    )
}

/** 终端里的一条命令及其输出，按执行顺序从上往下排列。 */
@Composable
private fun TranscriptEntry(entry: MySqlConsoleEntry) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "mysql>",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = TerminalGreen,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.sql,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = TerminalText,
            )
        }
        when (entry.state) {
            MySqlConsoleEntryState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.5.dp,
                        color = TerminalAmber,
                    )
                    Spacer(Modifier.width(8.dp))
                    TerminalLine("执行中…", TerminalAmber)
                }
            }

            MySqlConsoleEntryState.Error -> {
                TerminalLine("ERROR  ${entry.error ?: "执行失败"}", TerminalRed)
            }

            MySqlConsoleEntryState.Success -> {
                entry.writeResult?.let { result ->
                    TerminalLine(
                        "OK  影响 ${result.affectedRows} 行 · ${result.elapsedMs} ms",
                        TerminalGreen,
                    )
                    TerminalLine(
                        if (result.generatedKeys.isEmpty()) {
                            "已提交，表列表与当前页已刷新"
                        } else {
                            "生成的主键：${result.generatedKeys.joinToString(", ")}"
                        },
                        TerminalDim,
                    )
                }
                entry.result?.let { result -> QueryResultContent(result) }
            }
        }
    }
}

/** 从 Compose 的 Context 找到宿主 Activity，用于切换全屏方向。 */
private fun Context.findActivity(): Activity? {
    var context: Context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

@Composable
private fun TerminalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TerminalGreen,
            onPrimary = Color(0xFF04120A),
            secondary = TerminalAmber,
            onSecondary = Color(0xFF1A1206),
            background = TerminalBackground,
            onBackground = TerminalText,
            surface = TerminalBackground,
            onSurface = TerminalText,
            surfaceVariant = TerminalPanel,
            onSurfaceVariant = TerminalDim,
            error = TerminalRed,
            errorContainer = Color(0xFF3B1D1F),
            onErrorContainer = Color(0xFFFFD9DB),
            outline = TerminalBorder,
            outlineVariant = TerminalBorder,
        ),
        content = content,
    )
}

@Composable
private fun TerminalWindowDot(color: Color) {
    Surface(
        modifier = Modifier.size(9.dp),
        shape = RoundedCornerShape(50),
        color = color,
    ) {}
}

@Composable
private fun TerminalLine(text: String, color: Color) {
    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = color,
    )
}

@Composable
private fun TerminalAction(
    label: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            contentColor = color,
            disabledContentColor = color.copy(alpha = 0.35f),
        ),
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private val TerminalBackground = Color(0xFF0B0F0D)
private val TerminalPanel = Color(0xFF121A16)
private val TerminalBorder = Color(0xFF2A3A32)
private val TerminalText = Color(0xFFD8E6DD)
private val TerminalDim = Color(0xFF8AA396)
private val TerminalGreen = Color(0xFF58E08A)
private val TerminalAmber = Color(0xFFF5C76A)
private val TerminalRed = Color(0xFFFF7A7A)

@Composable
private fun QueryResultContent(result: MySqlQueryResult) {
    val rowText = when {
        result.rows.isEmpty() -> "0 行"
        result.truncated -> "前 ${result.rows.size} 行（结果更多）"
        else -> "${result.rows.size} 行"
    }
    Text(
        text = "${result.columns.size} 列 · $rowText · ${result.elapsedMs} ms",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    MySqlDataGrid(columns = result.columns, rows = result.rows)
    if (result.rows.isEmpty()) {
        Text(
            text = "查询没有返回数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (result.truncated) {
        Text(
            text = "结果超过 ${MY_SQL_QUERY_ROW_LIMIT} 行，仅显示前 ${MY_SQL_QUERY_ROW_LIMIT} 行。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    var showEnableEditConfirm by remember { mutableStateOf(false) }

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
                    text = when {
                        table.isView -> "视图 · 只读"
                        viewModel.rowEditingEnabled -> "表 · 行编辑已开启"
                        else -> "表 · 只读"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (viewModel.rowEditingEnabled) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            TextButton(
                onClick = viewModel::toggleSchema,
                enabled = !viewModel.rowSaving,
            ) {
                Text(if (viewModel.schemaOpen) "数据" else "结构")
            }
            IconButton(
                onClick = {
                    if (viewModel.schemaOpen) viewModel.retrySchema() else viewModel.retryPage()
                },
                enabled = if (viewModel.schemaOpen) {
                    !viewModel.schemaLoading && !viewModel.rowSaving
                } else {
                    !viewModel.pageLoading && !viewModel.rowSaving
                },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = if (viewModel.schemaOpen) "刷新表结构" else "刷新当前页",
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        viewModel.rowWriteMessage?.let { message ->
            SuccessCard(
                title = message,
                detail = "行级写入使用参数化 SQL，修改和删除要求恰好影响 1 行；已刷新当前页。",
                onDismiss = viewModel::clearRowWriteMessage,
            )
        }

        if (viewModel.schemaOpen) {
            SchemaContent(viewModel)
        } else {
            if (!table.isView) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (viewModel.rowEditingEnabled) {
                        OutlinedButton(
                            onClick = viewModel::openInsertRow,
                            enabled = !viewModel.rowSaving && !viewModel.pageLoading &&
                                !viewModel.rowEditorLoading,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("新增行")
                        }
                        TextButton(
                            onClick = viewModel::disableRowEditing,
                            enabled = !viewModel.rowSaving,
                        ) {
                            Text("退出编辑")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { showEnableEditConfirm = true },
                            enabled = !viewModel.rowEditLoading && !viewModel.pageLoading,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("开启行编辑")
                        }
                    }
                }
            }

            if (viewModel.rowEditLoading) {
                BusyRow("正在检查主键与字段…")
            }
            if (viewModel.rowSaving) {
                BusyRow("正在写入数据库…")
            }
            viewModel.rowEditError?.let { message -> ErrorCard(message) }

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
                        rowEditingEnabled = viewModel.rowEditingEnabled,
                        rowKeys = page.rowKeys,
                        actionsEnabled = !viewModel.rowSaving && !viewModel.pageLoading,
                        onEditRow = viewModel::openEditRow,
                        onDeleteRow = viewModel::requestDeleteRow,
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

    if (showEnableEditConfirm) {
        AlertDialog(
            onDismissRequest = { showEnableEditConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("开启行级编辑？") },
            text = {
                Text(
                    "开启后可以在数据页新增、修改、删除行，所有这些操作都会真实修改数据库。" +
                        "写操作使用参数化 SQL，修改和删除必须恰好影响 1 行，否则回滚。" +
                        "仅支持有主键的普通表，视图和无主键表会被拒绝。" +
                        "请确认已备份数据，并使用只授予必要权限的账号。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEnableEditConfirm = false
                        viewModel.enableRowEditing()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("开启编辑")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEnableEditConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    RowEditorDialog(viewModel)
    DeleteRowDialog(viewModel)
}

@Composable
private fun RowEditorDialog(viewModel: MySqlBrowserViewModel) {
    val editor = viewModel.rowEditor ?: return
    val isInsert = editor.mode == MySqlRowEditMode.Insert
    AlertDialog(
        onDismissRequest = { viewModel.closeRowEditor() },
        title = {
            Text(if (isInsert) "新增一行 · ${editor.tableName}" else "编辑一行 · ${editor.tableName}")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "只会提交修改过的字段；更新和删除使用主键定位，必须恰好影响 1 行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                editor.fields.forEachIndexed { index, field ->
                    RowFieldEditor(
                        field = field,
                        enabled = !viewModel.rowSaving,
                        onValueChange = { value -> viewModel.updateRowField(index, value) },
                        onNullChange = { checked -> viewModel.toggleRowFieldNull(index, checked) },
                    )
                }
                editor.note?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                viewModel.rowEditorError?.let { message -> ErrorCard(message) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = viewModel::submitRowEditor,
                enabled = !viewModel.rowSaving,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                Text(
                    when {
                        viewModel.rowSaving -> "保存中…"
                        isInsert -> "新增"
                        else -> "保存修改"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = viewModel::closeRowEditor,
                enabled = !viewModel.rowSaving,
            ) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun RowFieldEditor(
    field: MySqlFormField,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onNullChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = field.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = field.typeName.lowercase(Locale.ROOT) + if (field.nullable) "" else " · 非空",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = if (field.isNull) "" else field.value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled && !field.isNull,
            placeholder = {
                if (field.isNull) {
                    Text("NULL")
                } else if (field.defaultValue != null) {
                    Text("留空使用默认值：${field.defaultValue.take(60)}")
                }
            },
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
            ),
            singleLine = field.value.length < 80,
            minLines = 1,
            maxLines = if (field.value.length < 80) 1 else 4,
        )
        if (field.nullable) {
            Row(
                modifier = Modifier.clickable(enabled = enabled) {
                    onNullChange(!field.isNull)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = field.isNull,
                    onCheckedChange = null,
                    enabled = enabled,
                )
                Text(
                    text = "设为 NULL",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DeleteRowDialog(viewModel: MySqlBrowserViewModel) {
    val keys = viewModel.pendingDeleteKeys ?: return
    if (keys.isEmpty()) return
    AlertDialog(
        onDismissRequest = { viewModel.cancelDeleteRow() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text("删除这一行？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将按主键删除 1 行数据，操作不可撤销。")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = viewModel.pendingDeleteLabel,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                }
                Text(
                    "如果目标行已被其他人修改或删除，删除会失败并回滚。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = viewModel::confirmDeleteRow,
                enabled = !viewModel.rowSaving,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(if (viewModel.rowSaving) "删除中…" else "删除")
            }
        },
        dismissButton = {
            TextButton(
                onClick = viewModel::cancelDeleteRow,
                enabled = !viewModel.rowSaving,
            ) {
                Text("取消")
            }
        },
    )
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
    rowEditingEnabled: Boolean,
    rowKeys: List<List<MySqlRowKey>>,
    actionsEnabled: Boolean,
    onEditRow: (Int) -> Unit,
    onDeleteRow: (Int) -> Unit,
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
    PageSizeSelector(
        selected = page.pageSize,
        enabled = actionsEnabled,
        onSelect = onPageSizeChange,
    )

    if (rowEditingEnabled) {
        val missingKeys = page.rows.indices.any { rowKeys.getOrNull(it).isNullOrEmpty() }
        Text(
            text = "行编辑已开启：点击操作列可修改或删除单行；新增使用表头上方的「新增行」。" +
                if (missingKeys) "部分行缺少可用主键，操作按钮已禁用。" else "",
            style = MaterialTheme.typography.bodySmall,
            color = if (missingKeys) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }

    if (page.rows.isEmpty()) {
        Text(
            text = "这张表暂无数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        MySqlDataGrid(
            columns = page.columns,
            rows = page.rows,
            rowEditing = rowEditingEnabled,
            rowActionsEnabled = actionsEnabled,
            canActOnRow = { index -> rowKeys.getOrNull(index)?.isNotEmpty() == true },
            onEditRow = onEditRow,
            onDeleteRow = onDeleteRow,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = actionsEnabled && page.offset > 0,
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
            enabled = actionsEnabled && page.hasMore,
        ) {
            Text("下一页")
        }
    }
}

/** 表浏览和 SQL 查询共用的横向滚动数据表格。 */
@Composable
private fun MySqlDataGrid(
    columns: List<MySqlColumn>,
    rows: List<List<MySqlCell>>,
    rowEditing: Boolean = false,
    rowActionsEnabled: Boolean = true,
    canActOnRow: (Int) -> Boolean = { true },
    onEditRow: (Int) -> Unit = {},
    onDeleteRow: (Int) -> Unit = {},
) {
    if (columns.isEmpty()) return
    val tableWidth = CELL_WIDTH * columns.size + if (rowEditing) ACTION_WIDTH else 0.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        Row(modifier = Modifier.width(tableWidth)) {
            columns.forEach { column -> HeaderCell(column) }
            if (rowEditing) ActionHeaderCell()
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        rows.forEachIndexed { index, row ->
            Row(modifier = Modifier.width(tableWidth)) {
                row.forEach { cell -> DataCell(cell) }
                if (rowEditing) {
                    RowActionCell(
                        enabled = rowActionsEnabled && canActOnRow(index),
                        onEdit = { onEditRow(index) },
                        onDelete = { onDeleteRow(index) },
                    )
                }
            }
            if (index != rows.lastIndex) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
        }
    }
}

@Composable
private fun ActionHeaderCell() {
    Column(
        modifier = Modifier
            .width(ACTION_WIDTH)
            .heightIn(min = 40.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "操作",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "单行",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RowActionCell(
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    Row(
        modifier = Modifier
            .width(ACTION_WIDTH)
            .heightIn(min = 36.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onEdit,
            enabled = enabled,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "编辑这一行",
                modifier = Modifier.size(18.dp),
                tint = tint,
            )
        }
        IconButton(
            onClick = onDelete,
            enabled = enabled,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "删除这一行",
                modifier = Modifier.size(18.dp),
                tint = if (enabled) MaterialTheme.colorScheme.error else tint,
            )
        }
    }
}

@Composable
private fun PageSizeSelector(
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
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
                enabled = enabled,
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
            text = buildString {
                append(column.typeName.lowercase(Locale.ROOT))
                // 多表查询时标出来源表，方便区分同名列。
                column.sourceTable?.let { table ->
                    append(" · ")
                    append(table)
                }
            },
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
private fun SuccessCard(
    title: String,
    detail: String,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (onDismiss != null) {
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        }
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
            text = "• SQL 命令行默认只读，只允许单条 SELECT / SHOW / DESCRIBE / EXPLAIN。" +
                "开启「允许写入」后才可执行单条 INSERT / UPDATE / DELETE，且每条执行前都会再次确认。" +
                "多语句、DDL、IGNORE、ON DUPLICATE KEY UPDATE、系统库、加锁查询和 INTO OUTFILE " +
                "都会被拒绝；查询单次最多 ${MY_SQL_QUERY_ROW_LIMIT} 行、" +
                "${MY_SQL_QUERY_TIMEOUT_SECONDS} 秒超时。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 写语句使用显式事务，服务器会话启用 sql_safe_updates = 1，出错会回滚。" +
                "UPDATE / DELETE 未检测到 WHERE 时，需要额外勾选「整表操作」确认；" +
                "关闭 SQL 命令行、关闭写入开关或断开连接都会立即复位为只读。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 表数据页可开启行编辑：仅支持有主键的普通表，视图和无主键表会被拒绝。" +
                "新增、修改、删除都使用参数化 SQL，以完整主键定位；修改和删除必须恰好影响 1 行，" +
                "否则回滚。自动递增、数据库生成、on update 与二进制字段不会放进表单。",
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
            text = "• 建议只读浏览时使用只有 SELECT 权限的账号；确需写入时，单独使用只授予" +
                "目标表 INSERT / UPDATE / DELETE 权限的账号，并先备份数据。" +
                "启用 SSL、通过内网或 VPN 访问，不要把数据库端口直接暴露到公网。",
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
private val ACTION_WIDTH = 104.dp
private val PAGE_SIZE_OPTIONS = listOf(30, 50, 100)