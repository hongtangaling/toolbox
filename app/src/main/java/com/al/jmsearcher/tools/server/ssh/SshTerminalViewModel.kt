package com.al.jmsearcher.tools.server.ssh

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SSH 终端的状态与业务逻辑。
 *
 * 安全约定：
 * - 密码、私钥字节、私钥口令只存在于内存，断开连接时立即清空；
 * - 首次连接必须确认服务器 SHA-256 指纹，之后指纹不一致会阻止连接；
 * - 只有用户显式确认「仍然信任」才会覆盖已保存的指纹。
 */
internal class SshTerminalViewModel(application: Application) : AndroidViewModel(application) {

    private val knownHostStore = SshKnownHostStore(application)
    private val historyStore = SshHistoryStore(application)

    private var sshClient: SshConnection? = null

    @Volatile
    private var runningChannel: Channel? = null

    private val commandCanceled = AtomicBoolean(false)

    private var entryCounter = 0L

    private var pendingConfig: SshConnectionConfig? = null

    /** 发起连接时的「记住凭据」选择，主机指纹确认期间保持不变。 */
    private var pendingRememberSecret = false

    var host by mutableStateOf("")
        private set
    var port by mutableStateOf("22")
        private set
    var user by mutableStateOf("")
        private set

    var authMode by mutableStateOf(SshAuthMode.Password)
        private set
    var password by mutableStateOf("")
        private set
    var privateKeyBytes by mutableStateOf<ByteArray?>(null)
        private set
    var privateKeyName by mutableStateOf<String?>(null)
        private set
    var privateKeyPassphrase by mutableStateOf("")
        private set

    var importError by mutableStateOf<String?>(null)
        private set
    var connectionError by mutableStateOf<String?>(null)
        private set
    var connecting by mutableStateOf(false)
        private set

    var serverInfo by mutableStateOf<SshServerInfo?>(null)
        private set

    val isConnected: Boolean get() = serverInfo != null

    var pendingHostKey by mutableStateOf<SshPendingHostKey?>(null)
        private set

    var knownHosts by mutableStateOf<List<SshKnownHost>>(emptyList())
        private set

    var history by mutableStateOf<List<SshConnectionHistory>>(emptyList())
        private set

    /** 是否把本次密码 / 私钥用 Keystore 加密后随连接历史保存。 */
    var rememberSecret by mutableStateOf(false)
        private set

    /** 递增后让密码输入框获得焦点（从历史记录填充但未保存密码时）。 */
    var passwordFocusRequest by mutableStateOf(0)
        private set

    var commandText by mutableStateOf("")
        private set
    var commandRunning by mutableStateOf(false)
        private set
    var remoteCwd by mutableStateOf("~")
        private set
    var transcript by mutableStateOf<List<SshCommandEntry>>(emptyList())
        private set

    /** 最近一次服务器状态采样；连接建立后每 2 秒自动刷新一次。 */
    var metrics by mutableStateOf<SshMetricsSnapshot?>(null)
        private set
    var metricsHistory by mutableStateOf<List<SshMetricsSnapshot>>(emptyList())
        private set
    var metricsError by mutableStateOf<String?>(null)
        private set
    var metricsLoading by mutableStateOf(false)
        private set

    private var metricsJob: Job? = null
    private var metricsPrevious: SshMetricsRaw? = null

    init {
        viewModelScope.launch {
            knownHostStore.knownHosts.collect { knownHosts = it }
        }
        viewModelScope.launch {
            historyStore.history.collect { history = it }
        }
    }

    fun updateHost(value: String) {
        host = value
        connectionError = null
    }

    fun updatePort(value: String) {
        port = value.filter { it.isDigit() }.take(5)
        connectionError = null
    }

    fun updateUser(value: String) {
        user = value
        connectionError = null
    }

    fun updatePassword(value: String) {
        password = value
        connectionError = null
    }

    fun updatePrivateKeyPassphrase(value: String) {
        privateKeyPassphrase = value
        connectionError = null
    }

    fun updateRememberSecret(value: Boolean) {
        rememberSecret = value
    }

    fun updateAuthMode(mode: SshAuthMode) {
        if (authMode == mode) return
        authMode = mode
        // 换认证方式后必须重新显式选择是否记住凭据。
        rememberSecret = false
        connectionError = null
        importError = null
        if (mode == SshAuthMode.Password) {
            privateKeyBytes = null
            privateKeyName = null
            privateKeyPassphrase = ""
        } else {
            password = ""
        }
    }

    /** 从系统文件选择器导入 OpenSSH / PEM 私钥，只读取进内存。 */
    fun importPrivateKey(uri: Uri) {
        importError = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { readPrivateKey(uri) }
            }
            result.onSuccess { (bytes, name) ->
                privateKeyBytes = bytes
                privateKeyName = name
                authMode = SshAuthMode.PrivateKey
                password = ""
                connectionError = null
            }.onFailure { error ->
                importError = error.message ?: "无法读取私钥文件"
            }
        }
    }

    fun connect() {
        if (connecting || isConnected) return
        importError = null
        val config = buildConfig() ?: return
        connectionError = null
        connecting = true
        pendingRememberSecret = rememberSecret

        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    knownHostStore.knownHosts.first().firstOrNull {
                        it.identity == identityOf(config.host, config.port)
                    }
                }.getOrNull()
            }

            if (saved != null) {
                val expected = SshHostKey(
                    host = saved.host,
                    port = saved.port,
                    algorithm = saved.algorithm,
                    keyBase64 = saved.keyBase64,
                )
                startSession(config, expected, saved)
                return@launch
            }

            // 首次连接：只做密钥交换拿指纹，不发送任何登录凭据。
            val probe = withContext(Dispatchers.IO) {
                runCatching { SshExplorer.probeHostKey(config) }
            }
            connecting = false
            probe.onSuccess { hostKey ->
                pendingConfig = config
                pendingHostKey = SshPendingHostKey(hostKey)
            }.onFailure { error ->
                connectionError = error.message ?: "无法获取服务器主机密钥"
            }
        }
    }

    /** 用户确认首次指纹，或明确接受指纹变化后，保存并连接。 */
    fun confirmPendingHostKey() {
        val pending = pendingHostKey ?: return
        val config = pendingConfig ?: return
        if (connecting) return
        pendingHostKey = null
        connectionError = null

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    knownHostStore.upsert(
                        SshKnownHost(
                            host = pending.hostKey.host,
                            port = pending.hostKey.port,
                            algorithm = pending.hostKey.algorithm,
                            keyBase64 = pending.hostKey.keyBase64,
                            addedAt = System.currentTimeMillis(),
                        ),
                    )
                }
            }
            startSession(config, pending.hostKey, pending.previous)
        }
    }

    fun cancelPendingHostKey() {
        pendingHostKey = null
        pendingConfig = null
        connecting = false
    }

    fun forgetKnownHost(entry: SshKnownHost) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { knownHostStore.remove(entry.host, entry.port) }
            }
        }
    }

    /**
     * 选择一条历史连接：填好服务器信息，保存了凭据就直接连接，否则留给用户补全。
     *
     * 解密失败通常意味着应用数据被清除或换了设备，此时退回手动输入。
     */
    fun openHistory(entry: SshConnectionHistory) {
        if (connecting || isConnected) return
        host = entry.host
        port = entry.port.toString()
        user = entry.user
        authMode = entry.authMode
        privateKeyName = entry.privateKeyName
        password = ""
        privateKeyBytes = null
        privateKeyPassphrase = ""
        connectionError = null
        importError = null

        when (entry.authMode) {
            SshAuthMode.Password -> {
                val savedPassword = entry.encryptedPassword
                    ?.let { payload ->
                        runCatching { SshSecretVault.decrypt(payload) }.getOrNull()
                    }
                    ?.takeIf { it.isNotEmpty() }
                if (savedPassword != null) {
                    password = savedPassword
                    rememberSecret = true
                    connect()
                } else {
                    rememberSecret = false
                    if (entry.encryptedPassword != null) {
                        connectionError = "已保存的密码无法解密，请重新输入"
                    }
                    passwordFocusRequest++
                }
            }

            SshAuthMode.PrivateKey -> {
                val savedKey = entry.encryptedPrivateKey
                    ?.let { payload ->
                        runCatching { SshSecretVault.decrypt(payload) }.getOrNull()
                    }
                    ?.takeIf { it.isNotEmpty() }
                if (savedKey != null) {
                    privateKeyBytes = savedKey.toByteArray(Charsets.UTF_8)
                    privateKeyPassphrase = entry.encryptedKeyPassphrase
                        ?.let { payload ->
                            runCatching { SshSecretVault.decrypt(payload) }.getOrNull()
                        }
                        .orEmpty()
                    rememberSecret = true
                    connect()
                } else {
                    rememberSecret = false
                    if (entry.encryptedPrivateKey != null) {
                        connectionError = "已保存的私钥无法解密，请重新选择私钥文件"
                    } else {
                        importError = "该记录没有保存私钥，请重新选择私钥文件"
                    }
                }
            }
        }
    }

    fun removeHistory(entry: SshConnectionHistory) {
        viewModelScope.launch { historyStore.remove(entry) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyStore.clear() }
    }

    fun disconnect() {
        val client = sshClient
        sshClient = null
        commandCanceled.set(true)
        runningChannel?.let { channel -> runCatching { channel.disconnect() } }
        runningChannel = null
        if (client != null) {
            viewModelScope.launch(Dispatchers.IO) { client.disconnect() }
        }

        serverInfo = null
        connecting = false
        commandRunning = false
        pendingHostKey = null
        pendingConfig = null
        transcript = emptyList()
        commandText = ""
        remoteCwd = "~"
        stopMetrics()

        // 凭据只在会话期间保留，断开后立即从内存清除。
        password = ""
        privateKeyBytes = null
        privateKeyName = null
        privateKeyPassphrase = ""
        rememberSecret = false
        connectionError = null
        importError = null
    }

    fun updateCommandText(value: String) {
        if (!commandRunning) commandText = value
    }

    fun runCommand() {
        if (!isConnected || commandRunning) return
        val client = sshClient ?: return
        val command = commandText.trim()
        if (command.isEmpty()) return

        val entry = SshCommandEntry(
            id = ++entryCounter,
            command = command,
            cwd = remoteCwd,
        )
        transcript = (transcript + entry).takeLast(MAX_TRANSCRIPT_ENTRIES)
        commandText = ""
        commandRunning = true
        commandCanceled.set(false)
        val startCwd = remoteCwd

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    client.execute(
                        command = command,
                        cwd = startCwd,
                        timeoutMs = COMMAND_TIMEOUT_MS,
                        isCanceled = { commandCanceled.get() },
                        onChannelReady = { channel -> runningChannel = channel },
                        onOutput = { partialOutput ->
                            // 回调来自 IO 线程；切回主线程更新 Compose 状态，
                            // 让 docker logs -f 这类长驻命令边执行边显示输出。
                            viewModelScope.launch {
                                updateEntry(entry.id) { current ->
                                    if (current.state == SshEntryState.Running) {
                                        current.copy(output = partialOutput)
                                    } else {
                                        current
                                    }
                                }
                            }
                        },
                    )
                }
            }
            runningChannel = null
            commandRunning = false

            result.onSuccess { commandResult ->
                commandResult.cwd?.takeIf { it.isNotBlank() }?.let { remoteCwd = it }
                // 用户主动停止时只显示状态行里的「已中断」，避免重复输出一行。
                val errorText = if (commandResult.timedOut) {
                    "命令超时（${COMMAND_TIMEOUT_MS / 1000} 秒），已中断"
                } else {
                    null
                }
                val failed = commandResult.canceled ||
                    commandResult.timedOut ||
                    (commandResult.exitCode != null && commandResult.exitCode != 0)
                updateEntry(entry.id) {
                    it.copy(
                        state = if (failed) SshEntryState.Error else SshEntryState.Success,
                        output = commandResult.output,
                        exitCode = commandResult.exitCode,
                        elapsedMs = commandResult.elapsedMs,
                        error = errorText,
                        canceled = commandResult.canceled,
                        truncated = commandResult.truncated,
                    )
                }
            }.onFailure { error ->
                val wasCanceled = commandCanceled.get()
                updateEntry(entry.id) {
                    it.copy(
                        state = SshEntryState.Error,
                        error = if (wasCanceled) null else {
                            error.message ?: "远程命令执行失败"
                        },
                        canceled = wasCanceled,
                    )
                }
                if (!wasCanceled && !client.isConnected) {
                    connectionError = "SSH 连接已断开，请重新连接"
                    sshClient = null
                    serverInfo = null
                    connecting = false
                    stopMetrics()
                }
            }
        }
    }

    fun stopCommand() {
        if (!commandRunning) return
        commandCanceled.set(true)
        runningChannel?.let { channel -> runCatching { channel.disconnect() } }
    }

    fun clearTerminal() {
        if (commandRunning) return
        transcript = emptyList()
    }

    override fun onCleared() {
        stopMetrics()
        commandCanceled.set(true)
        runningChannel?.let { channel -> runCatching { channel.disconnect() } }
        runningChannel = null
        sshClient?.let { client -> runCatching { client.disconnect() } }
        sshClient = null
        super.onCleared()
    }

    /** 连接建立后开始轮询服务器状态；只读取 `/proc` 与 `df`，不修改服务器。 */
    private fun startMetricsPolling(connection: SshConnection) {
        stopMetrics()
        metricsLoading = true
        metricsJob = viewModelScope.launch {
            while (isActive && sshClient === connection && connection.isConnected) {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        connection.execute(
                            command = SSH_METRICS_COMMAND,
                            cwd = null,
                            timeoutMs = METRICS_TIMEOUT_MS,
                            isCanceled = { !isActive },
                            onChannelReady = {},
                        )
                    }
                }
                if (!isActive) break

                val commandResult = result.getOrNull()
                if (commandResult != null) {
                    val reading = parseSshMetrics(
                        output = commandResult.output,
                        previous = metricsPrevious,
                        nowMs = System.currentTimeMillis(),
                    )
                    if (reading.snapshot.hasData) {
                        metrics = reading.snapshot
                        metricsHistory = (metricsHistory + reading.snapshot)
                            .takeLast(METRICS_HISTORY_LIMIT)
                        metricsPrevious = reading.raw
                        metricsError = null
                    } else {
                        metricsError = "未能读取服务器状态，目标系统可能不是 Linux"
                    }
                } else {
                    metricsError = result.exceptionOrNull()?.message ?: "读取服务器状态失败"
                }
                metricsLoading = false

                if (sshClient !== connection || !connection.isConnected) break
                delay(METRICS_INTERVAL_MS)
            }
            metricsLoading = false
            if (sshClient === connection && !connection.isConnected) {
                markConnectionLost()
            }
        }
    }

    private fun stopMetrics() {
        metricsJob?.cancel()
        metricsJob = null
        metrics = null
        metricsHistory = emptyList()
        metricsPrevious = null
        metricsError = null
        metricsLoading = false
    }

    /** 后台采样发现会话已断开时，把界面退回连接表单。 */
    private fun markConnectionLost() {
        if (serverInfo == null) return
        connectionError = "SSH 连接已断开，请重新连接"
        sshClient = null
        serverInfo = null
        connecting = false
        commandCanceled.set(true)
        stopMetrics()
    }

    private suspend fun startSession(
        config: SshConnectionConfig,
        expected: SshHostKey,
        previous: SshKnownHost?,
    ) {
        connecting = true
        connectionError = null
        val result = withContext(Dispatchers.IO) {
            runCatching { SshExplorer.connect(config, expected) }
        }

        result.onSuccess { connection ->
            sshClient = connection
            serverInfo = connection.serverInfo
            connecting = false
            pendingHostKey = null
            pendingConfig = null
            connectionError = null
            transcript = emptyList()
            commandText = ""
            commandCanceled.set(false)
            remoteCwd = withContext(Dispatchers.IO) {
                runCatching {
                    connection.execute(
                        command = "pwd",
                        cwd = null,
                        timeoutMs = 10_000,
                        isCanceled = { false },
                        onChannelReady = {},
                    )
                }.getOrNull()?.cwd?.takeIf { it.isNotBlank() }
            } ?: "~"
            saveHistory(config)
            startMetricsPolling(connection)
        }.onFailure { error ->
            connecting = false
            if (error is SshHostKeyException) {
                pendingConfig = config
                pendingHostKey = SshPendingHostKey(error.hostKey, previous)
                connectionError = "服务器主机密钥与已保存的指纹不一致，连接已被阻止。"
            } else {
                connectionError = error.message ?: "SSH 连接失败"
            }
        }
    }

    /**
 * 连接成功后保存历史记录。凭据仅在用户显式开启「记住」时加密保存；
 * 关闭「记住」后重连会用同一 identity 覆盖旧记录，顺带清掉旧密文。
 */
    private suspend fun saveHistory(config: SshConnectionConfig) {
        val remember = pendingRememberSecret
        val encryptedPassword = if (
            remember && config.authMode == SshAuthMode.Password && config.password.isNotEmpty()
        ) {
            withContext(Dispatchers.IO) { SshSecretVault.encrypt(config.password) }
        } else {
            null
        }
        val encryptedPrivateKey = if (
            remember && config.authMode == SshAuthMode.PrivateKey
        ) {
            config.privateKey?.takeIf { it.isNotEmpty() }?.let { key ->
                withContext(Dispatchers.IO) {
                    SshSecretVault.encrypt(String(key, Charsets.UTF_8))
                }
            }
        } else {
            null
        }
        val encryptedPassphrase = if (
            remember && config.authMode == SshAuthMode.PrivateKey &&
            config.privateKeyPassphrase.isNotEmpty()
        ) {
            withContext(Dispatchers.IO) {
                SshSecretVault.encrypt(config.privateKeyPassphrase)
            }
        } else {
            null
        }

        withContext(Dispatchers.IO) {
            runCatching {
                historyStore.upsert(
                    SshConnectionHistory(
                        host = config.host,
                        port = config.port,
                        user = config.user,
                        authMode = config.authMode,
                        privateKeyName = config.privateKeyName,
                        encryptedPassword = encryptedPassword,
                        encryptedPrivateKey = encryptedPrivateKey,
                        encryptedKeyPassphrase = encryptedPassphrase,
                        lastConnectedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private fun buildConfig(): SshConnectionConfig? {
        val hostValue = host.trim()
        val userValue = user.trim()
        val portValue = port.trim().toIntOrNull()
        val keyBytes = privateKeyBytes
        val error = when {
            hostValue.isEmpty() -> "请输入服务器地址"
            hostValue.any { it.isWhitespace() } -> "服务器地址不能包含空格"
            portValue == null || portValue !in 1..65535 -> "端口必须是 1-65535 之间的数字"
            userValue.isEmpty() -> "请输入用户名"
            authMode == SshAuthMode.Password && password.isEmpty() -> "请输入密码"
            authMode == SshAuthMode.PrivateKey && (keyBytes == null || keyBytes.isEmpty()) ->
                "请选择私钥文件"
            else -> null
        }
        if (error != null) {
            connectionError = error
            return null
        }
        return SshConnectionConfig(
            host = hostValue,
            port = portValue ?: 22,
            user = userValue,
            authMode = authMode,
            password = password,
            privateKey = keyBytes,
            privateKeyName = privateKeyName,
            privateKeyPassphrase = privateKeyPassphrase,
        )
    }

    private fun updateEntry(
        id: Long,
        transform: (SshCommandEntry) -> SshCommandEntry,
    ) {
        transcript = transcript.map { entry ->
            if (entry.id == id) transform(entry) else entry
        }
    }

    private fun readPrivateKey(uri: Uri): Pair<ByteArray, String> {
        val resolver = getApplication<Application>().contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "私钥文件"

        val bytes = resolver.openInputStream(uri)?.use { input ->
            readLimited(input, MAX_PRIVATE_KEY_BYTES)
        } ?: throw SshException("无法打开私钥文件")
        if (bytes.isEmpty()) throw SshException("私钥文件是空的")

        val preview = runCatching {
            String(bytes, 0, minOf(bytes.size, 4096), Charsets.US_ASCII)
        }.getOrDefault("")
        if (preview.contains("PuTTY-User-Key-File")) {
            throw SshException("暂不支持 PuTTY .ppk 格式，请先转换为 OpenSSH 格式")
        }
        if (!preview.contains("PRIVATE KEY")) {
            throw SshException("这不是可识别的 PEM / OpenSSH 私钥文件")
        }
        return bytes to displayName
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            if (output.size() + read > maxBytes) {
                throw SshException("私钥文件超过 ${maxBytes / 1024} KB，无法导入")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private companion object {
        const val COMMAND_TIMEOUT_MS = 300_000L
        const val MAX_TRANSCRIPT_ENTRIES = 30
        const val MAX_PRIVATE_KEY_BYTES = 128 * 1024
        const val METRICS_INTERVAL_MS = 2_000L
        const val METRICS_TIMEOUT_MS = 8_000L
        const val METRICS_HISTORY_LIMIT = 60
    }
}