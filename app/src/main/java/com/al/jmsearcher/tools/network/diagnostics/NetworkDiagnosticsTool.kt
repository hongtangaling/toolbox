package com.al.jmsearcher.tools.network.diagnostics

import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip

/**
 * 网络诊断：DNS 查询（系统 DNS / DoH）、Ping、TCP 端口连通性与 HTTP 响应头。
 *
 * 只做用户主动发起的单目标检查，不进行批量扫描或隐蔽探测；
 * DoH 查询会把域名发送给所选解析服务商。
 */
object NetworkDiagnosticsTool : Tool {

    override val metadata = ToolMetadata(
        id = "net-diagnostics",
        name = "网络诊断",
        description = "DNS 查询、Ping、TCP 端口连通性与 HTTP 响应头",
        category = ToolCategory.NETWORK,
        icon = Icons.Outlined.Dns,
        keywords = listOf(
            "dns", "doh", "ping", "tcp", "port", "http", "header", "diagnose",
            "诊断", "网络", "解析", "域名", "响应头", "连通性", "延迟", "丢包",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val application = LocalContext.current.applicationContext as Application
        val viewModel: NetworkDiagnosticsViewModel = viewModel {
            NetworkDiagnosticsViewModel(application)
        }

        ToolBody(modifier) {
            IntroCard()

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiagnosticMode.entries.forEach { mode ->
                    ToolFilterChip(
                        selected = viewModel.mode == mode,
                        onClick = { viewModel.selectMode(mode) },
                        label = mode.label,
                    )
                }
            }

            when (viewModel.mode) {
                DiagnosticMode.DNS -> DnsSection(viewModel)
                DiagnosticMode.PING -> PingSection(viewModel)
                DiagnosticMode.PORT -> PortSection(viewModel)
                DiagnosticMode.HTTP -> HttpSection(viewModel)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = "DNS 查询会把域名发送给所选解析服务（系统 DNS 或 DoH 提供方）。" +
                    "Ping 依赖系统 ping 命令；目标过滤 ICMP 时，超时不一定代表主机离线。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun IntroCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "只诊断你拥有或获授权的网络与设备",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "这里只做单目标的解析、连通性与响应头检查，不进行批量扫描或隐蔽探测。" +
                    "请勿对未授权的公网目标持续探测。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DnsSection(viewModel: NetworkDiagnosticsViewModel) {
    OutlinedTextField(
        value = viewModel.dnsHost,
        onValueChange = viewModel::onDnsHostChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("域名") },
        placeholder = { Text("example.com 或 https://example.com") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Search,
        ),
        keyboardActions = KeyboardActions(onSearch = { viewModel.runDns() }),
    )

    Text(
        text = "记录类型",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DnsRecordType.entries.forEach { type ->
            ToolFilterChip(
                selected = viewModel.dnsType == type,
                onClick = { viewModel.selectDnsType(type) },
                label = type.label,
            )
        }
    }

    Text(
        text = "解析方式",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToolFilterChip(
            selected = !viewModel.useDoh,
            onClick = { viewModel.setDohEnabled(false) },
            label = "系统 DNS",
        )
        ToolFilterChip(
            selected = viewModel.useDoh,
            onClick = { viewModel.setDohEnabled(true) },
            label = "DoH",
        )
    }
    if (viewModel.useDoh) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DohProvider.entries.forEach { provider ->
                ToolFilterChip(
                    selected = viewModel.dohProvider == provider,
                    onClick = { viewModel.selectDohProvider(provider) },
                    label = provider.label,
                )
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = viewModel::runDns,
            enabled = viewModel.dnsHost.isNotBlank() &&
                viewModel.dnsState !is DnsQueryState.Loading,
        ) {
            Text(if (viewModel.dnsState is DnsQueryState.Loading) "查询中…" else "查询")
        }
        if (viewModel.dnsState is DnsQueryState.Loading) {
            TextButton(onClick = viewModel::stop) { Text("停止") }
        }
    }

    when (val state = viewModel.dnsState) {
        DnsQueryState.Idle -> HintText("输入域名，选择记录类型后查询。系统 DNS 使用当前网络的解析服务器。")
        DnsQueryState.Loading -> BusyCard("正在查询 ${viewModel.dnsType.label} 记录…")
        is DnsQueryState.Error -> ErrorCard(state.message)
        is DnsQueryState.Success -> DnsResultCard(state.result)
    }
}

@Composable
private fun PingSection(viewModel: NetworkDiagnosticsViewModel) {
    OutlinedTextField(
        value = viewModel.pingHost,
        onValueChange = viewModel::onPingHostChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("主机名或 IP") },
        placeholder = { Text("example.com 或 192.168.1.1") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { viewModel.runPing() }),
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(4, 8, 12).forEach { count ->
            ToolFilterChip(
                selected = viewModel.pingCount == count,
                onClick = { viewModel.selectPingCount(count) },
                label = "$count 次",
            )
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = viewModel::runPing,
            enabled = viewModel.pingHost.isNotBlank() &&
                viewModel.pingState !is PingState.Loading,
        ) {
            Text(if (viewModel.pingState is PingState.Loading) "Ping 中…" else "开始 Ping")
        }
        if (viewModel.pingState is PingState.Loading) {
            TextButton(onClick = viewModel::stop) { Text("停止") }
        }
    }

    when (val state = viewModel.pingState) {
        PingState.Idle -> HintText("使用系统 ping 命令发送 ICMP 回显请求；部分网络会过滤 ICMP。")
        PingState.Loading -> BusyCard("正在 Ping ${viewModel.pingHost.trim()}…")
        is PingState.Error -> ErrorCard(state.message)
        is PingState.Success -> PingResultCard(state.result)
    }
}

@Composable
private fun PortSection(viewModel: NetworkDiagnosticsViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = viewModel.portHost,
            onValueChange = viewModel::onPortHostChange,
            modifier = Modifier.weight(2f),
            label = { Text("主机名或 IP") },
            placeholder = { Text("example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
        )
        OutlinedTextField(
            value = viewModel.portText,
            onValueChange = viewModel::onPortTextChange,
            modifier = Modifier.weight(1f),
            label = { Text("端口") },
            placeholder = { Text("443") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { viewModel.runPortCheck() }),
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(80, 443, 22, 53, 3389).forEach { port ->
            ToolFilterChip(
                selected = viewModel.portText == port.toString(),
                onClick = { viewModel.onPortTextChange(port.toString()) },
                label = port.toString(),
            )
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = viewModel::runPortCheck,
            enabled = viewModel.portHost.isNotBlank() &&
                viewModel.portState !is PortCheckState.Loading,
        ) {
            Text(if (viewModel.portState is PortCheckState.Loading) "检查中…" else "检查连接")
        }
        if (viewModel.portState is PortCheckState.Loading) {
            TextButton(onClick = viewModel::stop) { Text("停止") }
        }
    }

    when (val state = viewModel.portState) {
        PortCheckState.Idle -> HintText(
            "一次只检查一个目标端口。连接成功表示端口开放；" +
                "连接被拒绝表示端口关闭；超时通常表示被防火墙过滤。",
        )
        PortCheckState.Loading -> BusyCard(
            "正在连接 ${viewModel.portHost.trim()}:${viewModel.portText}…",
        )
        is PortCheckState.Error -> ErrorCard(state.message)
        is PortCheckState.Success -> PortResultCard(state.result)
    }
}

@Composable
private fun HttpSection(viewModel: NetworkDiagnosticsViewModel) {
    OutlinedTextField(
        value = viewModel.httpUrl,
        onValueChange = viewModel::onHttpUrlChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("网址") },
        placeholder = { Text("https://example.com") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { viewModel.runHttpHeaders() }),
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = viewModel::runHttpHeaders,
            enabled = viewModel.httpUrl.isNotBlank() &&
                viewModel.httpState !is HttpHeaderState.Loading,
        ) {
            Text(if (viewModel.httpState is HttpHeaderState.Loading) "请求中…" else "获取响应头")
        }
        if (viewModel.httpState is HttpHeaderState.Loading) {
            TextButton(onClick = viewModel::stop) { Text("停止") }
        }
    }

    when (val state = viewModel.httpState) {
        HttpHeaderState.Idle -> HintText(
            "发送一次 GET 请求并读取状态码与响应头，不解析、不保存正文。",
        )
        HttpHeaderState.Loading -> BusyCard("正在请求 ${viewModel.httpUrl.trim()}…")
        is HttpHeaderState.Error -> ErrorCard(state.message)
        is HttpHeaderState.Success -> HttpResultCard(state.result)
    }
}

@Composable
private fun DnsResultCard(result: DnsLookupResult) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(result.type.label)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = result.domain,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "${result.resolver} · ${result.elapsedMillis} ms",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = rcodeLabel(result.rcode),
                style = MaterialTheme.typography.bodySmall,
                color = if (result.rcode == 0) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )

            if (result.answers.isEmpty()) {
                HintText("没有返回记录。可能是域名不存在、该类型没有记录，或被解析服务器过滤。")
            } else {
                result.answers.forEach { answer ->
                    AnswerRow(answer)
                }
            }
        }
    }
}

@Composable
private fun AnswerRow(answer: DnsAnswer) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(answer.typeLabel)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = answer.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "TTL ${answer.ttl}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SelectionContainer {
                Text(
                    text = answer.value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun PingResultCard(result: PingResult) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = result.host,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "发送 ${result.transmitted} · 接收 ${result.received} · " +
                    "丢包 ${formatPercent(result.lossPercent)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            val min = result.minMillis
            val avg = result.avgMillis
            val max = result.maxMillis
            if (avg != null) {
                Text(
                    text = buildString {
                        append("RTT 平均 ${formatMillis(avg)}")
                        if (min != null) append(" · 最小 ${formatMillis(min)}")
                        if (max != null) append(" · 最大 ${formatMillis(max)}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (result.output.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    SelectionContainer {
                        Text(
                            text = result.output,
                            modifier = Modifier
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortResultCard(result: PortCheckResult) {
    val color = when (result.status) {
        PortStatus.OPEN -> MaterialTheme.colorScheme.primaryContainer
        PortStatus.CLOSED -> MaterialTheme.colorScheme.surfaceContainerHighest
        PortStatus.TIMEOUT -> MaterialTheme.colorScheme.tertiaryContainer
        PortStatus.ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = RoundedCornerShape(10.dp), color = color) {
                Text(
                    text = result.status.label,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${result.host}:${result.port}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = buildString {
                        append(result.detail)
                        result.latencyMillis?.let { append(" · ${it} ms") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HttpResultCard(result: HttpHeaderResult) {
    val ok = result.code in 200..399
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (ok) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                ) {
                    Text(
                        text = "${result.code} ${result.message}".trim(),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${result.protocol} · ${result.elapsedMillis} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = result.finalUrl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (result.finalUrl != result.requestedUrl) {
                Text(
                    text = "请求地址：${result.requestedUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "响应头（${result.headers.size} 项）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                SelectionContainer {
                    Text(
                        text = result.headers.joinToString("\n") {
                            "${it.name}: ${it.value}"
                        },
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun BusyCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
            )
            Text(text = text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun formatPercent(value: Double): String =
    if (value % 1.0 == 0.0) "${value.toInt()}%" else String.format("%.1f%%", value)

private fun formatMillis(value: Double): String =
    if (value % 1.0 == 0.0) "${value.toInt()} ms" else String.format("%.2f ms", value)