package com.al.jmsearcher.tools.network.fileshare.p2p

/** P2P 会话中的角色。 */
internal enum class P2pRole {
    SENDER,
    RECEIVER,
}

/** P2P 传输界面的状态。 */
internal sealed interface P2pState {

    data object Idle : P2pState

    data object CreatingOffer : P2pState

    data class OfferReady(val payload: String) : P2pState

    data object AcceptingOffer : P2pState

    data class AnswerReady(val payload: String) : P2pState

    data object Connecting : P2pState

    data object Connected : P2pState

    data class Transferring(
        val sending: Boolean,
        val fileIndex: Int,
        val fileCount: Int,
        val fileName: String,
        val doneBytes: Long,
        val totalBytes: Long,
    ) : P2pState

    data class Completed(
        val sentCount: Int,
        val receivedFiles: List<String>,
    ) : P2pState

    data class Error(val message: String) : P2pState
}

/** 配对或传输进行中；完成/失败后允许切换标签页。 */
internal val P2pState.busy: Boolean
    get() = when (this) {
        P2pState.Idle,
        is P2pState.Completed,
        is P2pState.Error,
        -> false
        P2pState.CreatingOffer,
        is P2pState.OfferReady,
        P2pState.AcceptingOffer,
        is P2pState.AnswerReady,
        P2pState.Connecting,
        P2pState.Connected,
        is P2pState.Transferring,
        -> true
    }

/** 传输层控制消息，只在本应用的两个客户端之间使用。 */
internal object P2pProtocol {
    const val TYPE_MANIFEST = "manifest"
    const val TYPE_FILE = "file"
    const val TYPE_FILE_END = "file_end"
    const val TYPE_DONE = "done"
    const val TYPE_ACK = "ack"

    const val CHUNK_SIZE = 16 * 1024
    const val MAX_BUFFERED_BYTES = 1024 * 1024L
    const val ACK_TIMEOUT_MS = 120_000L
    const val MAX_FILES = 64
}