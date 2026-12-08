package com.al.jmsearcher.tools.server.sftp

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.al.jmsearcher.tools.server.ssh.SshAuthMode
import com.al.jmsearcher.tools.server.ssh.SshConnection
import com.al.jmsearcher.tools.server.ssh.SshConnectionConfig
import com.al.jmsearcher.tools.server.ssh.SshConnectionHistory
import com.al.jmsearcher.tools.server.ssh.SshException
import com.al.jmsearcher.tools.server.ssh.SshExplorer
import com.al.jmsearcher.tools.server.ssh.SshHistoryStore
import com.al.jmsearcher.tools.server.ssh.SshHostKey
import com.al.jmsearcher.tools.server.ssh.SshKnownHost
import com.al.jmsearcher.tools.server.ssh.SshKnownHostStore
import com.al.jmsearcher.tools.server.ssh.SshPendingHostKey
import com.al.jmsearcher.tools.server.ssh.SshSecretVault
import com.al.jmsearcher.tools.server.ssh.identityOf
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.SftpProgressMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * SFTP 文件管理的状态与业务逻辑。
 *
 * 安全约定与 SSH 终端一致：主机指纹必须确认并固定；密码、私钥和口令默认只存在
 * 内存中，只有用户显式开启「记住」才会用 Android Keystore 加密后随连接历史保存。
 * 所有文件操作都通过 SFTP 子系统完成，不拼接 shell 命令。
 */
internal class SftpBrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val knownHostStore = SshKnownHostStore(application)
    private val historyStore = SshHistoryStore(application)
    private val downloadStore = SftpDownloadStore(application)
    private val bookmarkStore = SftpBookmarkStore(application)
    private var allBookmarks: List<SftpBookmark> = emptyList()

    private var connection: SshConnection? = null
    private var sftp: ChannelSftp? = null
    private val channelMutex = Mutex()

    private var listingJob: Job? = null
    private var listingGeneration = 0
    private var allEntries: List<SftpEntry> = emptyList()

    private var pendingConfig: SshConnectionConfig? = null
    private var pendingRememberSecret = false

    @Volatile
    private var transferCanceled = false

    @Volatile
    private var activeTransferTotal = 0L

    private var lastProgressAt = 0L

    // ---- 登录表单 ----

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
    var rememberSecret by mutableStateOf(false)
        private set

    var pendingHostKey by mutableStateOf<SshPendingHostKey?>(null)
        private set
    var knownHosts by mutableStateOf<List<SshKnownHost>>(emptyList())
        private set
    var history by mutableStateOf<List<SshConnectionHistory>>(emptyList())
        private set

    var serverInfo by mutableStateOf<com.al.jmsearcher.tools.server.ssh.SshServerInfo?>(null)
        private set

    val isConnected: Boolean get() = serverInfo != null

    // ---- 文件列表 ----

    var currentPath by mutableStateOf("/")
        private set
    var entries by mutableStateOf<List<SftpEntry>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var listingError by mutableStateOf<String?>(null)
        private set
    var visibleTotal by mutableStateOf(0)
        private set
    var listingTruncated by mutableStateOf(false)
        private set

    var sort by mutableStateOf(SftpSort.Name)
        private set
    var showHidden by mutableStateOf(false)
        private set

    // ---- 传输与操作状态 ----

    var transferring by mutableStateOf(false)
        private set
    var transferLabel by mutableStateOf<String?>(null)
        private set
    var transferBytes by mutableStateOf(0L)
        private set
    var transferTotal by mutableStateOf(0L)
        private set

    var operationRunning by mutableStateOf(false)
        private set

    var feedback by mutableStateOf<SftpFeedback?>(null)
        private set

    /** 内存中的复制 / 剪切目标，不写入磁盘，断开连接后立即清空。 */
    var clipboard by mutableStateOf<SftpClipboard?>(null)
        private set

    // ---- 常用目录书签 ----

    /** 当前服务器保存的常用目录，切换服务器后自动过滤。 */
    var bookmarks by mutableStateOf<List<SftpBookmark>>(emptyList())
        private set

    val isCurrentBookmarked: Boolean
        get() {
            val path = normalizeRemotePath(currentPath)
            return bookmarks.any { normalizeRemotePath(it.path) == path }
        }

    // ---- 在线预览 ----

    /** 非空表示预览对话框正在显示该文件。 */
    var previewEntry by mutableStateOf<SftpEntry?>(null)
        private set
    var previewLoading by mutableStateOf(false)
        private set
    var previewError by mutableStateOf<String?>(null)
        private set
    var previewText by mutableStateOf<SftpPreviewText?>(null)
        private set
    var previewImage by mutableStateOf<Bitmap?>(null)
        private set

    init {
        viewModelScope.launch {
            knownHostStore.knownHosts.collect { knownHosts = it }
        }
        viewModelScope.launch {
            historyStore.history.collect { history = it }
        }
        viewModelScope.launch {
            bookmarkStore.bookmarks.collect {
                allBookmarks = it
                refreshBookmarks()
            }
        }
    }

    // ---------------------------------------------------------------------
    // 登录
    // ---------------------------------------------------------------------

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
                startSession(config, saved.toHostKey(), saved)
                return@launch
            }

            // 首次连接只做密钥交换，不发送密码或私钥。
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
                    ?.let { payload -> SshSecretVault.decrypt(payload) }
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
                }
            }

            SshAuthMode.PrivateKey -> {
                val savedKey = entry.encryptedPrivateKey
                    ?.let { payload -> SshSecretVault.decrypt(payload) }
                    ?.takeIf { it.isNotEmpty() }
                if (savedKey != null) {
                    privateKeyBytes = savedKey.toByteArray(Charsets.UTF_8)
                    privateKeyPassphrase = entry.encryptedKeyPassphrase
                        ?.let { payload -> SshSecretVault.decrypt(payload) }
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
        val channel = sftp
        val client = connection
        sftp = null
        connection = null
        listingJob?.cancel()
        listingJob = null
        transferCanceled = true

        viewModelScope.launch(Dispatchers.IO) {
            runCatching { channel?.disconnect() }
            runCatching { client?.disconnect() }
        }

        serverInfo = null
        connecting = false
        loading = false
        operationRunning = false
        transferring = false
        transferLabel = null
        transferBytes = 0
        transferTotal = 0
        pendingHostKey = null
        pendingConfig = null
        allEntries = emptyList()
        entries = emptyList()
        visibleTotal = 0
        listingTruncated = false
        listingError = null
        currentPath = "/"
        feedback = null
        clipboard = null
        closePreview()
        refreshBookmarks()

        password = ""
        privateKeyBytes = null
        privateKeyName = null
        privateKeyPassphrase = ""
        rememberSecret = false
        connectionError = null
        importError = null
    }

    // ---------------------------------------------------------------------
    // 目录浏览
    // ---------------------------------------------------------------------

    fun openDirectory(path: String) {
        val channel = sftp ?: return
        if (transferring || operationRunning) return
        if (path.isBlank()) return

        loading = true
        listingError = null
        val generation = ++listingGeneration
        listingJob?.cancel()
        listingJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { listDirectory(channel, path) }
            }
            if (generation != listingGeneration) return@launch
            loading = false
            result.onSuccess { (directory, list) ->
                currentPath = directory
                allEntries = list.map { entry -> entry.toSftpEntry(channel, directory) }
                applyViewOptions()
            }.onFailure { error ->
                listingError = mapSftpError(error, "打开目录")
                if (!channel.isConnected) markConnectionLost()
            }
        }
    }

    fun refresh() {
        openDirectory(currentPath)
    }

    fun navigateUp() {
        if (currentPath == "/") return
        openDirectory(remoteParentPath(currentPath))
    }

    /** 跳转路径栏 / 书签输入的目录；相对路径按当前目录解析。 */
    fun navigateToPath(input: String) {
        val path = resolveSftpPathInput(currentPath, input) ?: return
        openDirectory(path)
    }

    fun toggleCurrentBookmark() {
        val hostKey = serverInfo?.hostKey ?: return
        val path = normalizeRemotePath(currentPath)
        val existing = bookmarks.firstOrNull { normalizeRemotePath(it.path) == path }
        viewModelScope.launch {
            if (existing != null) {
                withContext(Dispatchers.IO) {
                    runCatching { bookmarkStore.remove(existing) }
                }
                feedback = SftpFeedback("已取消收藏 $path")
            } else {
                withContext(Dispatchers.IO) {
                    runCatching {
                        bookmarkStore.add(
                            SftpBookmark(
                                host = hostKey.host,
                                port = hostKey.port,
                                path = path,
                                addedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
                feedback = SftpFeedback("已收藏 $path")
            }
        }
    }

    fun removeBookmark(bookmark: SftpBookmark) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { bookmarkStore.remove(bookmark) }
            }
            feedback = SftpFeedback("已删除书签 ${bookmark.path}")
        }
    }

    fun changeShowHidden(value: Boolean) {
        if (showHidden == value) return
        showHidden = value
        applyViewOptions()
    }

    fun changeSort(value: SftpSort) {
        if (sort == value) return
        sort = value
        applyViewOptions()
    }

    fun dismissFeedback() {
        feedback = null
    }

    // ---------------------------------------------------------------------
    // 文件操作
    // ---------------------------------------------------------------------

    fun download(entry: SftpEntry) {
        if (transferring || operationRunning) return
        if (entry.isDirectory) {
            feedback = SftpFeedback("文件夹不能直接下载，请进入文件夹后选择文件", true)
            return
        }
        val channel = sftp ?: return

        transferring = true
        transferCanceled = false
        transferBytes = 0
        transferTotal = entry.size.coerceAtLeast(0L)
        activeTransferTotal = transferTotal
        lastProgressAt = 0L
        transferLabel = "正在下载 ${entry.name}"
        feedback = null

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                channelMutex.withLock {
                    runCatching {
                        val sink = downloadStore.open(entry.name)
                        try {
                            channel.get(
                                entry.path,
                                sink.stream,
                                createProgressMonitor(),
                            )
                            if (transferCanceled) {
                                // JSch 在进度回调返回 false 后会跳过剩余数据并正常返回，
                                // 不会抛出异常，因此这里必须主动删除半成品。
                                downloadStore.abort(sink)
                            } else {
                                sink.stream.flush()
                                sink.stream.close()
                                downloadStore.finish(sink)
                                sink.label
                            }
                        } catch (error: Throwable) {
                            runCatching { sink.stream.close() }
                            downloadStore.abort(sink)
                            throw error
                        }
                    }
                }
            }

            transferring = false
            transferLabel = null
            if (transferCanceled) {
                feedback = SftpFeedback("已取消下载 ${entry.name}")
            } else {
                result.onSuccess { label ->
                    if (label != null) {
                        transferBytes = activeTransferTotal
                        feedback = SftpFeedback("已下载到 $label")
                    }
                }.onFailure { error ->
                    feedback = SftpFeedback(mapSftpError(error, "下载"), true)
                    if (!channel.isConnected) markConnectionLost()
                }
            }
        }
    }

    fun upload(uris: List<Uri>) {
        if (transferring || operationRunning || uris.isEmpty()) return
        val channel = sftp ?: return
        val directory = currentPath
        val existingNames = allEntries.mapTo(mutableSetOf()) { it.name }
        val resolver = getApplication<Application>().contentResolver

        transferring = true
        transferCanceled = false
        transferBytes = 0
        transferTotal = 0
        activeTransferTotal = 0
        lastProgressAt = 0L
        transferLabel = "准备上传…"
        feedback = null

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                channelMutex.withLock {
                    runCatching {
                        val uploaded = mutableListOf<String>()
                        val errors = mutableListOf<String>()
                        for ((index, uri) in uris.withIndex()) {
                            if (transferCanceled) break
                            val (rawName, size) = queryUploadInfo(resolver, uri)
                            val targetName = uniqueSftpName(
                                sanitizeSftpUploadName(rawName),
                                existingNames,
                            )
                            val targetPath = remoteChildPath(directory, targetName)
                            activeTransferTotal = size.coerceAtLeast(0L)
                            withContext(Dispatchers.Main) {
                                transferLabel =
                                    "正在上传 ${index + 1}/${uris.size}：$targetName"
                                transferBytes = 0
                                transferTotal = activeTransferTotal
                            }

                            try {
                                val input = resolver.openInputStream(uri)
                                    ?: throw IOException("无法读取所选文件")
                                input.use { stream ->
                                    channel.put(
                                        stream,
                                        targetPath,
                                        createProgressMonitor(),
                                        ChannelSftp.OVERWRITE,
                                    )
                                }
                                if (transferCanceled) {
                                    // 与下载同理，JSch 取消后会把剩余数据发完并正常返回，
                                    // 需要删除服务器上的半成品文件。
                                    runCatching { channel.rm(targetPath) }
                                    break
                                }
                                uploaded += targetName
                                existingNames += targetName
                            } catch (error: Throwable) {
                                runCatching { channel.rm(targetPath) }
                                if (!transferCanceled) {
                                    errors += "$rawName：${mapSftpError(error, "上传")}"
                                }
                            }
                        }
                        UploadSummary(uploaded, errors)
                    }
                }
            }

            transferring = false
            transferLabel = null
            if (transferCanceled) {
                val uploadedCount = result.getOrNull()?.uploaded?.size ?: 0
                feedback = SftpFeedback(
                    if (uploadedCount > 0) {
                        "已取消上传，${uploadedCount} 个文件已完成"
                    } else {
                        "已取消上传"
                    },
                )
            } else {
                result.onSuccess { summary ->
                    feedback = when {
                        summary.uploaded.isEmpty() && summary.errors.isEmpty() ->
                            SftpFeedback("没有文件被上传")
                        summary.errors.isEmpty() ->
                            SftpFeedback("已上传 ${summary.uploaded.size} 个文件")
                        summary.uploaded.isEmpty() ->
                            SftpFeedback(summary.errors.joinToString("\n"), true)
                        else -> SftpFeedback(
                            "已上传 ${summary.uploaded.size} 个文件，${summary.errors.size} 个失败：\n" +
                                summary.errors.joinToString("\n"),
                            true,
                        )
                    }
                    if (summary.uploaded.isNotEmpty()) refresh()
                }.onFailure { error ->
                    feedback = SftpFeedback(mapSftpError(error, "上传"), true)
                    if (!channel.isConnected) markConnectionLost()
                }
            }
        }
    }

    fun cancelTransfer() {
        if (!transferring) return
        transferCanceled = true
        transferLabel = "正在取消…"
    }

    // ---------------------------------------------------------------------
    // 在线预览
    // ---------------------------------------------------------------------

    /** 读取远程文件到内存并预览；文本按大小截断，图片先降采样再解码。 */
    fun openPreview(entry: SftpEntry) {
        if (entry.isDirectory) {
            feedback = SftpFeedback("文件夹不能预览", true)
            return
        }
        if (previewLoading || transferring || operationRunning) return
        val channel = sftp ?: return

        previewEntry = entry
        previewLoading = true
        previewError = null
        previewText = null
        previewImage = null

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                channelMutex.withLock {
                    runCatching { loadPreview(channel, entry) }
                }
            }
            previewLoading = false
            result.onSuccess { payload ->
                when (payload) {
                    is PreviewPayload.Text -> previewText = payload.content
                    is PreviewPayload.Image -> previewImage = payload.bitmap
                    is PreviewPayload.Unsupported -> previewError = payload.message
                }
            }.onFailure { error ->
                previewError = mapSftpError(error, "预览")
                if (!channel.isConnected) markConnectionLost()
            }
        }
    }

    fun closePreview() {
        previewEntry = null
        previewLoading = false
        previewError = null
        previewText = null
        previewImage = null
    }

    fun delete(entry: SftpEntry) {
        runFileOperation(
            action = "删除",
            successText = "已删除 ${entry.name}",
            changedPath = entry.path,
        ) { channel ->
            if (entry.isDirectory) {
                channel.rmdir(entry.path)
            } else {
                channel.rm(entry.path)
            }
        }
    }

    fun rename(entry: SftpEntry, newName: String) {
        val name = newName.trim()
        val nameError = sftpNameError(name)
        if (nameError != null) {
            feedback = SftpFeedback(nameError, true)
            return
        }
        if (name == entry.name) return
        val directory = currentPath
        runFileOperation(
            action = "重命名",
            successText = "已重命名为 $name",
            changedPath = entry.path,
        ) { channel ->
            val target = remoteChildPath(directory, name)
            if (runCatching { channel.lstat(target) }.isSuccess) {
                throw IllegalStateException("同名文件或目录已存在")
            }
            channel.rename(entry.path, target)
        }
    }

    fun createDirectory(name: String) {
        val directoryName = name.trim()
        val nameError = sftpNameError(directoryName)
        if (nameError != null) {
            feedback = SftpFeedback(nameError, true)
            return
        }
        val directory = currentPath
        runFileOperation(
            action = "新建文件夹",
            successText = "已创建 $directoryName",
        ) { channel ->
            val target = remoteChildPath(directory, directoryName)
            if (runCatching { channel.lstat(target) }.isSuccess) {
                throw IllegalStateException("同名文件或目录已存在")
            }
            channel.mkdir(target)
        }
    }

    // ---------------------------------------------------------------------
    // 复制 / 剪切 / 粘贴（移动）
    // ---------------------------------------------------------------------

    fun copyEntry(entry: SftpEntry) {
        if (transferring || operationRunning) return
        if (entry.isLink) {
            feedback = SftpFeedback("暂不支持复制符号链接，可以使用剪切把它移动到其他目录", true)
            return
        }
        clipboard = SftpClipboard(
            name = entry.name,
            path = entry.path,
            isDirectory = entry.isDirectory,
            mode = SftpClipboardMode.Copy,
        )
        feedback = SftpFeedback("已复制 ${entry.name}，进入目标文件夹后点「粘贴」")
    }

    fun cutEntry(entry: SftpEntry) {
        if (transferring || operationRunning) return
        clipboard = SftpClipboard(
            name = entry.name,
            path = entry.path,
            isDirectory = entry.isDirectory,
            mode = SftpClipboardMode.Cut,
        )
        feedback = SftpFeedback("已剪切 ${entry.name}，进入目标文件夹后点「粘贴」")
    }

    fun clearClipboard() {
        clipboard = null
    }

    fun paste() {
        val clip = clipboard ?: return
        if (transferring || operationRunning) return
        val channel = sftp ?: return
        val directory = currentPath

        if (clip.isDirectory && isSameOrChildPath(clip.path, directory)) {
            feedback = SftpFeedback(
                "不能把文件夹${clip.mode.label}到它自身或子目录中",
                true,
            )
            return
        }

        when (clip.mode) {
            SftpClipboardMode.Cut -> {
                if (remoteParentPath(clip.path) == directory) {
                    clipboard = null
                    feedback = SftpFeedback("${clip.name} 已经在当前文件夹中")
                    return
                }
                moveClipboardEntry(channel, clip, directory)
            }

            SftpClipboardMode.Copy -> copyClipboardEntry(channel, clip, directory)
        }
    }

    private fun moveClipboardEntry(
        channel: ChannelSftp,
        clip: SftpClipboard,
        directory: String,
    ) {
        val existingNames = allEntries.mapTo(mutableSetOf()) { it.name }
        operationRunning = true
        feedback = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                channelMutex.withLock {
                    runCatching {
                        check(runCatching { channel.lstat(clip.path) }.isSuccess) {
                            "源文件或目录已不存在"
                        }
                        val targetName = uniqueSftpName(clip.name, existingNames)
                        val targetPath = remoteChildPath(directory, targetName)
                        if (runCatching { channel.lstat(targetPath) }.isSuccess) {
                            throw IllegalStateException("目标位置已有同名项目")
                        }
                        channel.rename(clip.path, targetPath)
                        targetName
                    }
                }
            }
            operationRunning = false
            result.onSuccess { targetName ->
                clipboard = null
                feedback = SftpFeedback("已移动到 $targetName")
                openDirectory(directory)
            }.onFailure { error ->
                feedback = SftpFeedback(mapSftpError(error, "移动"), true)
                if (!channel.isConnected) markConnectionLost()
            }
        }
    }

    private fun copyClipboardEntry(
        channel: ChannelSftp,
        clip: SftpClipboard,
        directory: String,
    ) {
        val existingNames = allEntries.mapTo(mutableSetOf()) { it.name }
        val cacheDir = getApplication<Application>().cacheDir

        transferring = true
        transferCanceled = false
        transferBytes = 0
        transferTotal = 0
        activeTransferTotal = 0
        lastProgressAt = 0
        transferLabel = "准备复制 ${clip.name}…"
        feedback = null

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                channelMutex.withLock {
                    runCatching {
                        copyRemoteEntry(channel, clip, directory, existingNames, cacheDir)
                    }
                }
            }
            transferring = false
            transferLabel = null
            if (transferCanceled) {
                feedback = SftpFeedback("已取消复制 ${clip.name}，未完成的副本已清理")
            } else {
                result.onSuccess { targetName ->
                    clipboard = null
                    transferBytes = activeTransferTotal
                    feedback = SftpFeedback("已复制为 $targetName")
                    openDirectory(directory)
                }.onFailure { error ->
                    feedback = SftpFeedback(mapSftpError(error, "复制"), true)
                    if (!channel.isConnected) markConnectionLost()
                }
            }
        }
    }

    override fun onCleared() {
        listingJob?.cancel()
        transferCanceled = true
        val channel = sftp
        val client = connection
        sftp = null
        connection = null
        runCatching { channel?.disconnect() }
        runCatching { client?.disconnect() }
        clipboard = null
        password = ""
        privateKeyBytes = null
        privateKeyPassphrase = ""
        super.onCleared()
    }

    // ---------------------------------------------------------------------
    // 内部实现
    // ---------------------------------------------------------------------

    private suspend fun startSession(
        config: SshConnectionConfig,
        expected: SshHostKey,
        previous: SshKnownHost?,
    ) {
        connecting = true
        connectionError = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val client = SshExplorer.connect(config, expected)
                try {
                    client to client.openSftp()
                } catch (error: Throwable) {
                    runCatching { client.disconnect() }
                    throw error
                }
            }
        }

        result.onSuccess { (client, channel) ->
            connection = client
            sftp = channel
            serverInfo = client.serverInfo
            refreshBookmarks()
            connecting = false
            pendingHostKey = null
            pendingConfig = null
            connectionError = null
            feedback = null
            saveHistory(config)
            openDirectory(".")
        }.onFailure { error ->
            connecting = false
            sftp = null
            connection = null
            serverInfo = null
            if (error is com.al.jmsearcher.tools.server.ssh.SshHostKeyException) {
                pendingConfig = config
                pendingHostKey = SshPendingHostKey(error.hostKey, previous)
                connectionError = "服务器主机密钥与已保存的指纹不一致，连接已被阻止。"
            } else {
                connectionError = error.message ?: "SFTP 连接失败"
            }
        }
    }

    private suspend fun saveHistory(config: SshConnectionConfig) {
        val remember = pendingRememberSecret
        val encryptedPassword = if (
            remember && config.authMode == SshAuthMode.Password && config.password.isNotEmpty()
        ) {
            SshSecretVault.encrypt(config.password)
        } else {
            null
        }
        val encryptedPrivateKey = if (
            remember && config.authMode == SshAuthMode.PrivateKey
        ) {
            config.privateKey?.takeIf { it.isNotEmpty() }?.let { key ->
                SshSecretVault.encrypt(String(key, Charsets.UTF_8))
            }
        } else {
            null
        }
        val encryptedPassphrase = if (
            remember && config.authMode == SshAuthMode.PrivateKey &&
            config.privateKeyPassphrase.isNotEmpty()
        ) {
            SshSecretVault.encrypt(config.privateKeyPassphrase)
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

    private suspend fun listDirectory(
        channel: ChannelSftp,
        path: String,
    ): Pair<String, List<ChannelSftp.LsEntry>> = channelMutex.withLock {
        val target = when {
            path == "~" -> runCatching { channel.getHome() }.getOrDefault("/")
            path.startsWith("~/") -> runCatching {
                channel.getHome() + path.removePrefix("~")
            }.getOrElse { path.removePrefix("~") }
            else -> path
        }
        channel.cd(target)
        // 部分 SFTP 服务器没有实现 realpath，不能把它当作必需步骤；
        // JSch 会在 cd 后缓存规范化后的路径。
        val directory = normalizeRemotePath(
            runCatching { channel.pwd() }.getOrDefault(target),
        )
        val list = channel.ls(".")?.toList().orEmpty()
        directory to list
    }

    /** 只保留当前连接服务器的书签；未连接时清空。 */
    private fun refreshBookmarks() {
        val hostKey = serverInfo?.hostKey
        bookmarks = if (hostKey == null) {
            emptyList()
        } else {
            allBookmarks.filter { bookmark ->
                bookmark.host.equals(hostKey.host, ignoreCase = true) &&
                    bookmark.port == hostKey.port
            }
        }
    }

    private fun loadPreview(channel: ChannelSftp, entry: SftpEntry): PreviewPayload {
        if (entry.size > MAX_PREVIEW_BYTES) {
            return PreviewPayload.Unsupported(
                "文件较大（${previewSizeText(entry.size)}），请下载后查看",
            )
        }
        val output = LimitedByteArrayOutputStream(MAX_PREVIEW_BYTES)
        try {
            channel.get(entry.path, output)
        } catch (_: PreviewTooLargeException) {
            return PreviewPayload.Unsupported(
                "文件超过 ${MAX_PREVIEW_BYTES / 1024 / 1024} MB，请下载后查看",
            )
        }
        val bytes = output.toByteArray()
        if (bytes.isEmpty()) return PreviewPayload.Text(SftpPreviewText("", false))
        if (looksLikePreviewImage(bytes)) {
            val bitmap = decodePreviewBitmap(bytes)
                ?: return PreviewPayload.Unsupported("无法解析这张图片，请下载后查看")
            return PreviewPayload.Image(bitmap)
        }
        val text = decodePreviewText(bytes)
            ?: return PreviewPayload.Unsupported("二进制文件不支持预览，请下载后查看")
        return PreviewPayload.Text(text)
    }

    /** 先读取尺寸，再按 2 的幂降采样，避免超大照片占用过多内存。 */
    private fun decodePreviewBitmap(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PREVIEW_IMAGE_MAX_DIMENSION ||
            bounds.outHeight / (sample * 2) >= PREVIEW_IMAGE_MAX_DIMENSION
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

    private fun previewSizeText(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(
            java.util.Locale.US,
            "%.1f MB",
            bytes / 1024.0 / 1024.0,
        )
        bytes >= 1024L -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }

    private fun applyViewOptions() {
        val visible = allEntries.filter { showHidden || !it.name.startsWith(".") }
        visibleTotal = visible.size
        listingTruncated = visible.size > MAX_LIST_ENTRIES
        entries = sortSftpEntries(
            entries = allEntries,
            sort = sort,
            showHidden = showHidden,
            limit = MAX_LIST_ENTRIES,
        )
    }

    private fun runFileOperation(
        action: String,
        successText: String,
        changedPath: String? = null,
        block: (ChannelSftp) -> Unit,
    ) {
        if (transferring || operationRunning) return
        val channel = sftp ?: return
        val directory = currentPath
        operationRunning = true
        feedback = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                channelMutex.withLock { runCatching { block(channel) } }
            }
            operationRunning = false
            result.onSuccess {
                // 被删除或重命名的项目如果正好停留在剪贴板里，路径已经失效，直接丢弃。
                if (changedPath != null && clipboard?.path == changedPath) {
                    clipboard = null
                }
                feedback = SftpFeedback(successText)
                openDirectory(directory)
            }.onFailure { error ->
                feedback = SftpFeedback(mapSftpError(error, action), true)
                if (!channel.isConnected) markConnectionLost()
            }
        }
    }

    /**
     * 先递归列出源目录，再逐项复制。
     *
     * SFTP 协议没有服务端复制命令，因此文件先下载到应用缓存，再上传到目标位置；
     * 缓存文件在每次复制后都会删除，不保留任何远程内容。取消或失败时只清理本次
     * 操作新建的文件和目录，不会动目标位置原有的内容。
     */
    private fun copyRemoteEntry(
        channel: ChannelSftp,
        clip: SftpClipboard,
        directory: String,
        existingNames: Set<String>,
        cacheDir: File,
    ): String {
        val targetName = uniqueSftpName(clip.name, existingNames)
        val nodes = mutableListOf<CopyNode>()
        collectCopyNodes(
            channel = channel,
            sourcePath = clip.path,
            relativePath = targetName,
            isDirectory = clip.isDirectory,
            depth = 0,
            output = nodes,
        )
        val totalBytes = nodes.sumOf { if (it.isDirectory) 0L else it.size }
        val totalFiles = nodes.count { !it.isDirectory }

        val createdFiles = mutableListOf<String>()
        val createdDirs = mutableListOf<String>()
        try {
            activeTransferTotal = totalBytes
            var completedBytes = 0L
            var fileIndex = 0
            for (node in nodes) {
                if (transferCanceled) throw TransferCanceledException()
                val targetPath = remoteChildPath(directory, node.relativePath)
                if (node.isDirectory) {
                    channel.mkdir(targetPath)
                    createdDirs += targetPath
                    continue
                }

                fileIndex++
                val label = "正在复制 $fileIndex/$totalFiles：${node.relativePath}"
                val temp = File.createTempFile("sftp-copy-", ".tmp", cacheDir)
                try {
                    temp.outputStream().use { output ->
                        channel.get(
                            node.sourcePath,
                            output,
                            createCopyMonitor(completedBytes, label),
                        )
                    }
                    if (transferCanceled) throw TransferCanceledException()
                    // 先登记再上传，上传失败时也能清掉服务器上的半成品。
                    createdFiles += targetPath
                    temp.inputStream().use { input ->
                        channel.put(
                            input,
                            targetPath,
                            createCopyMonitor(completedBytes, label),
                            ChannelSftp.OVERWRITE,
                        )
                    }
                    if (transferCanceled) throw TransferCanceledException()
                    completedBytes += node.size
                    postProgress(completedBytes, totalBytes, label, force = true)
                } finally {
                    temp.delete()
                }
            }
            return targetName
        } catch (error: Throwable) {
            for (file in createdFiles.asReversed()) {
                runCatching { channel.rm(file) }
            }
            for (targetDir in createdDirs.asReversed()) {
                runCatching { channel.rmdir(targetDir) }
            }
            throw error
        }
    }

    private fun collectCopyNodes(
        channel: ChannelSftp,
        sourcePath: String,
        relativePath: String,
        isDirectory: Boolean,
        depth: Int,
        output: MutableList<CopyNode>,
    ) {
        if (depth > MAX_COPY_DEPTH) {
            throw IllegalStateException("目录层级超过 $MAX_COPY_DEPTH 层，已停止复制")
        }
        if (output.size >= MAX_COPY_ENTRIES) {
            throw IllegalStateException("文件数量超过 $MAX_COPY_ENTRIES 个，已停止复制")
        }

        if (!isDirectory) {
            val attrs = runCatching { channel.lstat(sourcePath) }.getOrNull()
            output += CopyNode(sourcePath, relativePath, isDirectory = false, size = attrs?.size ?: 0L)
            return
        }

        output += CopyNode(sourcePath, relativePath, isDirectory = true, size = 0L)
        val list = channel.ls(sourcePath)?.toList().orEmpty()
        for (child in list) {
            if (child.filename == "." || child.filename == "..") continue
            val attrs = runCatching { child.attrs }.getOrNull() ?: continue
            if (attrs.isLink) {
                throw IllegalStateException("暂不支持复制符号链接：${child.filename}")
            }
            collectCopyNodes(
                channel = channel,
                sourcePath = remoteChildPath(sourcePath, child.filename),
                relativePath = "$relativePath/${child.filename}",
                isDirectory = attrs.isDir,
                depth = depth + 1,
                output = output,
            )
        }
    }

    private fun createCopyMonitor(baseBytes: Long, label: String): SftpProgressMonitor =
        object : SftpProgressMonitor {
            override fun init(op: Int, src: String?, dest: String?, max: Long) {
                postProgress(baseBytes, activeTransferTotal, label, force = true)
            }

            override fun count(count: Long): Boolean {
                postProgress(baseBytes + count, activeTransferTotal, label)
                return !transferCanceled
            }

            override fun end() = Unit
        }

    private fun createProgressMonitor(): SftpProgressMonitor = object : SftpProgressMonitor {
        override fun init(op: Int, src: String?, dest: String?, max: Long) {
            if (max > 0) activeTransferTotal = max
            postProgress(0L, activeTransferTotal, force = true)
        }

        override fun count(count: Long): Boolean {
            postProgress(count, activeTransferTotal)
            return !transferCanceled
        }

        override fun end() = Unit
    }

    private fun postProgress(
        bytes: Long,
        total: Long,
        label: String? = null,
        force: Boolean = false,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (!force && bytes < total && now - lastProgressAt < PROGRESS_INTERVAL_MS) return
        lastProgressAt = now
        viewModelScope.launch {
            transferBytes = bytes.coerceAtLeast(0L)
            if (total > 0) transferTotal = total
            if (label != null) transferLabel = label
        }
    }

    private fun ChannelSftp.LsEntry.toSftpEntry(
        channel: ChannelSftp,
        directory: String,
    ): SftpEntry {
        val attrs = runCatching { this.attrs }.getOrNull()
        val path = remoteChildPath(directory, filename)
        val isLink = attrs?.isLink == true
        return SftpEntry(
            name = filename,
            path = path,
            isDirectory = attrs?.isDir == true,
            isLink = isLink,
            size = attrs?.size ?: 0L,
            modifiedSeconds = (attrs?.mTime ?: 0).toLong(),
            permissions = runCatching { attrs?.permissionsString }.getOrNull().orEmpty(),
            longName = runCatching { longname }.getOrNull().orEmpty(),
            accessedSeconds = (attrs?.getATime() ?: 0).toLong(),
            uid = attrs?.getUId()?.toLong() ?: -1L,
            gid = attrs?.getGId()?.toLong() ?: -1L,
            linkTarget = if (isLink) {
                runCatching { channel.readlink(path) }.getOrNull()
            } else {
                null
            },
        )
    }

    private fun queryUploadInfo(
        resolver: android.content.ContentResolver,
        uri: Uri,
    ): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0)
                    size = if (cursor.isNull(1)) -1L else cursor.getLong(1)
                }
            }
        }
        val fallback = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: "upload.bin"
        return (name?.takeIf { it.isNotBlank() } ?: fallback) to size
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

    private fun SshKnownHost.toHostKey(): SshHostKey = SshHostKey(
        host = host,
        port = port,
        algorithm = algorithm,
        keyBase64 = keyBase64,
    )

    private fun markConnectionLost() {
        if (serverInfo == null) return
        connectionError = "SFTP 连接已断开，请重新连接"
        sftp = null
        connection = null
        serverInfo = null
        refreshBookmarks()
        closePreview()
        connecting = false
        loading = false
        operationRunning = false
        transferring = false
        transferLabel = null
        feedback = null
        clipboard = null
        allEntries = emptyList()
        entries = emptyList()
        visibleTotal = 0
        listingTruncated = false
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

    private data class UploadSummary(
        val uploaded: List<String>,
        val errors: List<String>,
    )

    /** 复制过程中记录的一个待创建目录或待传输文件，[relativePath] 含顶层名称。 */
    private data class CopyNode(
        val sourcePath: String,
        val relativePath: String,
        val isDirectory: Boolean,
        val size: Long,
    )

    /** JSch 在进度回调返回 false 后会正常返回，用这个异常把取消信号带出复制流程。 */
    private class TransferCanceledException : Exception("复制已取消")

    /** 预览读取结果：文本、图片或不可预览的说明。 */
    private sealed interface PreviewPayload {
        data class Text(val content: SftpPreviewText) : PreviewPayload
        data class Image(val bitmap: Bitmap) : PreviewPayload
        data class Unsupported(val message: String) : PreviewPayload
    }

    /** 超出上限时抛出，阻止把超大文件全部读进内存。 */
    private class PreviewTooLargeException : IOException("预览文件超过大小上限")

    private class LimitedByteArrayOutputStream(private val limit: Int) :
        ByteArrayOutputStream() {

        override fun write(b: Int) {
            ensureCapacityFor(1)
            super.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            ensureCapacityFor(len)
            super.write(b, off, len)
        }

        private fun ensureCapacityFor(extra: Int) {
            if (size().toLong() + extra > limit) throw PreviewTooLargeException()
        }
    }

    private companion object {
        const val MAX_LIST_ENTRIES = 3000
        const val MAX_PRIVATE_KEY_BYTES = 128 * 1024
        const val PROGRESS_INTERVAL_MS = 100L
        const val MAX_COPY_ENTRIES = 10_000
        const val MAX_COPY_DEPTH = 64
        const val PREVIEW_IMAGE_MAX_DIMENSION = 2048
    }
}