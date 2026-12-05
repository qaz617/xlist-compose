package io.xlist.ui.common

import io.xlist.data.api.ObjectModel

/**
 * 目录排序（照搬 Flutter 版 CommonUtils.sortObjectList）：
 * 文件夹永远排在文件前面，各自按 sortType 排序。
 */
object ObjectListSorter {

    // SortType（与 Flutter 版 constants/common.dart 一致）
    const val TIME_DESC = 0
    const val TIME_ASC = 1
    const val NAME_DESC = 2
    const val NAME_ASC = 3
    const val SIZE_DESC = 4
    const val SIZE_ASC = 5

    // FileType.folder
    private const val TYPE_FOLDER = 1

    fun sort(list: List<ObjectModel>, sortType: Int): List<ObjectModel> {
        val folders = list.filter { it.type == TYPE_FOLDER }
        val files = list.filter { it.type != TYPE_FOLDER }

        val comparator: Comparator<ObjectModel> = when (sortType) {
            TIME_DESC -> compareByDescending { it.modified ?: "" }
            TIME_ASC -> compareBy { it.modified ?: "" }
            NAME_DESC -> compareByDescending { it.name ?: "" }
            NAME_ASC -> compareBy { it.name ?: "" }
            SIZE_DESC -> compareByDescending { it.size ?: 0 }
            SIZE_ASC -> compareBy { it.size ?: 0 }
            else -> compareByDescending { it.modified ?: "" }
        }

        return folders.sortedWith(comparator) + files.sortedWith(comparator)
    }
}
