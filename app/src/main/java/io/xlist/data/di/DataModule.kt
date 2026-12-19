package io.xlist.data.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 动态 baseUrl + token 注入（对应 Flutter 版 DioInterceptors + Repository 拼 '$url/api/...'）。
 *
 * Flutter 版把服务器 URL 拼在每个请求路径前；Retrofit 的 baseUrl 是构造期固定的，
 * 所以这里在拦截器里按当前 serverUrl 重写 URL —— 效果等价，调用方只写相对路径。
 */
class AuthInterceptor @Inject constructor(
    private val userStorage: UserStorage,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()

        // runBlocking：OkHttp 拦截器在 IO 线程跑，DataStore 一次性读可接受
        // （Flutter 版同步读 GetStorage 也是这个语义）。
        val token = runBlocking { userStorage.currentToken() }
        val serverUrl = runBlocking { userStorage.currentServerUrl() }.trim().trimEnd('/')

        // serverUrl 形如 https://host[:port][/path]。用 Uri 解析拆 host/port，
        // 直接把 host 字符串塞给 HttpUrl.Builder.host 会把 "host:port" 当非法 host
        // （实测 MockWebServer 场景炸 IllegalArgumentException: unexpected host）。
        //
        // 只重写占位 baseUrl 的请求（精确匹配 Retrofit 占位 'http://localhost/'，默认 80 端口）——
        // rawUrl 直链（/d、CDN 外链、MockWebServer）已带真实地址，重写会把外链改坏。
        val isPlaceholder =
            request.url.scheme == "http" && request.url.host == "localhost" && request.url.port == 80
        val builder = request.url.newBuilder()
        if (isPlaceholder) {
            val parsed = android.net.Uri.parse(serverUrl)
            builder
                .scheme(if (parsed.scheme == "https") "https" else "http")
                .host(parsed.host ?: "localhost")
            val port = parsed.port
            if (port != -1) builder.port(port)
        }
        val url = builder.build()

        val newRequest = request.newBuilder()
            .url(url)
            .apply {
                NetworkDefaults.defaultHeaders.forEach { (k, v) -> header(k, v) }
                if (token.isNotEmpty()) header("Authorization", token)
            }
            .build()

        return chain.proceed(newRequest)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): XlistDatabase =
        Room.databaseBuilder(context, XlistDatabase::class.java, XlistDatabase.NAME)
            // 正式迁移：schema 变更必须提供 Migration（见 XlistDatabase.MIGRATIONS），
            // 不再 fallbackToDestructiveMigration —— 升级清库会把服务器/密码/进度全抹掉
            .addMigrations(*XlistDatabase.MIGRATIONS)
            .build()

    @Provides
    fun provideServerDao(db: XlistDatabase) = db.serverDao()
    @Provides
    fun provideRecentDao(db: XlistDatabase) = db.recentDao()
    @Provides
    fun provideFavoriteDao(db: XlistDatabase) = db.favoriteDao()
    @Provides
    fun providePasswordManagerDao(db: XlistDatabase) = db.passwordManagerDao()
    @Provides
    fun provideDownloadDao(db: XlistDatabase) = db.downloadDao()

    /** 目录密码落库加密（报告 P1）：Keystore AES/GCM，密钥不出安全硬件 */
    @Provides
    @Singleton
    fun providePasswordCipher(): io.xlist.data.security.PasswordCipher =
        io.xlist.data.security.KeystorePasswordCipher()
    @Provides
    fun provideProgressDao(db: XlistDatabase) = db.progressDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(authInterceptor: AuthInterceptor): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES) // 对应 DioService receiveTimeout 5min
            .writeTimeout(5, TimeUnit.MINUTES)
            .addInterceptor(authInterceptor)
            .build()

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("http://localhost/") // 占位：真实 host 由 AuthInterceptor 每次重写
            .client(okHttpClient)
            .addConverterFactory(
                NetworkDefaults.json.asConverterFactory("application/json".toMediaType()),
            )
            .build()

    @Provides
    @Singleton
    fun provideAListApi(retrofit: Retrofit): AListApi = retrofit.create(AListApi::class.java)

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): androidx.work.WorkManager =
        androidx.work.WorkManager.getInstance(context)

    /**
     * ExoPlayer 实例（页面级，非单例语义 —— Provider 注入让 ViewModel 每次拿到新实例，
     * 测试可换 fake：ExoPlayer 在 Robolectric 沙箱里 prepare 后内部线程死转）。
     */
    @Provides
    fun providePlayer(@ApplicationContext context: Context): androidx.media3.common.Player =
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build()
}
