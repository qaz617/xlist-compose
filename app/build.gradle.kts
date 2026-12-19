import java.util.Properties
import java.io.FileInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("androidx.baselineprofile")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) load(FileInputStream(f))
}

// Release 签名（keystore.properties 已 gitignore：storeFile/storePassword/keyAlias/keyPassword）
val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) load(FileInputStream(f))
}

val appVersionName: String = providers.gradleProperty("appVersionName").orNull ?: "0.1.0"
val appVersionCode: Int = providers.gradleProperty("appVersionCode").orNull?.toInt() ?: 1

// Robolectric 沙箱跑 Android SDK 36 需要 Java 21+；编译/打包仍用 JDK 17。
// 本机默认 27，CI runner 上只有 21 时用 -PtestJavaVersion=21 覆盖。
val testJavaVersion: Int = providers.gradleProperty("testJavaVersion").orNull?.toInt() ?: 27

// ---- Release 签名材料 ----
// 本地走 keystore.properties，CI 走环境变量（发版 workflow 把密钥写到 RUNNER_TEMP）。
// 两者都没有时 release 保持未签名，只编译不签，不阻塞纯构建。
// 用 4 个独立可空属性而非 data class：在 .kts 脚本里声明类会改变 android 的配置时序。
val signingStoreFile: File? = run {
    val fromProperties = if (keystoreProperties.isNotEmpty()) {
        runCatching { rootProject.file(keystoreProperties.getProperty("storeFile")) }.getOrNull()
    } else {
        null
    }
    fromProperties ?: System.getenv("XLIST_KEYSTORE_PATH")?.let { File(it) }
}
val signingStorePassword: String? =
    if (keystoreProperties.isNotEmpty()) keystoreProperties.getProperty("storePassword")
    else System.getenv("XLIST_KEYSTORE_PASSWORD")
val signingKeyAlias: String? =
    if (keystoreProperties.isNotEmpty()) keystoreProperties.getProperty("keyAlias")
    else System.getenv("XLIST_KEY_ALIAS")
val signingKeyPassword: String? =
    if (keystoreProperties.isNotEmpty()) keystoreProperties.getProperty("keyPassword")
    else System.getenv("XLIST_KEY_PASSWORD")
val hasSigningMaterial: Boolean =
    signingStoreFile != null && signingStorePassword != null &&
        signingKeyAlias != null && signingKeyPassword != null

android {
    namespace = "io.xlist"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.xlist"
        minSdk = 24          // 与 Flutter 侧一致（flutter.minSdkVersion = 24）
        targetSdk = 36       // 与 Flutter 侧一致（flutter.targetSdkVersion = 36）
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables.useSupportLibrary = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasSigningMaterial) {
            create("release") {
                storeFile = signingStoreFile
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
                // V2+V3 签名（minSdk 24 无需 V1/JAR 签名）
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            // 与 xlist (Flutter) release 配置对齐：R8 + 资源收缩
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 有签名材料才签（没有则保持未签名，不阻塞纯编译）
            if (hasSigningMaterial) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // Baseline Profile 生成用（功能同 release，debug 签名：能覆盖安装保留本机数据）
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = getByName("debug").signingConfig
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // core library desugaring：把 java.time / java.util.stream 等 Java 8+ API
        // 打进 APK，minSdk 24 的机器（API 24/25 没有 java.time）也能跑 ——
        // Material3 DatePicker / java.time 格式化 / kotlinx-datetime 都依赖它。
        // 关闭时这些调用只在 API 26+ 可用，低版本运行期直接 NoClassDefFoundError。
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true // Robolectric
        }
    }

    sourceSets {
        // 迁移测试（MigrationTestHelper）从 androidTest assets 读导出的 schema JSON
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

// jvmTarget 必须和 compileOptions 的 17 一致。
// 不写的话 Kotlin 会跟随运行 Gradle 的 JDK（CI 上是 21），
// 而 Java 任务固定 17，AGP 直接报
// "Inconsistent JVM-target compatibility detected"（本机 JDK 17 恰好一致，所以本地不报）。
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Room schema 导出：app/schemas/<FQCN>/<version>.json，随版本库提交，迁移测试的依据
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Robolectric 沙箱跑 Android SDK 36 需要 Java 21+；编译/打包仍用 JDK 17。
// 本机有 openjdk@27（/opt/homebrew/opt/openjdk@27），仅给单测 JVM 用。
// （android{} 块内 SAM 转换解析不了，必须放顶层。）
tasks.withType<Test>().configureEach {
    javaLauncher = javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(testJavaVersion))
    }
}

dependencies {
    // ---- Core library desugaring ----
    // nio 变体：额外支持 java.nio.file / java.util.function 完整实现（体积略大，
    // 但 kotlinx-datetime、Okio、各种文件/时间库在低版本上更稳）。
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    // ---- Compose BOM ----
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // 图标：不再依赖 material-icons-{extended,core}。
    // extended 打包 10661 个图标（debug +13.7MB / +23.5k 方法），core 带 250 个类
    // （debug +515KB），本项目只用到 44 个且 debug 构建不跑 R8 —— 全量按需生成到
    // io.xlist.ui.icons.XlistIcons（含 Icons 容器与 materialIcon 助手）。
    // ui-tooling / ui-tooling-preview（Compose Preview / Layout Inspector 运行时）
    // 默认**不进** debug 包：ui-tooling 带 274 个类、5MB APK；项目里零 @Preview。
    // 需要看预览/检查布局时加 -PcomposeTooling。两者本来就只挂 debugImplementation。
    if (providers.gradleProperty("composeTooling").isPresent) {
        debugImplementation("androidx.compose.ui:ui-tooling")
        debugImplementation("androidx.compose.ui:ui-tooling-preview")
    }

    // ---- Activity / Navigation / Lifecycle ----
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    // ---- Hilt ----
    implementation("com.google.dagger:hilt-android:2.61")
    ksp("com.google.dagger:hilt-compiler:2.61")
    implementation("androidx.hilt:hilt-navigation-compose:1.4.0")

    // ---- Media3 / ExoPlayer（播放器栈，替代 media_kit/libmpv）----
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    // datasource-okhttp 没引：全仓没有 OkHttpDataSource/DataSource 定制，
    // ExoPlayer 默认走 DefaultHttpDataSource（HttpURLConnection），少一层适配类。

    // ---- 网络（替代 dio）----
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-kotlinx-serialization:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    // logging-interceptor 零使用（全仓无 HttpLoggingInterceptor），不引。
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // ---- Room（替代 floor）----
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")

    // ---- DataStore（替代 GetStorage）----
    implementation("androidx.datastore:datastore-preferences:1.1.7")

    // ---- Markdown 渲染（替代 flutter_markdown_plus）----
    // 只有 DocumentScreen 用了 m3 渲染器；coil3 扩展（图片渲染）全仓零引用，不引。
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.46.0")

    // ---- Coil（替代 cached_network_image）----
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")

    // ---- WorkManager（替代 flutter_downloader）----
    implementation("androidx.work:work-runtime-ktx:2.11.0")
    implementation("androidx.hilt:hilt-work:1.4.0")
    ksp("androidx.hilt:hilt-compiler:1.4.0")

    // ---- Baseline Profile ----
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    baselineProfile(project(":baselineprofile"))

    // ---- 测试 ----
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.room:room-testing:2.8.4")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    testImplementation("androidx.work:work-testing:2.11.0")
    // 手势层交互测试（Robolectric 里跑 Compose 测试规则）
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.4") // MigrationTestHelper
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
