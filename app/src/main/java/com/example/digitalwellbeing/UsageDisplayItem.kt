package com.example.digitalwellbeing

import android.graphics.Bitmap
import android.graphics.drawable.Drawable

/**
 * 仅用于界面展示的一条使用记录，和 Room 的 AppUsageRecord 解耦。
 * - 本机查看（MainActivity）：直接用 PackageManager 拿到的 Drawable
 * - 局域网查看（ViewerActivity）：图标是对方传过来的图片数据，解码成 Bitmap
 * - shareOverrideMillis：仅本机列表使用，表示共享给对方时覆盖后的时长；null 表示不覆盖
 */
data class UsageDisplayItem(
    val packageName: String,
    val appLabel: String,
    val usageMillis: Long,
    val iconDrawable: Drawable? = null,
    val iconBitmap: Bitmap? = null,
    val isBlocked: Boolean = false,
    val isPrivacyExcluded: Boolean = false,
    val shareOverrideMillis: Long? = null
)
