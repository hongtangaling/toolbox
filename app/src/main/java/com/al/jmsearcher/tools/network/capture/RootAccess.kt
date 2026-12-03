package com.al.jmsearcher.tools.network.capture

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 只检测设备是否已经拥有 Root 权限，不执行任何提权操作。
 *
 * 检测方式是在本机执行 `su -c id`：有 Root 且用户已授权时返回 uid=0；
 * 没有 su 或授权被拒绝时按“未 Root”处理。执行过程有 3 秒超时，
 * 避免某些 Root 管理器弹窗未处理时阻塞界面。
 */
internal object RootAccess {

    sealed interface Status {
        data object NotChecked : Status
        data object Checking : Status
        data class Granted(val detail: String) : Status
        data class Denied(val detail: String) : Status
    }

    suspend fun check(): Status = withContext(Dispatchers.IO) {
        try {
            val result = runSu()
            if (result.isRoot) {
                Status.Granted(result.output)
            } else {
                Status.Denied(result.output.ifBlank { "su 未返回 root 身份（uid=0）" })
            }
        } catch (error: Exception) {
            // 没有 su 时 ProcessBuilder 会抛 IOException，属于正常的“未 Root”。
            Status.Denied(error.message ?: error.javaClass.simpleName)
        }
    }

    private data class SuResult(val output: String, val isRoot: Boolean)

    private fun runSu(): SuResult {
        val process = ProcessBuilder("su", "-c", "id")
            .redirectErrorStream(true)
            .start()
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return SuResult("su 超时，可能还未授权或设备没有 Root", false)
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            return SuResult(output, output.contains("uid=0("))
        } finally {
            process.destroy()
        }
    }

    private const val TIMEOUT_SECONDS = 3L
}