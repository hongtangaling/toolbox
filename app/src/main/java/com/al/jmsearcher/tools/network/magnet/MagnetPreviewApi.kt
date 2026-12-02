package com.al.jmsearcher.tools.network.magnet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * whatslink.info 磁力链解析接口。
 *
 * 接口：GET https://whatslink.info/api/v1/link?url=<磁力链>
 * 未缓存的磁力链需要服务端现抓取元数据，耗时可能较长，因此超时设置得比较宽松。
 */
class MagnetPreviewApi(
    private val client: OkHttpClient = defaultClient(),
) {

    suspend fun fetch(link: String): MagnetPreview = withContext(Dispatchers.IO) {
        val url = ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("url", link.trim())
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "ToolBox/1.0 (Android)")
            .build()

        val body = try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw MagnetPreviewException("服务返回 HTTP ${response.code}")
                }
                text
            }
        } catch (error: IOException) {
            throw MagnetPreviewException("网络请求失败，请检查网络后重试")
        }

        parseMagnetPreview(body)
    }

    companion object {
        private const val ENDPOINT = "https://whatslink.info/api/v1/link"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()
    }
}