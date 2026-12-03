package com.edgeblocker.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.net.toUri

/**
 * 权限状态检查与跳转。三个权限缺一不可：
 *  1. 悬浮窗（必需）
 *  2. 无障碍（必需，负责判断前台应用）
 *  3. 使用情况访问（可选但强烈建议，负责离开时的复核）
 */
object PermissionGate {

    data class State(
        val overlay: Boolean,
        val accessibility: Boolean,
        val usageStats: Boolean
    ) {
        val coreReady: Boolean get() = overlay && accessibility
        val allReady: Boolean get() = overlay && accessibility && usageStats
    }

    fun snapshot(ctx: Context): State = State(
        overlay = Settings.canDrawOverlays(ctx),
        accessibility = isAccessibilityOn(ctx),
        usageStats = PackageResolver.hasUsageStatsPermission(ctx)
    )

    fun isAccessibilityOn(ctx: Context): Boolean {
        val expected = "${ctx.packageName}/${XhsWatchService::class.java.name}"
        val raw = runCatching {
            Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull() ?: return false
        return raw.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun openOverlaySettings(ctx: Context) {
        ctx.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:${ctx.packageName}".toUri()
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openAccessibilitySettings(ctx: Context) {
        // 直接跳到自己那一项（Android 6+ 支持通过 EXTRA 定位，但各家 ROM 行为不一致，
        // 保险起见落到大列表，用户找"右滑屏蔽"这一项打开即可）
        val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }

    fun openUsageStatsSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openBatteryUnrestricted(ctx: Context) {
        // 各家 ROM 路径不同，统一落到应用详情页，用户自己点"电池/省电策略"
        runCatching {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData("package:${ctx.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }
    }
}
