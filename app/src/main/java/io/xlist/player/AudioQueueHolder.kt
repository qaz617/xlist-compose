package io.xlist.player

import io.xlist.data.api.ObjectModel
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 播放队列在目录页与播放页之间的传递通道（对应 Flutter 版 navigation arguments 里的 objects）。
 *
 * 队列不能塞进导航路由：650 首音频的 JSON 经 Uri.encode 后约 187KB，实测 Android 17 上
 * Navigation 匹配长度超过约 85KB 的 route 直接失败 ——
 * `IllegalArgumentException: Navigation destination that matches route ... cannot be found`，
 * 点一下音频即闪退。路由只带 path/name，队列走进程内单例。
 */
@Singleton
class AudioQueueHolder @Inject constructor() {

    private var dirPath: String = ""
    private var queue: List<ObjectModel> = emptyList()

    /** 目录页加载完成后写入（只留音频，供播放页做上一首/下一首） */
    fun set(dirPath: String, queue: List<ObjectModel>) {
        this.dirPath = normalize(dirPath)
        this.queue = queue
    }

    /** 播放页按目录取队列；目录不匹配说明是旧队列，返回空 */
    fun queueFor(dirPath: String): List<ObjectModel> =
        if (normalize(dirPath) == this.dirPath) queue else emptyList()

    fun clear() {
        dirPath = ""
        queue = emptyList()
    }

    /** 目录页 fullPath 无尾斜杠、路由参数带尾斜杠，统一掉再比较 */
    private fun normalize(path: String): String = path.trimEnd('/')
}
