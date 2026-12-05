package com.al.jmsearcher.tools.device.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent

/**
 * 远程控屏的手势注入服务。
 *
 * 只做三件事：点击、滑动/长按、系统返回/主页/多任务。它不读取窗口内容，
 * 不记录文字，也只在 [RemoteControlRepository.isSessionActive] 为 true 时执行，
 * 因此不会变成一个常驻的通用点击器。
 *
 * 用户必须到系统设置里手动开启本服务；应用无法也不应该绕过这一步。
 */
class RemoteControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        RemoteControlRepository.setInputReady(true)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        RemoteControlRepository.setInputReady(false)
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        RemoteControlRepository.setInputReady(false)
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun performRemoteCommand(command: RemoteInputCommand): Boolean = when (command) {
        is RemoteInputCommand.Tap -> {
            val (width, height) = screenSize()
            dispatchPath(
                path = Path().apply {
                    moveTo(command.x * width, command.y * height)
                },
                durationMs = TAP_DURATION_MS,
            )
        }
        is RemoteInputCommand.LongPress -> {
            val (width, height) = screenSize()
            dispatchPath(
                path = Path().apply {
                    moveTo(command.x * width, command.y * height)
                },
                durationMs = LONG_PRESS_DURATION_MS,
            )
        }
        is RemoteInputCommand.Swipe -> {
            val (width, height) = screenSize()
            val points = command.points
            val first = points.firstOrNull() ?: return false
            dispatchPath(
                path = Path().apply {
                    moveTo(first.x * width, first.y * height)
                    for (index in 1 until points.size) {
                        lineTo(points[index].x * width, points[index].y * height)
                    }
                },
                durationMs = command.durationMs,
            )
        }
        is RemoteInputCommand.Key -> when (command.action) {
            RemoteKeyAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            RemoteKeyAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            RemoteKeyAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        }
    }

    private fun dispatchPath(path: Path, durationMs: Long): Boolean {
        val duration = durationMs.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /**
     * 取整块屏幕的像素尺寸（包含状态栏与导航栏），与 MediaProjection 的画面一致。
     * 归一化坐标乘以这个尺寸后，才能落到正确的屏幕位置。
     */
    private fun screenSize(): Pair<Int, Int> {
        val displayManager = getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val size = Point()
            @Suppress("DEPRECATION")
            display.getRealSize(size)
            if (size.x > 0 && size.y > 0) return size.x to size.y
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    companion object {
        private const val TAP_DURATION_MS = 60L
        private const val LONG_PRESS_DURATION_MS = 650L
        private const val MIN_GESTURE_MS = 40L
        private const val MAX_GESTURE_MS = 2_000L

        @Volatile
        private var instance: RemoteControlAccessibilityService? = null

        /** 供 HTTP 服务调用；会话未运行或服务未连接时返回 false。 */
        internal fun dispatch(command: RemoteInputCommand): Boolean {
            val service = instance ?: return false
            if (!RemoteControlRepository.isSessionActive()) return false
            return runCatching { service.performRemoteCommand(command) }.getOrDefault(false)
        }

        /** 查询用户是否已在系统设置中启用本无障碍服务。 */
        fun isEnabled(context: Context): Boolean = runCatching {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val expected = ComponentName(context, RemoteControlAccessibilityService::class.java)
            enabled.split(':')
                .mapNotNull { ComponentName.unflattenFromString(it) }
                .any { it == expected }
        }.getOrDefault(false)
    }
}