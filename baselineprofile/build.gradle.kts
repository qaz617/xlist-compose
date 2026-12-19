plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
    id("androidx.baselineprofile")
}

android {
    namespace = "io.xlist.baselineprofile"
    compileSdk = 37

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        targetProjectPath = ":app"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // benchmark 构建：功能同 release（R8/裁剪），debug 签名 —— 能覆盖安装保留本机数据
        create("benchmark") {
            isDebuggable = true
            signingConfig = getByName("debug").signingConfig
            matchingFallbacks += listOf("release")
        }
    }

    // 自插桩（benchmark APK 装的就是目标 app + 测试代码）
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

baselineProfile {
    // 用已连接的真机生成（Pixel 6 Pro）
    useConnectedDevices = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}

androidComponents {
    beforeVariants(selector().all()) { variant ->
        if (variant.buildType == "benchmark") {
            variant.enable = true
        }
    }
}
