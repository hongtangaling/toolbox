package com.al.jmsearcher.tools.image.exif

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * EXIF 查看与清除页面的状态。
 *
 * 元数据读取与清除都在 IO 线程完成；界面只持有不可变的展示数据。
 */
internal class ExifToolViewModel(application: Application) : AndroidViewModel(application) {

    var selectedUri by mutableStateOf<Uri?>(null)
        private set

    var selectedMeta by mutableStateOf<SelectedImageMeta?>(null)
        private set

    var info by mutableStateOf<ExifInfo?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var cleaning by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var result by mutableStateOf<CleanedImage?>(null)
        private set

    fun select(uri: Uri) {
        selectedUri = uri
        selectedMeta = null
        info = null
        result = null
        errorMessage = null
        loading = true
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    queryImageMeta(app, uri) to readExifInfo(app, uri)
                }
                if (selectedUri != uri) return@launch
                selectedMeta = loaded.first
                info = loaded.second
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (selectedUri == uri) {
                    errorMessage = "读取图片失败：${error.message ?: error.javaClass.simpleName}"
                }
            } finally {
                if (selectedUri == uri) loading = false
            }
        }
    }

    fun clean() {
        val uri = selectedUri ?: return
        val meta = selectedMeta ?: return
        if (loading || cleaning) return
        cleaning = true
        errorMessage = null
        result = null
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) { cleanAndSave(app, uri, meta) }
                when (outcome) {
                    is CleanOutcome.Success -> result = outcome.cleaned
                    is CleanOutcome.Failure -> errorMessage = outcome.message
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errorMessage = "清除失败：${error.message ?: error.javaClass.simpleName}"
            } finally {
                cleaning = false
            }
        }
    }

    fun reset() {
        selectedUri = null
        selectedMeta = null
        info = null
        loading = false
        cleaning = false
        errorMessage = null
        result = null
    }
}