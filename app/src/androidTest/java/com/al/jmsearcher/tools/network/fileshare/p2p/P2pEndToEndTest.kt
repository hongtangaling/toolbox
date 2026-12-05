package com.al.jmsearcher.tools.network.fileshare.p2p

import android.content.ContentUris
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.al.jmsearcher.tools.network.fileshare.ShareFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 在同一台设备内启动两个对端，走完整的 offer/answer 交换，
 * 验证 DataChannel 能打开、文件协议能跑完、SHA-256 校验通过。
 *
 * 这不能替代两台真机跨网打洞的验证，但可以覆盖信令编码、连接建立、
 * 分块传输、ack 和落盘逻辑。
 */
@RunWith(AndroidJUnit4::class)
class P2pEndToEndTest {

    @Test
    fun twoPeersTransferFileOverDataChannel() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        var senderConnection: P2pConnection? = null
        var receiverConnection: P2pConnection? = null
        var receivedUri: android.net.Uri? = null

        val offer = CompletableDeferred<String>()
        val answer = CompletableDeferred<String>()
        val senderConnected = CompletableDeferred<Unit>()
        val receiverConnected = CompletableDeferred<Unit>()
        val senderError = CompletableDeferred<String>()
        val receiverError = CompletableDeferred<String>()
        val receiverCompleted = CompletableDeferred<P2pState.Completed>()
        val senderCompleted = CompletableDeferred<P2pState.Completed>()

        try {
            val source = File(context.cacheDir, "p2p-e2e-source.bin").apply {
                writeBytes(ByteArray(200 * 1024 + 123) { index -> ((index * 31) and 0xFF).toByte() })
            }
            val displayName = "p2p-e2e-${System.currentTimeMillis()}.bin"
            val shareFile = ShareFile(
                id = 1,
                uri = source.toURI().toString(),
                name = displayName,
                size = source.length(),
                mimeType = "application/octet-stream",
                open = { source.inputStream() },
            )

            var senderSession: P2pTransferSession? = null
            var receiverSession: P2pTransferSession? = null

            senderConnection = P2pConnection(
                context,
                scope,
                object : P2pConnection.Listener {
                    override fun onOfferReady(payload: String) {
                        offer.complete(payload)
                    }

                    override fun onAnswerReady(payload: String) = Unit

                    override fun onConnected() {
                        senderConnected.complete(Unit)
                    }

                    override fun onText(text: String) {
                        senderSession?.onText(text)
                    }

                    override fun onBinary(data: ByteArray) {
                        senderSession?.onBinary(data)
                    }

                    override fun onClosed(reason: String) {
                        senderSession?.onClosed(reason)
                    }

                    override fun onError(message: String) {
                        senderError.complete(message)
                    }
                },
            )

            receiverConnection = P2pConnection(
                context,
                scope,
                object : P2pConnection.Listener {
                    override fun onOfferReady(payload: String) = Unit

                    override fun onAnswerReady(payload: String) {
                        answer.complete(payload)
                    }

                    override fun onConnected() {
                        receiverConnected.complete(Unit)
                    }

                    override fun onText(text: String) {
                        receiverSession?.onText(text)
                    }

                    override fun onBinary(data: ByteArray) {
                        receiverSession?.onBinary(data)
                    }

                    override fun onClosed(reason: String) {
                        receiverSession?.onClosed(reason)
                    }

                    override fun onError(message: String) {
                        receiverError.complete(message)
                    }
                },
            )

            val startAt = android.os.SystemClock.elapsedRealtime()
            senderConnection.createOffer()
            val offerPayload =
                withTimeout(30_000) { offer.awaitOrError(senderError) }
            val offerAt = android.os.SystemClock.elapsedRealtime()
            assertTrue(offerPayload.startsWith("JMP2P1:"))

            val sdp = P2pSignaling.decode(offerPayload).sdp
            assertTrue("offer 中应至少包含 host 候选", sdp.contains("typ host"))
            val candidateTypes = Regex("typ (\\w+)")
                .findAll(sdp)
                .groupingBy { it.groupValues[1] }
                .eachCount()
            android.util.Log.i(
                "P2pE2E",
                "offer 长度=${offerPayload.length}，候选类型=$candidateTypes，" +
                    "offer 用时=${offerAt - startAt}ms",
            )

            receiverConnection.acceptOffer(offerPayload)
            val answerPayload =
                withTimeout(30_000) { answer.awaitOrError(receiverError) }
            val answerAt = android.os.SystemClock.elapsedRealtime()
            android.util.Log.i("P2pE2E", "answer 用时=${answerAt - offerAt}ms")

            senderConnection.acceptAnswer(answerPayload)
            withTimeout(30_000) { senderConnected.await() }
            withTimeout(30_000) { receiverConnected.await() }

            val fileStore = P2pFileStore(context)
            senderSession = P2pTransferSession(
                role = P2pRole.SENDER,
                files = listOf(shareFile),
                connection = senderConnection,
                fileStore = fileStore,
                scope = scope,
                callbacks = object : P2pTransferSession.Callbacks {
                    override fun onState(state: P2pState) = Unit

                    override fun onError(message: String) {
                        senderError.complete(message)
                    }

                    override fun onCompleted(sentCount: Int, receivedFiles: List<String>) {
                        senderCompleted.complete(
                            P2pState.Completed(sentCount, receivedFiles),
                        )
                    }
                },
            )
            receiverSession = P2pTransferSession(
                role = P2pRole.RECEIVER,
                files = emptyList(),
                connection = receiverConnection,
                fileStore = fileStore,
                scope = scope,
                callbacks = object : P2pTransferSession.Callbacks {
                    override fun onState(state: P2pState) = Unit

                    override fun onError(message: String) {
                        receiverError.complete(message)
                    }

                    override fun onCompleted(sentCount: Int, receivedFiles: List<String>) {
                        receiverCompleted.complete(
                            P2pState.Completed(sentCount, receivedFiles),
                        )
                    }
                },
            )

            receiverSession?.start()
            senderSession?.start()

            val sent = withTimeout(60_000) { senderCompleted.awaitOrError(senderError) }
            val received = withTimeout(60_000) { receiverCompleted.awaitOrError(receiverError) }

            assertEquals(1, sent.sentCount)
            val label = received.receivedFiles.single()
            assertTrue("落盘位置应位于下载/ToolBox P2P：$label", label.startsWith("下载/ToolBox P2P/"))

            val storedName = label.substringAfterLast('/')
            receivedUri = context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ?",
                arrayOf(storedName),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        cursor.getLong(0),
                    )
                } else {
                    null
                }
            }
            assertNotNull("接收文件应出现在 MediaStore 下载目录中", receivedUri)

            val storedBytes = context.contentResolver.openInputStream(receivedUri!!)!!
                .use { it.readBytes() }
            assertArrayEquals(source.readBytes(), storedBytes)
        } finally {
            receivedUri?.let { uri ->
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
            runCatching { senderConnection?.close() }
            runCatching { receiverConnection?.close() }
            scope.cancel()
        }
    }

    private suspend fun <T> CompletableDeferred<T>.awaitOrError(
        error: CompletableDeferred<String>,
    ): T = select {
        onAwait { value -> value }
        error.onAwait { message -> throw AssertionError("P2P 失败：$message") }
    }
}