package com.al.jmsearcher.tools.network.fileshare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.al.jmsearcher.MainActivity
import com.al.jmsearcher.R
import com.al.jmsearcher.tools.network.globalIpv6Addresses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 局域网文件分享的前台服务。
 *
 * 分享列表由 [LanFileShareRepository] 与界面共享；服务只负责启动/关闭
 * [LanFileShareServer] 并维持前台通知，锁屏后仍能继续提供下载。
 */
class LanFileShareService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var active = false
    private var server: LanFileShareServer? = null
    private var startJob: Job? = null
    private var notificationText = "正在启动文件分享"

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(notificationText),
            foregroundServiceType(),
        )
        when (intent?.action) {
            ACTION_STOP -> stopShare()
            else -> startShare(parseMode(intent))
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopShare()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startShare(mode: ShareMode) {
        if (active) return
        active = true
        LanFileShareRepository.beginStarting()
        startJob = scope.launch {
            try {
                val files = LanFileShareRepository.files.value
                if (files.isEmpty()) {
                    active = false
                    LanFileShareRepository.fail("请先添加要分享的文件")
                    stopForegroundAndSelf()
                    return@launch
                }
                if (mode == ShareMode.IPV6 && globalIpv6Addresses().isEmpty()) {
                    active = false
                    LanFileShareRepository.fail(
                        "未检测到公网 IPv6 地址。请确认设备已获取全局 IPv6（通常以 2 或 3 开头），" +
                            "而不是 fe80:: 或 fd00:: 地址；部分运营商或路由器默认不支持入站连接。",
                    )
                    stopForegroundAndSelf()
                    return@launch
                }
                val shareServer = LanFileShareServer(
                    files = files,
                    bindAddress = LanFileShareServer.bindAddress(mode),
                    allowGlobalIpv6 = mode == ShareMode.IPV6,
                    log = { message -> Log.w(TAG, message) },
                    onDownload = { LanFileShareRepository.onDownload() },
                )
                shareServer.start()
                if (!active) {
                    shareServer.close()
                    return@launch
                }
                server = shareServer
                val urls = LanFileShareServer.urls(shareServer.localPort, shareServer.token, mode)
                if (mode == ShareMode.IPV6 && urls.isEmpty()) {
                    server = null
                    shareServer.close()
                    active = false
                    LanFileShareRepository.fail(
                        "未检测到公网 IPv6 地址，无法生成访问链接。请检查当前网络是否分配了全局 IPv6。",
                    )
                    stopForegroundAndSelf()
                    return@launch
                }
                LanFileShareRepository.markRunning(
                    mode = mode,
                    urls = urls,
                    token = shareServer.token,
                    port = shareServer.localPort,
                )
                val networkLabel = if (mode == ShareMode.IPV6) "公网 IPv6" else "局域网"
                notificationText = if (urls.isEmpty()) {
                    "正在分享 ${files.size} 个文件，但未检测到${networkLabel}地址"
                } else {
                    "正在通过${networkLabel}分享 ${files.size} 个文件 · ${urls.first()}"
                }
                updateNotification()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!active) return@launch
                active = false
                server = null
                val prefix = if (mode == ShareMode.IPV6) {
                    "公网 IPv6 分享启动失败"
                } else {
                    "文件分享启动失败"
                }
                LanFileShareRepository.fail(
                    "$prefix：${error.message ?: error.javaClass.simpleName}",
                )
                stopForegroundAndSelf()
            }
        }
    }

    private fun parseMode(intent: Intent?): ShareMode {
        val name = intent?.getStringExtra(EXTRA_MODE) ?: return ShareMode.LAN
        return runCatching { ShareMode.valueOf(name) }.getOrDefault(ShareMode.LAN)
    }

    private fun stopShare() {
        val hadResources = active || server != null
        active = false
        startJob?.cancel()
        startJob = null
        server?.close()
        server = null
        if (hadResources) {
            LanFileShareRepository.markIdle()
        }
        stopForegroundAndSelf()
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.lan_file_share_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.lan_file_share_notification_channel_desc)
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
            Intent(this, LanFileShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_packet_capture)
            .setContentTitle(getString(R.string.lan_file_share_notification_title))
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
        const val ACTION_STOP = "com.al.jmsearcher.action.STOP_LAN_FILE_SHARE"
        private const val EXTRA_MODE = "com.al.jmsearcher.extra.SHARE_MODE"

        private const val TAG = "LanFileShareService"
        private const val CHANNEL_ID = "lan_file_share"
        private const val NOTIFICATION_ID = 0xCA99
        private const val REQUEST_OPEN = 300
        private const val REQUEST_STOP = 301

        fun start(context: Context, mode: ShareMode = ShareMode.LAN) {
            val intent = Intent(context, LanFileShareService::class.java)
                .putExtra(EXTRA_MODE, mode.name)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LanFileShareService::class.java)
                .setAction(ACTION_STOP)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}