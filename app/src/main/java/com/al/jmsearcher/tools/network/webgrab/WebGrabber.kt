package com.al.jmsearcher.tools.network.webgrab

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 单页面抓取：读取 HTML、遵守 robots.txt、按需下载图片。
 *
 * 只抓用户输入的那一个页面，不递归、不抓整站；所有请求串行执行。
 */
internal class WebGrabber(
    private val client: OkHttpClient = defaultClient(),
) {

    private val robotsClient = client.newBuilder()
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private val robotsCache = HashMap<String, RobotsLoad>()

    suspend fun grab(url: String, includeText: Boolean, includeImages: Boolean): GrabPage =
        withContext(Dispatchers.IO) {
            val pageUrl = parsePageUrl(url)
            val robots = loadRobots(pageUrl)
            val pathAndQuery = pageUrl.encodedPath +
                (pageUrl.encodedQuery?.let { "?$it" } ?: "")
            if (!robots.rules.isAllowed(pathAndQuery)) {
                throw GrabException("robots.txt 不允许抓取这个页面")
            }

            val request = Request.Builder()
                .url(pageUrl)
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .header("User-Agent", USER_AGENT)
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw GrabException("页面返回 HTTP ${response.code}")
                }
                val body = response.body ?: throw GrabException("页面内容为空")
                val mediaType = body.contentType()
                val type = mediaType?.type?.lowercase(Locale.ROOT)
                val subtype = mediaType?.subtype?.lowercase(Locale.ROOT)
                val isHtml = mediaType == null ||
                    type == "text" ||
                    (type == "application" && subtype == "xhtml+xml")
                if (!isHtml) {
                    throw GrabException("这个地址返回的不是网页（$mediaType）")
                }
                body.readLimited(GRAB_MAX_PAGE_BYTES, "页面")
            }

            val parsed = WebPageParser.parse(html, pageUrl.toString())
            GrabPage(
                url = pageUrl.toString(),
                title = parsed.title,
                text = if (includeText) parsed.text else "",
                images = if (includeImages) parsed.images else emptyList(),
                robotsChecked = robots.checked,
                crawlDelayMillis = ((robots.rules.crawlDelaySeconds ?: 0.0) * 1000).toLong(),
            )
        }

    suspend fun downloadImage(
        imageUrl: String,
        referer: String,
        fileNameHint: String = "",
    ): DownloadedImage =
        withContext(Dispatchers.IO) {
            val url = imageUrl.toHttpUrlOrNull() ?: throw GrabException("图片地址无效")
            val request = Request.Builder()
                .url(url)
                .header("Accept", "image/webp,image/png,image/jpeg,image/gif,image/*;q=0.8")
                .header("Referer", referer)
                .header("User-Agent", USER_AGENT)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw GrabException("图片返回 HTTP ${response.code}")
                }
                val body = response.body ?: throw GrabException("图片内容为空")
                val declaredType = body.contentType()
                if (declaredType != null &&
                    !declaredType.type.equals("image", ignoreCase = true) &&
                    !declaredType.subtype.equals("octet-stream", ignoreCase = true)
                ) {
                    throw GrabException("不是图片（$declaredType）")
                }

                val bytes = body.readLimited(GRAB_MAX_IMAGE_BYTES, "图片")
                val imageType = sniffImage(bytes)
                    ?: throw GrabException("无法识别的图片格式")

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw GrabException("图片解码失败（可能是 SVG 或系统不支持的格式）")
                }

                DownloadedImage(
                    sourceUrl = imageUrl,
                    bytes = bytes,
                    mimeType = imageType.mimeType,
                    width = bounds.outWidth,
                    height = bounds.outHeight,
                    fileName = imageFileName(url, imageType.mimeType, fileNameHint),
                )
            }
        }

    private fun loadRobots(pageUrl: HttpUrl): RobotsLoad {
        val origin = "${pageUrl.scheme}://${pageUrl.host}:${pageUrl.port}"
        return robotsCache.getOrPut(origin) { fetchRobots(pageUrl) }
    }

    private fun fetchRobots(pageUrl: HttpUrl): RobotsLoad {
        val robotsUrl = pageUrl.newBuilder()
            .encodedPath("/robots.txt")
            .query(null)
            .fragment(null)
            .build()
        val request = Request.Builder()
            .url(robotsUrl)
            .header("User-Agent", USER_AGENT)
            .build()
        return try {
            robotsClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    RobotsLoad(RobotsRules(), checked = false)
                } else {
                    val body = response.body
                    if (body == null) {
                        RobotsLoad(RobotsRules(), checked = false)
                    } else {
                        val bytes = body.readLimited(512 * 1024, "robots.txt")
                        RobotsLoad(
                            rules = RobotsTxtParser.parse(bytes.toString(Charsets.UTF_8)),
                            checked = true,
                        )
                    }
                }
            }
        } catch (error: Exception) {
            // robots.txt 读不到时按允许处理，页面请求本身仍会正常执行。
            RobotsLoad(RobotsRules(), checked = false)
        }
    }

    private fun ResponseBody.readLimited(maxBytes: Long, label: String): ByteArray {
        val declared = contentLength()
        if (declared > maxBytes) {
            throw GrabException("$label 超过 ${formatSize(maxBytes)}")
        }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw GrabException("$label 超过 ${formatSize(maxBytes)}")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private data class RobotsLoad(
        val rules: RobotsRules,
        val checked: Boolean,
    )

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36 ToolBox/1.0"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}