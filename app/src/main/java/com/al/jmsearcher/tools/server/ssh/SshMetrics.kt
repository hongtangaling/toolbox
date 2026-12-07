package com.al.jmsearcher.tools.server.ssh

import java.util.Locale

/**
 * 通过一次只读命令读取 Linux 服务器的基础运行状态。
 *
 * 采集内容全部来自 `/proc` 与 `df`，不修改服务器上的任何文件，也不需要额外权限。
 * CPU 使用率和网络速率需要两次采样才能计算，因此第一次采样时对应字段为 null。
 */
internal val SSH_METRICS_COMMAND = """
printf '__JMSSH_METRICS_V1__\n'
printf '__HOST__\n'; uname -n 2>/dev/null
printf '__UNAME__\n'; uname -srm 2>/dev/null
printf '__CPUINFO__\n'; grep -m1 'model name' /proc/cpuinfo 2>/dev/null
printf '__NPROC__\n'; nproc 2>/dev/null || grep -c '^processor' /proc/cpuinfo 2>/dev/null
printf '__UPTIME__\n'; cat /proc/uptime 2>/dev/null
printf '__STAT__\n'; head -n 1 /proc/stat 2>/dev/null
printf '__MEM__\n'; cat /proc/meminfo 2>/dev/null
printf '__LOAD__\n'; cat /proc/loadavg 2>/dev/null
printf '__DISK__\n'; df -P -k 2>/dev/null
printf '__NET__\n'; cat /proc/net/dev 2>/dev/null
printf '__END__\n'
""".trimIndent()

internal data class SshDiskUsage(
    val filesystem: String,
    val mountPoint: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val availableBytes: Long,
) {
    val usedPercent: Float
        get() = if (totalBytes <= 0L) {
            0f
        } else {
            (usedBytes.toDouble() / totalBytes * 100.0).toFloat().coerceIn(0f, 100f)
        }
}

/** 计算速率所需的原始计数器，只在上一次采样与本次采样之间使用。 */
internal data class SshMetricsRaw(
    val sampledAtMs: Long,
    val cpuTotalTicks: Long?,
    val cpuIdleTicks: Long?,
    val netRxBytes: Long?,
    val netTxBytes: Long?,
)

internal data class SshMetricsSnapshot(
    val sampledAtMs: Long,
    val hostName: String? = null,
    val uname: String? = null,
    val cpuModel: String? = null,
    val cpuCores: Int? = null,
    val uptimeSeconds: Double? = null,
    val cpuPercent: Float? = null,
    val memTotalBytes: Long? = null,
    val memUsedBytes: Long? = null,
    val memPercent: Float? = null,
    val swapTotalBytes: Long? = null,
    val swapUsedBytes: Long? = null,
    val load1: Float? = null,
    val load5: Float? = null,
    val load15: Float? = null,
    val disks: List<SshDiskUsage> = emptyList(),
    val netRxBytesPerSec: Float? = null,
    val netTxBytesPerSec: Float? = null,
    val netRxTotalBytes: Long? = null,
    val netTxTotalBytes: Long? = null,
) {
    /** 是否读到了至少一项有效数据；全空通常意味着目标不是 Linux。 */
    val hasData: Boolean
        get() = cpuPercent != null || memTotalBytes != null || disks.isNotEmpty() ||
            netRxTotalBytes != null || uptimeSeconds != null
}

internal data class SshMetricsReading(
    val snapshot: SshMetricsSnapshot,
    val raw: SshMetricsRaw,
)

internal fun parseSshMetrics(
    output: String,
    previous: SshMetricsRaw?,
    nowMs: Long,
): SshMetricsReading {
    val sections = extractSections(output)

    val hostName = sections["__HOST__"].firstMeaningfulLine()
    val uname = sections["__UNAME__"].firstMeaningfulLine()
    val cpuModel = sections["__CPUINFO__"]
        .firstMeaningfulLine()
        ?.substringAfter(':', "")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    val cpuCores = sections["__NPROC__"].firstMeaningfulLine()?.toIntOrNull()?.takeIf { it > 0 }
    val uptimeSeconds = sections["__UPTIME__"]
        .firstMeaningfulLine()
        ?.substringBefore(' ')
        ?.toDoubleOrNull()
        ?.takeIf { it >= 0.0 }

    val cpuTicks = parseCpuTicks(sections["__STAT__"].orEmpty())
    val memory = parseMemory(sections["__MEM__"].orEmpty())
    val load = parseLoad(sections["__LOAD__"].orEmpty())
    val disks = parseDisks(sections["__DISK__"].orEmpty())
    val network = parseNetwork(sections["__NET__"].orEmpty())

    val raw = SshMetricsRaw(
        sampledAtMs = nowMs,
        cpuTotalTicks = cpuTicks?.first,
        cpuIdleTicks = cpuTicks?.second,
        netRxBytes = network?.first,
        netTxBytes = network?.second,
    )

    val cpuPercent = if (
        previous?.cpuTotalTicks != null && previous.cpuIdleTicks != null &&
        cpuTicks != null
    ) {
        val totalDelta = cpuTicks.first - previous.cpuTotalTicks
        val idleDelta = cpuTicks.second - previous.cpuIdleTicks
        if (totalDelta > 0L) {
            (((totalDelta - idleDelta).toDouble() / totalDelta) * 100.0)
                .toFloat()
                .coerceIn(0f, 100f)
        } else {
            null
        }
    } else {
        null
    }

    val elapsedSeconds = if (previous != null) {
        (nowMs - previous.sampledAtMs).coerceAtLeast(1L) / 1000.0
    } else {
        0.0
    }
    val rxRate = deltaRate(previous?.netRxBytes, network?.first, elapsedSeconds)
    val txRate = deltaRate(previous?.netTxBytes, network?.second, elapsedSeconds)

    val memTotal = memory?.totalBytes
    val memAvailable = memory?.availableBytes
    val memUsed = if (memTotal != null && memAvailable != null) {
        (memTotal - memAvailable).coerceAtLeast(0L)
    } else {
        null
    }
    val memPercent = if (memTotal != null && memUsed != null && memTotal > 0L) {
        (memUsed.toDouble() / memTotal * 100.0).toFloat().coerceIn(0f, 100f)
    } else {
        null
    }

    return SshMetricsReading(
        snapshot = SshMetricsSnapshot(
            sampledAtMs = nowMs,
            hostName = hostName,
            uname = uname,
            cpuModel = cpuModel,
            cpuCores = cpuCores,
            uptimeSeconds = uptimeSeconds,
            cpuPercent = cpuPercent,
            memTotalBytes = memTotal,
            memUsedBytes = memUsed,
            memPercent = memPercent,
            swapTotalBytes = memory?.swapTotalBytes,
            swapUsedBytes = memory?.swapUsedBytes,
            load1 = load?.getOrNull(0),
            load5 = load?.getOrNull(1),
            load15 = load?.getOrNull(2),
            disks = disks,
            netRxBytesPerSec = rxRate,
            netTxBytesPerSec = txRate,
            netRxTotalBytes = network?.first,
            netTxTotalBytes = network?.second,
        ),
        raw = raw,
    )
}

internal fun formatSshBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return "--"
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}

internal fun formatSshRate(bytesPerSec: Float?): String {
    if (bytesPerSec == null || bytesPerSec < 0f) return "--"
    return "${formatSshBytes(bytesPerSec.toLong())}/s"
}

internal fun formatSshPercent(value: Float?): String =
    if (value == null) "--" else String.format(Locale.US, "%.0f%%", value.coerceIn(0f, 100f))

internal fun formatSshUptime(seconds: Double?): String {
    if (seconds == null || seconds < 0.0) return "--"
    val total = seconds.toLong()
    val days = total / 86_400
    val hours = (total % 86_400) / 3_600
    val minutes = (total % 3_600) / 60
    return buildString {
        if (days > 0) append("$days 天 ")
        if (days > 0 || hours > 0) append("$hours 小时 ")
        append("$minutes 分")
    }
}

internal fun formatSshLoad(value: Float?): String =
    if (value == null) "--" else String.format(Locale.US, "%.2f", value)

private data class ParsedMemory(
    val totalBytes: Long,
    val availableBytes: Long,
    val swapTotalBytes: Long?,
    val swapUsedBytes: Long?,
)

private fun extractSections(output: String): Map<String, String> {
    val sections = linkedMapOf<String, StringBuilder>()
    var current: StringBuilder? = null
    var started = false
    output.lineSequence().forEach { rawLine ->
        val line = rawLine.trimEnd('\r')
        val trimmed = line.trim()
        when {
            trimmed == "__JMSSH_METRICS_V1__" -> {
                started = true
                current = null
            }

            trimmed == "__END__" -> {
                current = null
                started = false
            }

            started && trimmed in SECTION_MARKERS -> {
                current = sections.getOrPut(trimmed) { StringBuilder() }
            }

            started -> current?.let { it.append(line).append('\n') }
        }
    }
    return sections.mapValues { (_, value) -> value.toString() }
}

private val SECTION_MARKERS = setOf(
    "__HOST__", "__UNAME__", "__CPUINFO__", "__NPROC__", "__UPTIME__",
    "__STAT__", "__MEM__", "__LOAD__", "__DISK__", "__NET__",
)

private fun String?.firstMeaningfulLine(): String? =
    this?.lineSequence()
        ?.map { it.trim() }
        ?.firstOrNull { it.isNotEmpty() }

/** 返回 (总 tick, 空闲 tick)；`/proc/stat` 的 cpu 行前 8 个字段计入总量。 */
private fun parseCpuTicks(section: String): Pair<Long, Long>? {
    val line = section.firstMeaningfulLine() ?: return null
    val fields = line.split(WHITESPACE)
    if (fields.size < 5 || fields[0] != "cpu") return null
    val values = fields.drop(1).mapNotNull { it.toLongOrNull() }
    if (values.size < 4) return null
    val idle = values[3] + (values.getOrNull(4) ?: 0L)
    val total = values.take(8).sum()
    if (total <= 0L) return null
    return total to idle
}

private fun parseMemory(section: String): ParsedMemory? {
    if (section.isBlank()) return null
    val values = mutableMapOf<String, Long>()
    section.lineSequence().forEach { line ->
        val key = line.substringBefore(':', "").trim()
        if (key.isEmpty()) return@forEach
        val kb = line.substringAfter(':', "")
            .trim()
            .substringBefore(' ')
            .toLongOrNull()
            ?: return@forEach
        values[key] = kb * 1024L
    }
    val total = values["MemTotal"]?.takeIf { it > 0L } ?: return null
    val available = values["MemAvailable"]
        ?: run {
            val free = values["MemFree"] ?: 0L
            val buffers = values["Buffers"] ?: 0L
            val cached = values["Cached"] ?: 0L
            free + buffers + cached
        }
    val swapTotal = values["SwapTotal"]?.takeIf { it > 0L }
    val swapFree = values["SwapFree"] ?: 0L
    return ParsedMemory(
        totalBytes = total,
        availableBytes = available.coerceIn(0L, total),
        swapTotalBytes = swapTotal,
        swapUsedBytes = swapTotal?.let { (it - swapFree).coerceAtLeast(0L) },
    )
}

private fun parseLoad(section: String): List<Float>? {
    val fields = section.firstMeaningfulLine()?.split(WHITESPACE) ?: return null
    if (fields.size < 3) return null
    return fields.take(3).map { it.toFloatOrNull() ?: return null }
}

private fun parseDisks(section: String): List<SshDiskUsage> {
    if (section.isBlank()) return emptyList()
    return section.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("Filesystem") }
        .mapNotNull { line ->
            val fields = line.split(WHITESPACE, limit = 6)
            if (fields.size < 6) return@mapNotNull null
            val filesystem = fields[0]
            if (filesystem.lowercase(Locale.US) in PSEUDO_FILESYSTEMS) return@mapNotNull null
            val blocks = fields[1].toLongOrNull() ?: return@mapNotNull null
            val used = fields[2].toLongOrNull() ?: return@mapNotNull null
            val available = fields[3].toLongOrNull() ?: return@mapNotNull null
            val mountPoint = fields[5].trim()
            if (mountPoint.isEmpty() || blocks <= 0L) return@mapNotNull null
            SshDiskUsage(
                filesystem = filesystem,
                mountPoint = mountPoint,
                totalBytes = blocks * 1024L,
                usedBytes = used * 1024L,
                availableBytes = available * 1024L,
            )
        }
        .distinctBy { it.mountPoint }
        .sortedWith(
            compareByDescending<SshDiskUsage> { it.mountPoint == "/" }
                .thenBy { it.mountPoint },
        )
        .toList()
}

/** 返回 (接收总字节, 发送总字节)，统计除回环外的所有网卡。 */
private fun parseNetwork(section: String): Pair<Long, Long>? {
    if (section.isBlank()) return null
    var rx = 0L
    var tx = 0L
    var parsedAny = false
    section.lineSequence().forEach { line ->
        val colon = line.indexOf(':')
        if (colon <= 0) return@forEach
        val name = line.substring(0, colon).trim()
        if (name.isEmpty() || name == "lo") return@forEach
        val fields = line.substring(colon + 1).trim().split(WHITESPACE)
        if (fields.size < 9) return@forEach
        val interfaceRx = fields[0].toLongOrNull() ?: return@forEach
        val interfaceTx = fields[8].toLongOrNull() ?: return@forEach
        rx += interfaceRx
        tx += interfaceTx
        parsedAny = true
    }
    return if (parsedAny) rx to tx else null
}

private fun deltaRate(previous: Long?, current: Long?, elapsedSeconds: Double): Float? {
    if (previous == null || current == null || elapsedSeconds <= 0.0) return null
    val delta = current - previous
    if (delta < 0L) return null
    return (delta / elapsedSeconds).toFloat()
}

private val WHITESPACE = Regex("\\s+")

private val PSEUDO_FILESYSTEMS = setOf(
    "tmpfs", "devtmpfs", "devfs", "overlay", "proc", "sysfs", "cgroup", "cgroup2",
    "udev", "devpts", "squashfs", "none", "ramfs", "securityfs", "debugfs",
    "tracefs", "pstore", "bpf", "autofs", "mqueue", "hugetlbfs", "configfs",
    "fusectl", "binfmt_misc", "nsfs", "efivarfs",
)