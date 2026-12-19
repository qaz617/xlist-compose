package io.xlist.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成：覆盖冷启动 + 列表滑动（AList 文件列表是核心路径）。
 * 生成命令：./gradlew :app:generateBaselineProfile
 * 产物：app/src/benchmark/generated/baselineProfiles/baseline-prof.txt
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupAndBrowse() = rule.collect(
        packageName = InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: "io.xlist",
        includeInStartupProfile = true, // 同时产出 startup profile（首启加速）
    ) {
        // 冷启动 + 首页
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(packageName).depth(0)), 15_000)

        // 列表渲染/滚动（LazyColumn 是核心路径）
        val list = device.findObject(By.scrollable(true))
        if (list != null) {
            list.setGestureMargin(device.displayWidth / 5)
            list.scroll(Direction.DOWN, 1.5f)
            list.scroll(Direction.DOWN, 1.0f)
            list.scroll(Direction.UP, 1.0f)
        }
    }
}
