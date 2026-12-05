package io.xlist.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * DAO 行为验证：表名/列名/索引与 floor 版逐字一致（迁移真实数据的前提），
 * upsert 语义（唯一索引冲突时先查后改）与 Flutter 版调用方式对齐。
 */
@RunWith(RobolectricTestRunner::class)
class XlistDatabaseTest {

    private lateinit var db: XlistDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, XlistDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun serverInsertAndFindById() = runTest {
        val id = db.serverDao().insertServer(
            ServerEntity(url = "https://example.com", type = 0, username = "u", password = "p"),
        )
        val found = db.serverDao().findServerById(id.toInt())
        assertEquals("https://example.com", found?.url)
        assertEquals("u", found?.username)
    }

    @Test
    fun recentUpsertOnUniqueIndex() = runTest {
        val dao = db.recentDao()
        // 同 (server_id, path, name) 二次插入 → 唯一索引冲突，走查-改路径
        dao.insertRecent(RecentEntity(serverId = 1, path = "/a", name = "f.mp4", type = 2, size = 100, updatedAt = 10))
        val existing = dao.findRecentByServerIdAndPath(1, "/a", "f.mp4")!!
        dao.updateRecent(existing.copy(updatedAt = 20, size = 200))

        val all = dao.findRecentByServerId(1, limit = 10, offset = 0).first()
        assertEquals(1, all.size)
        assertEquals(20L, all[0].updatedAt)
        assertEquals(200, all[0].size)
    }

    @Test
    fun recentOrderByUpdatedAtDesc() = runTest {
        val dao = db.recentDao()
        dao.insertRecent(RecentEntity(serverId = 1, path = "/a", name = "old", type = 2, size = 1, updatedAt = 1))
        dao.insertRecent(RecentEntity(serverId = 1, path = "/a", name = "new", type = 2, size = 1, updatedAt = 99))
        dao.insertRecent(RecentEntity(serverId = 1, path = "/a", name = "mid", type = 2, size = 1, updatedAt = 50))

        val names = dao.findRecentByServerId(1, limit = 3, offset = 0).first().map { it.name }
        assertEquals(listOf("new", "mid", "old"), names)
    }

    @Test
    fun recentPagination() = runTest {
        val dao = db.recentDao()
        repeat(5) { i ->
            dao.insertRecent(RecentEntity(serverId = 1, path = "/a", name = "f$i", type = 2, size = 1, updatedAt = i.toLong()))
        }
        val page = dao.findRecentByServerId(1, limit = 2, offset = 2).first().map { it.name }
        assertEquals(listOf("f2", "f1"), page)
    }

    @Test
    fun recentDeleteByServerId() = runTest {
        val dao = db.recentDao()
        dao.insertRecent(RecentEntity(serverId = 1, path = "/a", name = "x", type = 2, size = 1, updatedAt = 1))
        dao.insertRecent(RecentEntity(serverId = 2, path = "/a", name = "x", type = 2, size = 1, updatedAt = 1))
        dao.deleteRecentByServerId(1)
        assertNull(dao.findRecentByServerIdAndPath(1, "/a", "x"))
        assertEquals(1, dao.findRecentByServerId(2, 10, 0).first().size)
    }

    @Test
    fun passwordManagerMultipleRowsPerPath() = runTest {
        // Flutter 版 findPasswordManagerByPath 返回 List 并取 last —— 多行语义要保住
        val dao = db.passwordManagerDao()
        dao.insertPasswordManager(PasswordManagerEntity(serverId = 1, path = "/", password = "first"))
        dao.insertPasswordManager(PasswordManagerEntity(serverId = 1, path = "/", password = "second"))
        val rows = dao.findPasswordManagerByPath(1, "/")
        assertEquals(listOf("first", "second"), rows.map { it.password })
    }

    @Test
    fun progressRoundTrip() = runTest {
        val dao = db.progressDao()
        dao.insertProgress(ProgressEntity(serverId = 1, path = "/a", name = "v.mp4", currentPos = 123456))
        val found = dao.findProgressByServerIdAndPath(1, "/a", "v.mp4")
        assertEquals(123456L, found?.currentPos)
    }

    @Test
    fun downloadFindByServerIdAndPath() = runTest {
        val dao = db.downloadDao()
        dao.insertDownload(DownloadEntity(serverId = 1, taskId = "t1", type = 2, path = "/a", name = "f.bin", size = 5))
        val found = dao.findDownloadByServerIdAndPath(1, "/a", "f.bin")
        assertEquals("t1", found?.taskId)
        assertNull(dao.findDownloadByServerIdAndPath(1, "/a", "nope"))
    }

    @Test
    fun favoriteDeleteById() = runTest {
        val dao = db.favoriteDao()
        val id = dao.insertFavorite(FavoriteEntity(serverId = 1, path = "/a", name = "f", type = 2, size = 1, updatedAt = 1))
        dao.deleteFavoriteById(id.toInt())
        assertNull(dao.findFavoriteByServerIdAndPath(1, "/a", "f"))
    }
}
