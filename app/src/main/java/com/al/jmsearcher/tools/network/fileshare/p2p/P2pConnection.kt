package com.al.jmsearcher.tools.network.fileshare.p2p

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer

/**
 * 对 WebRTC 的薄封装：只建立一条可靠、有序的 DataChannel，不传输音视频。
 *
 * 双方通过二维码交换 offer/answer，使用公共 STUN 发现 NAT 映射。
 * 不配置 TURN，因此打洞失败时会明确报错，不会偷偷走中转。
 */
internal class P2pConnection(
    context: Context,
    private val scope: CoroutineScope,
    private val listener: Listener,
) {

    internal interface Listener {
        fun onOfferReady(payload: String)
        fun onAnswerReady(payload: String)
        fun onConnected()
        fun onText(text: String)
        fun onBinary(data: ByteArray)
        fun onClosed(reason: String)
        fun onError(message: String)
    }

    private val factory = P2pWebRtc.factory(context)
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var gathering: CompletableDeferred<Unit>? = null
    private var gatheringQuietJob: Job? = null
    private var closed = false
    private var connectedNotified = false
    private val localCandidateCounts = mutableMapOf<String, Int>()

    fun createOffer() {
        val pc = createPeerConnection() ?: return
        val channel = pc.createDataChannel(DATA_CHANNEL_LABEL, DataChannel.Init().apply { ordered = true })
        bindDataChannel(channel)
        gathering = CompletableDeferred()
        pc.createOffer(
            object : SdpAdapter() {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    pc.setLocalDescription(
                        object : SdpAdapter() {
                            override fun onSetSuccess() {
                                awaitGathering(pc, P2pSignalKind.OFFER)
                            }

                            override fun onSetFailure(error: String?) {
                                fail("设置本地连接信息失败：${error.orEmpty()}")
                            }
                        },
                        sdp,
                    )
                }

                override fun onCreateFailure(error: String?) {
                    fail("生成邀请信息失败：${error.orEmpty()}")
                }
            },
            MediaConstraints(),
        )
    }

    fun acceptOffer(payload: String) {
        val signal = runCatching { P2pSignaling.decode(payload) }
            .getOrElse {
                fail(it.message ?: "邀请二维码无法识别")
                return
            }
        if (signal.kind != P2pSignalKind.OFFER) {
            fail("这是应答二维码，请扫描对方的邀请二维码")
            return
        }
        Log.i(TAG, "收到邀请，远端候选：${summarizeCandidates(signal.sdp)}")
        val pc = createPeerConnection() ?: return
        gathering = CompletableDeferred()
        pc.setRemoteDescription(
            object : SdpAdapter() {
                override fun onSetSuccess() {
                    pc.createAnswer(
                        object : SdpAdapter() {
                            override fun onCreateSuccess(sdp: SessionDescription) {
                                pc.setLocalDescription(
                                    object : SdpAdapter() {
                                        override fun onSetSuccess() {
                                            awaitGathering(pc, P2pSignalKind.ANSWER)
                                        }

                                        override fun onSetFailure(error: String?) {
                                            fail("设置本地应答失败：${error.orEmpty()}")
                                        }
                                    },
                                    sdp,
                                )
                            }

                            override fun onCreateFailure(error: String?) {
                                fail("生成应答信息失败：${error.orEmpty()}")
                            }
                        },
                        MediaConstraints(),
                    )
                }

                override fun onSetFailure(error: String?) {
                    fail("邀请信息无效：${error.orEmpty()}")
                }
            },
            SessionDescription(SessionDescription.Type.OFFER, signal.sdp),
        )
    }

    fun acceptAnswer(payload: String) {
        val signal = runCatching { P2pSignaling.decode(payload) }
            .getOrElse {
                fail(it.message ?: "应答二维码无法识别")
                return
            }
        if (signal.kind != P2pSignalKind.ANSWER) {
            fail("这是邀请二维码，请扫描对方的应答二维码")
            return
        }
        Log.i(TAG, "收到应答，远端候选：${summarizeCandidates(signal.sdp)}")
        val pc = peerConnection ?: run {
            fail("连接尚未初始化")
            return
        }
        pc.setRemoteDescription(
            object : SdpAdapter() {
                override fun onSetSuccess() {
                    // 连接状态会通过 onConnectionChange / DataChannel 回调推进。
                }

                override fun onSetFailure(error: String?) {
                    fail("应答信息无效：${error.orEmpty()}")
                }
            },
            SessionDescription(SessionDescription.Type.ANSWER, signal.sdp),
        )
    }

    fun sendText(text: String): Boolean = send(text.toByteArray(Charsets.UTF_8), binary = false)

    fun sendBinary(data: ByteArray): Boolean = send(data, binary = true)

    fun bufferedAmount(): Long = dataChannel?.bufferedAmount() ?: Long.MAX_VALUE

    fun close() {
        if (closed) return
        closed = true
        connectedNotified = false
        gatheringQuietJob?.cancel()
        gatheringQuietJob = null
        gathering = null
        runCatching {
            dataChannel?.unregisterObserver()
            dataChannel?.close()
            dataChannel?.dispose()
        }
        dataChannel = null
        runCatching {
            peerConnection?.close()
            peerConnection?.dispose()
        }
        peerConnection = null
    }

    private fun send(bytes: ByteArray, binary: Boolean): Boolean {
        val channel = dataChannel ?: return false
        if (closed || channel.state() != DataChannel.State.OPEN) return false
        return runCatching {
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), binary))
        }.getOrDefault(false)
    }

    private fun createPeerConnection(): PeerConnection? {
        val servers = STUN_URLS.map { url ->
            PeerConnection.IceServer.builder(url).createIceServer()
        }
        val configuration = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }
        val pc = runCatching {
            factory.createPeerConnection(configuration, peerObserver)
        }.getOrNull()
        if (pc == null) {
            fail("无法创建 P2P 连接，请确认系统 WebRTC 组件可用")
            return null
        }
        peerConnection = pc
        return pc
    }

    private val peerObserver = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit

        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            Log.i(TAG, "ICE 连接状态：$state，本机候选：${candidateSummary()}")
            if (state == PeerConnection.IceConnectionState.FAILED) {
                val hint = if (localCandidateCounts.keys.none { it == "srflx" || it == "relay" }) {
                    "；本机没有获得公网候选，UDP/STUN 可能被网络拦截"
                } else {
                    ""
                }
                fail(
                    "P2P 打洞失败：双方网络可能是对称 NAT、防火墙禁止 UDP，" +
                        "或当前网络不允许点对点连接（本机候选：${candidateSummary()}$hint）。" +
                        "可换一个网络后重试。",
                )
            }
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
            Log.i(TAG, "ICE 收集状态：$state，本机候选：${candidateSummary()}")
            if (state == PeerConnection.IceGatheringState.COMPLETE) {
                gatheringQuietJob?.cancel()
                gatheringQuietJob = null
                gathering?.complete(Unit)
            }
        }

        override fun onIceCandidate(candidate: IceCandidate) {
            // 某些网络里某个 STUN 服务器会一直无响应，gathering 迟迟不进入 COMPLETE。
            // 候选在静默一段时间后基本已经收齐，此时提前生成信令，避免用户干等十几秒。
            recordCandidate(candidate.sdp)
            Log.i(TAG, "本机候选：${candidate.sdp.take(160)}")
            if (closed) return
            gatheringQuietJob?.cancel()
            gatheringQuietJob = scope.launch {
                delay(CANDIDATE_QUIET_MS)
                if (!closed) gathering?.complete(Unit)
            }
        }

        override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent) {
            Log.i(
                TAG,
                "选中候选对 reason=${event.reason} " +
                    "local=${event.local?.sdp?.take(120)} remote=${event.remote?.sdp?.take(120)}",
            )
        }

        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit

        override fun onAddStream(stream: MediaStream) = Unit

        override fun onRemoveStream(stream: MediaStream) = Unit

        override fun onDataChannel(channel: DataChannel) {
            bindDataChannel(channel)
        }

        override fun onRenegotiationNeeded() = Unit

        override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) = Unit

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            Log.i(TAG, "PeerConnection 状态：$newState，本机候选：${candidateSummary()}")
            when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> notifyConnected()
                PeerConnection.PeerConnectionState.FAILED ->
                    fail("P2P 连接失败，可能是网络中途切换或对端离线。")
                PeerConnection.PeerConnectionState.CLOSED ->
                    if (!closed) listener.onClosed("连接已关闭")
                else -> Unit
            }
        }
    }

    private fun bindDataChannel(channel: DataChannel) {
        if (closed) return
        dataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                when (channel.state()) {
                    DataChannel.State.OPEN -> notifyConnected()
                    DataChannel.State.CLOSED -> if (!closed) listener.onClosed("数据通道已关闭")
                    else -> Unit
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                if (buffer.binary) {
                    listener.onBinary(bytes)
                } else {
                    listener.onText(String(bytes, Charsets.UTF_8))
                }
            }
        })
        if (channel.state() == DataChannel.State.OPEN) notifyConnected()
    }

    private fun notifyConnected() {
        if (closed || connectedNotified) return
        connectedNotified = true
        listener.onConnected()
    }

    private fun awaitGathering(pc: PeerConnection, kind: P2pSignalKind) {
        scope.launch {
            withTimeoutOrNull(GATHERING_TIMEOUT_MS) { gathering?.await() }
            if (closed) return@launch
            val sdp = pc.localDescription?.description
            if (sdp.isNullOrBlank()) {
                fail("没有生成有效的连接信息")
                return@launch
            }
            val payload = runCatching { P2pSignaling.encode(kind, sdp) }
                .getOrElse {
                    fail(it.message ?: "连接信息无法编码")
                    return@launch
                }
            if (kind == P2pSignalKind.OFFER) {
                listener.onOfferReady(payload)
            } else {
                listener.onAnswerReady(payload)
            }
        }
    }

    private fun fail(message: String) {
        if (closed) return
        listener.onError(message)
    }

    private fun recordCandidate(sdp: String) {
        val type = sdp.substringAfter(" typ ", "").substringBefore(' ').ifBlank { "unknown" }
        synchronized(localCandidateCounts) {
            localCandidateCounts[type] = (localCandidateCounts[type] ?: 0) + 1
        }
    }

    private fun candidateSummary(): String = synchronized(localCandidateCounts) {
        if (localCandidateCounts.isEmpty()) {
            "无"
        } else {
            localCandidateCounts.entries.joinToString("、") { "${it.key} ${it.value}" }
        }
    }

    private fun summarizeCandidates(sdp: String): String {
        val counts = mutableMapOf<String, Int>()
        sdp.lineSequence()
            .filter { it.startsWith("a=candidate:") }
            .forEach { line ->
                val type = line.substringAfter(" typ ", "").substringBefore(' ').ifBlank { "unknown" }
                counts[type] = (counts[type] ?: 0) + 1
            }
        return if (counts.isEmpty()) {
            "无"
        } else {
            counts.entries.joinToString("、") { "${it.key} ${it.value}" }
        }
    }

    private abstract class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    private companion object {
        const val TAG = "P2pConnection"
        const val DATA_CHANNEL_LABEL = "toolbox-file-transfer"
        const val GATHERING_TIMEOUT_MS = 8_000L
        const val CANDIDATE_QUIET_MS = 1_200L
        val STUN_URLS = listOf(
            "stun:stun.l.google.com:19302",
            "stun:stun1.l.google.com:19302",
            "stun:stun.cloudflare.com:3478",
        )
    }
}

/** 进程内复用一个 PeerConnectionFactory，避免每次会话重复初始化原生库。 */
internal object P2pWebRtc {

    @Volatile
    private var factory: PeerConnectionFactory? = null

    @Synchronized
    fun factory(context: Context): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions(),
        )
        val created = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .createPeerConnectionFactory()
        factory = created
        return created
    }
}