package com.al.jmsearcher.tools.server.ssh

import org.bouncycastle.util.encoders.Base64
import java.security.MessageDigest

/** SSH 登录使用的认证方式。密码与私钥默认只保存在内存里。 */
internal enum class SshAuthMode { Password, PrivateKey }

/**
 * 一次 SSH 连接所需的参数。
 *
 * [privateKey] 是用户通过系统文件选择器导入的原始私钥字节；[password]、
 * [privateKeyPassphrase] 默认只在内存中存在。只有用户显式开启「记住」时，
 * 才会用 Android Keystore 加密后随连接历史保存，磁盘上不会出现明文。
 */
internal data class SshConnectionConfig(
    val host: String,
    val port: Int,
    val user: String,
    val authMode: SshAuthMode,
    val password: String = "",
    val privateKey: ByteArray? = null,
    val privateKeyName: String? = null,
    val privateKeyPassphrase: String = "",
)

/**
 * 服务器的主机公钥。
 *
 * 首次连接时展示 SHA-256 指纹让用户确认，之后每次连接都要求公钥字节完全一致；
 * 指纹变化会被直接阻止，避免中间人攻击。
 */
internal data class SshHostKey(
    val host: String,
    val port: Int,
    val algorithm: String,
    val keyBase64: String,
) {
    val identity: String get() = identityOf(host, port)

    val fingerprint: String get() = sshKeyFingerprint(keyBase64)
}

/** 保存在本机 known_hosts 里的主机公钥；不包含任何登录凭据。 */
internal data class SshKnownHost(
    val host: String,
    val port: Int,
    val algorithm: String,
    val keyBase64: String,
    val addedAt: Long,
) {
    val identity: String get() = identityOf(host, port)
}

/**
 * 保存在本机的历史连接。
 *
 * 凭据字段只有在用户显式开启「记住」时才存在，内容是用 Android Keystore
 * 中的 AES-GCM 密钥加密后的密文；本类不会保存任何明文密码或私钥。
 */
internal data class SshConnectionHistory(
    val host: String,
    val port: Int,
    val user: String,
    val authMode: SshAuthMode,
    val privateKeyName: String? = null,
    val encryptedPassword: String? = null,
    val encryptedPrivateKey: String? = null,
    val encryptedKeyPassphrase: String? = null,
    val lastConnectedAt: Long = 0L,
) {
    val identity: String get() = "${identityOf(host, port)}|${user.trim().lowercase()}"

    /** 是否保存了可以一键登录的凭据。 */
    val hasSavedSecret: Boolean
        get() = when (authMode) {
            SshAuthMode.Password -> encryptedPassword != null
            SshAuthMode.PrivateKey -> encryptedPrivateKey != null
        }
}

/** 连接成功后展示的服务器信息。 */
internal data class SshServerInfo(
    val serverVersion: String,
    val hostKey: SshHostKey,
)

/** 等待用户确认的主机指纹。 */
internal data class SshPendingHostKey(
    val hostKey: SshHostKey,
    /** 不为空表示这个服务器之前保存过指纹，本次指纹发生了变化。 */
    val previous: SshKnownHost? = null,
) {
    val isChanged: Boolean get() = previous != null
}

internal enum class SshEntryState { Running, Success, Error }

/** 终端里的一条命令及输出，按执行顺序保留。 */
internal data class SshCommandEntry(
    val id: Long,
    val command: String,
    val cwd: String,
    val state: SshEntryState = SshEntryState.Running,
    val output: String = "",
    val exitCode: Int? = null,
    val elapsedMs: Long = 0L,
    val error: String? = null,
    val canceled: Boolean = false,
    val truncated: Boolean = false,
)

/** 远程命令的执行结果。 */
internal data class SshCommandResult(
    val output: String,
    val cwd: String?,
    val exitCode: Int?,
    val elapsedMs: Long,
    val truncated: Boolean = false,
    val canceled: Boolean = false,
    val timedOut: Boolean = false,
)

internal class SshException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 主机密钥缺失或不匹配；[hostKey] 是服务器本次实际出示的公钥。 */
internal class SshHostKeyException(
    val hostKey: SshHostKey,
    val changed: Boolean,
    message: String,
) : Exception(message)

internal fun identityOf(host: String, port: Int): String = "${host.trim().lowercase()}:$port"

/** 与 OpenSSH 一致的 SHA-256 指纹格式（去掉 Base64 末尾的 = 填充）。 */
internal fun sshKeyFingerprint(keyBase64: String): String = runCatching {
    val keyBytes = Base64.decode(keyBase64)
    val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
    "SHA256:" + Base64.toBase64String(digest).trimEnd('=')
}.getOrDefault("SHA256:（无效密钥）")