package com.edgeblocker.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 无障碍服务：唯一职责是判断"当前前台是不是目标应用"，然后发广播让 [EdgeBlockService] 贴/摘遮罩。
 *
 * 只读 event.packageName，不读任何窗口文本、不模拟点击、不截屏。
 */
class XhsWatchService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var insideTarget: Boolean = false   // 当前是否判定在目标应用内
    private var pendingDetach: Runnable? = null
    private var targets: Set<String> = Prefs.DEFAULT_PACKAGES
    private var leaveDelay: Long = Prefs.DEFAULT_LEAVE_DELAY_MS
    private var useUsageStats: Boolean = true

    override fun onServiceConnected() {
        super.onServiceConnected()
        scope.launch {
            val p = Prefs.readPrefs(applicationContext)
            targets = p.packages
            leaveDelay = p.leaveDelayMs
            useUsageStats = p.useUsageStats
            // 服务刚连上时补判一次（可能无障碍后于小红书启动）
            handler.postDelayed({ recheckAfterBoot() }, 600)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (targets.isEmpty()) return

        if (pkg in targets) {
            onEnterTarget()
        } else if (insideTarget) {
            // 可能只是拉了通知栏/弹了系统对话框，延迟复核再决定撤不撤
            scheduleLeaveCheck()
        }
    }

    override fun onInterrupt() {}

    // ---------- 进入 / 离开 ----------

    private fun onEnterTarget() {
        pendingDetach?.let { handler.removeCallbacks(it) }
        pendingDetach = null
        if (!insideTarget) {
            insideTarget = true
            ensureEdgeService()
            EdgeBlockService.attach(this)
        }
    }

    private fun scheduleLeaveCheck() {
        pendingDetach?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            pendingDetach = null
            val realTop = if (useUsageStats) {
                PackageResolver.topPackageViaUsageStats(this)
            } else null

            val stillInside = when {
                // 没开 UsageStats 权限 → 保守起见认为还在里面，不撤
                useUsageStats && realTop == null -> true
                // 复核出来还在目标应用 → 不撤
                realTop != null -> realTop in targets
                // 开了权限但没拿到结果 → 不撤，等下一次事件
                else -> true
            }

            if (stillInside) return@Runnable
            insideTarget = false
            EdgeBlockService.detach(this)
        }
        pendingDetach = r
        handler.postDelayed(r, leaveDelay)
    }

    private fun recheckAfterBoot() {
        val top = PackageResolver.topPackageViaUsageStats(this) ?: return
        if (top in targets) {
            insideTarget = true
            ensureEdgeService()
            EdgeBlockService.attach(this)
        }
    }

    // ---------- 工具 ----------

    private fun ensureEdgeService() {
        if (!android.provider.Settings.canDrawOverlays(this)) return
        val i = Intent(this, EdgeBlockService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i)
            else startService(i)
        }
    }

    /** 供 MainActivity 改完配置后刷新内存里的值 */
    fun applyPrefs(p: UserPrefs) {
        targets = p.packages
        leaveDelay = p.leaveDelayMs
        useUsageStats = p.useUsageStats
        if (!p.enabled && insideTarget) {
            insideTarget = false
            EdgeBlockService.detach(this)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        pendingDetach?.let { handler.removeCallbacks(it) }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: XhsWatchService? = null
            private set
    }
}
