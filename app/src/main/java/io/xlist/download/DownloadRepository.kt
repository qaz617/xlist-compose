package io.xlist.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import io.xlist.data.db.DownloadDao
import io.xlist.data.db.DownloadEntity
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** 下载条目（UI 状态） */
data class DownloadItem(
    val id: Int,
    val taskId: String,
    val name: String,
    val path: String,
    val size: Long,
    val progress: Int,
    val status: DownloadStatus,
    val filePath: String,
)

enum class DownloadStatus { PENDING, RUNNING, PAUSED, COMPLETE, FAILED }

/**
 * 下载仓库（对应 Flutter 版 DownloadHelper + DownloadService）。
 *
 * 链路：fs/get 拿 raw_url → WorkManager 入队 → DownloadWorker 下载 →
 * 状态经 WorkInfo Flow 观察（对应 flutter_downloader 的 isolate 回调）。
 */
@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManager: WorkManager,
    private val downloadDao: DownloadDao,
    private val repository: AListRepository,
    private val strmResolver: StrmResolver,
    private val userStorage: UserStorage,
) {

    /** 下载目录（对应 Flutter 版 getDownloadPath：external/Downloads+path） */
    private fun downloadDir(path: String): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "Downloads$path")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * 添加下载（对应 DownloadHelper.file）：
     * 查重 → fs/get 拿地址 → 入队 → 落库。
     * 返回 null 表示已在下载列表（对应 toast_download_exist）。
     */
    suspend fun enqueue(path: String, name: String, type: Int, size: Long): String? {
        val serverId = userStorage.currentServerId()

        // 查重
        val existing = downloadDao.findDownloadByServerIdAndPath(serverId, path, name)
        if (existing != null) return null

        // 拿下载地址
        val objectModel = repository.get("$path$name")
        val rawUrl = objectModel.rawUrl ?: ""
        if (rawUrl.isEmpty()) throw IllegalStateException("获取下载地址失败")

        val headers = strmResolver.headersFor(objectModel, rawUrl)
        val dir = downloadDir(path)
        val filePath = File(dir, name).absolutePath

        // 入队（对应 FlutterDownloader.enqueue）
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_URL to rawUrl,
                    DownloadWorker.KEY_FILE_PATH to filePath,
                    DownloadWorker.KEY_HEADERS to headers.entries.map { "${it.key}: ${it.value}" }.toTypedArray(),
                ),
            )
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            )
            .build()

        workManager.enqueueUniqueWork(
            "download-$serverId-$path-$name",
            ExistingWorkPolicy.KEEP,
            request,
        )
        val taskId = request.id.toString()

        // 落库（对应 insertDownload）
        downloadDao.insertDownload(
            DownloadEntity(
                serverId = serverId,
                taskId = taskId,
                type = type,
                path = path,
                name = name,
                size = size.toInt(),
            ),
        )
        return taskId
    }

    /** 下载列表（DB 条目 + WorkManager 实时状态合成，对应下载管理页） */
    fun observeDownloads(): Flow<List<DownloadItem>> =
        downloadDao.findAllDownload().map { entities ->
            entities.map { entity ->
                val info = workManager.getWorkInfoById(java.util.UUID.fromString(entity.taskId)).get()
                val status = when (info?.state) {
                    WorkInfo.State.RUNNING -> DownloadStatus.RUNNING
                    WorkInfo.State.SUCCEEDED -> DownloadStatus.COMPLETE
                    WorkInfo.State.FAILED -> DownloadStatus.FAILED
                    WorkInfo.State.CANCELLED -> DownloadStatus.FAILED
                    else -> DownloadStatus.PENDING
                }
                val progress = info?.progress?.getInt(DownloadWorker.KEY_PROGRESS, 0) ?: 0
                DownloadItem(
                    id = entity.id ?: 0,
                    taskId = entity.taskId,
                    name = entity.name,
                    path = entity.path,
                    size = entity.size.toLong(),
                    progress = progress,
                    status = status,
                    filePath = File(downloadDir(entity.path), entity.name).absolutePath,
                )
            }
        }

    /** 删除下载（取消任务 + 删记录） */
    suspend fun deleteByTaskId(taskId: String) {
        workManager.cancelWorkById(java.util.UUID.fromString(taskId))
        // DownloadDao 没有 byTaskId 查询 —— 遍历删（条目量小可接受）
        val entities = downloadDao.findAllDownload().first()
        entities.filter { it.taskId == taskId }.forEach { entity ->
            entity.id?.let { downloadDao.deleteDownloadById(it) }
        }
    }
}
