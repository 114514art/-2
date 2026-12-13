package com.example.digitalwellbeing

import android.app.Application
import com.google.android.material.color.DynamicColors

/**
 * 应用入口。
 *
 * 这里只做一件事：开启 Material You 动态取色。
 * Android 12+ 会用系统壁纸的主色覆盖主题色板，低版本继续使用 colors.xml 里的回退配色。
 */
class DigitalWellbeingApp : Application() {

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
