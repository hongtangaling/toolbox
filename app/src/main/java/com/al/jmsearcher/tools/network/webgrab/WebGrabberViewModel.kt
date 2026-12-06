package com.al.jmsearcher.tools.network.webgrab

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * 网页抓取的界面状态与任务调度。
 *
 * 抓取和保存都放在 viewModelScope，旋转屏幕不会中断；
 * 用户修改地址或数据类型时会取消旧任务并清空结果。
 */
internal class WebGrabberViewModel(
    private val grabber: WebGrabber = WebGrabber(),
) : ViewModel() {

    var url by mutableStateOf("")
        private set

    var includeText by mutableStateOf(true)
        private set

    var includeImages by mutableStateOf(true)
        private set

    var state by mutableStateOf<GrabState>(GrabState.Idle)
        private set

    var selectedImages by mutableStateOf<Set<String>>(emptySet())
        private set

    var saveState by mutableStateOf<SaveState>(SaveState.Idle)
        private set

    var textSaveState by mutableStateOf<TextSaveState>(TextSaveState.Idle)
        private set

    private var grabJob: Job? = null
    private var saveJob: Job? = null
    private var textSaveJob: Job? = null

    fun onUrlChange(value: String) {
        if (value == url) return
        url = value
        if (state !is GrabState.Idle || saveState !is SaveState.Idle) {
            resetResult()
        }
    }

    fun toggleText() {
        includeText = !includeText
        resetResult()
    }

    fun toggleImages() {
        includeImages = !includeImages
        resetResult()
    }

    fun grab() {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            state = GrabState.Error("请输入网页地址")
            return
        }
        if (!includeText && !includeImages) {
            state = GrabState.Error("请至少选择“文字”或“图片”")
            return
        }

        resetResult()
        state = GrabState.Loading
        grabJob = viewModelScope.launch {
            state = try {
                val page = grabber.grab(trimmed, includeText, includeImages)
                selectedImages = page.images.map { it.url }.toSet()
                GrabState.Ready(page)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                GrabState.Error(error.message ?: "抓取失败，请稍后重试")
            }
        }
    }

    fun toggleImage(imageUrl: String) {
        selectedImages = if (imageUrl in selectedImages) {
            selectedImages - imageUrl
        } else {
            selectedImages + imageUrl
        }
    }

    fun selectAllImages() {
        val page = (state as? GrabState.Ready)?.page ?: return
        selectedImages = page.images.map { it.url }.toSet()
    }

    fun clearImageSelection() {
        selectedImages = emptySet()
    }

    fun saveSelectedImages(context: Context) {
        val page = (state as? GrabState.Ready)?.page ?: return
        val targets = page.images.filter { it.url in selectedImages }
        if (targets.isEmpty()) return

        saveJob?.cancel()
        saveState = SaveState.Saving(0, targets.size)
        saveJob = viewModelScope.launch {
            val saver = WebGrabSaver(context.applicationContext)
            var saved = 0
            var failed = 0
            var firstError: String? = null
            var directory = ""

            targets.forEachIndexed { index, image ->
                try {
                    val hint = image.alt.ifBlank { "${page.title}_${index + 1}" }
                    val downloaded = grabber.downloadImage(image.url, page.url, hint)
                    directory = saver.saveImage(downloaded, page)
                    saved++
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failed++
                    if (firstError == null) firstError = error.message ?: "保存失败"
                }
                saveState = SaveState.Saving(index + 1, targets.size)
                if (index < targets.lastIndex) {
                    delay(
                        maxOf(
                            GRAB_MIN_REQUEST_GAP_MILLIS,
                            page.crawlDelayMillis.coerceAtMost(2_000L),
                        ),
                    )
                }
            }

            saveState = SaveState.Done(
                saved = saved,
                failed = failed,
                directory = if (saved > 0) directory else "",
                firstError = firstError,
            )
        }
    }

    fun saveText(context: Context) {
        val page = (state as? GrabState.Ready)?.page ?: return
        if (page.text.isBlank()) {
            textSaveState = TextSaveState.Error("没有可保存的正文")
            return
        }

        textSaveJob?.cancel()
        textSaveState = TextSaveState.Saving
        textSaveJob = viewModelScope.launch {
            textSaveState = try {
                TextSaveState.Done(
                    WebGrabSaver(context.applicationContext).saveText(page),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                TextSaveState.Error(error.message ?: "保存失败")
            }
        }
    }

    fun cancel() {
        grabJob?.cancel()
        grabJob = null
        saveJob?.cancel()
        saveJob = null
        textSaveJob?.cancel()
        textSaveJob = null
        if (state is GrabState.Loading) state = GrabState.Idle
        if (saveState is SaveState.Saving) saveState = SaveState.Idle
        if (textSaveState is TextSaveState.Saving) textSaveState = TextSaveState.Idle
    }

    fun clear() {
        url = ""
        resetResult()
    }

    private fun resetResult() {
        grabJob?.cancel()
        grabJob = null
        saveJob?.cancel()
        saveJob = null
        textSaveJob?.cancel()
        textSaveJob = null
        state = GrabState.Idle
        selectedImages = emptySet()
        saveState = SaveState.Idle
        textSaveState = TextSaveState.Idle
    }
}