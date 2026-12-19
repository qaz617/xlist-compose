package io.xlist.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow

// ============ Entities（照翻 floor 版，表名/列名/索引逐字一致）============

@Entity(tableName = "server")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    val url: String,
    val type: Int,
    val username: String,
    val password: String,
)

@Entity(
    tableName = "recent",
    indices = [
        androidx.room.Index(value = ["server_id", "path", "name"], unique = true),
        androidx.room.Index(value = ["updated_at"]),
    ],
)
data class RecentEntity(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    @androidx.room.ColumnInfo(name = "server_id") val serverId: Int,
    val path: String,
    val name: String,
    val type: Int,
    val size: Int,
    @androidx.room.ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "favorite",
    indices = [
        androidx.room.Index(value = ["server_id", "path", "name"], unique = true),
        androidx.room.Index(value = ["updated_at"]),
    ],
)
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    @androidx.room.ColumnInfo(name = "server_id") val serverId: Int,
    val path: String,
    val name: String,
    val type: Int,
    val size: Int,
    @androidx.room.ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "password_manager",
    indices = [androidx.room.Index(value = ["server_id", "path"])],
)
data class PasswordManagerEntity(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    @androidx.room.ColumnInfo(name = "server_id") val serverId: Int,
    val path: String,
    val password: String,
)

@Entity(
    tableName = "download",
    indices = [
        androidx.room.Index(value = ["server_id", "path", "name"], unique = true),
        androidx.room.Index(value = ["task_id"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    @androidx.room.ColumnInfo(name = "server_id") val serverId: Int,
    @androidx.room.ColumnInfo(name = "task_id") val taskId: String,
    val type: Int,
    val path: String,
    val name: String,
    val size: Int,
)

@Entity(
    tableName = "progress",
    indices = [androidx.room.Index(value = ["server_id", "path", "name"], unique = true)],
)
data class ProgressEntity(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    @androidx.room.ColumnInfo(name = "server_id") val serverId: Int,
    val path: String,
    val name: String,
    @androidx.room.ColumnInfo(name = "current_pos") val currentPos: Long,
)

// ============ DAOs（方法名与 floor 版一一对应）============

@Dao
interface ServerDao {
    @Query("SELECT * FROM server")
    fun findAllServer(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM server WHERE id = :id")
    suspend fun findServerById(id: Int): ServerEntity?

    @Query("DELETE FROM server WHERE id = :id")
    suspend fun deleteServerById(id: Int)

    @Insert
    suspend fun insertServer(server: ServerEntity): Long

    @Update
    suspend fun updateServer(server: ServerEntity): Int
}

@Dao
interface RecentDao {
    @Query(
        "SELECT * FROM recent WHERE server_id = :serverId " +
            "ORDER BY updated_at DESC LIMIT :limit OFFSET :offset",
    )
    fun findRecentByServerId(serverId: Int, limit: Int, offset: Int): Flow<List<RecentEntity>>

    @Query(
        "SELECT * FROM recent WHERE server_id = :serverId AND path = :path AND name = :name",
    )
    suspend fun findRecentByServerIdAndPath(
        serverId: Int,
        path: String,
        name: String,
    ): RecentEntity?

    @Query("DELETE FROM recent WHERE id = :id")
    suspend fun deleteRecentById(id: Int)

    @Query("DELETE FROM recent WHERE server_id = :serverId")
    suspend fun deleteRecentByServerId(serverId: Int)

    @Insert
    suspend fun insertRecent(recent: RecentEntity): Long

    @Update
    suspend fun updateRecent(recent: RecentEntity): Int
}

@Dao
interface FavoriteDao {
    @Query(
        "SELECT * FROM favorite WHERE server_id = :serverId " +
            "ORDER BY updated_at DESC LIMIT :limit OFFSET :offset",
    )
    fun findFavoriteByServerId(serverId: Int, limit: Int, offset: Int): Flow<List<FavoriteEntity>>

    @Query(
        "SELECT * FROM favorite WHERE server_id = :serverId AND path = :path AND name = :name",
    )
    suspend fun findFavoriteByServerIdAndPath(
        serverId: Int,
        path: String,
        name: String,
    ): FavoriteEntity?

    @Query("DELETE FROM favorite WHERE id = :id")
    suspend fun deleteFavoriteById(id: Int)

    @Query("DELETE FROM favorite WHERE server_id = :serverId")
    suspend fun deleteFavoriteByServerId(serverId: Int)

    @Insert
    suspend fun insertFavorite(favorite: FavoriteEntity): Long

    @Update
    suspend fun updateFavorite(favorite: FavoriteEntity): Int
}

@Dao
interface PasswordManagerDao {
    @Query(
        "SELECT * FROM password_manager WHERE server_id = :serverId AND path = :path",
    )
    suspend fun findPasswordManagerByPath(
        serverId: Int,
        path: String,
    ): List<PasswordManagerEntity>

    @Query("DELETE FROM password_manager WHERE server_id = :serverId")
    suspend fun deletePasswordManagerByServerId(serverId: Int)

    @Insert
    suspend fun insertPasswordManager(entity: PasswordManagerEntity): Long

    @Update
    suspend fun updatePasswordManager(entity: PasswordManagerEntity): Int
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download")
    fun findAllDownload(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM download WHERE id = :id")
    suspend fun findDownloadById(id: Int): DownloadEntity?

    @Query("SELECT * FROM download WHERE server_id = :serverId")
    suspend fun findDownloadByServerId(serverId: Int): DownloadEntity?

    @Query(
        "SELECT * FROM download WHERE server_id = :serverId AND path = :path AND name = :name",
    )
    suspend fun findDownloadByServerIdAndPath(
        serverId: Int,
        path: String,
        name: String,
    ): DownloadEntity?

    @Query("DELETE FROM download WHERE id = :id")
    suspend fun deleteDownloadById(id: Int)

    @Query("DELETE FROM download WHERE server_id = :serverId")
    suspend fun deleteDownloadByServerId(serverId: Int)

    @Insert
    suspend fun insertDownload(download: DownloadEntity): Long

    @Update
    suspend fun updateDownload(download: DownloadEntity): Int
}

@Dao
interface ProgressDao {
    @Query(
        "SELECT * FROM progress WHERE server_id = :serverId AND path = :path AND name = :name",
    )
    suspend fun findProgressByServerIdAndPath(
        serverId: Int,
        path: String,
        name: String,
    ): ProgressEntity?

    @Query("DELETE FROM progress WHERE id = :id")
    suspend fun deleteProgressById(id: Int)

    @Query("DELETE FROM progress WHERE server_id = :serverId")
    suspend fun deleteProgressByServerId(serverId: Int)

    @Insert
    suspend fun insertProgress(progress: ProgressEntity): Long

    @Update
    suspend fun updateProgress(progress: ProgressEntity): Int
}

// ============ Database ============

@Database(
    version = 3,
    entities = [
        ServerEntity::class,
        RecentEntity::class,
        DownloadEntity::class,
        ProgressEntity::class,
        FavoriteEntity::class,
        PasswordManagerEntity::class,
    ],
    exportSchema = true, // schema JSON 导出到 app/schemas，迁移测试（MigrationTestHelper）的依据
)
abstract class XlistDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun recentDao(): RecentDao
    abstract fun downloadDao(): DownloadDao
    abstract fun progressDao(): ProgressDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun passwordManagerDao(): PasswordManagerDao

    companion object {
        const val NAME = "xlist_database.db"

        /**
         * 正式迁移注册表：schema 每升一版必须新增 Migration_X_Y 并在
         * androidTest 的 MigrationTestHelper 用例里验证（禁止 fallbackToDestructiveMigration）。
         * version 3 是立项期冻结的初始 schema（照翻 floor 版），此前无历史版本可迁。
         */
        val MIGRATIONS: Array<Migration> = arrayOf()
    }
}
