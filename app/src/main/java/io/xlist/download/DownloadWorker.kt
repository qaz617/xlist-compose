package io.xlist.download

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * 下载 Worker（对应 Flutter 版 flutter_downloader 的后台任务）。
 *
 * 进度经 setProgress 上报（WorkManager 观察），完成/失败经 Result 返回；
 * 落库由 DownloadRepository 统一处理（对应 Flutter 版 downloadCallback →
 * DownloadService isolate 回调链）。
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val okHttpClient: OkHttpClient,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val filePath = inputData.getString(KEY_FILE_PATH) ?: return Result.failure()
        val headers = inputData.getStringArray(KEY_HEADERS) ?: emptyArray()

        val file = File(filePath)
        file.parentFile?.mkdirs()

        return try {
            val request = Request.Builder().url(url).apply {
                headers.forEach { h ->
                    val idx = h.indexOf(':')
                    if (idx > 0) header(h.substring(0, idx).trim(), h.substring(idx + 1).trim())
                }
            }.build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(workDataOf(KEY_ERROR to "HTTP ${response.code}"))
                }
                val body = response.body ?: return Result.failure(workDataOf(KEY_ERROR to "空响应体"))
                val total = body.contentLength()

                body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastProgress = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val progress = (downloaded * 100 / total).toInt()
                                // 只在整数变化时上报，避免刷爆 WorkManager 状态表
                                if (progress != lastProgress) {
                                    lastProgress = progress
                                    setProgress(workDataOf(KEY_PROGRESS to progress))
                                }
                            }
                        }
                    }
                }
            }
            Result.success(workDataOf(KEY_FILE_PATH to filePath))
        } catch (e: IOException) {
            file.delete() // 失败清残留（半截文件）
            Result.failure(workDataOf(KEY_ERROR to (e.message ?: "网络错误")))
        } catch (e: Exception) {
            file.delete()
            Result.failure(workDataOf(KEY_ERROR to (e.message ?: "下载失败")))
        }
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_FILE_PATH = "file_path"
        const val KEY_HEADERS = "headers"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
    }
}
