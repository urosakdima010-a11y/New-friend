package com.example.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs

/**
 * Снимок ресурсов устройства для Command Center. Только чтение, без разрешений.
 */
data class DeviceSnapshot(
    val ramTotalBytes: Long = 0L,
    val ramAvailableBytes: Long = 0L,
    val lowMemory: Boolean = false,
    val storageTotalBytes: Long = 0L,
    val storageFreeBytes: Long = 0L,
    val batteryPercent: Int? = null,
    val isCharging: Boolean = false,
    val appHeapUsedBytes: Long = 0L,
    val appHeapMaxBytes: Long = 0L,
    val takenAt: Long = 0L
) {
    val ramUsedRatio: Float
        get() = usedRatio(ramTotalBytes, ramAvailableBytes)

    val storageUsedRatio: Float
        get() = usedRatio(storageTotalBytes, storageFreeBytes)

    companion object {
        fun usedRatio(total: Long, free: Long): Float {
            if (total <= 0L) return 0f
            val used = (total - free.coerceIn(0L, total)).toFloat()
            return (used / total.toFloat()).coerceIn(0f, 1f)
        }

        /** «1,5 ГБ», «820 МБ» — короткая запись объёма для карточек. */
        fun formatBytes(bytes: Long): String {
            val kb = 1024.0
            val mb = kb * 1024
            val gb = mb * 1024
            return when {
                bytes >= gb -> String.format(java.util.Locale.forLanguageTag("ru"), "%.1f ГБ", bytes / gb)
                bytes >= mb -> String.format(java.util.Locale.forLanguageTag("ru"), "%.0f МБ", bytes / mb)
                bytes >= kb -> String.format(java.util.Locale.forLanguageTag("ru"), "%.0f КБ", bytes / kb)
                else -> "$bytes Б"
            }
        }
    }
}

object DeviceMonitor {

    fun snapshot(context: Context): DeviceSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }

        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val storageTotal = stat?.let { it.blockCountLong * it.blockSizeLong } ?: 0L
        val storageFree = stat?.let { it.availableBlocksLong * it.blockSizeLong } ?: 0L

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale) else null
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val rt = Runtime.getRuntime()
        return DeviceSnapshot(
            ramTotalBytes = memInfo.totalMem,
            ramAvailableBytes = memInfo.availMem,
            lowMemory = memInfo.lowMemory,
            storageTotalBytes = storageTotal,
            storageFreeBytes = storageFree,
            batteryPercent = percent,
            isCharging = charging,
            appHeapUsedBytes = rt.totalMemory() - rt.freeMemory(),
            appHeapMaxBytes = rt.maxMemory(),
            takenAt = System.currentTimeMillis()
        )
    }
}
