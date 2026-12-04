package com.al.jmsearcher.tools.network.capture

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 内网设备抓包的前台服务。
 *
 * 与 [PacketCaptureService] 互斥：两者共用 [CaptureRepository] 的状态和连接列表，
 * 界面在任一模式运行时禁止切换。
 */
class LanProxyService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var active = false
    private var server: LanProxyServer? = null
    private var startJob: Job? = null
    private var notificationText = "正在启动局域网代理"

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
            ACTION_STOP -> stopProxy()
            else -> startProxy()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopProxy()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startProxy() {
        if (active) return
        active = true
        CaptureRepository.beginStarting()
        startJob = scope.launch {
            try {
                val proxy = LanProxyServer(log = { message -> Log.w(TAG, message) })
                proxy.start()
                if (!active) {
                    proxy.close()
                    return@launch
                }
                server = proxy
                CaptureRepository.markRunning(scope)
                notificationText = "代理已开启：端口 ${proxy.localPort}"
                updateNotification()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!active) return@launch
                active = false
                server = null
                CaptureRepository.fail(
                    "代理启动失败：${error.message ?: error.javaClass.simpleName}",
                )
                ServiceCompat.stopForeground(this@LanProxyService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun stopProxy(error: String? = null) {
        val hadResources = active || server != null
        active = false
        startJob?.cancel()
        startJob = null
        server?.close()
        server = null
        if (!hadResources) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (error != null) {
            CaptureRepository.fail(error)
        } else {
            CaptureRepository.markIdle()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.lan_proxy_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.lan_proxy_notification_channel_desc)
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
            Intent(this, LanProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_packet_capture)
            .setContentTitle(getString(R.string.lan_proxy_notification_title))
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
        const val ACTION_STOP = "com.al.jmsearcher.action.STOP_LAN_PROXY"

        private const val TAG = "LanProxyService"
        private const val CHANNEL_ID = "lan_proxy_capture"
        private const val NOTIFICATION_ID = 0xCA98
        private const val REQUEST_OPEN = 200
        private const val REQUEST_STOP = 201

        fun start(context: Context) {
            val intent = Intent(context, LanProxyService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LanProxyService::class.java)
                .setAction(ACTION_STOP)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}