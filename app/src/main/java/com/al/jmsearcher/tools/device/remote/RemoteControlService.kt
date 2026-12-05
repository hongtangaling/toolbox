package com.al.jmsearcher.tools.device.remote

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.al.jmsearcher.MainActivity
import com.al.jmsearcher.R
import java.io.ByteArrayOutputStream
import java.net.BindException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 远程控屏前台服务。
 *
 * 负责 MediaProjection 录屏、VirtualDisplay/ImageReader 抓帧、JPEG 压缩与
 * [RemoteControlServer] 的启动/关闭。画面帧率限制在约 12 fps，避免编码把 CPU
 * 占满；手势注入由 [RemoteControlAccessibilityService] 完成。
 *
 * 安全约定：只由界面在用户明确同意录屏后启动；前台通知常驻并带停止按钮；
 * 服务只绑定私有/虚拟局域网可访问的地址；从最近任务划掉应用会立刻停止。
 */
class RemoteControlService : Service() {

    private var server: RemoteControlServer? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var displayManager: DisplayManager? = null

    private var paddedBitmap: Bitmap? = null
    private var outputBitmap: Bitmap? = null
    private var outputCanvas: Canvas? = null

    private var captureScreenWidth = 0
    private var captureScreenHeight = 0

    @Volatile
    private var stopping = false

    @Volatile
    private var notificationText = "正在准备远程控屏"

    /** 由启动 Intent 选择；默认用低开销档位，避免手机和中低端控制端明显卡顿。 */
    @Volatile
    private var quality = RemoteControlQuality.SMOOTH

    private val frameIntervalMs: Long
        get() = 1000L / quality.targetFps.coerceAtLeast(1)

    private var lastFrameAt = 0L

    private val jpegBuffer = ByteArrayOutputStream(256 * 1024)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (stopping) return
            stopSession("系统已停止录屏，远程控屏已结束")
        }
    }

    // 用 object 而不是 SAM 转换：Kotlin 2.0 的 FIR Java SAM 空安全检查在含
    // try/finally 的 SAM lambda 上会陷入死循环，编译守护进程 CPU 占满。
    private val imageListener = object : ImageReader.OnImageAvailableListener {
        override fun onImageAvailable(reader: ImageReader) {
            val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
            try {
                val now = SystemClock.elapsedRealtime()
                // 没有观看端时几乎不需要编码，保留 1fps 以便新观看端能拿到首帧。
                val interval = if ((server?.viewerCount ?: 0) > 0) {
                    frameIntervalMs
                } else {
                    IDLE_FRAME_INTERVAL_MS
                }
                if (now - lastFrameAt < interval) return
                lastFrameAt = now
                val jpeg = encodeFrame(image) ?: return
                server?.publishFrame(jpeg)
            } catch (error: Throwable) {
                Log.w(TAG, "编码画面失败：${error.message}")
            } finally {
                runCatching { image.close() }
            }
        }
    }

    private val rotationRunnable = object : Runnable {
        override fun run() {
            if (stopping) return
            if (mediaProjection == null) return
            runCatching {
                reconfigureCaptureInternal()
            }.onFailure {
                Log.w(TAG, "旋转后调整画面失败：${it.message}")
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val handler = captureHandler ?: return
            handler.removeCallbacks(rotationRunnable)
            handler.postDelayed(rotationRunnable, ROTATION_DEBOUNCE_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // 服务已在运行时无需再次 startForeground；若已被系统回收则直接退出，
            // 避免在没有录屏授权的情况下声明 mediaProjection 类型而抛 SecurityException。
            stopSession()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(notificationText),
            foregroundServiceType(),
        )
        if (stopping || mediaProjection != null) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData = intent?.let { readResultData(it) }
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopSession("没有获得录屏授权，远程控屏未启动")
            return START_NOT_STICKY
        }
        quality = runCatching {
            RemoteControlQuality.valueOf(intent?.getStringExtra(EXTRA_QUALITY).orEmpty())
        }.getOrDefault(RemoteControlQuality.SMOOTH)
        startSession(resultCode, resultData)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopSession()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务划掉应用时主动结束共享，避免用户以为已经关闭但控制端仍可用。
        stopSession("应用已从最近任务移除，远程控屏已停止")
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startSession(resultCode: Int, resultData: Intent) {
        RemoteControlRepository.beginStarting()
        stopping = false
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            stopSession("系统不支持录屏服务")
            return
        }
        val projection = runCatching { manager.getMediaProjection(resultCode, resultData) }
            .getOrElse {
                stopSession("获取录屏权限失败：${it.message ?: it.javaClass.simpleName}")
                return
            }
        if (projection == null) {
            stopSession("录屏授权已失效，请重新开始")
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("RemoteControlCapture").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler
        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
        displayManager = getSystemService(DisplayManager::class.java)?.also {
            it.registerDisplayListener(displayListener, handler)
        }

        val pageHtml = runCatching {
            assets.open(PAGE_ASSET).use { it.readBytes() }
        }.getOrElse {
            Log.w(TAG, "控制页资源读取失败：${it.message}")
            FALLBACK_PAGE.toByteArray(Charsets.UTF_8)
        }

        val controlServer = try {
            createServer(pageHtml)
        } catch (error: Throwable) {
            stopSession("远程控屏服务启动失败：${error.message ?: error.javaClass.simpleName}")
            return
        }
        server = controlServer

        controlServer.start()
        startCaptureAsync(controlServer)
    }

    /**
     * 在采集线程创建 ImageReader/VirtualDisplay，完成后回到主线程标记运行。
     * 不在主线程等待采集启动，避免系统异常时阻塞超过 ANR 时限。
     */
    private fun startCaptureAsync(controlServer: RemoteControlServer) {
        val handler = captureHandler
        val projection = mediaProjection
        if (handler == null || projection == null) {
            stopSession("画面采集线程未启动")
            return
        }
        val mainHandler = Handler(Looper.getMainLooper())
        val posted = handler.post {
            try {
                createCaptureInternal(projection)
                mainHandler.post { completeStartup(controlServer) }
            } catch (error: Throwable) {
                val message = error.message ?: error.javaClass.simpleName
                mainHandler.post { stopSession("画面采集启动失败：$message") }
            }
        }
        if (!posted) stopSession("无法把采集任务提交到工作线程")
    }

    /** 在采集线程成功创建虚拟显示后，回到主线程把会话标记为运行中。 */
    private fun completeStartup(controlServer: RemoteControlServer) {
        if (stopping || mediaProjection == null) return
        RemoteControlRepository.setSessionActive(true)
        val urls = remoteControlUrls(controlServer.localPort, controlServer.token)
        RemoteControlRepository.markRunning(
            urls = urls,
            token = controlServer.token,
            port = controlServer.localPort,
            quality = quality,
        )
        notificationText = if (urls.isEmpty()) {
            "正在共享屏幕，但未检测到局域网或 Tailscale 地址"
        } else {
            "正在共享屏幕 · ${urls.first()}"
        }
        updateNotification()
    }

    private fun createServer(pageHtml: ByteArray): RemoteControlServer {
        val factory = { port: Int ->
            RemoteControlServer(
                pageHtml = pageHtml,
                port = port,
                log = { message -> Log.w(TAG, message) },
                onInput = { command -> RemoteControlAccessibilityService.dispatch(command) },
                onViewersChanged = { count -> RemoteControlRepository.setViewers(count) },
            )
        }
        return try {
            factory(REMOTE_CONTROL_DEFAULT_PORT)
        } catch (error: BindException) {
            // 端口被占用时退回系统分配的端口，二维码/链接会带上真实端口。
            Log.w(TAG, "端口 $REMOTE_CONTROL_DEFAULT_PORT 被占用，改用随机端口")
            factory(0)
        }
    }

    /** 只在采集线程调用。 */
    private fun createCaptureInternal(projection: MediaProjection) {
        if (stopping) return
        val handler = captureHandler ?: error("画面采集线程已结束")
        val (screenWidth, screenHeight) = screenSize()
        if (screenWidth <= 0 || screenHeight <= 0) error("无法读取屏幕尺寸")
        captureScreenWidth = screenWidth
        captureScreenHeight = screenHeight

        val (captureWidth, captureHeight) = scaledCaptureSize(screenWidth, screenHeight)
        val densityDpi = resources.displayMetrics.densityDpi.takeIf { it > 0 } ?: 160

        val reader = ImageReader.newInstance(
            captureWidth,
            captureHeight,
            PixelFormat.RGBA_8888,
            2,
        )
        val display = try {
            projection.createVirtualDisplay(
                "ToolBoxRemoteControl",
                captureWidth,
                captureHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler,
            )
        } catch (error: Throwable) {
            reader.close()
            throw error
        }
        if (display == null) {
            reader.close()
            error("系统拒绝创建虚拟显示")
        }
        imageReader = reader
        virtualDisplay = display
        reader.setOnImageAvailableListener(imageListener, handler)
    }

    /**
     * 屏幕旋转后调整采集尺寸。
     *
     * Android 14（targetSdk 34+）起，同一个 MediaProjection 在未 stop 前不允许再次调用
     * createVirtualDisplay()，否则抛 SecurityException。因此这里保留原来的 VirtualDisplay，
     * 只 resize 并把它接到新的 ImageReader Surface 上。
     * 只在采集线程调用。
     */
    private fun reconfigureCaptureInternal() {
        if (stopping) return
        val display = virtualDisplay ?: return
        val handler = captureHandler ?: return
        val (screenWidth, screenHeight) = screenSize()
        if (screenWidth <= 0 || screenHeight <= 0) return
        if (screenWidth == captureScreenWidth && screenHeight == captureScreenHeight) return

        val (captureWidth, captureHeight) = scaledCaptureSize(screenWidth, screenHeight)
        val densityDpi = resources.displayMetrics.densityDpi.takeIf { it > 0 } ?: 160
        val reader = ImageReader.newInstance(
            captureWidth,
            captureHeight,
            PixelFormat.RGBA_8888,
            2,
        )
        val oldReader = imageReader
        try {
            reader.setOnImageAvailableListener(imageListener, handler)
            display.resize(captureWidth, captureHeight, densityDpi)
            display.surface = reader.surface
        } catch (error: Throwable) {
            runCatching { reader.close() }
            throw error
        }
        imageReader = reader
        captureScreenWidth = screenWidth
        captureScreenHeight = screenHeight
        oldReader?.setOnImageAvailableListener(null, null)
        runCatching { oldReader?.close() }
    }

    /** 只在采集线程调用。 */
    private fun releaseCaptureInternal() {
        imageReader?.setOnImageAvailableListener(null, null)
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        virtualDisplay = null
        imageReader = null
        runCatching { paddedBitmap?.recycle() }
        runCatching { outputBitmap?.recycle() }
        paddedBitmap = null
        outputBitmap = null
        outputCanvas = null
    }

    /** 只在采集线程调用。 */
    private fun encodeFrame(image: Image): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0 || plane.pixelStride <= 0) return null
        val paddedWidth = (plane.rowStride + plane.pixelStride - 1) / plane.pixelStride

        var padded = paddedBitmap
        if (padded == null || padded.width != paddedWidth || padded.height != height) {
            runCatching { padded?.recycle() }
            padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            paddedBitmap = padded
        }
        val activePadded = padded ?: return null
        activePadded.copyPixelsFromBuffer(plane.buffer)

        // 大多数设备 rowStride 正好等于 width*4，这时可以直接压缩，省掉一次整帧拷贝。
        val source = if (paddedWidth == width) {
            activePadded
        } else {
            val output = outputBitmap?.takeIf { it.width == width && it.height == height }
                ?: run {
                    runCatching { outputBitmap?.recycle() }
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        outputBitmap = it
                        outputCanvas = Canvas(it)
                    }
                }
            val canvas = outputCanvas ?: Canvas(output).also { outputCanvas = it }
            canvas.drawBitmap(activePadded, 0f, 0f, null)
            output
        }

        jpegBuffer.reset()
        if (!source.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, jpegBuffer)) {
            return null
        }
        return jpegBuffer.toByteArray()
    }

    private fun stopSession(message: String? = null) {
        if (stopping) return
        stopping = true
        RemoteControlRepository.markStopping()

        displayManager?.let { manager ->
            runCatching { manager.unregisterDisplayListener(displayListener) }
        }
        displayManager = null

        // 先清掉旋转等挂起任务，再提交释放任务，避免释放任务被一起移除。
        captureHandler?.removeCallbacksAndMessages(null)
        runOnCaptureThread { releaseCaptureInternal() }

        mediaProjection?.let { projection ->
            runCatching { projection.unregisterCallback(projectionCallback) }
            runCatching { projection.stop() }
        }
        mediaProjection = null

        server?.close()
        server = null
        RemoteControlRepository.setSessionActive(false)

        captureHandler = null
        captureThread?.quitSafely()
        captureThread = null

        if (message != null) {
            RemoteControlRepository.fail(message)
        } else {
            RemoteControlRepository.markIdle()
        }
        stopForegroundAndSelf()
    }

    /**
     * 采集线程负责释放 ImageReader/Bitmap。主线程等待一小段时间，确保释放完再退出；
     * 若当前已经在采集线程（例如旋转重建路径），直接执行，避免自我等待。
     */
    private fun runOnCaptureThread(block: () -> Unit) {
        val handler = captureHandler
        if (handler == null || Looper.myLooper() == handler.looper) {
            runCatching { block() }
            return
        }
        val latch = CountDownLatch(1)
        val posted = handler.post {
            try {
                block()
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            runCatching { latch.await(CAPTURE_RELEASE_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        } else {
            runCatching { block() }
        }
    }

    private fun screenSize(): Pair<Int, Int> {
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val point = Point()
            @Suppress("DEPRECATION")
            runCatching { display.getRealSize(point) }
            if (point.x > 0 && point.y > 0) return point.x to point.y
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    /** 按当前画质档位限制长边；MJPEG 下分辨率对延迟的影响比帧率还大。 */
    private fun scaledCaptureSize(screenWidth: Int, screenHeight: Int): Pair<Int, Int> {
        val longSide = max(screenWidth, screenHeight)
        val scale = min(1.0, quality.longSide.toDouble() / longSide.coerceAtLeast(1))
        var width = (screenWidth * scale).roundToInt().coerceAtLeast(2)
        var height = (screenHeight * scale).roundToInt().coerceAtLeast(2)
        if (width % 2 != 0) width -= 1
        if (height % 2 != 0) height -= 1
        return width.coerceAtLeast(2) to height.coerceAtLeast(2)
    }

    private fun readResultData(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.remote_control_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.remote_control_notification_channel_desc)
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
            Intent(this, RemoteControlService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_remote_control)
            .setContentTitle(getString(R.string.remote_control_notification_title))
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_STOP = "com.al.jmsearcher.action.STOP_REMOTE_CONTROL"

        private const val TAG = "RemoteControlService"
        private const val EXTRA_RESULT_CODE = "com.al.jmsearcher.extra.REMOTE_RESULT_CODE"
        private const val EXTRA_RESULT_DATA = "com.al.jmsearcher.extra.REMOTE_RESULT_DATA"
        private const val EXTRA_QUALITY = "com.al.jmsearcher.extra.REMOTE_QUALITY"
        private const val CHANNEL_ID = "remote_control"
        private const val NOTIFICATION_ID = 0xCAA0
        private const val REQUEST_OPEN = 302
        private const val REQUEST_STOP = 303

        private const val PAGE_ASSET = "remote_control.html"
        private const val FALLBACK_PAGE =
            "<!doctype html><meta charset=\"utf-8\"><title>ToolBox 远程控屏</title>" +
                "<p style=\"font-family:sans-serif;padding:24px\">控制页资源缺失，请重新安装应用。</p>"

        private const val IDLE_FRAME_INTERVAL_MS = 1_000L
        private const val ROTATION_DEBOUNCE_MS = 350L
        private const val CAPTURE_RELEASE_TIMEOUT_MS = 2_000L

        internal fun start(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            quality: RemoteControlQuality,
        ) {
            val intent = Intent(context, RemoteControlService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, resultData)
                .putExtra(EXTRA_QUALITY, quality.name)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, RemoteControlService::class.java))
            }
        }
    }
}