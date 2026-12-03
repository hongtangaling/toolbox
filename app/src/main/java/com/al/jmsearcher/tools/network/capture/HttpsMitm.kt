package com.al.jmsearcher.tools.network.capture

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * HTTPS 中间人解密（仅 Root 模式）。
 *
 * 工作方式：
 * 1. 在应用内生成 CA，并通过 Root 以 bind mount 的方式挂进
 *    /system/etc/security/cacerts（不改写只读系统分区）；
 * 2. 抓包时拦截 443 的 CONNECT，按 SNI 动态签发证书，
 *    与客户端完成 TLS 握手后再以正常 TLS 连接目标服务器；
 * 3. 明文 HTTP 复用现有解码逻辑显示在详情里。
 *
 * 限制：证书固定的 App 会拒绝握手；QUIC 流量不经过这里；
 * 只支持 HTTP/1.1（ALPN 固定为 http/1.1）。
 */
internal object HttpsMitm {

    private const val TAG = "HttpsMitm"

    private const val STAGING_DIR = "/data/local/tmp/jmsearcher-cacerts"
    private const val SYSTEM_CACERTS = "/system/etc/security/cacerts"
    private const val KEY_ALIAS = "mitm-leaf"
    private val KEY_PASSWORD = "jmsearcher".toCharArray()

    @Volatile
    var enabled: Boolean = false
        private set

    private var appContext: Context? = null
    private var authority: CertificateAuthority? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun ensureAuthority(): CertificateAuthority = synchronized(this) {
        authority ?: CertificateAuthority(
            appContext ?: throw IllegalStateException("HttpsMitm 尚未初始化"),
        ).also { authority = it }
    }

    data class Result(val success: Boolean, val message: String)

    /** 当前 App 进程是否能看到系统证书目录里的中间人 CA。 */
    fun isCaInstalled(): Boolean = runCatching {
        val name = ensureAuthority().caFileName()
        File(SYSTEM_CACERTS, name).exists()
    }.getOrDefault(false)

    suspend fun enable(): Result = withContext(Dispatchers.IO) {
        val result = installCa()
        if (result.success) enabled = true
        result
    }

    suspend fun disable(): Result = withContext(Dispatchers.IO) {
        enabled = false
        uninstallCa()
    }

    suspend fun installCa(): Result = withContext(Dispatchers.IO) {
        val ca = ensureAuthority()
        val pemFile = File(appContext?.filesDir ?: return@withContext Result(false, "未初始化"), "mitm/ca.pem")
        pemFile.parentFile?.mkdirs()
        pemFile.writeText(ca.caPem())
        val name = ca.caFileName()

        val script = """
            while umount $SYSTEM_CACERTS 2>/dev/null; do :; done
            rm -rf $STAGING_DIR
            mkdir -p $STAGING_DIR
            cp -a $SYSTEM_CACERTS/. $STAGING_DIR/ 2>/dev/null || true
            cp ${pemFile.absolutePath} $STAGING_DIR/$name
            chmod 644 $STAGING_DIR/$name
            chcon -R u:object_r:system_file:s0 $STAGING_DIR 2>/dev/null || true
            mount --bind $STAGING_DIR $SYSTEM_CACERTS
            if [ -f $SYSTEM_CACERTS/$name ]; then echo INSTALLED; else echo FAILED; fi
        """.trimIndent()

        val (code, output) = runSu(script)
        val visible = File(SYSTEM_CACERTS, name).exists()
        Log.i(TAG, "installCa code=$code visible=$visible output=$output")
        when {
            visible -> Result(true, "系统 CA 已安装，证书名 $name")
            code == -1 -> Result(false, "su 执行超时：$output")
            output.contains("INSTALLED") ->
                Result(false, "证书已挂载，但当前应用进程不可见；请重启应用后重试")
            else -> Result(false, "安装失败（code=$code）：${output.take(300)}")
        }
    }

    suspend fun uninstallCa(): Result = withContext(Dispatchers.IO) {
        val name = runCatching { ensureAuthority().caFileName() }.getOrNull()
        val script = buildString {
            appendLine("umount $SYSTEM_CACERTS 2>/dev/null || true")
            appendLine("rm -rf $STAGING_DIR")
            appendLine("if [ -f $SYSTEM_CACERTS/$name ]; then echo STILL; else echo REMOVED; fi")
        }
        val (code, output) = runSu(script)
        val visible = name != null && File(SYSTEM_CACERTS, name).exists()
        Log.i(TAG, "uninstallCa code=$code visible=$visible output=$output")
        if (!visible) {
            Result(true, "系统 CA 已卸载")
        } else {
            Result(false, "卸载失败（code=$code）：${output.take(300)}")
        }
    }

    /** 为指定 SNI 创建本地 TLS 服务端 socket。 */
    fun newServerSocket(leaf: CertificateAuthority.LeafCertificate): SSLServerSocket {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry(KEY_ALIAS, leaf.key, KEY_PASSWORD, arrayOf(leaf.certificate))
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        factory.init(keyStore, KEY_PASSWORD)
        val context = SSLContext.getInstance("TLS").apply {
            init(factory.keyManagers, null, null)
        }
        val socket = context.serverSocketFactory.createServerSocket(
            0,
            1,
            InetAddress.getByName("127.0.0.1"),
        ) as SSLServerSocket
        socket.useClientMode = false
        socket.needClientAuth = false
        socket.sslParameters = socket.sslParameters.apply {
            applicationProtocols = arrayOf("http/1.1")
        }
        return socket
    }

    /** 用真实服务器校验证书；SNI 使用 ClientHello 中的域名。 */
    fun upstreamSocket(raw: Socket, host: String, port: Int): SSLSocket {
        val socket = SSLContext.getDefault().socketFactory
            .createSocket(raw, host, port, true) as SSLSocket
        socket.sslParameters = socket.sslParameters.apply {
            if (!isIpLiteral(host)) {
                serverNames = listOf(SNIHostName(host))
                endpointIdentificationAlgorithm = "HTTPS"
            }
            applicationProtocols = arrayOf("http/1.1")
        }
        return socket
    }

    private fun runSu(script: String): Pair<Int, String> {
        return try {
            val process = ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(SU_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return -1 to "su 执行超时"
            }
            val output = runCatching {
                process.inputStream.bufferedReader().use { it.readText() }
            }.getOrDefault("")
            process.exitValue() to output.trim()
        } catch (error: Exception) {
            -2 to (error.message ?: error.javaClass.simpleName)
        }
    }

    private fun isIpLiteral(host: String): Boolean =
        host.contains(':') || host.matches(IPV4_PATTERN)

    private val IPV4_PATTERN = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    private const val SU_TIMEOUT_SECONDS = 30L
}