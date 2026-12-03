package com.al.jmsearcher.tools.network.capture

/**
 * 参考浏览器开发者工具的网络面板，按资源类型筛选连接。
 *
 * 抓包层没有浏览器的 initiator 信息，只能根据请求路径、响应 Content-Type
 * 和 Upgrade 头做近似分类；拿不到明文的连接（TLS/QUIC/DNS 等）归入「其他」。
 */
enum class CaptureResource(val label: String) {
    ALL("全部"),
    FETCH("Fetch/XHR"),
    DOCUMENT("文档"),
    CSS("CSS"),
    JS("JS"),
    FONT("字体"),
    IMAGE("Img"),
    MEDIA("媒体"),
    MANIFEST("清单"),
    WEBSOCKET("套接字"),
    WASM("Wasm"),
    OTHER("其他"),
    ;

    fun matches(flow: CaptureFlow): Boolean = this == ALL || flow.resource == this

    companion object {
        /**
         * 优先看响应 Content-Type，缺失或不明确时退回请求路径的扩展名；
         * WebSocket 握手（Upgrade 头或 101 响应）优先于其他类型。
         */
        fun classify(contentType: String, target: String, webSocket: Boolean): CaptureResource {
            if (webSocket) return WEBSOCKET
            val type = contentType.substringBefore(';').trim().lowercase()
            val path = target.substringBefore('?').substringBefore('#').lowercase()
            val extension = path.substringAfterLast('/').substringAfterLast('.', "")
            return when {
                type == "application/manifest+json" || extension == "webmanifest" -> MANIFEST
                type.startsWith("image/") -> IMAGE
                type.startsWith("font/") ||
                    type.startsWith("application/font") ||
                    type == "application/vnd.ms-fontobject" -> FONT
                type.startsWith("audio/") || type.startsWith("video/") -> MEDIA
                type == "text/css" -> CSS
                type.contains("javascript") || type.contains("ecmascript") -> JS
                type == "application/wasm" -> WASM
                type.startsWith("text/html") || type.startsWith("application/xhtml") -> DOCUMENT
                type == "application/json" ||
                    type.endsWith("+json") ||
                    type.endsWith("xml") -> FETCH

                extension in IMAGE_EXTENSIONS -> IMAGE
                extension in FONT_EXTENSIONS -> FONT
                extension in MEDIA_EXTENSIONS -> MEDIA
                extension == "css" -> CSS
                extension in JS_EXTENSIONS -> JS
                extension == "wasm" -> WASM
                extension in DOCUMENT_EXTENSIONS -> DOCUMENT
                extension in FETCH_EXTENSIONS -> FETCH
                else -> OTHER
            }
        }

        private val IMAGE_EXTENSIONS =
            setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif")

        private val FONT_EXTENSIONS = setOf("woff", "woff2", "ttf", "otf", "eot")

        private val MEDIA_EXTENSIONS =
            setOf("mp4", "webm", "mp3", "m4a", "aac", "ogg", "wav", "m3u8", "ts")

        private val JS_EXTENSIONS = setOf("js", "mjs", "cjs")

        private val DOCUMENT_EXTENSIONS = setOf("html", "htm", "xhtml")

        private val FETCH_EXTENSIONS = setOf("json", "xml", "txt", "csv")
    }
}