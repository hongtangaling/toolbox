package com.al.jmsearcher.tools.network.webgrab

/** 页面里的一张候选图片。 */
internal data class GrabImage(
    val url: String,
    val alt: String,
    val width: Int?,
    val height: Int?,
)

/** 一次抓取的结果：正文与候选图片。 */
internal data class GrabPage(
    val url: String,
    val title: String,
    val text: String,
    val images: List<GrabImage>,
    val robotsChecked: Boolean,
    val crawlDelayMillis: Long,
)

/** 下载完成、等待保存到相册的图片。 */
internal data class DownloadedImage(
    val sourceUrl: String,
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val fileName: String,
)

/** 抓取页面的界面状态。 */
internal sealed interface GrabState {
    data object Idle : GrabState
    data object Loading : GrabState
    data class Ready(val page: GrabPage) : GrabState
    data class Error(val message: String) : GrabState
}

/** 批量保存图片的进度状态。 */
internal sealed interface SaveState {
    data object Idle : SaveState
    data class Saving(val done: Int, val total: Int) : SaveState
    data class Done(
        val saved: Int,
        val failed: Int,
        val directory: String,
        val firstError: String?,
    ) : SaveState

    data class Error(val message: String) : SaveState
}

/** 保存正文的状态。 */
internal sealed interface TextSaveState {
    data object Idle : TextSaveState
    data object Saving : TextSaveState
    data class Done(val path: String) : TextSaveState
    data class Error(val message: String) : TextSaveState
}

internal class GrabException(message: String) : Exception(message)

/** 单次最多下载的图片数量。 */
internal const val GRAB_MAX_IMAGES = 40

/** HTML 里最多扫描的候选图片数量，避免超大页面解析过久。 */
internal const val GRAB_MAX_HTML_IMAGES = 120

/** 单张图片的最大字节数。 */
internal const val GRAB_MAX_IMAGE_BYTES = 8L * 1024 * 1024

/** 页面 HTML 的最大字节数。 */
internal const val GRAB_MAX_PAGE_BYTES = 5L * 1024 * 1024

/** 正文最多保留的字符数。 */
internal const val GRAB_MAX_TEXT_CHARS = 200_000

/** 相邻两次图片请求的最小间隔，避免给目标站点造成压力。 */
internal const val GRAB_MIN_REQUEST_GAP_MILLIS = 300L

/** 保存到公共目录时使用的根目录名。 */
internal const val GRAB_ROOT_DIRECTORY = "ToolBox 抓取"