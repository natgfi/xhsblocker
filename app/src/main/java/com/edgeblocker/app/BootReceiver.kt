package com.edgeblocker.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 开机后如果用户之前开着总开关，就把遮罩服务拉起来。
 * 真正"要不要贴"仍由无障碍服务根据前台包名决定。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val p = Prefs.readPrefs(context.applicationContext)
                if (p.enabled) {
                    runCatching {
                        context.startForegroundService(
                            Intent(context, EdgeBlockService::class.java)
                        )
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
