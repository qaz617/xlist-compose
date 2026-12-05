package io.xlist.data.api

import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.PUT
import retrofit2.http.POST

/**
 * AList 服务端 API（对应 Flutter 版 ObjectRepository / UserRepository 的全部端点）。
 *
 * baseUrl 由 OkHttp 拦截器按当前服务器动态改写（见 AuthInterceptor），
 * 这里所有路径都写相对路径。
 */
interface AListApi {

    // ---- auth ----

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): Response<AListResponse<LoginData>>

    @POST("api/me")
    suspend fun me(): Response<AListResponse<UserModel>>

    // ---- fs ----

    @POST("api/fs/get")
    suspend fun fsGet(@Body body: FsGetRequest): Response<AListResponse<ObjectModel>>

    @POST("api/fs/list")
    suspend fun fsList(@Body body: FsListRequest): Response<AListResponse<FsListModel>>

    @POST("api/fs/dirs")
    suspend fun fsDirs(@Body body: FsDirsRequest): Response<AListResponse<List<FsDirsModel>>>

    @POST("api/fs/rename")
    suspend fun fsRename(@Body body: FsRenameRequest): Response<AListResponse<Unit>>

    @POST("api/fs/move")
    suspend fun fsMove(@Body body: FsMoveRequest): Response<AListResponse<Unit>>

    @POST("api/fs/copy")
    suspend fun fsCopy(@Body body: FsMoveRequest): Response<AListResponse<Unit>>

    @POST("api/fs/remove")
    suspend fun fsRemove(@Body body: FsRemoveRequest): Response<AListResponse<Unit>>

    @POST("api/fs/mkdir")
    suspend fun fsMkdir(@Body body: FsMkdirRequest): Response<AListResponse<Unit>>

    /**
     * 上传（对应 Flutter 版 put()）：PUT + File-Path/Password 头 + 原始 body。
     */
    @PUT("api/fs/put")
    @Headers("Content-Type: application/octet-stream")
    suspend fun fsPut(
        @Header("File-Path") filePath: String,
        @Header("Password") password: String,
        @Body data: RequestBody,
    ): Response<AListResponse<Unit>>

    @POST("api/fs/search")
    suspend fun fsSearch(@Body body: FsSearchRequest): Response<AListResponse<FsSearchData>>
}
