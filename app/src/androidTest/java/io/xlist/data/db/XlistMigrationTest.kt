package io.xlist.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Room 迁移验证（真机跑；MigrationTestHelper 不支持 Robolectric）。
 *
 * schema 变更流程：
 * 1. @Database version + 1，实体改完重新编译（schema JSON 自动导出到 app/schemas）
 * 2. 写 Migration_X_Y 注册进 XlistDatabase.MIGRATIONS
 * 3. 在此加 X→Y 用例：createDatabase(NAME, X) 造旧库 → 跑 runMigrationsAndValidate(NAME, Y, true)
 *    断言数据保留 —— 不许再用 fallbackToDestructiveMigration 糊弄。
 */
@RunWith(AndroidJUnit4::class)
class XlistMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        XlistDatabase::class.java,
    )

    @Test
    fun v3SchemaIsStableAndDataSurvivesReopen() {
        helper.createDatabase(XlistDatabase.NAME, 3).use { db ->
            db.execSQL(
                "INSERT INTO server (url, type, username, password) " +
                    "VALUES ('https://a.com', 0, 'u', 'p')",
            )
        }
        // v3 → v3：无迁移可跑，校验导出 schema 与实现一致 + 数据保留
        helper.runMigrationsAndValidate(XlistDatabase.NAME, 3, /* validateDroppedTables = */ true)
            .use { db ->
                db.query("SELECT COUNT(*) FROM server").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals(1, c.getInt(0))
                }
            }
    }
}
