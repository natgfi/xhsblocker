package com.edgeblocker.app

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process

/**
 * 前台包名解析：UsageStats 主判，无障碍窗口事件兜底。
 */
object PackageResolver {

    /** 是否有"使用情况访问"权限 */
    fun hasUsageStatsPermission(ctx: Context): Boolean {
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                ctx.packageName
            ) == AppOpsManager.MODE_ALLOWED
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                ctx.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }
    }

    /**
     * 用 UsageStats 取最近真正被使用过的应用包名。
     * 返回 null 表示没权限 / 查不到 / 结果明显是系统本身。
     */
    fun topPackageViaUsageStats(ctx: Context): String? {
        if (!hasUsageStatsPermission(ctx)) return null
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val now = System.currentTimeMillis()
        // 窗口放宽到 10 分钟：即使前台应用长时间不动，也能拿到最后一个真正的前台 App
        val stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_BEST, now - 10 * 60_000, now
        ) ?: return null

        var bestPkg: String? = null
        var bestTime = -1L
        for (s in stats) {
            val pkg = s.packageName ?: continue
            if (pkg == ctx.packageName) continue          // 忽略自己
            if (pkg == "android") continue                // 系统UI，忽略
            if (s.lastTimeUsed > bestTime) {
                bestTime = s.lastTimeUsed
                bestPkg = pkg
            }
        }
        return bestPkg
    }
}
