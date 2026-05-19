package com.pocketrag.core.ai

import android.app.ActivityManager
import android.content.Context

/**
 * Provides system-level resource monitoring for display in the UI status bar.
 * Reads RAM information via [ActivityManager.MemoryInfo].
 */
object SystemMonitor {

    /**
     * Snapshot of current system memory status.
     *
     * @property availableMb Available system RAM in megabytes.
     * @property totalMb Total system RAM in megabytes.
     * @property usagePercent Percentage of RAM currently in use (0.0 - 100.0).
     * @property isLowMemory True if the system has flagged a low-memory condition.
     */
    data class SystemStatus(
        val availableMb: Long,
        val totalMb: Long,
        val usagePercent: Float,
        val isLowMemory: Boolean,
    )

    private const val BYTES_PER_MB = 1024L * 1024L

    /**
     * Reads the current system memory status.
     *
     * @param context Application context.
     * @return A [SystemStatus] snapshot.
     */
    fun getSystemStatus(context: Context): SystemStatus {
        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val availableMb = memInfo.availMem / BYTES_PER_MB
        val totalMb = memInfo.totalMem / BYTES_PER_MB
        val usedMb = totalMb - availableMb
        val usagePercent = if (totalMb > 0) {
            (usedMb.toFloat() / totalMb.toFloat()) * 100f
        } else {
            0f
        }

        return SystemStatus(
            availableMb = availableMb,
            totalMb = totalMb,
            usagePercent = usagePercent,
            isLowMemory = memInfo.lowMemory,
        )
    }
}
