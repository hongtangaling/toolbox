package com.al.jmsearcher.tools.network.fileshare.p2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pSignalingTest {

    private val offerSdp = buildString {
        appendLine("v=0")
        appendLine("o=- 4611731400430051336 2 IN IP4 127.0.0.1")
        appendLine("s=-")
        appendLine("t=0 0")
        appendLine("a=group:BUNDLE 0")
        appendLine("a=extmap-allow-mixed")
        appendLine("a=msid-semantic: WMS")
        appendLine("m=application 9 UDP/DTLS/SCTP webrtc-datachannel")
        appendLine("c=IN IP4 0.0.0.0")
        appendLine("a=ice-ufrag:abcd")
        appendLine("a=ice-pwd:abcdefghijklmnopqrstuvwx")
        appendLine("a=ice-options:trickle")
        appendLine("a=fingerprint:sha-256 11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00")
        appendLine("a=setup:actpass")
        appendLine("a=mid:0")
        appendLine("a=sctp-port:5000")
        appendLine("a=max-message-size:262144")
        repeat(8) { index ->
            appendLine(
                "a=candidate:$index 1 udp 2122260223 192.168.1.${20 + index} 54321 typ host generation 0",
            )
            appendLine(
                "a=candidate:$index 2 udp 1686052607 203.0.113.${30 + index} 60000 typ srflx raddr 192.168.1.${20 + index} rport 54321 generation 0",
            )
        }
    }

    @Test
    fun `邀请码可以压缩并完整还原`() {
        val payload = P2pSignaling.encode(P2pSignalKind.OFFER, offerSdp)

        assertTrue(payload.startsWith("JMP2P1:"))
        assertTrue(payload.length <= P2pSignaling.MAX_PAYLOAD_LENGTH)

        val decoded = P2pSignaling.decode(payload)
        assertEquals(P2pSignalKind.OFFER, decoded.kind)
        assertEquals(offerSdp, decoded.sdp)
    }

    @Test
    fun `应答码类型与内容可以还原`() {
        val sdp = offerSdp.replace("a=setup:actpass", "a=setup:active")
        val payload = P2pSignaling.encode(P2pSignalKind.ANSWER, sdp)

        val decoded = P2pSignaling.decode(payload)
        assertEquals(P2pSignalKind.ANSWER, decoded.kind)
        assertEquals(sdp, decoded.sdp)
    }

    @Test
    fun `压缩后的邀请码长度适合二维码`() {
        val payload = P2pSignaling.encode(P2pSignalKind.OFFER, offerSdp)

        // 20 条候选的 SDP 压缩后应远小于二维码容量。
        assertTrue("实际长度 ${payload.length}", payload.length < 1800)
    }

    @Test
    fun `聊天消息里的配对码可以被提取`() {
        val payload = P2pSignaling.encode(P2pSignalKind.OFFER, offerSdp)
        val message = "【ToolBox 文件传输】请复制整条消息，打开应用后粘贴：\n\n$payload\n\n谢谢！"

        val decoded = P2pSignaling.decode(message)
        assertEquals(P2pSignalKind.OFFER, decoded.kind)
        assertEquals(offerSdp, decoded.sdp)
    }

    @Test
    fun `聊天消息里的应答码可以识别类型`() {
        val payload = P2pSignaling.encode(P2pSignalKind.ANSWER, offerSdp)
        val message = "请把应答码粘贴回发送方页面：$payload"

        val decoded = P2pSignaling.decode(message)
        assertEquals(P2pSignalKind.ANSWER, decoded.kind)
    }

    @Test
    fun `非本应用内容会被拒绝`() {
        assertNull(P2pSignaling.decodeOrNull("http://192.168.1.2:8088/t/abcd/"))
        assertNull(P2pSignaling.decodeOrNull("hello"))
        assertNull(P2pSignaling.decodeOrNull("JMP2P1:not-base64%%%"))
    }

    @Test
    fun `损坏的压缩数据会被拒绝`() {
        assertNull(P2pSignaling.decodeOrNull("JMP2P1:AAAAAAAA"))
    }

    @Test
    fun `过大的信令不会生成二维码`() {
        // 用随机字符模拟不可压缩的 SDP，避免重复字符被 deflate 压到很小。
        val random = java.util.Random(42)
        val noise = buildString(100_000) {
            repeat(100_000) {
                append(('a'.code + random.nextInt(26)).toChar())
            }
        }
        val hugeSdp = offerSdp + "a=x:" + noise
        assertThrows(IllegalArgumentException::class.java) {
            P2pSignaling.encode(P2pSignalKind.OFFER, hugeSdp)
        }
    }

    @Test
    fun `解码结果不为空`() {
        assertNotNull(P2pSignaling.decodeOrNull(P2pSignaling.encode(P2pSignalKind.OFFER, "v=0")))
    }

    @Test
    fun `网页版生成的邀请码可以被解码`() {
        // 由 desktop/ToolBoxP2P.html 的 encodeSignal 生成，确保电脑端与安卓端信令互通。
        val token = "JMP2P1:q1YqU7Iy1FHKVrJSyk9LSy1S0lEqTilQslIqszWIKYrJy7fVVTBUMFLw9FPwDDBRMDQy1zPQM9AzBMkV2-qCqBJbAwWw2kTbktTiEqukovzy4tQikIhSLQA"

        val decoded = P2pSignaling.decode("【ToolBox 文件传输】请复制整条消息：\n\n$token")

        assertEquals(P2pSignalKind.OFFER, decoded.kind)
        assertEquals("v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\na=test:browser\r\n", decoded.sdp)
    }
}