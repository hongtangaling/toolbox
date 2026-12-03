package com.al.jmsearcher.tools.network.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.al.jmsearcher.MainActivity
import com.al.jmsearcher.R
import engine.Engine
import engine.Key
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 免 Root 抓包服务。
 *
 * 架构：
 * VpnService 建立 TUN -> tun2socks(gVisor) 处理 TCP/IP -> 本地 SOCKS5 服务转发；
 * SOCKS5 层同时记录连接元数据、协议提示与少量载荷预览。
 *
 * 注意：
 * - VPN 无法解密 TLS/QUIC，载荷预览大多是密文；
 * - 只覆盖 TCP/UDP，ICMP 等原始 IP 协议不会转发；
 * - 需要用户明确授权 VPN，并在通知栏保持前台服务。
 */
class PacketCaptureService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var running = false
    private var socks5: Socks5Server? = null
    private var engineThread: Thread? = null

    /**
     * TUN fd 在交给 tun2socks 之前处于"未被接管"状态，
     * 此时如果启动失败需要由本服务关闭；insert 成功后归引擎所有。
     */
    @Volatile
    private var unownedTunFd = -1

    @Volatile
    private var engineActive = false
    private var notificationText = "正在转发设备流量"

    override fun onCreate() {
        super.onCreate()
        HttpsMitm.init(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 无论是启动还是停止，只要服务被 startForegroundService 拉起，
        // 都必须在 5 秒内进入前台，否则系统会抛出异常。
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(notificationText),
            foregroundServiceType(),
        )
        when (intent?.action) {
            ACTION_STOP -> stopCapture()
            else -> startCapture()
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopCapture()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopCapture()
        scope.cancel()
        super.onDestroy()
    }

    private fun startCapture() {
        if (running) return
        running = true
        CaptureRepository.beginStarting()
        scope.launch { setUpTunnel() }
    }

    private suspend fun setUpTunnel() {
        try {
            val server = Socks5Server(
                protectSocket = { socket -> protect(socket) },
                protectDatagram = { socket -> protect(socket) },
            )
            server.start()
            socks5 = server

            val builder = Builder()
                .setSession(getString(R.string.capture_notification_title))
                .setMtu(MTU)
                .addAddress(TUN_IPV4, 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(DNS_PRIMARY)
                .addDnsServer(DNS_SECONDARY)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                builder.setMetered(false)
            }
            // 本应用自己的请求不能进入本 VPN，否则 SOCKS5 转发会回环。
            runCatching { builder.addDisallowedApplication(packageName) }

            // 同时接管 IPv6，避免部分应用绕过 VPN 直接走 IPv6。
            runCatching {
                builder.addAddress(TUN_IPV6, 128)
                builder.addRoute("::", 0)
            }

            val descriptor = builder.establish()
                ?: throw IllegalStateException("VPN 建立失败，请确认已授予 VPN 权限")
            // 关键：把 fd 的所有权从 ParcelFileDescriptor 移交给 tun2socks。
            // 引擎在 stop() 时会自行 close 该 fd，如果 Java 侧再关一次，
            // fd 号被复用后会触发 fdsan abort（整个进程崩溃）。
            val tunFd = descriptor.detachFd()
            unownedTunFd = tunFd
            if (!running) throw CancellationException("抓包已停止")

            val key = Key().apply {
                device = "fd://$tunFd"
                proxy = "socks5://127.0.0.1:${server.port}"
                mtu = MTU.toLong()
                logLevel = "info"
                tcpModerateReceiveBuffer = true
            }
            Engine.insert(key)
            unownedTunFd = -1
            if (!running) throw CancellationException("抓包已停止")

            // start() 在部分版本会阻塞到引擎退出，因此放到独立线程。
            engineActive = true
            engineThread = Thread({
                try {
                    Engine.start()
                } catch (error: Throwable) {
                    onEngineExit(error)
                }
            }, "packet-capture-engine").apply {
                isDaemon = true
                start()
            }

            CaptureRepository.markRunning(scope)
            notificationText = "已捕获流量，返回应用查看连接"
            updateNotification()
        } catch (error: CancellationException) {
            running = false
            cleanupResources()
            throw error
        } catch (error: Throwable) {
            running = false
            cleanupResources()
            CaptureRepository.fail(error.message ?: "抓包启动失败")
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            withContext(Dispatchers.Main) { stopSelf() }
        }
    }

    private fun onEngineExit(error: Throwable) {
        // 可能是正常调用 stop() 导致 start() 返回，只在仍处于运行状态时报错。
        if (!running) return
        stopCapture(error = "转发引擎已退出：${error.message ?: error.javaClass.simpleName}")
    }

    private fun stopCapture(error: String? = null) {
        val hadResources = running || socks5 != null || unownedTunFd >= 0 || engineActive
        running = false
        if (!hadResources) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        CaptureRepository.markStopping()
        if (engineActive) {
            engineActive = false
            runCatching { Engine.stop() }
        }
        val thread = engineThread
        engineThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(2_000) }
        }
        cleanupResources()
        if (error != null) {
            CaptureRepository.fail(error)
        } else {
            CaptureRepository.markIdle()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupResources() {
        runCatching { socks5?.close() }
        socks5 = null
        // insert 成功后 fd 归引擎所有，由 Engine.stop() 关闭；
        // 只有引擎尚未接管时才需要我们关闭。
        val fd = unownedTunFd
        unownedTunFd = -1
        if (fd >= 0) {
            runCatching { ParcelFileDescriptor.adoptFd(fd).close() }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.capture_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.capture_notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(notificationText))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, PacketCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_packet_capture)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.capture_notification_stop), stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun foregroundServiceType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

    companion object {
        const val ACTION_START = "com.al.jmsearcher.action.START_PACKET_CAPTURE"
        const val ACTION_STOP = "com.al.jmsearcher.action.STOP_PACKET_CAPTURE"

        private const val CHANNEL_ID = "packet_capture"
        private const val NOTIFICATION_ID = 0xCA97
        private const val REQUEST_OPEN = 100
        private const val REQUEST_STOP = 101

        private const val MTU = 1500
        private const val TUN_IPV4 = "10.8.0.2"
        private const val TUN_IPV6 = "fd00:8::2"
        private const val DNS_PRIMARY = "223.5.5.5"
        private const val DNS_SECONDARY = "119.29.29.29"

        fun start(context: Context) {
            val intent = Intent(context, PacketCaptureService::class.java)
                .setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, PacketCaptureService::class.java)
                .setAction(ACTION_STOP)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}