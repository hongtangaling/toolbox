package com.al.jmsearcher.tools.network.jm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.cancellation.CancellationException

/**
 * 禁漫移动端 `/album` 接口的查询客户端。
 *
 * 协议与 jmcomic 保持一致：
 * - 请求头 `token = md5("$ts$APP_TOKEN_SECRET")`，`tokenparam = "$ts,$APP_VERSION"`；
 * - 响应的 `data` 字段是 Base64(AES-ECB(JSON))，密钥为 `md5("$ts$APP_DATA_SECRET")`。
 *
 * 接口域名可能随官方 APP 版本变化，这里按列表依次尝试。
 */
class JmQueryApi(
    private val client: OkHttpClient = defaultClient(),
    private val apiDomains: List<String> = DEFAULT_API_DOMAINS,
    private val imageDomains: List<String> = DEFAULT_IMAGE_DOMAINS,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) {

    /** 每个域名只需初始化一次 cookie 会话。 */
    private val warmedDomains = mutableSetOf<String>()

    /** 同一章节只需拉取一次 scramble_id。 */
    private val scrambleIds = ConcurrentHashMap<String, Long>()

    /** 动态拉取到的 API 域名，失败时回退到 [apiDomains]。 */
    @Volatile
    private var resolvedDomains: List<String>? = null

    /** 域名服务器可能不可达，用更短的超时，避免首个查询被拖住。 */
    private val domainClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetch(rawInput: String): JmAlbum = withContext(Dispatchers.IO) {
        val jmId = parseJmId(rawInput)
            ?: throw JmQueryException("请输入 JM 号（例如 638635）或包含编号的链接")

        var lastError: Exception? = null
        for (domain in resolveDomains()) {
            try {
                return@withContext fetchFrom(domain, jmId)
            } catch (error: JmAlbumMissingException) {
                throw error
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastError = error
            }
        }

        // 全部域名失败时给出通用提示，避免把底层的域名错误直接抛给用户。
        if (lastError is JmQueryException && lastError.message?.contains("HTTP") == true) {
            throw lastError
        }
        throw JmQueryException("接口暂不可用（域名可能已失效或网络受限），请稍后重试")
    }

    /**
     * 查询一个章节的图片列表。
     *
     * 章节图片仅在本地预览、保存备份，不会上传到任何地方。
     */
    suspend fun fetchChapter(rawInput: String): JmChapterDetail = withContext(Dispatchers.IO) {
        val photoId = parseJmId(rawInput)
            ?: throw JmQueryException("请输入章节号（例如 JM638635）或包含编号的链接")

        var lastError: Exception? = null
        for (domain in resolveDomains()) {
            try {
                return@withContext fetchChapterFrom(domain, photoId)
            } catch (error: JmChapterMissingException) {
                throw error
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastError = error
            }
        }

        if (lastError is JmQueryException && lastError.message?.contains("HTTP") == true) {
            throw lastError
        }
        throw JmQueryException("接口暂不可用（域名可能已失效或网络受限），请稍后重试")
    }

    /**
     * 下载章节图片的原始字节。
     *
     * 部分章节的图片被横向切片乱序，调用方需要按 [JmChapterPage.segments] 还原。
     * 图片 CDN 有多个域名，这里依次尝试。
     */
    suspend fun fetchImage(photoId: String, fileName: String): ByteArray =
        withContext(Dispatchers.IO) {
            val refererDomain = resolveDomains().firstOrNull()
                ?: apiDomains.firstOrNull()
                ?: DEFAULT_API_DOMAINS.first()
            var lastError: Exception? = null

            for (domain in imageDomains) {
                val url = "https://${domainHost(domain)}/media/photos/$photoId/$fileName".toHttpUrl()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
                    .header("X-Requested-With", "com.JMComic3.app")
                    .header("Referer", "https://$refererDomain/")
                    .build()

                try {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = JmQueryException("图片加载失败（HTTP ${response.code}）")
                            return@use
                        }
                        val bytes = response.body?.bytes()
                        if (bytes == null || bytes.isEmpty()) {
                            lastError = JmQueryException("图片返回为空")
                            return@use
                        }
                        return@withContext bytes
                    }
                } catch (error: IOException) {
                    lastError = JmQueryException("图片加载失败，请检查网络后重试")
                }
            }

            throw lastError ?: JmQueryException("图片加载失败，请稍后重试")
        }

    private fun fetchFrom(domain: String, jmId: String): JmAlbum {
        val ts = nowSeconds()
        ensureCookies(domain, ts)

        val encoded = requestEncodedData(domain, "/album", jmId, ts)
            ?: throw JmAlbumMissingException(jmId)

        return parseJmAlbum(
            decryptedJson = jmDecrypt(encoded, ts),
            coverBaseUrl = "https://${imageDomains.firstOrNull() ?: DEFAULT_IMAGE_DOMAINS.first()}",
            fallbackId = jmId,
        )
    }

    private fun fetchChapterFrom(domain: String, photoId: String): JmChapterDetail {
        val ts = nowSeconds()
        ensureCookies(domain, ts)

        val encoded = requestEncodedData(domain, "/chapter", photoId, ts)
            ?: throw JmChapterMissingException(photoId)

        val encrypted = jmDecrypt(encoded, ts)
        val scrambleId = fetchScrambleId(domain, photoId)
        return parseJmChapter(encrypted, photoId, scrambleId)
    }

    /**
     * 请求接口并取回解密前的 `data` 字段。
     *
     * 编号不存在时接口返回 `"data": []`，这里返回 null，与网络故障区分开，
     * 让调用方可以立即停止重试其他域名。
     */
    private fun requestEncodedData(domain: String, path: String, id: String, ts: Long): String? {
        val request = buildRequest(apiUrl(domain, path, id), ts).build()

        val body = try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw JmQueryException(
                        when (response.code) {
                            403 -> "接口拒绝访问（HTTP 403），可能被风控或域名已失效"
                            404 -> "接口不存在（HTTP 404），域名可能已失效"
                            else -> "接口返回 HTTP ${response.code}"
                        },
                    )
                }
                text
            }
        } catch (error: IOException) {
            throw JmQueryException("网络请求失败，请检查网络后重试")
        }

        val json = try {
            JSONObject(extractJsonObject(body))
        } catch (error: JSONException) {
            throw JmQueryException("接口返回的数据格式异常")
        }

        val code = json.optInt("code", -1)
        if (code != 200) {
            val message = json.optString("msg").trim()
            throw JmQueryException(
                if (message.isNotEmpty()) "接口返回错误：$message" else "接口返回错误码 $code",
            )
        }

        return (json.opt("data") as? String)?.takeIf { it.isNotBlank() }
    }

    /**
     * 获取章节的 scramble_id。
     *
     * 该接口返回 HTML（而非加密 JSON），并且使用另一套 token 密钥。
     * 请求失败时回退到 jmcomic 的默认值 [JmScramble.LEGACY_SCRAMBLE_ID]，
     * 不会阻断图片加载。
     */
    private fun fetchScrambleId(domain: String, photoId: String): Long {
        scrambleIds[photoId]?.let { return it }

        val result = try {
            val ts = nowSeconds()
            val url = "https://${domainHost(domain)}/chapter_view_template".toHttpUrl()
                .newBuilder()
                .addQueryParameter("id", photoId)
                .addQueryParameter("mode", "vertical")
                .addQueryParameter("page", "0")
                .addQueryParameter("app_img_shunt", "1")
                .addQueryParameter("express", "off")
                .addQueryParameter("v", ts.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Referer", "https://${domainHost(domain)}/")
                .header("token", md5Hex("$ts$APP_TOKEN_SECRET_2"))
                .header("tokenparam", "$ts,$APP_VERSION")
                .build()
            val text = client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string().orEmpty() else ""
            }
            SCRAMBLE_ID_PATTERN.find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        } ?: JmScramble.LEGACY_SCRAMBLE_ID

        scrambleIds[photoId] = result
        return result
    }

    private fun domainHost(domain: String): String =
        domain.removePrefix("https://").removePrefix("http://").trimEnd('/')

    /**
     * 官方 API 域名会不定期更换。优先从官方域名服务器拉取，失败时使用内置列表。
     */
    private fun resolveDomains(): List<String> {
        resolvedDomains?.let { return it }
        synchronized(this) {
            resolvedDomains?.let { return it }
            val fetched = fetchDomainsFromServer()
            val result = fetched.ifEmpty { apiDomains }
            resolvedDomains = result
            return result
        }
    }

    private fun fetchDomainsFromServer(): List<String> {
        for (server in DOMAIN_SERVER_URLS) {
            try {
                val request = Request.Builder()
                    .url(server.toHttpUrl())
                    .header("User-Agent", USER_AGENT)
                    .build()
                domainClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val text = response.body?.string().orEmpty()

                    // 响应前面可能带有非 ASCII 字符，去掉后整体是 Base64(AES(JSON))。
                    var start = 0
                    while (start < text.length && text[start].code > 0x7F) start++
                    val encoded = text.substring(start).filterNot { it.isWhitespace() }
                    if (encoded.isEmpty()) return@use

                    val json = JSONObject(jmDecryptDomainServer(encoded))
                    val servers = json.optJSONArray("Server") ?: return@use
                    val list = buildList {
                        for (index in 0 until servers.length()) {
                            servers.optString(index).trim()
                                .takeIf { it.isNotEmpty() }
                                ?.let(::add)
                        }
                    }
                    if (list.isNotEmpty()) return list
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 域名服务器不可用时忽略，继续尝试下一个或回退内置域名。
            }
        }
        return emptyList()
    }

    /**
     * 移动端接口要求携带 cookie，否则会返回占位内容（同一本子【禁漫娘】）。
     *
     * 先访问 `/setting` 让服务端下发会话 cookie，OkHttp 的 CookieJar 会自动保存，
     * 并在后续请求中按域名带上。
     */
    private fun ensureCookies(domain: String, ts: Long) {
        synchronized(warmedDomains) {
            if (domain in warmedDomains) return

            val request = buildRequest(apiUrl(domain, "/setting"), ts).build()
            try {
                client.newCall(request).execute().use { response ->
                    response.body?.string()
                    if (!response.isSuccessful) {
                        throw JmQueryException("接口初始化失败（HTTP ${response.code}）")
                    }
                }
            } catch (error: IOException) {
                throw JmQueryException("网络请求失败，请检查网络后重试")
            }
            warmedDomains.add(domain)
        }
    }

    private fun apiUrl(domain: String, path: String, jmId: String? = null): HttpUrl {
        val builder = "https://${domain.removePrefix("https://").removePrefix("http://")}$path"
            .toHttpUrl()
            .newBuilder()
        if (jmId != null) builder.addQueryParameter("id", jmId)
        return builder.build()
    }

    private fun buildRequest(url: HttpUrl, ts: Long): Request.Builder = Request.Builder()
        .url(url)
        .header("User-Agent", USER_AGENT)
        .header("Accept", "application/json")
        .header("token", jmToken(ts))
        .header("tokenparam", jmTokenParam(ts))

    companion object {
        /** 官方 APP 2.0.6；接口校验 tokenparam 时使用。 */
        private const val APP_VERSION = "2.0.6"
        private const val APP_TOKEN_SECRET = "18comicAPP"

        /** `/chapter_view_template` 使用独立的 token 密钥。 */
        private const val APP_TOKEN_SECRET_2 = "18comicAPPContent"
        private const val APP_DATA_SECRET = "185Hcomic3PAPP7R"
        private const val DOMAIN_SERVER_SECRET = "diosfjckwpqpdfjkvnqQjsik"

        /** 从章节模板 HTML 中提取 `var scramble_id = 220980;`。 */
        private val SCRAMBLE_ID_PATTERN = Regex("""var\s+scramble_id\s*=\s*(\d+)\s*;""")

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 9; V1938CT Build/PQ3A.190705.11211812; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/91.0.4472.114 Safari/537.36"

        /** 官方域名服务器，返回最新的 API 域名列表。 */
        val DOMAIN_SERVER_URLS = listOf(
            "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt",
            "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
        )

        /** 内置备用 API 域名（2026-12 抓取），动态拉取失败时使用。 */
        val DEFAULT_API_DOMAINS = listOf(
            "www.cdnutc.club",
            "www.cdnutc.cc",
            "www.cdngwc.net",
            "www.cdngwc.club",
        )

        /** 图片 CDN 域名，用于拼接封面地址。 */
        val DEFAULT_IMAGE_DOMAINS = listOf(
            "cdn-msp.jmapiproxy1.cc",
            "cdn-msp.jmapiproxy2.cc",
            "cdn-msp2.jmapiproxy2.cc",
            "cdn-msp3.jmapiproxy2.cc",
            "cdn-msp.jmapinodeudzn.net",
            "cdn-msp3.jmapinodeudzn.net",
        )

        internal fun jmToken(ts: Long): String = md5Hex("$ts$APP_TOKEN_SECRET")

        internal fun jmTokenParam(ts: Long): String = "$ts,$APP_VERSION"

        internal fun md5Hex(text: String): String =
            MessageDigest.getInstance("MD5")
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }

        /**
         * 解密接口返回的 `data` 字段：Base64 → AES-ECB/NoPadding → 去 PKCS#7 填充。
         */
        internal fun jmDecrypt(encoded: String, ts: Long): String =
            decryptBase64Aes(encoded, "$ts$APP_DATA_SECRET")

        /** 解密官方域名服务器的响应；该响应没有时间戳，密钥只由固定 secret 派生。 */
        internal fun jmDecryptDomainServer(encoded: String): String =
            decryptBase64Aes(encoded, DOMAIN_SERVER_SECRET)

        private fun decryptBase64Aes(encoded: String, seed: String): String {
            val encrypted = encoded.decodeBase64()
                ?: throw JmQueryException("接口返回的密文无法解码")

            val key = md5Hex(seed).toByteArray(Charsets.UTF_8)
            val plain = try {
                val cipher = Cipher.getInstance("AES/ECB/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                cipher.doFinal(encrypted.toByteArray())
            } catch (error: Exception) {
                throw JmQueryException("接口返回的数据解密失败")
            }

            val padding = plain.lastOrNull()?.toInt()?.and(0xFF) ?: 0
            val length = if (padding in 1..16 && padding <= plain.size) {
                plain.size - padding
            } else {
                plain.size
            }
            return String(plain, 0, length, Charsets.UTF_8)
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(MemoryCookieJar())
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

/** 进程内共享的查询客户端，复用域名解析结果与 cookie 会话。 */
internal val defaultJmApi: JmQueryApi by lazy { JmQueryApi() }

/** 容忍响应前后的脏字符，截取第一个 `{` 到最后一个 `}`。 */
private fun extractJsonObject(raw: String): String {
    val start = raw.indexOf('{')
    val end = raw.lastIndexOf('}')
    if (start < 0 || end <= start) throw JmQueryException("接口返回的数据格式异常")
    return raw.substring(start, end + 1)
}

/** 内存 cookie 存储：禁漫 API 的会话 cookie 只需在本次查询期间有效。 */
private class MemoryCookieJar : CookieJar {

    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        this.cookies.removeAll { it.expiresAt < now }
        cookies.forEach { cookie ->
            this.cookies.removeAll {
                it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path
            }
            this.cookies.add(cookie)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }
}