package io.xlist.data.repository

import io.xlist.data.db.FavoriteDao
import io.xlist.data.db.FavoriteEntity
import io.xlist.data.storage.UserStorage
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 文件操作（对应 Flutter 版 ObjectHelper 的 rename/move/copy/remove + addFavorite）。
 * API 层已就绪（AListRepository.fsRename/fsMove/fsCopy/fsRemove），这里补收藏落库。
 */
@Singleton
class FileOperations @Inject constructor(
    private val aListRepository: AListRepository,
    private val favoriteDao: FavoriteDao,
    private val userStorage: UserStorage,
) {

    suspend fun rename(path: String, name: String, newName: String) {
        aListRepository.rename("$path$name", newName)
    }

    suspend fun move(srcDir: String, dstDir: String, name: String) {
        aListRepository.move(srcDir, dstDir, listOf(name))
    }

    suspend fun copy(srcDir: String, dstDir: String, name: String) {
        aListRepository.copy(srcDir, dstDir, listOf(name))
    }

    suspend fun remove(dir: String, name: String) {
        aListRepository.remove(dir, listOf(name))
    }

    /** 收藏（对应 CommonUtils.addFavorite：存在则更新时间，否则插入） */
    suspend fun favorite(path: String, name: String, type: Int, size: Long) {
        val serverId = userStorage.currentServerId()
        val existing = favoriteDao.findFavoriteByServerIdAndPath(serverId, path, name)
        if (existing != null) {
            favoriteDao.updateFavorite(
                existing.copy(
                    type = type,
                    size = size.toInt(),
                    updatedAt = System.currentTimeMillis() / 1000,
                ),
            )
        } else {
            favoriteDao.insertFavorite(
                FavoriteEntity(
                    serverId = serverId,
                    path = path,
                    name = name,
                    type = type,
                    size = size.toInt(),
                    updatedAt = System.currentTimeMillis() / 1000,
                ),
            )
        }
    }
}
