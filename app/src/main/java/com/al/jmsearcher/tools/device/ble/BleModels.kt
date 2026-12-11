package com.al.jmsearcher.tools.device.ble

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 扫描到的一台 BLE 设备。
 *
 * Android 12 起无法读取对端的真实 MAC，[address] 可能是随机的私有地址，
 * 同一台设备下次扫描时可能变化，因此这里只把它当作一次会话内的标识。
 */
internal data class BleDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    /** 广播包里声明的 16 位/128 位服务 UUID，可用于判断设备类型。 */
    val serviceUuids: List<String>,
    val connectable: Boolean,
    val lastSeenAt: Long,
) {
    /** 界面展示名：没有广播名称时给一个可读的占位。 */
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: "未命名设备"

    val shortAddress: String get() = address.uppercase()
}

/** 一个 GATT 服务。 */
internal data class BleService(
    val uuid: String,
    val name: String,
    val characteristics: List<BleCharacteristic>,
) {
    val shortCode: String? get() = GattUuids.shortCode(uuid)
}

/** 一个 GATT 特征值。 */
internal data class BleCharacteristic(
    val uuid: String,
    val name: String,
    val properties: Int,
    val descriptors: List<BleDescriptor>,
) {
    val shortCode: String? get() = GattUuids.shortCode(uuid)
    val propertyLabels: List<String> get() = GattProperty.labels(properties)
}

/** 一个 GATT 描述符，最常见的用途是打开通知的 CCCD。 */
internal data class BleDescriptor(
    val uuid: String,
    val name: String,
)

/** 连接状态，用于界面上的状态徽章与按钮可用性。 */
internal enum class BleConnectionState(val label: String) {
    IDLE("未连接"),
    CONNECTING("连接中"),
    CONNECTED("已连接"),
    DISCOVERING("发现服务"),
    READY("就绪"),
    DISCONNECTED("已断开"),
}

/** 日志条目类型，决定界面上的强调色。 */
internal enum class BleLogKind(val label: String) {
    INFO("信息"),
    READ("读取"),
    WRITE("写入"),
    NOTIFY("通知"),
    ERROR("错误"),
}

/** 一条收发记录。时间戳在入库时固定，避免滚动时反复变化。 */
internal data class BleLogEntry(
    val id: Long,
    val timeMillis: Long,
    val kind: BleLogKind,
    val label: String,
    /** 十六进制正文；纯文本类消息直接放原文。 */
    val payload: String,
    val ascii: String = "",
    val byteCount: Int = 0,
) {
    val clock: String get() = CLOCK_FORMAT.get()!!.format(Date(timeMillis))

    private companion object {
        /** SimpleDateFormat 不是线程安全的，收发记录可能来自 GATT 回调线程，按线程各自持有实例。 */
        val CLOCK_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("HH:mm:ss", Locale.ROOT)
        }
    }
}

/** GATT 特征值属性位，取值与 Android 的 `BluetoothGattCharacteristic` 常量一致。 */
internal object GattProperty {
    const val BROADCAST = 0x01
    const val READ = 0x02
    const val WRITE_NO_RESPONSE = 0x04
    const val WRITE = 0x08
    const val NOTIFY = 0x10
    const val INDICATE = 0x20
    const val SIGNED_WRITE = 0x40
    const val EXTENDED_PROPS = 0x80

    /** 按从低到高的位顺序给出短标签，界面上直接拼成属性徽章。 */
    fun labels(properties: Int): List<String> = buildList {
        if (properties and READ != 0) add("读")
        if (properties and WRITE_NO_RESPONSE != 0) add("写(无响应)")
        if (properties and WRITE != 0) add("写")
        if (properties and NOTIFY != 0) add("通知")
        if (properties and INDICATE != 0) add("指示")
        if (properties and BROADCAST != 0) add("广播")
    }

    fun canRead(properties: Int): Boolean = properties and READ != 0

    fun canWrite(properties: Int): Boolean =
        properties and (WRITE or WRITE_NO_RESPONSE) != 0

    fun canNotify(properties: Int): Boolean =
        properties and (NOTIFY or INDICATE) != 0

    /** 需要带响应写入时用 WRITE，否则用 WRITE_NO_RESPONSE 换取更高吞吐。 */
    fun writeType(properties: Int): Boolean = properties and WRITE != 0
}

/** 标准 GATT UUID 的短名，未收录的一律显示为自定义。 */
internal object GattUuids {

    const val CCCD = "00002902-0000-1000-8000-00805f9b34fb"

    private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

    private val serviceNames = mapOf(
        "1800" to "通用访问",
        "1801" to "通用属性",
        "1805" to "当前时间",
        "1809" to "体温计",
        "180a" to "设备信息",
        "180d" to "心率",
        "180f" to "电池",
        "1810" to "血压",
        "1812" to "人机接口",
        "181a" to "环境传感",
        "181c" to "用户数据",
        "181d" to "体重秤",
        "1822" to "脉搏血氧",
        "1826" to "健身设备",
        "1827" to "步数",
    )

    private val characteristicNames = mapOf(
        "2a00" to "设备名称",
        "2a01" to "外观",
        "2a04" to "首选连接参数",
        "2a05" to "服务变更",
        "2a19" to "电量",
        "2a23" to "系统 ID",
        "2a24" to "型号",
        "2a25" to "序列号",
        "2a26" to "固件版本",
        "2a27" to "硬件版本",
        "2a28" to "软件版本",
        "2a29" to "厂商名称",
        "2a35" to "血压测量",
        "2a37" to "心率测量",
        "2a38" to "传感器位置",
        "2a5b" to "踏频",
        "2a5c" to "骑行速度",
        "2a6e" to "温度",
        "2a6f" to "湿度",
        "2a9d" to "重量",
    )

    /**
     * 取出 16 位短码（如 `180f`）。
     *
     * 只有落在蓝牙标准基址上的 UUID 才有短码；厂家自定义的 128 位 UUID
     * 以及 32 位 UUID 都返回 null，界面直接显示原始串。
     */
    fun shortCode(uuid: String): String? {
        val lower = uuid.lowercase(Locale.ROOT)
        if (!lower.endsWith(BASE_SUFFIX)) return null
        val head = lower.removeSuffix(BASE_SUFFIX)
        if (head.length != 8 || !head.startsWith("0000")) return null
        return head.substring(4)
    }

    fun serviceLabel(uuid: String): String =
        shortCode(uuid)?.let { serviceNames[it] } ?: "自定义服务"

    fun characteristicLabel(uuid: String): String =
        shortCode(uuid)?.let { characteristicNames[it] } ?: "自定义特征"

    fun descriptorLabel(uuid: String): String =
        if (uuid.equals(CCCD, ignoreCase = true)) "客户端配置" else "描述符"
}

/** 信号强度的档位与文案，用于设备列表上的格数与副标题。 */
internal fun signalBars(rssi: Int): Int = when {
    rssi >= -55 -> 4
    rssi >= -67 -> 3
    rssi >= -80 -> 2
    rssi >= -90 -> 1
    else -> 0
}

internal fun signalLabel(rssi: Int): String = when (signalBars(rssi)) {
    4 -> "极强"
    3 -> "强"
    2 -> "中"
    1 -> "弱"
    else -> "很弱"
}

/** 按信号从强到弱排序；未命名设备不单独提权，保持可预期的顺序。 */
internal fun sortDevices(devices: Collection<BleDevice>): List<BleDevice> =
    devices.sortedWith(
        compareByDescending<BleDevice> { it.rssi }.thenBy { it.displayName },
    )

/** 字节转十六进制，空格分隔、大写，便于肉眼比对。 */
internal fun ByteArray.toHex(): String {
    if (isEmpty()) return ""
    return joinToString(separator = " ") { byte ->
        val value = byte.toInt() and 0xFF
        HEX_DIGITS[value ushr 4].toString() + HEX_DIGITS[value and 0x0F]
    }
}

/** 十六进制正文转 ASCII；不可打印字符统一显示成点，避免刷屏。 */
internal fun ByteArray.toAscii(): String {
    if (isEmpty()) return ""
    return buildString(size) {
        for (byte in this@toAscii) {
            val value = byte.toInt() and 0xFF
            append(if (value in 0x20..0x7E) value.toChar() else '.')
        }
    }
}

/**
 * 解析用户输入的十六进制。
 *
 * 允许空格、逗号、冒号分隔，也允许每段带 `0x` 前缀；长度为奇数时整体判为非法，
 * 而不是猜着补零 —— 少写一位就写错一整个字节，静默修正比报错更危险。
 */
internal fun parseHex(input: String): ByteArray? {
    val withoutPrefix = PREFIX_PATTERN.replace(input, "")
    val cleaned = withoutPrefix.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
    val result = ByteArray(cleaned.length / 2)
    for (index in result.indices) {
        val high = Character.digit(cleaned[index * 2], 16)
        val low = Character.digit(cleaned[index * 2 + 1], 16)
        if (high < 0 || low < 0) return null
        result[index] = ((high shl 4) or low).toByte()
    }
    return result
}

private val PREFIX_PATTERN = Regex("0[xX]")

private const val HEX_DIGITS = "0123456789ABCDEF"
