package io.xlist.data.repository

import io.xlist.data.api.ObjectModel
import io.xlist.data.storage.UserStorage
import javax.inject.Inject

/**
 * AList /d 直链构造（照搬 Flutter 版 CommonUtils.getDownloadLink）：
 * basePath + path + name 逐段 URL 编码，带 sign。
 * raw_url 缺失时的兜底（图片/文档预览共用）。
 */
class DownloadLinkBuilder @Inject constructor(
    private val repository: AListRepository,
    private val userStorage: UserStorage,
) {

    suspend fun build(path: String, obj: ObjectModel): String {
        val serverUrl = userStorage.currentServerUrl()
        val basePath = runCatching { repository.me().basePath ?: "" }.getOrDefault("")

        // Uri.encode：空格→%20（与 Flutter Uri.encodeComponent 一致；
        // URLEncoder 会把空格变 '+'，AList 直链不认）
        val encoded = buildString {
            "$basePath$path${obj.name ?: ""}".split("/").forEach { seg ->
                if (seg.isNotEmpty()) append("/").append(android.net.Uri.encode(seg))
            }
        }
        val sign = if (!obj.sign.isNullOrEmpty()) "?sign=${obj.sign}" else ""
        return "$serverUrl/d$encoded$sign"
    }
}
