package io.xlist.data.repository

import io.xlist.data.api.ObjectModel
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 播放地址解析（照搬 Flutter 版 StrmHelper）：
 * - 非 .strm → 直接用 raw_url
 * - .strm → GET raw_url 取正文，第一个非注释行当播放地址（相对路径按服务器 URL 补全）
 */
@Singleton
class StrmResolver @Inject constructor(
    private val userStorage: UserStorage,
    private val okHttpClient: OkHttpClient,
) {

    fun isStrm(name: String): Boolean = name.lowercase().endsWith(".strm")

    /**
     * 播放请求头（对应 StrmHelper.getHeaders）：
     * DriverHelper 的 provider 专属头 + 同服务器时附 token。
     */
    fun headersFor(obj: ObjectModel, url: String): Map<String, String> {
        val headers = mutableMapOf(
            "User-Agent" to
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36",
            "Accept-Language" to "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7",
        )
        val provider = obj.provider ?: ""
        val host = runCatching { java.net.URI(url).host ?: "" }.getOrDefault("")
        when {
            provider.startsWith("Aliyundrive") || host.contains("aliyundrive.net") ->
                headers["Referer"] = "https://www.aliyundrive.com/"
            provider.startsWith("Baidu") || host.contains("baidupcs.com") ->
                headers["User-Agent"] = "pan.baidu.com"
        }
        val token = kotlinx.coroutines.runBlocking { userStorage.currentToken() }
        if (token.isNotEmpty() && kotlinx.coroutines.runBlocking { isSameServer(url) }) {
            headers["Authorization"] = token
        }
        return headers
    }

    suspend fun resolvePlayUrl(obj: ObjectModel, name: String): String {
        val rawUrl = obj.rawUrl ?: ""
        if (!isStrm(name)) return rawUrl
        if (rawUrl.isEmpty()) throw IllegalStateException("strm 文件没有可读取地址")

        // 阻塞网络必须下 IO 线程：主线程 execute() 真机抛 NetworkOnMainThreadException
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(rawUrl)
                .apply { headersFor(obj, rawUrl).forEach { (k, v) -> header(k, v) } }
                .build()
            val response = okHttpClient.newCall(request).execute()
            response.use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("strm 读取失败: HTTP ${resp.code}")
                val content = (resp.body?.string() ?: "").replace("\uFEFF", "")
                val line = content
                    .split(Regex("[\\r\\n]+"))
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    ?: throw IllegalStateException("strm 内容为空或格式不正确")
                normalizeUrl(line)
            }
        }
    }

    private suspend fun normalizeUrl(url: String): String {
        if (url.isEmpty()) return url
        val parsed = runCatching { java.net.URI(url) }.getOrNull()
        if (parsed?.isAbsolute == true) return url

        val serverUrl = userStorage.currentServerUrl()
        if (serverUrl.isEmpty()) return url
        return java.net.URI(serverUrl).resolve(url).toString()
    }

    private suspend fun isSameServer(url: String): Boolean = runCatching {
        val serverUrl = userStorage.currentServerUrl()
        if (serverUrl.isEmpty()) return false
        val server = java.net.URI(serverUrl)
        val target = java.net.URI(url)
        server.scheme == target.scheme && server.host == target.host && server.port == target.port
    }.getOrDefault(false)
}
