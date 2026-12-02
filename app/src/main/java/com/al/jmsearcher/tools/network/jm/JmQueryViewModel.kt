package com.al.jmsearcher.tools.network.jm

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** JM 号查询的界面状态。 */
sealed interface JmQueryState {
    data object Idle : JmQueryState
    data object Loading : JmQueryState
    data class Success(val album: JmAlbum) : JmQueryState
    data class Error(val message: String) : JmQueryState
}

class JmQueryViewModel(
    private val api: JmQueryApi = defaultJmApi,
) : ViewModel() {

    var input by mutableStateOf("")
        private set

    var state by mutableStateOf<JmQueryState>(JmQueryState.Idle)
        private set

    private var requestJob: Job? = null

    fun onInputChange(value: String) {
        if (value == input) return
        input = value
        // 输入变化后旧结果已无意义：取消进行中的请求，回到待查询状态
        if (state !is JmQueryState.Idle) {
            requestJob?.cancel()
            requestJob = null
            state = JmQueryState.Idle
        }
    }

    fun query() {
        val raw = input.trim()
        if (parseJmId(raw) == null) {
            state = JmQueryState.Error("请输入 JM 号（例如 638635）或包含编号的链接")
            return
        }

        requestJob?.cancel()
        state = JmQueryState.Loading
        requestJob = viewModelScope.launch {
            state = try {
                JmQueryState.Success(api.fetch(raw))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                JmQueryState.Error(error.message ?: "查询失败，请稍后重试")
            }
        }
    }

    fun clear() {
        requestJob?.cancel()
        requestJob = null
        input = ""
        state = JmQueryState.Idle
    }
}