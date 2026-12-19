# CI / 发版

两个 workflow：

| 文件 | 触发 | 做什么 |
|---|---|---|
| `ci.yml` | push 到 main、PR、手动 | 单测 + lint + 构建 debug APK（不上架） |
| `release.yml` | 推 `v*.*.*` tag、手动 | 单测 + 构建**签名** release APK + 发 GitHub Release |

## 首次配置（只做一次）

发版 workflow 需要 4 个仓库 Secret（`Settings → Secrets and variables → Actions → New repository secret`）：

| Secret | 值 |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | `base64 -i xlist-release.jks \| pbcopy` 的内容（一整行） |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 的 storePassword |
| `ANDROID_KEY_ALIAS` | key alias |
| `ANDROID_KEY_PASSWORD` | key 的 password |

生成 base64：

```bash
base64 -i xlist-release.jks | pbcopy   # macOS，直接进剪贴板
base64 -i xlist-release.jks | tr -d '\n' > ks.b64   # Linux
```

> `keystore.properties` 和 `*.jks` 都在 `.gitignore` 里，永远不要提交。
> CI 上密钥写到 `$RUNNER_TEMP`，job 结束即销毁。

## 发一次版

```bash
git tag v0.2.0
git push origin v0.2.0
```

workflow 会自动：

1. 解析版本号 `v0.2.0` → `versionName=0.2.0`、`versionCode=200`
2. 跑全部单测（不过就不发版）
3. 用 Secrets 还原的密钥签名 release APK
4. `apksigner verify` 校验签名（没签上直接 fail，不会把坏包发出去）
5. 创建 GitHub Release，附 `xlist-compose-0.2.0-release.apk` 和自动生成的 changelog

手动触发（`Actions → Release → Run workflow`）也能构建签名包，但**不会**创建 Release，产物只在 Artifacts 里。适合验证签名配置是否正确。

## 版本号规则

`versionName` 取自 tag（去掉 `v` 前缀），`versionCode` 由三段数字算出：

```
versionCode = major * 10000 + minor * 100 + patch
```

| tag | versionName | versionCode |
|---|---|---|
| `v1.2.3` | `1.2.3` | `10203` |
| `v0.1.0` | `0.1.0` | `100` |
| `v10.20.30` | `10.20.30` | `102030` |

带后缀的预发布版（`v2.0.0-beta.1`）→ versionCode 用 CI 的 run number，避免算出 0（Android 要求 ≥ 1）；Release 会被标记为 prerelease。

**注意**：`versionCode` 必须单调递增，否则无法覆盖安装。当前用的是「主*10000 + 次*100 + 修订」，所以 minor / patch 不能超过 99。

## 本地复现 CI

```bash
# 单测（CI 上 JDK 是 21，本地默认 27）
./gradlew :app:testDebugUnitTest -PtestJavaVersion=21

# 模拟「无 keystore.properties，靠环境变量签名」
XLIST_KEYSTORE_PATH=/tmp/restored.jks \
XLIST_KEYSTORE_PASSWORD=xxx \
XLIST_KEY_ALIAS=xxx \
XLIST_KEY_PASSWORD=xxx \
  ./gradlew :app:assembleRelease -PappVersionName=9.8.7 -PappVersionCode=90807

# 指定版本号构建 debug
./gradlew :app:assembleDebug -PappVersionName=1.2.3 -PappVersionCode=10203
```

## 已知约束

- **compileSdk 37 需要手动装**：runner 预装列表里没有，workflow 里 `sdkmanager --install "platforms;android-37"`。等 GitHub runner 镜像内置后可以删掉这步。
- **单测 JVM 要 21+**：Robolectric 跑 Android SDK 36 的下限。`app/build.gradle.kts` 里默认 27（本机），CI 用 `-PtestJavaVersion=21` 覆盖。
- **Baseline Profile 不生成**：`baselineprofile` 模块要连真机，CI 上没有设备，所以两个 workflow 都只跑 `:app` 的任务。
