package com.al.jmsearcher.tools.network.magnet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** 磁力链预览的界面状态。 */
sealed interface MagnetPreviewState {
    data object Idle : MagnetPreviewState
    data object Loading : MagnetPreviewState
    data class Success(val preview: MagnetPreview) : MagnetPreviewState
    data class Error(val message: String) : MagnetPreviewState
}

/**
 * 持有输入与请求状态，旋转屏幕或切换深色模式时不会丢失当前结果。
 */
class MagnetPreviewViewModel(
    private val api: MagnetPreviewApi = MagnetPreviewApi(),
) : ViewModel() {

    var link by mutableStateOf("")
        private set

    var state by mutableStateOf<MagnetPreviewState>(MagnetPreviewState.Idle)
        private set

    private var requestJob: Job? = null

    fun onLinkChange(value: String) {
        if (value == link) return
        link = value
        // 输入变化后旧结果已无意义：取消进行中的请求，回到待解析状态
        if (state !is MagnetPreviewState.Idle) {
            requestJob?.cancel()
            requestJob = null
            state = MagnetPreviewState.Idle
        }
    }

    fun preview() {
        val raw = link.trim()
        val validationError = validatePreviewLink(raw)
        if (validationError != null) {
            state = MagnetPreviewState.Error(validationError)
            return
        }

        requestJob?.cancel()
        state = MagnetPreviewState.Loading
        requestJob = viewModelScope.launch {
            state = try {
                MagnetPreviewState.Success(api.fetch(raw))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                MagnetPreviewState.Error(error.message ?: "解析失败，请稍后重试")
            }
        }
    }

    fun clear() {
        requestJob?.cancel()
        requestJob = null
        link = ""
        state = MagnetPreviewState.Idle
    }
}