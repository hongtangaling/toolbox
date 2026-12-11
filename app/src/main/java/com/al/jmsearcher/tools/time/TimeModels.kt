package com.al.jmsearcher.tools.time

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * 时间工具的纯逻辑层：时间戳解析、日期解析、日期描述与区间统计。
 *
 * 全部只用 [java.util] 的 API——minSdk 24 上 `java.time` 需要 API 26 才能跑，
 * 这里不引入 desugaring，保证老机器也能用。
 */

/** 时间戳位数决定的单位。 */
enum class TimestampUnit(val label: String, val hint: String) {
    SECONDS("秒", "10 位及以下按秒"),
    MILLIS("毫秒", "11–13 位按毫秒"),
    MICROS("微秒", "14–16 位按微秒"),
    NANOS("纳秒", "17 位及以上按纳秒"),
}

/** 一次时间戳解析的结果。 */
data class TimestampParse(
    val millis: Long,
    val unit: TimestampUnit,
    val digits: Int,
    val isDecimal: Boolean = false,
)

/** 同一个时刻的多种写法。 */
data class ClockView(
    val millis: Long,
    val localDateTime: String,
    val zoneLabel: String,
    val utcDateTime: String,
    val isoDateTime: String,
    val weekday: String,
    val relative: String,
) {
    val seconds: Long get() = Math.floorDiv(millis, 1_000L)
}

/** 两个日期之间的间隔。 */
data class DateSpan(
    val days: Long,
    val inclusiveDays: Long,
    val weeks: Long,
    val remainderDays: Long,
    /** 含首尾的工作日数量；日期跨度超过 100 年时返回 -1。 */
    val weekdays: Long,
) {
    val isReverse: Boolean get() = days < 0
    val absDays: Long get() = abs(days)
}

class TimeInputException(message: String) : IllegalArgumentException(message)

private const val DAY_MILLIS = 86_400_000L

/* ---------------------------------------------------------------- 时间戳 */

/**
 * 解析用户输入的时间戳。
 *
 * 规则：去掉空格、逗号、下划线后必须全是数字（允许前导负号，用于 1970 年之前）；
 * 位数决定单位；带小数点时按“秒 + 小数秒”理解，例：`1700000000.123`。
 */
fun parseTimestamp(raw: String): Result<TimestampParse> {
    val cleaned = raw.trim()
        .replace(" ", "")
        .replace(",", "")
        .replace("_", "")
        .replace("，", "")
    if (cleaned.isEmpty()) return Result.failure(TimeInputException("先输入一个时间戳"))

    if (cleaned.contains('.')) {
        val parts = cleaned.split('.')
        if (parts.size != 2 || parts[1].isEmpty()) {
            return Result.failure(TimeInputException("小数点用法有误，例如 1700000000.5"))
        }
        val negative = parts[0].startsWith("-")
        val wholeText = parts[0].removePrefix("-").ifEmpty { "0" }
        if (!wholeText.all { it.isDigit() } || !parts[1].all { it.isDigit() }) {
            return Result.failure(TimeInputException("小数点前后都只能是数字"))
        }
        val wholeSeconds = wholeText.toLongOrNull()
            ?: return Result.failure(TimeInputException("数值太大，超出了范围"))
        val fraction = parts[1].padEnd(3, '0').take(3).toLong()
        val millis = wholeSeconds * 1_000L + if (negative) -fraction else fraction
        return Result.success(
            TimestampParse(millis = millis, unit = TimestampUnit.SECONDS, digits = wholeText.length, isDecimal = true)
        )
    }

    val negative = cleaned.startsWith("-")
    val body = cleaned.removePrefix("-")
    if (body.isEmpty() || !body.all { it.isDigit() }) {
        return Result.failure(TimeInputException("时间戳只能包含数字，去掉多余字符再试"))
    }
    if (body.length > 19) {
        return Result.failure(TimeInputException("最多支持 19 位（纳秒精度）"))
    }
    val value = body.toLongOrNull()
        ?: return Result.failure(TimeInputException("数值太大，超出了范围"))
    val signed = if (negative) -value else value
    val unit = when (body.length) {
        in 1..10 -> TimestampUnit.SECONDS
        in 11..13 -> TimestampUnit.MILLIS
        in 14..16 -> TimestampUnit.MICROS
        else -> TimestampUnit.NANOS
    }
    val millis = when (unit) {
        TimestampUnit.SECONDS -> signed * 1_000L
        TimestampUnit.MILLIS -> signed
        TimestampUnit.MICROS -> Math.floorDiv(signed, 1_000L)
        TimestampUnit.NANOS -> Math.floorDiv(signed, 1_000_000L)
    }
    return Result.success(TimestampParse(millis = millis, unit = unit, digits = body.length))
}

/** 把一个毫秒时刻展开成本地时间、UTC、ISO 8601、星期与相对时间。 */
fun clockView(
    millis: Long,
    now: Long = System.currentTimeMillis(),
    zone: TimeZone = TimeZone.getDefault(),
): ClockView {
    val utc = TimeZone.getTimeZone("UTC")
    val offset = zone.getOffset(millis)
    return ClockView(
        millis = millis,
        localDateTime = format(millis, "yyyy-MM-dd HH:mm:ss", zone),
        zoneLabel = "GMT${offsetText(offset)} · ${zone.id}",
        utcDateTime = format(millis, "yyyy-MM-dd HH:mm:ss", utc),
        isoDateTime = format(millis, "yyyy-MM-dd'T'HH:mm:ss", zone) + offsetText(offset),
        weekday = format(millis, "EEEE", zone, Locale.CHINA),
        relative = relativeText(millis, now),
    )
}

/** “3 小时前”“2 天后”这类口语化描述。 */
fun relativeText(target: Long, now: Long = System.currentTimeMillis()): String {
    val diff = target - now
    val span = abs(diff)
    val future = diff > 0
    fun phrase(value: Long, unit: String) = if (future) "$value${unit}后" else "$value${unit}前"

    return when {
        span < 1_000L -> "就是现在"
        span < 60_000L -> phrase(span / 1_000L, " 秒")
        span < 3_600_000L -> phrase(span / 60_000L, " 分钟")
        span < DAY_MILLIS -> phrase(span / 3_600_000L, " 小时")
        span < 30L * DAY_MILLIS -> phrase(span / DAY_MILLIS, " 天")
        span < 365L * DAY_MILLIS -> phrase(span / (30L * DAY_MILLIS), " 个月")
        else -> phrase(span / (365L * DAY_MILLIS), " 年")
    }
}

/* ------------------------------------------------------------------ 日期 */

private val DATE_PATTERNS = listOf(
    "yyyy-MM-dd HH:mm:ss",
    "yyyy-MM-dd HH:mm",
    "yyyy-MM-dd HH",
    "yyyy-MM-dd",
)

/**
 * 解析用户输入的日期时间，返回毫秒时间戳。
 *
 * 支持：`2026-12-11 16:41:59`、`2026-12-11`、`2026/12/11 16:41`、`2026年12月11日 16:41`、
 * 以及带时区偏移的 ISO 写法 `2026-12-11T16:41:59+08:00`、`2026-12-11T08:41:59Z`。
 * 没写偏移时按 [zone] 解释。
 */
fun parseDateTime(raw: String, zone: TimeZone = TimeZone.getDefault()): Result<Long> {
    var text = raw.trim()
    if (text.isEmpty()) return Result.failure(TimeInputException("先输入日期，例如 2026-12-11 16:41"))

    text = text
        .replace('年', '-')
        .replace('月', '-')
        .replace('日', ' ')
        .replace('时', ':')
        .replace('分', ':')
        .replace('秒', ' ')
        .replace('/', '-')
        .replace('T', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

    var effectiveZone = zone
    val offsetMatch = Regex("""([+-])(\d{2}):?(\d{2})$""").find(text)
    if (offsetMatch != null) {
        val sign = offsetMatch.groupValues[1]
        val hours = offsetMatch.groupValues[2].toIntOrNull() ?: 0
        val minutes = offsetMatch.groupValues[3].toIntOrNull() ?: 0
        if (hours > 14 || minutes > 59) return Result.failure(TimeInputException("时区偏移不合法"))
        effectiveZone = TimeZone.getTimeZone("GMT$sign%02d:%02d".format(hours, minutes))
        text = text.substring(0, offsetMatch.range.first).trim()
    } else if (text.endsWith("z", ignoreCase = true)) {
        effectiveZone = TimeZone.getTimeZone("UTC")
        text = text.dropLast(1).trim()
    }

    if (text.isEmpty()) return Result.failure(TimeInputException("只写时区不够，还要有日期"))

    for (pattern in DATE_PATTERNS) {
        val format = SimpleDateFormat(pattern, Locale.US).apply {
            isLenient = false
            timeZone = effectiveZone
        }
        val position = ParsePosition(0)
        val parsed = format.parse(text, position) ?: continue
        if (position.index == text.length) return Result.success(parsed.time)
    }
    return Result.failure(TimeInputException("认不出这个格式，试试 2026-12-11 16:41:59"))
}

/** 统计两个时刻之间的天数。按各自时区的自然日计算，跨时区也不会差一天。 */
fun dateSpan(
    fromMillis: Long,
    toMillis: Long,
    zone: TimeZone = TimeZone.getDefault(),
): DateSpan {
    val days = dayIndex(toMillis, zone) - dayIndex(fromMillis, zone)
    val absDays = abs(days)
    return DateSpan(
        days = days,
        inclusiveDays = absDays + 1,
        weeks = absDays / 7,
        remainderDays = absDays % 7,
        weekdays = countWeekdays(fromMillis, absDays, zone),
    )
}

/** 时刻所在时区的“第几天”，用于求自然日差值。 */
internal fun dayIndex(millis: Long, zone: TimeZone): Long =
    Math.floorDiv(millis + zone.getOffset(millis), DAY_MILLIS)

/* -------------------------------------------------------- 选择器（日期/时间） */

/**
 * 某天在 [zone] 的 00:00 对应的 UTC 毫秒。
 *
 * Material 的 `DatePickerState.selectedDateMillis` 用的是「所选日期的 UTC 零点」，
 * 所以选日期时要先把本地日号换算成这个口径，回填时再换回来。
 */
fun dayStartUtcMillis(millis: Long, zone: TimeZone = TimeZone.getDefault()): Long =
    dayIndex(millis, zone) * DAY_MILLIS

/** DatePicker 返回的 UTC 零点 → `yyyy-MM-dd`。 */
fun dateTextOfUtcMillis(utcMillis: Long): String =
    format(utcMillis, "yyyy-MM-dd", TimeZone.getTimeZone("UTC"))

/** 时刻在本机时区的日期部分 `yyyy-MM-dd`。 */
fun datePartOf(millis: Long, zone: TimeZone = TimeZone.getDefault()): String =
    format(millis, "yyyy-MM-dd", zone)

/** 时刻在本机时区的时分 `HH:mm`。 */
fun timePartOf(millis: Long, zone: TimeZone = TimeZone.getDefault()): String =
    format(millis, "HH:mm", zone)

/** 从 `HH:mm` 里取小时；取不到时用 [fallback]。 */
fun hourOfTimeText(text: String, fallback: Int = 0): Int =
    text.substringBefore(':').trim().toIntOrNull() ?: fallback

/** 从 `HH:mm` 里取分钟；取不到时用 [fallback]。 */
fun minuteOfTimeText(text: String, fallback: Int = 0): Int =
    text.substringAfter(':', "").trim().toIntOrNull() ?: fallback

/** 从 [fromMillis] 起连续 [dayCount] + 1 天里有多少个工作日（含首尾）。 */
private fun countWeekdays(fromMillis: Long, dayCount: Long, zone: TimeZone): Long {
    if (dayCount > 36_525L) return -1
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = fromMillis }
    var count = 0L
    for (index in 0..dayCount) {
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        if (dayOfWeek != Calendar.SATURDAY && dayOfWeek != Calendar.SUNDAY) count++
        calendar.add(Calendar.DAY_OF_YEAR, 1)
    }
    return count
}

/* ---------------------------------------------------------------- 小工具 */

private fun format(millis: Long, pattern: String, zone: TimeZone, locale: Locale = Locale.US): String =
    SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(millis))

private fun offsetText(offsetMillis: Int): String {
    val sign = if (offsetMillis < 0) "-" else "+"
    val totalMinutes = abs(offsetMillis) / 60_000
    return "%s%02d:%02d".format(sign, totalMinutes / 60, totalMinutes % 60)
}
