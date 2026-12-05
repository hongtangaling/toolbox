package com.al.jmsearcher.tools.qr

import java.util.Locale

/** 生成二维码时可选择的内容类型。 */
internal enum class QrGenerateKind(val label: String) {
    TEXT("文本"),
    LINK("网址"),
    WIFI("Wi-Fi"),
    CONTACT("联系人"),
}

/** Wi-Fi 二维码中的加密类型，[token] 是 ZXing 约定的 `T:` 字段值。 */
internal enum class WifiSecurity(val label: String, val token: String) {
    WPA("WPA/WPA2", "WPA"),
    WEP("WEP", "WEP"),
    OPEN("无密码", "nopass"),
}

/** 把扫描到的 `T:` 字段翻译成界面上的加密方式说明。 */
internal fun wifiSecurityLabel(token: String?): String = when (token?.lowercase(Locale.ROOT)) {
    null, "", "nopass", "none" -> "无密码"
    "wep" -> "WEP"
    "wpa", "wpa2", "wpa/wpa2", "wpa2-eap", "wpa3", "sae" -> "WPA/WPA2"
    else -> token.orEmpty()
}

/** 扫码/识图得到的内容，按常见的二维码格式分类。 */
internal sealed interface QrScanResult {

    val raw: String

    data class Wifi(
        override val raw: String,
        val ssid: String,
        val password: String,
        val security: String,
        val hidden: Boolean,
    ) : QrScanResult

    data class Contact(
        override val raw: String,
        val name: String,
        val phone: String?,
        val email: String?,
        val organization: String?,
    ) : QrScanResult

    data class Link(override val raw: String) : QrScanResult

    data class Text(override val raw: String) : QrScanResult
}

/**
 * 生成 Wi-Fi 二维码内容。
 *
 * 格式遵循 ZXing 的 `WIFI:T:..;S:..;P:..;;` 约定；SSID 与密码里的
 * `\ ; , : "` 必须转义，否则扫码端会把它们当成分隔符。
 * SSID 为空时返回 null。
 */
internal fun buildWifiPayload(
    ssid: String,
    password: String,
    security: WifiSecurity,
    hidden: Boolean,
): String? {
    if (ssid.isBlank()) return null
    return buildString {
        append("WIFI:")
        append("T:").append(security.token).append(';')
        append("S:").append(escapeWifi(ssid)).append(';')
        if (security != WifiSecurity.OPEN) {
            append("P:").append(escapeWifi(password)).append(';')
        }
        if (hidden) append("H:true;")
        append(';')
    }
}

/**
 * 生成联系人二维码内容（vCard 3.0）。
 *
 * 姓名、电话、邮箱、公司至少填一项；否则返回 null。
 */
internal fun buildContactPayload(
    name: String,
    phone: String,
    email: String,
    organization: String,
): String? {
    val cleanName = name.trim()
    val cleanPhone = phone.trim()
    val cleanEmail = email.trim()
    val cleanOrg = organization.trim()
    if (cleanName.isEmpty() && cleanPhone.isEmpty() && cleanEmail.isEmpty()) return null
    return buildString {
        append("BEGIN:VCARD\r\n")
        append("VERSION:3.0\r\n")
        append("N:").append(escapeVCard(cleanName)).append(";;;;\r\n")
        if (cleanName.isNotEmpty()) append("FN:").append(escapeVCard(cleanName)).append("\r\n")
        if (cleanOrg.isNotEmpty()) append("ORG:").append(escapeVCard(cleanOrg)).append("\r\n")
        if (cleanPhone.isNotEmpty()) append("TEL;TYPE=CELL:").append(escapeVCard(cleanPhone)).append("\r\n")
        if (cleanEmail.isNotEmpty()) append("EMAIL:").append(escapeVCard(cleanEmail)).append("\r\n")
        append("END:VCARD")
    }
}

/** 补全用户输入的网址；空输入返回 null。 */
internal fun normalizeUrl(input: String): String? {
    val text = input.trim()
    if (text.isEmpty()) return null
    return if (text.startsWith("http://", ignoreCase = true) ||
        text.startsWith("https://", ignoreCase = true)
    ) {
        text
    } else {
        "https://$text"
    }
}

/** 判断扫码内容的类型；不认识的格式一律按文本处理。 */
internal fun parseQrContent(raw: String): QrScanResult {
    val text = raw.trim()
    if (text.startsWith(WIFI_PREFIX, ignoreCase = true)) {
        parseWifi(text, text.substring(WIFI_PREFIX.length))?.let { return it }
    }
    if (text.startsWith("BEGIN:VCARD", ignoreCase = true)) {
        parseVCard(text)?.let { return it }
    }
    if (text.startsWith("http://", ignoreCase = true) ||
        text.startsWith("https://", ignoreCase = true)
    ) {
        return QrScanResult.Link(text)
    }
    return QrScanResult.Text(text)
}

private const val WIFI_PREFIX = "WIFI:"

/** ZXing Wi-Fi 格式中的保留字符需要反斜杠转义。 */
internal fun escapeWifi(value: String): String = buildString(value.length) {
    for (ch in value) {
        if (ch == '\\' || ch == ';' || ch == ',' || ch == ':' || ch == '"') append('\\')
        append(ch)
    }
}

/** 去掉 [escapeWifi] 添加的反斜杠。 */
internal fun unescapeWifi(value: String): String {
    val output = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
        val ch = value[index]
        if (ch == '\\' && index + 1 < value.length) {
            output.append(value[index + 1])
            index += 2
        } else {
            output.append(ch)
            index++
        }
    }
    return output.toString()
}

/** vCard 3.0 的值里需要转义反斜杠、分号、逗号与换行。 */
internal fun escapeVCard(value: String): String = buildString(value.length) {
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            ';' -> append("\\;")
            ',' -> append("\\,")
            '\n' -> append("\\n")
            '\r' -> Unit
            else -> append(ch)
        }
    }
}

/** 还原 [escapeVCard] 的转义；`\n` 还原成换行。 */
internal fun unescapeVCard(value: String): String {
    val output = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
        val ch = value[index]
        if (ch == '\\' && index + 1 < value.length) {
            val next = value[index + 1]
            when (next) {
                'n', 'N' -> output.append('\n')
                '\\', ',', ';' -> output.append(next)
                else -> {
                    output.append('\\')
                    output.append(next)
                }
            }
            index += 2
        } else {
            output.append(ch)
            index++
        }
    }
    return output.toString()
}

/**
 * 按未转义的分号切分 Wi-Fi 字段，保留转义序列原样交给 [unescapeWifi]。
 */
private fun splitWifiFields(body: String): List<String> {
    val fields = mutableListOf<String>()
    val current = StringBuilder()
    var index = 0
    while (index < body.length) {
        val ch = body[index]
        when {
            ch == '\\' && index + 1 < body.length -> {
                current.append(ch).append(body[index + 1])
                index += 2
            }
            ch == ';' -> {
                fields += current.toString()
                current.clear()
                index++
            }
            else -> {
                current.append(ch)
                index++
            }
        }
    }
    fields += current.toString()
    return fields
}

private fun parseWifi(raw: String, body: String): QrScanResult.Wifi? {
    val values = mutableMapOf<String, String>()
    for (field in splitWifiFields(body)) {
        val separator = field.indexOf(':')
        if (separator <= 0) continue
        val key = field.substring(0, separator).trim().uppercase(Locale.ROOT)
        if (key.isEmpty()) continue
        values[key] = unescapeWifi(field.substring(separator + 1))
    }
    val ssid = values["S"].orEmpty()
    if (ssid.isEmpty()) return null
    return QrScanResult.Wifi(
        raw = raw,
        ssid = ssid,
        password = values["P"].orEmpty(),
        security = values["T"].orEmpty().ifEmpty { "nopass" },
        hidden = values["H"].equals("true", ignoreCase = true),
    )
}

private fun parseVCard(text: String): QrScanResult.Contact? {
    var fullName = ""
    var rawName = ""
    var phone: String? = null
    var email: String? = null
    var organization: String? = null
    for (line in text.lineSequence()) {
        val trimmed = line.trimEnd('\r')
        val separator = trimmed.indexOf(':')
        if (separator <= 0) continue
        val property = trimmed.substring(0, separator).substringBefore(';').uppercase(Locale.ROOT)
        val value = trimmed.substring(separator + 1)
        when (property) {
            "FN" -> fullName = unescapeVCard(value)
            "N" -> rawName = value
            "TEL" -> if (phone == null) phone = unescapeVCard(value).takeIf { it.isNotBlank() }
            "EMAIL" -> if (email == null) email = unescapeVCard(value).takeIf { it.isNotBlank() }
            "ORG" -> if (organization == null) {
                organization = unescapeVCard(value).takeIf { it.isNotBlank() }
            }
        }
    }
    val displayName = fullName.ifBlank {
        splitVCardComponents(rawName)
            .map { unescapeVCard(it) }
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }
    if (displayName.isBlank() && phone == null && email == null) return null
    return QrScanResult.Contact(
        raw = text,
        name = displayName,
        phone = phone,
        email = email,
        organization = organization,
    )
}

private fun splitVCardComponents(value: String): List<String> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var index = 0
    while (index < value.length) {
        val ch = value[index]
        when {
            ch == '\\' && index + 1 < value.length -> {
                current.append(ch).append(value[index + 1])
                index += 2
            }
            ch == ';' -> {
                parts += current.toString()
                current.clear()
                index++
            }
            else -> {
                current.append(ch)
                index++
            }
        }
    }
    parts += current.toString()
    return parts
}