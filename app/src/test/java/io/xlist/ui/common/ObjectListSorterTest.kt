package io.xlist.ui.common

import io.xlist.data.api.ObjectModel
import org.junit.Assert.assertEquals
import org.junit.Test

/** 排序行为与 Flutter 版 sortObjectList 对齐：文件夹在前 + 各自按 sortType。 */
class ObjectListSorterTest {

    private fun obj(name: String, type: Int = 2, size: Long = 0, modified: String = "") = ObjectModel(
        name = name, type = type, size = size, modified = modified,
    )

    @Test
    fun foldersAlwaysBeforeFiles() {
        val list = listOf(
            obj("a.txt", type = 2, modified = "2026-02-01"),
            obj("zdir", type = 1, modified = "2026-01-01"),
            obj("b.txt", type = 2, modified = "2026-03-01"),
        )
        val sorted = ObjectListSorter.sort(list, ObjectListSorter.NAME_ASC)
        assertEquals(listOf("zdir", "a.txt", "b.txt"), sorted.map { it.name })
    }

    @Test
    fun timeDescSortsEachGroup() {
        val list = listOf(
            obj("old", type = 1, modified = "2026-01-01"),
            obj("new", type = 1, modified = "2026-03-01"),
            obj("mid", type = 1, modified = "2026-02-01"),
            obj("f1", type = 2, modified = "2026-01-01"),
            obj("f2", type = 2, modified = "2026-05-01"),
        )
        val sorted = ObjectListSorter.sort(list, ObjectListSorter.TIME_DESC)
        assertEquals(listOf("new", "mid", "old", "f2", "f1"), sorted.map { it.name })
    }

    @Test
    fun nameAscSorts() {
        val list = listOf(obj("c"), obj("a"), obj("b"))
        val sorted = ObjectListSorter.sort(list, ObjectListSorter.NAME_ASC)
        assertEquals(listOf("a", "b", "c"), sorted.map { it.name })
    }

    @Test
    fun sizeDescSortsFiles() {
        val list = listOf(obj("small", size = 1), obj("big", size = 999), obj("mid", size = 100))
        val sorted = ObjectListSorter.sort(list, ObjectListSorter.SIZE_DESC)
        assertEquals(listOf("big", "mid", "small"), sorted.map { it.name })
    }

    @Test
    fun nullFieldsDoNotCrash() {
        val list = listOf(ObjectModel(name = null, type = null, size = null, modified = null))
        val sorted = ObjectListSorter.sort(list, ObjectListSorter.TIME_DESC)
        assertEquals(1, sorted.size)
    }
}
