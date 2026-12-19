# xlist-compose

[xlist](https://github.com/dinger114/xlist)（Flutter）的 Android 原生重写。Jetpack Compose + Media3。

## 技术栈

| 领域 | 选型 |
| --- | --- |
| UI | Compose + Material3，ViewModel + StateFlow 单向数据流 |
| 网络 | Retrofit + OkHttp（AList `/api/fs/*`），token 由拦截器注入 |
| 存储 | Room（服务器/最近/收藏/进度/密码）+ DataStore Preferences（偏好） |
| 播放 | Media3 ExoPlayer；音频常驻 `PlaybackService`（MediaSessionService），视频随页面 |
| 下载 | WorkManager + HiltWorker |
| DI | Hilt |
| 图片 | Coil 3 |
| 最低版本 | Android 7.0（API 24），targetSdk 36 |

## 功能

- 文件浏览：多服务器、目录下钻、排序、搜索
- 预览：图片（缩放翻页）、音频、视频（手势层）、文档（Markdown / 代码 / PDF）
- 播放器手势：整屏横滑 = 90s 进度、左/右 30% 双击快退/快进、中央 40% 双击暂停、竖滑音量亮度、长按倍速、双指缩放
- 音频：播放队列、定时停止（倒计时 / 播完本曲）、mini 播放条全局常驻
- 文件操作：重命名/移动/复制/删除/收藏
- 下载管理、设置页

## 构建

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
./gradlew :app:assembleDebug
```

AGP 9.1.0 / Kotlin 2.4.0 / Gradle 9.3.1。单测需 JDK 21+（Robolectric 跑 SDK 36 的下限），本机默认 27。

```bash
./gradlew :app:testDebugUnitTest
```

发版：打 tag 推送即可，workflow 会跑单测、签名、校验版本号并发布 GitHub Release。

```bash
git tag v0.1.0 && git push origin v0.1.0
```

`versionCode` 由 tag 自动派生：`(major*10000 + minor*100 + patch) * 100 + 阶段`，阶段位让预发布与正式版严格递增（`beta.1` = 34、`rc.1` = 67、正式版 = 99），保证能逐级覆盖安装。签名密钥从仓库 Secrets 读取（`ANDROID_KEYSTORE_BASE64` 等 4 项），缺失时 release 只编译不签名、不阻塞 CI。

## 结构

```
app/
  src/main/java/io/xlist/
    data/         网络、数据库、DataStore、仓库
    player/       播放器单例、MediaSessionService、播放模式
    ui/           各屏 Screen + ViewModel
      audio/      音频播放页、队列、定时停止
      player/     视频播放 + 手势层
      icons/      本地图标集（替代 material-icons-extended）
  src/test/       单测（215 例）
baselineprofile/  真机生成 Baseline Profile
```

## 说明

- **图标**：不依赖 `material-icons-extended`（10661 个图标，debug 多 13.7MB）。实际用到的 46 个由 `tools/gen_icons.py` 从 AOSP 源码生成到 `ui/icons/XlistIcons.kt`，新增图标改脚本重跑即可。
- **debug 包不含 ui-tooling**：项目零 `@Preview`，需要时加 `-PcomposeTooling`。
- **签名**：本地读 `keystore.properties`，CI 读 `XLIST_KEYSTORE_*` 环境变量；都没有则 release 不签名（不阻塞编译）。
