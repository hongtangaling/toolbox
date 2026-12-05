package com.al.jmsearcher.tools.network.fileshare.p2p

import android.content.Context
import com.al.jmsearcher.tools.network.fileshare.ShareFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * P2P 会话的进程内状态，界面与前台服务共用。
 *
 * 连接建立在 WebRTC DataChannel 上；仓库只负责编排，具体分块协议在
 * [P2pTransferSession] 里。
 */
internal object P2pTransferRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<P2pState>(P2pState.Idle)
    val state: StateFlow<P2pState> = _state.asStateFlow()

    private val _role = MutableStateFlow<P2pRole?>(null)
    val role: StateFlow<P2pRole?> = _role.asStateFlow()

    private var connection: P2pConnection? = null
    private var session: P2pTransferSession? = null
    private var appContext: Context? = null
    private var serviceRunning = false
    private var active = false

    /** 配对或传输进行中；完成/失败后为 false，允许切换标签页。 */
    val isBusy: Boolean
        get() = _state.value.busy

    @Synchronized
    fun createOffer(context: Context, files: List<ShareFile>) {
        if (files.isEmpty()) {
            _state.value = P2pState.Error("请先添加要发送的文件")
            return
        }
        if (files.size > P2pProtocol.MAX_FILES) {
            _state.value = P2pState.Error("单次最多发送 ${P2pProtocol.MAX_FILES} 个文件")
            return
        }
        resetSession()
        val app = context.applicationContext
        appContext = app
        active = true
        _role.value = P2pRole.SENDER
        _state.value = P2pState.CreatingOffer
        startService()
        val conn = P2pConnection(app, scope, connectionListener)
        connection = conn
        session = P2pTransferSession(
            role = P2pRole.SENDER,
            files = files,
            connection = conn,
            fileStore = P2pFileStore(app),
            scope = scope,
            callbacks = sessionCallbacks,
        )
        conn.createOffer()
    }

    @Synchronized
    fun acceptOffer(context: Context, payload: String) {
        resetSession()
        val app = context.applicationContext
        appContext = app
        active = true
        _role.value = P2pRole.RECEIVER
        _state.value = P2pState.AcceptingOffer
        startService()
        val conn = P2pConnection(app, scope, connectionListener)
        connection = conn
        session = P2pTransferSession(
            role = P2pRole.RECEIVER,
            files = emptyList(),
            connection = conn,
            fileStore = P2pFileStore(app),
            scope = scope,
            callbacks = sessionCallbacks,
        )
        conn.acceptOffer(payload)
    }

    @Synchronized
    fun acceptAnswer(payload: String) {
        if (!active || _role.value != P2pRole.SENDER) {
            _state.value = P2pState.Error("当前没有等待应答的发送会话")
            return
        }
        val conn = connection ?: run {
            _state.value = P2pState.Error("连接尚未初始化")
            return
        }
        _state.value = P2pState.Connecting
        conn.acceptAnswer(payload)
    }

    /** 用户主动结束会话：关闭连接、退出前台服务、回到空闲。 */
    @Synchronized
    fun stop() {
        val context = appContext
        val hadService = serviceRunning
        resetSession()
        _role.value = null
        _state.value = P2pState.Idle
        if (hadService && context != null) {
            P2pTransferService.stop(context)
        }
    }

    /** 通知栏「停止」调用，不再回调 stopService，避免递归启动。 */
    @Synchronized
    fun stopFromService() {
        resetSession()
        _role.value = null
        _state.value = P2pState.Idle
    }

    /**
     * 前台服务被系统或用户销毁时调用。
     *
     * 传输中销毁视为失败；已经完成或已主动停止的会话保留原状态。
     */
    @Synchronized
    fun onServiceDestroyed() {
        serviceRunning = false
        if (!active) return
        active = false
        connection?.close()
        connection = null
        session = null
        _state.value = P2pState.Error("传输服务已停止，请重新连接")
    }

    private fun resetSession() {
        active = false
        connection?.close()
        connection = null
        session = null
        serviceRunning = false
    }

    private fun startService() {
        val context = appContext ?: return
        if (serviceRunning) return
        serviceRunning = true
        P2pTransferService.start(context)
    }

    private fun stopService() {
        if (!serviceRunning) return
        serviceRunning = false
        appContext?.let { P2pTransferService.stop(it) }
    }

    private fun fail(message: String) {
        if (!active) return
        active = false
        _state.value = P2pState.Error(message)
        stopService()
        connection?.close()
        connection = null
        session = null
    }

    private val connectionListener = object : P2pConnection.Listener {
        override fun onOfferReady(payload: String) {
            if (!active) return
            _state.value = P2pState.OfferReady(payload)
        }

        override fun onAnswerReady(payload: String) {
            if (!active) return
            _state.value = P2pState.AnswerReady(payload)
        }

        override fun onConnected() {
            if (!active) return
            session?.start()
        }

        override fun onText(text: String) {
            session?.onText(text)
        }

        override fun onBinary(data: ByteArray) {
            session?.onBinary(data)
        }

        override fun onClosed(reason: String) {
            session?.onClosed(reason)
        }

        override fun onError(message: String) {
            fail(message)
        }
    }

    private val sessionCallbacks = object : P2pTransferSession.Callbacks {
        override fun onState(state: P2pState) {
            if (!active) return
            _state.value = state
        }

        override fun onError(message: String) {
            fail(message)
        }

        override fun onCompleted(sentCount: Int, receivedFiles: List<String>) {
            if (!active) return
            active = false
            _state.value = P2pState.Completed(sentCount, receivedFiles)
            stopService()
            // 保留连接让对端收完最后的 ack/done；用户点「完成」时再关闭。
        }
    }
}