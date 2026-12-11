package com.al.jmsearcher.tools.time

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import java.util.TimeZone
import kotlinx.coroutines.delay

/**
 * 时间工具箱：时间戳与日期互转、两个日期的间隔。
 *
 * 逻辑全部在 [TimeModels]，这里只负责界面。
 */
object TimeTool : Tool {

    override val metadata = ToolMetadata(
        id = "time-toolbox",
        name = "时间工具箱",
        description = "时间戳与日期互转，算两个日期相隔多久",
        category = ToolCategory.TIME,
        icon = Icons.Outlined.AccessTime,
        keywords = listOf(
            "时间戳", "timestamp", "unix", "epoch", "日期", "时区", "utc", "iso",
            "天数", "日期差", "工作日", "time",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        var mode by rememberSaveable { mutableStateOf(TimeMode.TO_DATE) }
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        var timestampInput by rememberSaveable { mutableStateOf("") }
        var dateInput by rememberSaveable { mutableStateOf("") }
        var fromInput by rememberSaveable { mutableStateOf("") }
        var toInput by rememberSaveable { mutableStateOf("") }

        // 顶部“当前时间”每秒跟一次，复制按钮才不用再点刷新
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000)
            }
        }

        ToolBody(modifier) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeMode.entries.forEach { entry ->
                    ToolFilterChip(
                        selected = mode == entry,
                        onClick = { mode = entry },
                        label = entry.label,
                    )
                }
            }

            Text(
                text = mode.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (mode) {
                TimeMode.TO_DATE -> TimestampToDate(now, timestampInput, onInputChange = { timestampInput = it })
                TimeMode.TO_TIMESTAMP -> DateToTimestamp(now, dateInput, onInputChange = { dateInput = it })
                TimeMode.SPAN -> SpanBetween(
                    now = now,
                    from = fromInput,
                    to = toInput,
                    onFromChange = { fromInput = it },
                    onToChange = { toInput = it },
                )
            }
        }
    }
}

private enum class TimeMode(val label: String, val description: String) {
    TO_DATE("时间戳", "把时间戳换算成日期时间，同时给出 UTC 与 ISO 8601"),
    TO_TIMESTAMP("日期", "把日期时间换算成秒与毫秒时间戳，点输入框右侧的日历直接选日期"),
    SPAN("相隔天数", "算两个日期隔了多少天，含首尾与工作日"),
}

@Composable
private fun TimestampToDate(now: Long, input: String, onInputChange: (String) -> Unit) {
    val outcome = remember(input) { if (input.isBlank()) null else parseTimestamp(input) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.weight(1f),
            label = { Text("时间戳") },
            placeholder = { Text("1700000000") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = { onInputChange((now / 1_000L).toString()) }) {
            Text("现在")
        }
    }

    val parsed = outcome?.getOrNull()
    when {
        outcome == null -> ClockCard(
            view = remember(now) { clockView(now) },
            caption = "当前时间 · 输入时间戳后按位数自动识别单位",
        )

        parsed == null -> Text(
            text = outcome.exceptionOrNull()?.message.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )

        else -> ClockCard(
            view = clockView(parsed.millis),
            caption = if (parsed.isDecimal) {
                "按小数秒识别"
            } else {
                "按 ${parsed.digits} 位识别为${parsed.unit.label}"
            },
        )
    }

    Text(
        text = "识别规则：10 位及以下为秒，13 位为毫秒，16 位为微秒，19 位为纳秒；带小数点按秒的小数部分处理。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateToTimestamp(now: Long, input: String, onInputChange: (String) -> Unit) {
    val outcome = remember(input) { if (input.isBlank()) null else parseDateTime(input) }
    val parsedMillis = outcome?.getOrNull()
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = input,
        onValueChange = onInputChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("日期时间") },
        placeholder = { Text("2026-12-11 16:41:59") },
        singleLine = true,
        isError = outcome?.isFailure == true,
        trailingIcon = {
            IconButton(onClick = { pickingDate = true }) {
                Icon(
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = "从日历选日期",
                )
            }
        },
    )

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { pickingTime = true }) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("选时间")
        }
        TextButton(onClick = { onInputChange(clockView(now).localDateTime) }) {
            Text("现在")
        }
        if (input.isNotEmpty()) {
            TextButton(onClick = { onInputChange("") }) {
                Text("清空")
            }
        }
    }

    when {
        outcome == null -> ClockCard(
            view = remember(now) { clockView(now) },
            caption = "当前时间 · 上面的日期会换算成时间戳",
        )

        outcome.isFailure -> Text(
            text = outcome.exceptionOrNull()?.message.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )

        else -> ClockCard(
            view = clockView(outcome.getOrThrow()),
            caption = "按本机时区 ${TimeZone.getDefault().id} 解释",
        )
    }

    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = dayStartUtcMillis(parsedMillis ?: now),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { picked ->
                            // 选日期只换日期，原来填过的时间保留
                            val timePart = parsedMillis?.let { timePartOf(it) } ?: "00:00"
                            onInputChange("${dateTextOfUtcMillis(picked)} $timePart")
                        }
                        pickingDate = false
                    },
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text("取消") }
            },
        ) {
            DatePicker(state = state)
        }
    }

    if (pickingTime) {
        val initialTime = remember { timePartOf(parsedMillis ?: System.currentTimeMillis()) }
        val timeState = rememberTimePickerState(
            initialHour = hourOfTimeText(initialTime),
            initialMinute = minuteOfTimeText(initialTime),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text("选择时间") },
            text = {
                // 表盘塞进 AlertDialog 会被压扁、内外两圈数字叠在一起，
                // 这里用两个数字框，宽度不受对话框限制，精确到分钟也更省事。
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TimeInput(state = timeState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val datePart = parsedMillis?.let { datePartOf(it) } ?: datePartOf(now)
                        onInputChange("$datePart %02d:%02d".format(timeState.hour, timeState.minute))
                        pickingTime = false
                    },
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingTime = false }) { Text("取消") }
            },
        )
    }

    Text(
        text = "也可以直接手打：2026-12-11 16:41:59 / 2026-12-11 / 2026/12/11 16:41 / 2026年12月11日 / 2026-12-11T16:41:59+08:00 / …Z",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpanBetween(
    now: Long,
    from: String,
    to: String,
    onFromChange: (String) -> Unit,
    onToChange: (String) -> Unit,
) {
    val fromMillis = remember(from) { if (from.isBlank()) null else parseDateTime(from) }
    val toMillis = remember(to) { if (to.isBlank()) null else parseDateTime(to) }
    var pickingTarget by remember { mutableStateOf<SpanTarget?>(null) }

    OutlinedTextField(
        value = from,
        onValueChange = onFromChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("起始日期") },
        placeholder = { Text("2026-01-01") },
        singleLine = true,
        isError = fromMillis?.isFailure == true,
        trailingIcon = {
            IconButton(onClick = { pickingTarget = SpanTarget.FROM }) {
                Icon(
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = "从日历选起始日期",
                )
            }
        },
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = to,
            onValueChange = onToChange,
            modifier = Modifier.weight(1f),
            label = { Text("结束日期") },
            placeholder = { Text("2027-01-01") },
            singleLine = true,
            isError = toMillis?.isFailure == true,
            trailingIcon = {
                IconButton(onClick = { pickingTarget = SpanTarget.TO }) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = "从日历选结束日期",
                    )
                }
            },
        )
        Spacer(Modifier.width(10.dp))
        OutlinedButton(
            onClick = {
                val temp = from
                onFromChange(to)
                onToChange(temp)
            },
            enabled = from.isNotBlank() || to.isNotBlank(),
        ) {
            Icon(
                imageVector = Icons.Outlined.SwapVert,
                contentDescription = "对调两个日期",
                modifier = Modifier.size(18.dp),
            )
        }
    }

    TextButton(onClick = { onToChange(clockView(now).localDateTime.substringBefore(' ')) }) {
        Text("结束日期设为今天")
    }

    val start = fromMillis?.getOrNull()
    val end = toMillis?.getOrNull()
    if (start != null && end != null) {
        val span = dateSpan(start, end)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (span.days == 0L) "同一天" else "相隔 ${span.absDays} 天",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = buildString {
                        append("含首尾 ${span.inclusiveDays} 天")
                        if (span.absDays >= 7) append(" · ${span.weeks} 周 ${span.remainderDays} 天")
                        if (span.weekdays >= 0) append(" · 其中工作日 ${span.weekdays} 天")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (span.isReverse) {
                    Text(
                        text = "结束日期早于起始日期，结果取绝对值",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    } else if (fromMillis?.isFailure != true && toMillis?.isFailure != true) {
        Text(
            text = "填好两个日期，立刻算出相隔天数与工作日",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val target = pickingTarget
    if (target != null) {
        val source = if (target == SpanTarget.FROM) fromMillis?.getOrNull() else toMillis?.getOrNull()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = dayStartUtcMillis(source ?: now),
        )
        DatePickerDialog(
            onDismissRequest = { pickingTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { picked ->
                            val text = dateTextOfUtcMillis(picked)
                            if (target == SpanTarget.FROM) onFromChange(text) else onToChange(text)
                        }
                        pickingTarget = null
                    },
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingTarget = null }) { Text("取消") }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

private enum class SpanTarget { FROM, TO }

@Composable
private fun ClockCard(view: ClockView, caption: String?) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = view.localDateTime,
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${view.zoneLabel} · ${view.weekday} · ${view.relative}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { copyToClipboard(context, view.localDateTime) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "复制时间",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            InfoLine("UTC", view.utcDateTime)
            InfoLine("ISO 8601", view.isoDateTime)
            InfoLine("秒", view.seconds.toString())
            InfoLine("毫秒", view.millis.toString())

            if (caption != null) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            modifier = Modifier.width(64.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
}
