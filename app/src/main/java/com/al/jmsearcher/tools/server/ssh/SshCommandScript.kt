package com.al.jmsearcher.tools.server.ssh

import java.util.UUID

/**
 * 把用户输入的命令包装成一段可执行的 POSIX shell 脚本。
 *
 * 每条命令都在独立的 shell 里执行，因此需要在开头 `cd` 到上一次记录的目录，
 * 在结尾打印一个只出现一次的标记和最终 `$PWD`，由客户端解析出新的工作目录。
 * 这样 `cd /tmp`、`cd /tmp && ls`、`pushd` 之类的命令也能正确更新提示符。
 */
internal fun buildSshScript(command: String, cwd: String?, marker: String): String = buildString {
    if (!cwd.isNullOrBlank()) {
        append("cd ").append(shellSingleQuote(cwd)).append(" || exit 125\n")
    }
    append("{\n")
    append(command)
    append("\n} 2>&1\n")
    append("__jm_ssh_status=\$?\n")
    append("printf ").append(shellSingleQuote(marker + "%s\\n")).append(" \"\$PWD\"\n")
    append("exit \$__jm_ssh_status\n")
}

/** 用单引号安全地引用一个 shell 参数。 */
internal fun shellSingleQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

/** 生成一次性的工作目录标记，避免和命令输出中的普通文本冲突。 */
internal fun newSshCwdMarker(): String =
    "__JMSSH_CWD_" + UUID.randomUUID().toString().replace("-", "").take(16) + "__"

internal data class SshParsedOutput(
    val output: String,
    /** 命令执行结束后的绝对路径；标记缺失时为 null。 */
    val cwd: String?,
)

/** 从原始输出里取出命令行输出和最终工作目录，并移除标记行。 */
internal fun parseSshOutput(raw: String, marker: String): SshParsedOutput {
    val index = raw.lastIndexOf(marker)
    if (index < 0) return SshParsedOutput(raw, null)
    val output = raw.substring(0, index)
    val tail = raw.substring(index + marker.length)
    val cwd = tail.substringBefore('\n').trim().ifBlank { null }
    return SshParsedOutput(output, cwd)
}

private val ANSI_ESCAPE = Regex(
    "\u001B(?:\\[[0-9;?]*[ -/]*[@-~]|\\][^\u0007]*(?:\u0007|\u001B\\\\)|[@-Z\\\\-_])",
)

/** 去掉颜色、光标移动等 ANSI 控制序列。 */
internal fun stripAnsi(text: String): String = text.replace(ANSI_ESCAPE, "")

/**
 * 把远程终端的原始字节转成适合 Compose 显示的文本：
 * - 去掉 ANSI 转义、响铃等控制字符；
 * - 进度条常见的 `\r` 覆盖只保留最后一次状态；
 * - 处理 `\b` 退格；
 * - 统一换行符。
 */
internal fun sanitizeSshOutput(raw: String): String {
    val stripped = stripAnsi(raw).replace("\r\n", "\n")
    val lines = stripped.split('\n').map { line ->
        val withoutCarriageReturns = if ('\r' in line) line.substringAfterLast('\r') else line
        applyBackspaces(withoutCarriageReturns)
    }
    return lines.joinToString("\n")
        .filter { it == '\n' || it == '\t' || it.code >= 0x20 }
        .trimEnd('\n')
}

private fun applyBackspaces(line: String): String {
    if ('\b' !in line) return line
    val builder = StringBuilder(line.length)
    line.forEach { ch ->
        if (ch == '\b') {
            if (builder.isNotEmpty()) builder.deleteCharAt(builder.length - 1)
        } else {
            builder.append(ch)
        }
    }
    return builder.toString()
}

/** 提示符里的路径太长时只保留末尾，避免把命令挤到看不见。 */
internal fun abbreviateSshPath(path: String, maxLength: Int = 28): String {
    val normalized = path.ifBlank { "~" }
    if (normalized.length <= maxLength) return normalized
    return "…" + normalized.takeLast(maxLength - 1)
}