package io.xlist.data.repository

import io.xlist.data.api.AListApi
import io.xlist.data.api.FsGetRequest
import io.xlist.data.api.FsListRequest
import io.xlist.data.api.FsListModel
import io.xlist.data.api.FsMoveRequest
import io.xlist.data.api.FsRemoveRequest
import io.xlist.data.api.FsRenameRequest
import io.xlist.data.api.FsSearchModel
import io.xlist.data.api.FsSearchRequest
import io.xlist.data.api.ObjectModel
import io.xlist.data.api.UserModel
import io.xlist.data.api.LoginRequest
import io.xlist.data.storage.UserStorage
import javax.inject.Inject
import javax.inject.Singleton

/** AList 业务码非 200 时抛出（对应 Flutter 版 throw Exception(message)）。 */
class AListException(val code: Int, message: String) : Exception(message)

/**
 * 对应 Flutter 版 ObjectRepository + UserRepository，但去掉两处历史包袱：
 * 1. 仓库层不再反向调用页面控制器刷 token（分层倒挂）—— token 刷新由上层
 *    TokenRefreshAuthenticator 统一处理（待建）。
 * 2. code != 200 不再盲目重试 3 次（Flutter 版连 403 密码错也重试）。
 */
@Singleton
class AListRepository @Inject constructor(
    private val api: AListApi,
    private val userStorage: UserStorage,
) {

    private suspend fun <T> unwrap(response: retrofit2.Response<io.xlist.data.api.AListResponse<T>>): T {
        val body = response.body()
            ?: throw AListException(-1, "您的网络不太好, 请刷新页面重试吧")
        val data = body.data
        if (body.code != 200 || data == null) {
            throw AListException(body.code, body.message ?: "请求失败")
        }
        return data
    }

    // ---- auth ----

    suspend fun login(username: String, password: String, otpCode: String? = null): String {
        val data = unwrap(api.login(LoginRequest(username, password, otpCode)))
        userStorage.setToken(data.token)
        return data.token
    }

    suspend fun me(): UserModel = unwrap(api.me())

    // ---- fs ----

    suspend fun get(path: String, password: String = ""): ObjectModel =
        unwrap(api.fsGet(FsGetRequest(path, password)))

    suspend fun list(
        path: String,
        page: Int = 1,
        perPage: Int = 0,
        password: String = "",
        refresh: Boolean = false,
    ): FsListModel = unwrap(api.fsList(FsListRequest(path, page, perPage, password, refresh)))

    suspend fun rename(path: String, name: String) {
        unwrap(api.fsRename(FsRenameRequest(path, name)))
    }

    suspend fun move(srcDir: String, dstDir: String, names: List<String>) {
        unwrap(api.fsMove(FsMoveRequest(srcDir, dstDir, names)))
    }

    suspend fun copy(srcDir: String, dstDir: String, names: List<String>) {
        unwrap(api.fsCopy(FsMoveRequest(srcDir, dstDir, names)))
    }

    suspend fun remove(dir: String, names: List<String>) {
        unwrap(api.fsRemove(FsRemoveRequest(dir, names)))
    }

    suspend fun mkdir(path: String) {
        unwrap(api.fsMkdir(io.xlist.data.api.FsMkdirRequest(path)))
    }

    suspend fun search(
        keywords: String,
        page: Int,
        perPage: Int,
        parent: String,
        password: String,
    ): List<FsSearchModel> =
        unwrap(api.fsSearch(FsSearchRequest(keywords, page, perPage, parent, password))).content ?: emptyList()
}
