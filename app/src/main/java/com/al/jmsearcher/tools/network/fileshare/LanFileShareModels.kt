package com.al.jmsearcher.tools.network.fileshare

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream

/** 单次分享最多展示的文件数量，避免页面和内存占用过大。 */
internal const val MAX_SHARE_FILES = 64

/** 分享使用的网络模式：局域网 IPv4，或公网 IPv6 直连。 */
enum class ShareMode {
    LAN,
    IPV6,
}

/** 从系统文件选择器拿到、尚未分配 id 的文件。 */
internal data class ShareFileCandidate(
    val uri: String,
    val name: String,
    val size: Long,
    val mimeType: String,
    val open: () -> InputStream?,
)

/** 分享列表中的一个文件；[open] 在每次下载时重新打开内容流。 */
internal data class ShareFile(
    val id: Int,
    val uri: String,
    val name: String,
    val size: Long,
    val mimeType: String,
    val open: () -> InputStream?,
)

internal sealed interface ShareState {
    data object Idle : ShareState
    data object Starting : ShareState
    data class Running(
        val mode: ShareMode,
        val urls: List<String>,
        val token: String,
        val port: Int,
    ) : ShareState
    data object Stopping : ShareState
    data class Error(val message: String) : ShareState
}

/**
 * 文件分享的进程内状态。
 *
 * 前台服务与 Compose 界面共用这一份数据：界面负责挑选文件，服务启动时
 * 读取当前列表；分享期间界面不允许修改列表。
 */
internal object LanFileShareRepository {

    private val _state = MutableStateFlow<ShareState>(ShareState.Idle)
    val state: StateFlow<ShareState> = _state.asStateFlow()

    private val _files = MutableStateFlow<List<ShareFile>>(emptyList())
    val files: StateFlow<List<ShareFile>> = _files.asStateFlow()

    private val _downloadCount = MutableStateFlow(0)
    val downloadCount: StateFlow<Int> = _downloadCount.asStateFlow()

    /** 追加文件并分配 id，返回实际新增数量。重复 URI 会被忽略。 */
    @Synchronized
    fun addCandidates(candidates: List<ShareFileCandidate>): Int {
        val current = _files.value
        val existing = current.mapTo(mutableSetOf()) { it.uri }
        var nextId = (current.maxOfOrNull { it.id } ?: 0) + 1
        val merged = ArrayList(current)
        var added = 0
        for (candidate in candidates) {
            if (merged.size >= MAX_SHARE_FILES) break
            if (!existing.add(candidate.uri)) continue
            merged += ShareFile(
                id = nextId++,
                uri = candidate.uri,
                name = candidate.name,
                size = candidate.size,
                mimeType = candidate.mimeType,
                open = candidate.open,
            )
            added++
        }
        if (added > 0) _files.value = merged
        return added
    }

    @Synchronized
    fun removeFile(id: Int) {
        _files.value = _files.value.filterNot { it.id == id }
    }

    @Synchronized
    fun clearFiles() {
        _files.value = emptyList()
    }

    fun beginStarting() {
        _downloadCount.value = 0
        _state.value = ShareState.Starting
    }

    fun markRunning(mode: ShareMode, urls: List<String>, token: String, port: Int) {
        _state.value = ShareState.Running(
            mode = mode,
            urls = urls,
            token = token,
            port = port,
        )
    }

    fun markStopping() {
        _state.value = ShareState.Stopping
    }

    fun markIdle() {
        _state.value = ShareState.Idle
    }

    fun fail(message: String) {
        _state.value = ShareState.Error(message)
    }

    fun onDownload() {
        _downloadCount.value = _downloadCount.value + 1
    }
}