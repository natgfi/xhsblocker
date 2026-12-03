package com.edgeblocker.app

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/**
 * 前台服务：持有左右两条透明悬浮窗，负责把它们贴上去 / 摘下来。
 *
 * 外部（无障碍服务 / MainActivity / BootReceiver）通过广播驱动：
 *   ACTION_ATTACH  贴上遮罩
 *   ACTION_DETACH  摘掉遮罩
 *   ACTION_RELOAD  重新读配置（宽度变了之类）并刷新
 */
class EdgeBlockService : Service() {

    private lateinit var wm: WindowManager
    private var leftView: View? = null
    private var rightView: View? = null
    private var currentWidthDp: Int = -1
    private var currentTargets: Set<String> = emptySet()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_ATTACH -> scope.launch { attachIfNeeded() }
                ACTION_DETACH -> detach()
                ACTION_RELOAD -> scope.launch {
                    val p = Prefs.readPrefs()
                    currentTargets = p.packages
                    // 宽度变了就重建；没变就跳过
                    if (isAttached() && p.widthDp != currentWidthDp) {
                        detach()
                        attachIfNeeded()
                    }
                    updateNotification()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        instance = this
        createChannel()
        startForeground(NOTIF_ID, buildNotification("右滑屏蔽待命中", "进入目标应用后自动生效"))

        registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(ACTION_ATTACH)
                addAction(ACTION_DETACH)
                addAction(ACTION_RELOAD)
            },
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Context.RECEIVER_NOT_EXPORTED
            else 0
        )

        scope.launch {
            currentTargets = Prefs.readPrefs().packages
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 被系统杀掉后重建时，如果无障碍还在跑，它会重新发 ATTACH
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        detach()
        runCatching { unregisterReceiver(receiver) }
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    // ---------- 遮罩核心 ----------

    private suspend fun attachIfNeeded() {
        if (!Settings.canDrawOverlays(this)) return
        val prefs = Prefs.readPrefs()
        if (!prefs.enabled) return
        currentWidthDp = prefs.widthDp
        currentTargets = prefs.packages
        if (isAttached()) return
        leftView = makeEdgeView(Gravity.START)
        rightView = makeEdgeView(Gravity.END)
        updateNotification()
    }

    private fun detach() {
        leftView?.let { runCatching { wm.removeView(it) } }
        rightView?.let { runCatching { wm.removeView(it) } }
        leftView = null
        rightView = null
        updateNotification()
    }

    fun isAttached(): Boolean = leftView != null || rightView != null

    private fun makeEdgeView(gravity: Int): View {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)

        val widthPx = (currentWidthDp * resources.displayMetrics.density).toInt()
            .coerceAtLeast(1)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            dm.heightPixels,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity or Gravity.TOP
            x = 0
            y = 0
            // Android 12+：系统会把覆盖导航栏/手势区的悬浮窗判定为遮挡并限制其触摸，
            // 这里显式声明信任，确保遮罩能稳定吃到边缘触摸
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                trustedOverlay = true
            }
        }

        return View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            // 关键：消费掉所有触摸，不往底层传
            setOnTouchListener { _, _ -> true }
            // 不让无障碍聚焦到这个透明 view 上
            isFocusable = false
            isClickable = true
            wm.addView(this, params)
        }
    }

    // ---------- 通知 ----------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID, "边缘屏蔽", NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "显示右滑屏蔽的当前状态"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val (t, d) = if (isAttached()) {
            "右滑屏蔽生效中" to "遮罩已贴上，右滑被拦截"
        } else {
            "右滑屏蔽待命中" to "进入目标应用后自动生效"
        }
        nm.notify(NOTIF_ID, buildNotification(t, d))
    }

    companion object {
        const val ACTION_ATTACH = "com.edgeblocker.app.ATTACH"
        const val ACTION_DETACH = "com.edgeblocker.app.DETACH"
        const val ACTION_RELOAD = "com.edgeblocker.app.RELOAD"

        private const val CHANNEL_ID = "edge_block"
        private const val NOTIF_ID = 1001

        @Volatile
        var instance: EdgeBlockService? = null
            private set

        fun attach(ctx: Context) {
            ctx.sendBroadcast(Intent(ACTION_ATTACH).setPackage(ctx.packageName))
        }

        fun detach(ctx: Context) {
            ctx.sendBroadcast(Intent(ACTION_DETACH).setPackage(ctx.packageName))
        }

        fun reload(ctx: Context) {
            ctx.sendBroadcast(Intent(ACTION_RELOAD).setPackage(ctx.packageName))
        }
    }
}
