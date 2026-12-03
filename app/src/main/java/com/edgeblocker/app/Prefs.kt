package com.edgeblocker.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 所有可配置项。默认值按你的选择：
 * - 遮罩宽度默认 40dp
 * - 只拦小红书
 * - 开启 UsageStats 复核
 */
object Prefs {
    private val KEY_ENABLED       = booleanPreferencesKey("enabled")
    private val KEY_WIDTH_DP      = intPreferencesKey("width_dp")
    private val KEY_PACKAGES      = stringSetPreferencesKey("packages")
    private val KEY_USE_USAGE     = booleanPreferencesKey("use_usage_stats")
    private val KEY_LEAVE_DELAY   = longPreferencesKey("leave_delay_ms")

    const val DEFAULT_WIDTH_DP = 40
    const val DEFAULT_LEAVE_DELAY_MS = 700L
    val DEFAULT_PACKAGES = setOf("com.xingin.xhs")

    val Context.prefsFlow: Flow<UserPrefs> get() = dataStore.data.map { p ->
        UserPrefs(
            enabled      = p[KEY_ENABLED] ?: true,
            widthDp      = p[KEY_WIDTH_DP] ?: DEFAULT_WIDTH_DP,
            packages     = p[KEY_PACKAGES] ?: DEFAULT_PACKAGES,
            useUsageStats = p[KEY_USE_USAGE] ?: true,
            leaveDelayMs = p[KEY_LEAVE_DELAY] ?: DEFAULT_LEAVE_DELAY_MS
        )
    }

    suspend fun Context.readPrefs(): UserPrefs = prefsFlow.first()

    suspend fun Context.setEnabled(v: Boolean) =
        dataStore.edit { it[KEY_ENABLED] = v }

    suspend fun Context.setWidthDp(v: Int) =
        dataStore.edit { it[KEY_WIDTH_DP] = v.coerceIn(12, 96) }

    suspend fun Context.setPackages(v: Set<String>) =
        dataStore.edit { it[KEY_PACKAGES] = v }

    suspend fun Context.setUseUsageStats(v: Boolean) =
        dataStore.edit { it[KEY_USE_USAGE] = v }

    suspend fun Context.setLeaveDelay(v: Long) =
        dataStore.edit { it[KEY_LEAVE_DELAY] = v.coerceIn(0L, 5000L) }
}

data class UserPrefs(
    val enabled: Boolean = true,
    val widthDp: Int = Prefs.DEFAULT_WIDTH_DP,
    val packages: Set<String> = Prefs.DEFAULT_PACKAGES,
    val useUsageStats: Boolean = true,
    val leaveDelayMs: Long = Prefs.DEFAULT_LEAVE_DELAY_MS
)
