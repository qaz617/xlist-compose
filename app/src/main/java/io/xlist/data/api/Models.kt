package io.xlist.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ============ AList 通用响应壳 ============

@Serializable
data class AListResponse<T>(
    val code: Int,
    val message: String? = null,
    val data: T? = null,
)

// ============ /api/me ============

@Serializable
data class UserModel(
    val id: Int? = null,
    val username: String? = null,
    val password: String? = null,
    @SerialName("base_path") val basePath: String? = null,
    val role: Int? = null,
    val permission: Int? = null,
    @SerialName("sso_id") val ssoId: String? = null,
    val disabled: Boolean? = null,
)

// ============ /api/fs/get & /api/fs/list ============

@Serializable
data class ObjectModel(
    val name: String? = null,
    val type: Int? = null,
    val thumb: String? = null,
    @SerialName("is_dir") val isDir: Boolean? = null,
    val modified: String? = null,
    val size: Long? = null,
    val sign: String? = null,
    @SerialName("raw_url") val rawUrl: String? = null,
    val readme: String? = null,
    val provider: String? = null,
    val related: List<ObjectModel>? = null,
)

@Serializable
data class FsListModel(
    val content: List<ObjectModel>? = null,
    val total: Int? = null,
    val readme: String? = null,
    val write: Boolean? = null,
    val provider: String? = null,
)

@Serializable
data class FsDirsModel(
    val name: String? = null,
    val modified: String? = null,
)

@Serializable
data class FsSearchModel(
    val name: String? = null,
    val parent: String? = null,
    @SerialName("is_dir") val isDir: Boolean? = null,
    val type: Int? = null,
    val size: Long? = null,
)

// ============ 请求体 ============

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    @SerialName("otp_code") val otpCode: String? = null,
)

@Serializable
data class LoginData(
    val token: String,
)

@Serializable
data class FsGetRequest(
    val path: String,
    val password: String = "",
)

@Serializable
data class FsListRequest(
    val path: String,
    val page: Int = 1,
    @SerialName("per_page") val perPage: Int = 0,
    val password: String = "",
    val refresh: Boolean = false,
)

@Serializable
data class FsDirsRequest(
    val path: String,
    val password: String = "",
    @SerialName("force_root") val forceRoot: Boolean = false,
)

@Serializable
data class FsRenameRequest(
    val path: String,
    val name: String,
)

@Serializable
data class FsMoveRequest(
    @SerialName("src_dir") val srcDir: String,
    @SerialName("dst_dir") val dstDir: String,
    val names: List<String>,
)

@Serializable
data class FsRemoveRequest(
    val dir: String,
    val names: List<String>,
)

@Serializable
data class FsMkdirRequest(
    val path: String,
)

@Serializable
data class FsSearchRequest(
    val keywords: String,
    val page: Int,
    @SerialName("per_page") val perPage: Int,
    val parent: String,
    val password: String,
)

@Serializable
data class FsSearchData(
    val content: List<FsSearchModel>? = null,
    val total: Int? = null,
)
