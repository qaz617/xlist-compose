package io.xlist.data.api

import kotlinx.serialization.json.Json

/**
 * 网络层公共配置。
 *
 * - [json]：AList 响应字段全部可空（与 Flutter 版 @JsonSerializable 一致），
 *   ignoreUnknownKeys 兼容服务端新增字段；encodeDefaults 保证请求体带全默认值
 *   字段（Flutter 版 json_serializable 是全字段输出，实测 kotlinx 默认会省略
 *   page/per_page/password/refresh，AList 服务端依赖这些字段）。
 * - [defaultHeaders]：对应 Flutter 版 DriverHelper.defaultHeaders（浏览器 UA + 中文 Accept-Language）。
 */
object NetworkDefaults {
    val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
    }

    val defaultHeaders: Map<String, String> = mapOf(
        "User-Agent" to
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36",
        "Accept-Language" to "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7",
    )
}
