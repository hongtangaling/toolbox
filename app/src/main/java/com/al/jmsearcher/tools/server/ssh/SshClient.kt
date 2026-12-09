package com.al.jmsearcher.tools.server.ssh

import com.jcraft.jsch.Channel
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import org.bouncycastle.util.encoders.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 一条已建立的 SSH 会话，负责执行远程命令并维护工作目录。 */
internal class SshConnection(
    private val session: Session,
    val config: SshConnectionConfig,
    val serverInfo: SshServerInfo,
) {

    val isConnected: Boolean get() = session.isConnected

    /**
     * 执行一条远程命令。
     *
     * 命令在独立的非交互 shell 中运行：支持管道、`&&`、`||` 与重定向，但不支持
     * `vim`、`top` 等需要真实 TTY 的程序。执行前后的工作目录由一次性标记回传，
     * 因此单独的 `cd` 也能改变下一条命令的起点。
     *
     * [onChannelReady] 用于把 Channel 交给调用方，以便「停止」按钮能立即中断。
     */
    fun execute(
        command: String,
        cwd: String?,
        timeoutMs: Long,
        isCanceled: () -> Boolean,
        onChannelReady: (Channel) -> Unit,
        onOutput: (String) -> Unit = {},
    ): SshCommandResult {
        if (!session.isConnected) {
            throw SshException("SSH 会话已断开，请重新连接")
        }

        val marker = newSshCwdMarker()
        val script = buildSshScript(command, cwd, marker)
        val channel = try {
            session.openChannel("exec") as ChannelExec
        } catch (error: JSchException) {
            throw SshException(mapSshChannelError(error), error)
        }

        channel.setInputStream(null)
        channel.setCommand(script)
        try {
            channel.connect(CHANNEL_CONNECT_TIMEOUT_MS)
        } catch (error: JSchException) {
            runCatching { channel.disconnect() }
            throw SshException(mapSshChannelError(error), error)
        }
        onChannelReady(channel)

        val startedAt = System.currentTimeMillis()
        val deadline = startedAt + timeoutMs
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        var canceled = false
        var timedOut = false
        var truncated = false
        var lastEmitAt = 0L
        var emittedBytes = 0

        // 边执行边把已收到的内容推给界面，docker logs -f 这类长驻命令才能
        // 实时看到日志，而不是等命令结束才一次性显示。按固定间隔节流，
        // 避免高频输出导致界面持续重组。
        fun flushOutputIfDue() {
            val nowMs = System.currentTimeMillis()
            if (
                output.size() > emittedBytes &&
                nowMs - lastEmitAt >= STREAM_INTERVAL_MS
            ) {
                lastEmitAt = nowMs
                emittedBytes = output.size()
                emitPartialOutput(output, marker, onOutput)
            }
        }

        try {
            val input = channel.inputStream
            while (true) {
                if (isCanceled()) {
                    canceled = true
                    break
                }
                val now = System.currentTimeMillis()
                if (now >= deadline) {
                    timedOut = true
                    break
                }
                flushOutputIfDue()
                val available = input.available()
                if (available > 0) {
                    val read = input.read(buffer, 0, minOf(available, buffer.size))
                    if (read < 0) break
                    if (read > 0) {
                        val remaining = MAX_OUTPUT_BYTES - output.size()
                        if (remaining <= 0) {
                            truncated = true
                            break
                        }
                        val toWrite = minOf(read, remaining)
                        output.write(buffer, 0, toWrite)
                        flushOutputIfDue()

                        if (toWrite < read) {
                            truncated = true
                            break
                        }
                    }
                } else if (channel.isClosed) {
                    // 关闭前再确认一次缓冲区，避免丢掉最后一段输出。
                    if (input.available() == 0) break
                } else {
                    Thread.sleep(POLL_INTERVAL_MS)
                }
            }
        } catch (error: IOException) {
            when {
                isCanceled() -> canceled = true
                System.currentTimeMillis() >= deadline -> timedOut = true
                channel.isClosed && !session.isConnected -> Unit
                channel.isClosed -> Unit
                else -> throw SshException(
                    "读取远程输出失败：${error.message ?: "连接中断"}",
                    error,
                )
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            canceled = true
        } finally {
            if (canceled || timedOut || truncated) {
                runCatching { channel.disconnect() }
            }
        }

        val exitStatus = if (canceled || timedOut || truncated) {
            null
        } else {
            runCatching { channel.exitStatus }.getOrNull()?.takeIf { it >= 0 }
        }
        runCatching { channel.disconnect() }

        val elapsedMs = System.currentTimeMillis() - startedAt
        val rawText = output.toByteArray().toString(Charsets.UTF_8)
        val parsed = parseSshOutput(rawText, marker)
        return SshCommandResult(
            output = sanitizeSshOutput(parsed.output),
            cwd = parsed.cwd,
            exitCode = exitStatus,
            elapsedMs = elapsedMs,
            truncated = truncated,
            canceled = canceled,
            timedOut = timedOut,
        )
    }

    /**
     * 打开一个新的 SFTP 通道。
     *
     * 通道与会话绑定，调用方负责在离开页面或连接断开时关闭。服务器没有启用
     * SFTP 子系统时会抛出可读的错误，而不是笼统的通道失败。
     */
    fun openSftp(): ChannelSftp {
        if (!session.isConnected) {
            throw SshException("SSH 会话已断开，请重新连接")
        }
        val channel = try {
            session.openChannel("sftp") as ChannelSftp
        } catch (error: JSchException) {
            throw SshException("无法打开 SFTP 通道：${mapSshChannelError(error)}", error)
        }
        try {
            channel.connect(CHANNEL_CONNECT_TIMEOUT_MS)
        } catch (error: JSchException) {
            runCatching { channel.disconnect() }
            val message = error.message.orEmpty()
            val hint = if (
                message.contains("unknown channel", ignoreCase = true) ||
                message.contains("not supported", ignoreCase = true)
            ) {
                "服务器未启用 SFTP 子系统"
            } else {
                "无法打开 SFTP 通道：${mapSshChannelError(error)}"
            }
            throw SshException(hint, error)
        }
        return channel
    }

    fun disconnect() {
        runCatching { session.disconnect() }
    }

    private companion object {
        const val CHANNEL_CONNECT_TIMEOUT_MS = 8_000

        /** 单条命令最多保留约 600 KB 输出，超出后中断读取，避免拖垮手机内存。 */
        const val MAX_OUTPUT_BYTES = 600_000

        const val POLL_INTERVAL_MS = 25L

        /** 流式推送的最小间隔，避免长驻命令持续刷屏时过度重组界面。 */
        const val STREAM_INTERVAL_MS = 100L
    }
}

/**
 * 把当前已缓冲的输出解码并推送给界面。
 *
 * 每帧只做一次全量解析，保证 ANSI 转义、回车覆盖和标记行在增量显示时
 * 与最终结果保持一致；末尾不完整的多字节字符会留到下一次推送。
 */
private fun emitPartialOutput(
    output: ByteArrayOutputStream,
    marker: String,
    onOutput: (String) -> Unit,
) {
    if (output.size() == 0) return
    val decoded = decodeUtf8Prefix(output.toByteArray())
    val parsed = parseSshOutput(dropIncompleteMarker(decoded, marker), marker)
    val text = sanitizeSshOutput(parsed.output)
    runCatching { onOutput(text) }
}

/**
 * 末尾如果只有标记的一部分（命令刚结束时常见），先隐藏，避免闪出一截随机串。
 */
private fun dropIncompleteMarker(text: String, marker: String): String {
    val maxLength = minOf(marker.length - 1, text.length)
    for (length in maxLength downTo 1) {
        if (text.regionMatches(text.length - length, marker, 0, length)) {
            return text.substring(0, text.length - length)
        }
    }
    return text
}

/**
 * 解码 UTF-8 字节，丢弃末尾不完整的多字节序列。
 *
 * SSH 数据按块到达，一个中文字符可能被拆在两次读取之间；直接解码会在
 * 行尾短暂显示替换字符，因此流式刷新时只解码到最后一个完整字符。
 */
internal fun decodeUtf8Prefix(bytes: ByteArray): String {
    var end = bytes.size
    var index = end - 1
    var continuationBytes = 0
    while (
        index >= 0 &&
        continuationBytes < 3 &&
        (bytes[index].toInt() and 0xC0) == 0x80
    ) {
        index--
        continuationBytes++
    }
    if (index < 0) return ""

    val lead = bytes[index].toInt() and 0xFF
    val expectedLength = when {
        lead and 0x80 == 0 -> 1
        lead and 0xE0 == 0xC0 -> 2
        lead and 0xF0 == 0xE0 -> 3
        lead and 0xF8 == 0xF0 -> 4
        else -> 1
    }
    if (index + expectedLength > end) end = index
    return String(bytes, 0, end, Charsets.UTF_8)
}

/** 建立 SSH 会话前的准备工作：探测或校验服务器主机密钥。 */
internal object SshExplorer {

    /**
     * 只完成密钥交换，取得服务器主机公钥后立即断开。
     *
     * 不发送密码或私钥：JSch 在主机密钥校验阶段就会失败，而公钥已被仓库捕获。
     */
    fun probeHostKey(config: SshConnectionConfig): SshHostKey {
        val jsch = JSch()
        val repository = CapturingHostKeyRepository(null)
        jsch.hostKeyRepository = repository

        val session = try {
            jsch.getSession(config.user, config.host, config.port)
        } catch (error: JSchException) {
            throw SshException(mapSshConnectError(error, config), error)
        }
        session.setConfig("StrictHostKeyChecking", "yes")
        // 探测阶段不需要认证；选择 publickey 让它尽快失败。
        session.setConfig("PreferredAuthentications", "publickey")

        try {
            session.connect(PROBE_TIMEOUT_MS)
        } catch (_: JSchException) {
            // 预期行为：主机密钥尚未入库时会在这里抛出 UnknownHostKey。
        } catch (error: Throwable) {
            if (repository.capturedBytes == null) {
                throw SshException(mapSshConnectError(error, config), error)
            }
        } finally {
            runCatching { session.disconnect() }
        }

        return repository.toHostKey(config)
            ?: throw SshException("未能获取服务器主机密钥，请确认地址、端口和网络后重试")
    }

    /** 使用已确认的主机公钥建立会话；公钥不匹配时抛出 [SshHostKeyException]。 */
    fun connect(config: SshConnectionConfig, expected: SshHostKey): SshConnection {
        val expectedBytes = runCatching { Base64.decode(expected.keyBase64) }
            .getOrElse {
                throw SshException("已保存的主机指纹无效，请删除该记录后重新连接")
            }

        val jsch = JSch()
        val repository = CapturingHostKeyRepository(expectedBytes)
        jsch.hostKeyRepository = repository

        val session = try {
            jsch.getSession(config.user, config.host, config.port)
        } catch (error: JSchException) {
            throw SshException(mapSshConnectError(error, config), error)
        }
        session.setConfig("StrictHostKeyChecking", "yes")
        session.setConfig(
            "PreferredAuthentications",
            "publickey,password,keyboard-interactive",
        )
        session.userInfo = ConfigUserInfo(config)
        session.setServerAliveInterval(20_000)
        session.setServerAliveCountMax(3)

        when (config.authMode) {
            SshAuthMode.Password -> session.setPassword(config.password.toByteArray())

            SshAuthMode.PrivateKey -> {
                val privateKey = config.privateKey ?: throw SshException("请先选择私钥文件")
                try {
                    jsch.addIdentity(
                        "jm-searcher-ssh-key",
                        privateKey,
                        null,
                        config.privateKeyPassphrase.toByteArray(),
                    )
                } catch (error: JSchException) {
                    throw SshException(mapSshConnectError(error, config), error)
                }
            }
        }

        try {
            session.connect(CONNECT_TIMEOUT_MS)
        } catch (error: Throwable) {
            runCatching { session.disconnect() }
            val actualBytes = repository.capturedBytes
            if (actualBytes != null && !actualBytes.contentEquals(expectedBytes)) {
                val actual = repository.toHostKey(config)
                if (actual != null) {
                    throw SshHostKeyException(
                        hostKey = actual,
                        changed = true,
                        message = "服务器主机密钥与已保存的指纹不一致",
                    )
                }
            }
            throw SshException(mapSshConnectError(error, config), error)
        }

        val actualKey = repository.toHostKey(config)
            ?: throw SshException("服务器没有提供可识别的主机密钥")
        return SshConnection(
            session = session,
            config = config,
            serverInfo = SshServerInfo(
                serverVersion = session.serverVersion.orEmpty(),
                hostKey = actualKey,
            ),
        )
    }

    private const val PROBE_TIMEOUT_MS = 10_000
    private const val CONNECT_TIMEOUT_MS = 12_000
}

/** 捕获主机公钥，并按期望值回答 JSch 的校验。 */
private class CapturingHostKeyRepository(
    private val expectedKey: ByteArray?,
) : HostKeyRepository {

    @Volatile
    var capturedBytes: ByteArray? = null
        private set

    private val capturedHostKey: HostKey?
        get() = capturedBytes?.let { bytes ->
            runCatching { HostKey("captured", bytes) }.getOrNull()
        }

    override fun check(host: String?, key: ByteArray?): Int {
        val bytes = key ?: return HostKeyRepository.NOT_INCLUDED
        capturedBytes = bytes.copyOf()
        return if (expectedKey != null && expectedKey.contentEquals(bytes)) {
            HostKeyRepository.OK
        } else {
            HostKeyRepository.NOT_INCLUDED
        }
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit

    override fun remove(host: String?, type: String?) = Unit

    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit

    override fun getKnownHostsRepositoryID(): String = "jm-searcher-ssh"

    override fun getHostKey(): Array<HostKey> = emptyArray()

    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()

    fun toHostKey(config: SshConnectionConfig): SshHostKey? {
        val bytes = capturedBytes ?: return null
        val algorithm = capturedHostKey?.type?.takeIf { it.isNotBlank() }
            ?: algorithmFromKeyBlob(bytes)
            ?: "unknown"
        return SshHostKey(
            host = config.host,
            port = config.port,
            algorithm = algorithm,
            keyBase64 = Base64.toBase64String(bytes),
        )
    }

    /** SSH 公钥 blob 以 uint32 长度 + 算法名开头。 */
    private fun algorithmFromKeyBlob(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        val length = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        if (length <= 0 || length > bytes.size - 4) return null
        return runCatching { String(bytes, 4, length, Charsets.US_ASCII) }.getOrNull()
    }
}

/** 把会话里已有的密码/口令提供给 JSch 的交互式认证。 */
private class ConfigUserInfo(private val config: SshConnectionConfig) : UserInfo {

    override fun getPassphrase(): String? =
        config.privateKeyPassphrase.takeIf { it.isNotEmpty() }

    override fun getPassword(): String? = config.password.takeIf { it.isNotEmpty() }

    override fun promptPassword(message: String?): Boolean = config.password.isNotEmpty()

    override fun promptPassphrase(message: String?): Boolean = true

    override fun promptYesNo(message: String?): Boolean = false

    override fun showMessage(message: String?) = Unit
}

internal fun mapSshConnectError(error: Throwable, config: SshConnectionConfig): String {
    val chain = generateSequence(error) { it.cause }.toList()
    val text = chain.mapNotNull { it.message }.joinToString(" | ")
    fun contains(part: String): Boolean = text.contains(part, ignoreCase = true)

    return when {
        contains("Auth fail") || contains("authentication failed") ->
            "认证失败：用户名、密码或私钥不正确"

        contains("Too many authentication failures") || contains("Auth cancel") ->
            "服务器拒绝了该认证方式，或认证失败次数过多"

        contains("invalid privatekey") || contains("invalid key") ||
            contains("Encrypted private key") || contains("passphrase") ->
            "私钥无法使用：请确认格式为 OpenSSH / PEM，且私钥口令正确"

        contains("HostKey has been changed") ->
            "服务器主机密钥已变化，连接已被阻止"

        contains("UnknownHostKey") ->
            "服务器主机密钥尚未确认"

        chain.any { it is UnknownHostException } || contains("UnknownHost") ->
            "无法解析主机名 ${config.host}"

        chain.any { it is ConnectException } || contains("Connection refused") ->
            "无法连接到 ${config.host}:${config.port}，端口可能未开放或被防火墙拦截"

        chain.any { it is SocketTimeoutException } ||
            contains("timeout") || contains("timed out") ->
            "连接超时，请检查地址、端口、网络或 VPN"

        contains("Algorithm negotiation fail") || contains("no matching") ->
            "加密算法协商失败：服务器版本可能过旧或算法不兼容"

        else -> error.message?.takeIf { it.isNotBlank() } ?: "SSH 连接失败"
    }
}

internal fun mapSshChannelError(error: Throwable): String {
    val message = error.message.orEmpty()
    return when {
        message.contains("channel is not opened", ignoreCase = true) ->
            "无法打开远程命令通道"
        message.contains("session is down", ignoreCase = true) ->
            "SSH 会话已断开，请重新连接"
        else -> message.ifBlank { "远程命令执行失败" }
    }
}