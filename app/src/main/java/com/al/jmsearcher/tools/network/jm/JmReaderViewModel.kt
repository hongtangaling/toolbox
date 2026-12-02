package com.al.jmsearcher.tools.network.jm

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** 章节预览的界面状态。 */
sealed interface JmReaderState {
    data object Closed : JmReaderState
    data object Loading : JmReaderState
    data class Ready(val chapter: JmChapterDetail) : JmReaderState
    data class Error(val message: String) : JmReaderState
}

/** 单页图片的加载状态。 */
sealed interface JmPageUiState {
    data object Loading : JmPageUiState
    data class Ready(val bitmap: Bitmap) : JmPageUiState
    data class Error(val message: String) : JmPageUiState
}

/** 保存整章的进度与结果。 */
sealed interface JmSaveState {
    data object Idle : JmSaveState
    data class Saving(val done: Int, val total: Int) : JmSaveState
    data class Success(val message: String) : JmSaveState
    data class Error(val message: String) : JmSaveState
}

/**
 * 章节预览：按页加载、还原乱序图片，并把整章保存到相册。
 *
 * 图片在内存里用 [LruCache] 缓存，只保留最近浏览的若干页；
 * 离开预览时会取消所有进行中的加载任务。
 */
class JmReaderViewModel(
    appContext: Context,
    private val api: JmQueryApi = defaultJmApi,
) : ViewModel() {

    // 只保存 application context，生命周期与进程一致，不会泄漏 Activity。
    private val saver = JmChapterSaver(appContext.applicationContext)

    var state by mutableStateOf<JmReaderState>(JmReaderState.Closed)
        private set

    val pageUi = mutableStateMapOf<Int, JmPageUiState>()

    var saveState by mutableStateOf<JmSaveState>(JmSaveState.Idle)
        private set

    private var openJob: Job? = null
    private var saveJob: Job? = null
    private val pageJobs = mutableMapOf<Int, Job>()

    /** 以解码后 Bitmap 的字节数计量的内存缓存。 */
    private val imageCache = object : LruCache<String, Bitmap>(cacheSizeBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** 打开一个章节并加载它的图片列表。 */
    fun open(photoId: String) {
        if (state is JmReaderState.Loading || state is JmReaderState.Ready) return

        openJob?.cancel()
        cancelPageJobs()
        pageUi.clear()
        saveState = JmSaveState.Idle
        state = JmReaderState.Loading

        openJob = viewModelScope.launch {
            state = try {
                JmReaderState.Ready(api.fetchChapter(photoId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                JmReaderState.Error(error.message ?: "章节加载失败，请稍后重试")
            }
        }
    }

    /** 关闭预览，返回本子详情。 */
    fun close() {
        openJob?.cancel()
        openJob = null
        saveJob?.cancel()
        saveJob = null
        cancelPageJobs()
        pageUi.clear()
        saveState = JmSaveState.Idle
        state = JmReaderState.Closed
    }

    /** 确保某一页已开始加载（或已在缓存中）。 */
    fun ensurePage(index: Int) {
        val chapter = (state as? JmReaderState.Ready)?.chapter ?: return
        if (index !in chapter.pages.indices) return
        if (pageUi[index] is JmPageUiState.Loading || pageUi[index] is JmPageUiState.Ready) return

        pageUi[index] = JmPageUiState.Loading
        pageJobs[index]?.cancel()
        pageJobs[index] = viewModelScope.launch {
            try {
                val page = chapter.pages[index]
                val cacheKey = "${chapter.photoId}:${page.fileName}"
                val cached = imageCache.get(cacheKey)
                if (cached != null) {
                    pageUi[index] = JmPageUiState.Ready(cached)
                    return@launch
                }

                val raw = api.fetchImage(chapter.photoId, page.fileName)
                val bitmap = withContext(Dispatchers.Default) {
                    JmImageDecoder.decode(raw, page.segments)
                        ?: throw JmQueryException("图片解码失败")
                }
                imageCache.put(cacheKey, bitmap)
                pageUi[index] = JmPageUiState.Ready(bitmap)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                pageUi[index] = JmPageUiState.Error(error.message ?: "图片加载失败")
            }
        }
    }

    fun retryPage(index: Int) {
        pageUi.remove(index)
        ensurePage(index)
    }

    /** 保存当前章节的全部图片。 */
    fun saveChapter() {
        val chapter = (state as? JmReaderState.Ready)?.chapter ?: return
        if (saveState is JmSaveState.Saving) return

        saveJob = viewModelScope.launch {
            saveState = JmSaveState.Saving(0, chapter.pages.size)
            try {
                val result = saver.save(chapter, api) { done, total ->
                    withContext(Dispatchers.Main.immediate) {
                        saveState = JmSaveState.Saving(done, total)
                    }
                }
                saveState = JmSaveState.Success(
                    if (result.isPublic) {
                        "已保存 ${result.count} 张到 ${result.directory}"
                    } else {
                        "已保存 ${result.count} 张到${result.directory}（未获得存储权限）"
                    },
                )
            } catch (error: CancellationException) {
                saveState = JmSaveState.Idle
                throw error
            } catch (error: Exception) {
                saveState = JmSaveState.Error(error.message ?: "保存失败，请稍后重试")
            }
        }
    }

    fun cancelSave() {
        saveJob?.cancel()
        saveJob = null
        saveState = JmSaveState.Idle
    }

    fun dismissSaveMessage() {
        if (saveState !is JmSaveState.Saving) saveState = JmSaveState.Idle
    }

    private fun cancelPageJobs() {
        pageJobs.values.forEach { it.cancel() }
        pageJobs.clear()
    }

    override fun onCleared() {
        cancelPageJobs()
        openJob?.cancel()
        saveJob?.cancel()
        imageCache.evictAll()
        super.onCleared()
    }

    private fun cacheSizeBytes(): Int {
        val maxMemory = Runtime.getRuntime().maxMemory()
        return (maxMemory / 8).coerceIn(4L * 1024 * 1024, Int.MAX_VALUE.toLong()).toInt()
    }
}