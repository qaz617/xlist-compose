# xlist-compose

xlist（Flutter）的 Android 原生重构。Jetpack Compose + UDF 架构，播放器栈选型 Media3/ExoPlayer。

## 架构

- UI 层：Compose 声明式 UI + ViewModel + StateFlow（单向数据流，不可变 UiState）
- 数据层：Retrofit/OkHttp（AList `/api/fs/*`）+ Room（server/recent/favorite/password_manager/download/progress）+ DataStore（token/偏好）
- 领域层：可选，按需从 repository 抽纯逻辑
- DI：Hilt
- 播放器：Media3 ExoPlayer；音频走 `PlaybackService`（MediaSessionService，全局常驻），视频随页面生命周期
- 下载：WorkManager + HiltWorker
- 性能：R8 + shrinkResources（release 默认开），后续加 Baseline Profile / Macrobenchmark

## 与 Flutter 版的映射

| Flutter | Compose 版 |
| --- | --- |
| GetX controller/binding | ViewModel + hiltViewModel |
| Get.arguments | Navigation Compose nav args |
| dio + DioInterceptors | OkHttp interceptor（token 注入） |
| floor | Room（注解同源） |
| GetStorage | DataStore Preferences |
| audio_service | Media3 MediaSessionService |
| flutter_downloader | WorkManager |
| cached_network_image | Coil 3 |
| theme_bridge（双 Material 桥接） | 不需要，Material3 一套 |
| media_kit (libmpv) | Media3 ExoPlayer |

## 构建

```bash
./gradlew :app:assembleDebug
```

JDK 17（`/usr/libexec/java_home -v 17`），AGP 9.1.0 / Kotlin 2.4.0 / Gradle 9.3.1（与 Flutter 侧 android/ 对齐）。

## 状态

立项骨架。Home/Settings 两屏 + PlaybackService 已就位，数据层待建。
