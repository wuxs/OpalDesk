package io.github.lengsukq.opaldesk.widgets

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact real-time telemetry snapshot backing Dock 2-slot widgets.
 */
data class DockTelemetrySnapshot(
    val timeText: String = "--:--",
    val dateShortZh: String = "—",
    val dateShortEn: String = "—",
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val powerWatts: Float = Float.NaN,
    val tempCelsius: Float = Float.NaN,
    val cpuPercent: Int = -1,
    val gpuPercent: Int? = null,
    val ramPercent: Int = -1,
    val rxBytesPerSec: Long = -1L,
    val txBytesPerSec: Long = -1L,
    val refreshRateHz: Int = 0,
    val networkOnline: Boolean = false,
) {
    val secondaryLoadLabel: String get() = if (gpuPercent != null) "GPU" else "RAM"
    val secondaryLoadPercent: Int get() = (gpuPercent ?: ramPercent).coerceIn(-1, 100)
    val batteryText: String get() = if (batteryPercent < 0) "—" else "$batteryPercent%"
    val cpuText: String get() = if (cpuPercent < 0) "—" else "$cpuPercent%"
    val refreshText: String get() = if (refreshRateHz <= 0) "—" else "${refreshRateHz}Hz"

    companion object {
        /** Sample snapshot used for live visual previews in the Widget Store. */
        fun previewSample(): DockTelemetrySnapshot = DockTelemetrySnapshot(
            timeText = "09:41",
            dateShortZh = "11/29 周日",
            dateShortEn = "Nov 29",
            batteryPercent = 86,
            isCharging = true,
            powerWatts = 24.6f,
            tempCelsius = 35.2f,
            cpuPercent = 34,
            gpuPercent = 48,
            ramPercent = 58,
            rxBytesPerSec = 4_850_000L,
            txBytesPerSec = 620_000L,
            refreshRateHz = 120,
            networkOnline = true,
        )
    }
}

internal data class CpuTicks(
    val idle: Long,
    val total: Long,
)

/**
 * Pure JVM-testable telemetry parsing & compact formatting helpers.
 */
object DockTelemetryMath {
    fun formatWatts(watts: Float, isCharging: Boolean): String {
        if (!watts.isFinite()) return "—W"
        val safe = abs(watts).coerceIn(0f, 240f)
        val prefix = if (isCharging && safe >= 0.05f) "+" else ""
        return if (safe >= 10f) {
            String.format(Locale.US, "%s%.1fW", prefix, safe)
        } else {
            String.format(Locale.US, "%s%.1fW", prefix, safe)
        }
    }

    fun formatTemp(celsius: Float): String {
        if (!celsius.isFinite()) return "—°"
        val safe = celsius.coerceIn(0f, 99f)
        return String.format(Locale.US, "%.0f°", safe)
    }

    fun formatNetSpeed(bytesPerSec: Long): String {
        if (bytesPerSec < 0L) return "—"
        val safe = bytesPerSec
        return when {
            safe >= 100L * 1024L * 1024L -> String.format(Locale.US, "%.0fM", safe / (1024f * 1024f))
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.1fM", safe / (1024f * 1024f))
            safe >= 1024L -> String.format(Locale.US, "%dK", (safe / 1024L).coerceAtMost(999L))
            else -> "${safe}B"
        }
    }

    /**
     * Normalizes Android `BATTERY_PROPERTY_CURRENT_NOW` across OEMs (some report microamps,
     * others report milliamps) into absolute power in Watts using battery voltage in mV.
     */
    fun computePowerWatts(currentNowRaw: Int, voltageMv: Int): Float {
        if (currentNowRaw == Int.MIN_VALUE || currentNowRaw == 0 || voltageMv <= 0) return 0f
        val absCurrent = abs(currentNowRaw.toFloat())
        val amps = if (absCurrent > 20_000f) absCurrent / 1_000_000f else absCurrent / 1_000f
        val volts = voltageMv / 1_000f
        return (amps * volts).coerceIn(0f, 240f)
    }

    internal fun parseCpuTicks(procStatFirstLine: String?): CpuTicks? {
        val line = procStatFirstLine?.trim() ?: return null
        if (!line.startsWith("cpu")) return null
        val parts = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 4) return null
        val idle = parts[3] + parts.getOrElse(4) { 0L }
        val total = parts.sum()
        return if (total > 0L) CpuTicks(idle = idle, total = total) else null
    }

    internal fun computeCpuPercent(prev: CpuTicks?, cur: CpuTicks?): Int? {
        if (prev == null || cur == null) return null
        val deltaTotal = cur.total - prev.total
        val deltaIdle = cur.idle - prev.idle
        if (deltaTotal <= 0L) return null
        val busy = (deltaTotal - deltaIdle).coerceAtLeast(0L)
        return ((busy * 100.0) / deltaTotal).roundToInt().coerceIn(0, 100)
    }

    fun parseGpuBusyPercent(raw: String?): Int? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty()) return null
        val nums = text.split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
        if (nums.size >= 2 && nums[1] > 0L) {
            return ((nums[0].coerceAtLeast(0L) * 100.0) / nums[1]).roundToInt().coerceIn(0, 100)
        }
        if (nums.size == 1) {
            return nums[0].toInt().coerceIn(0, 100)
        }
        return null
    }
}

@Composable
fun rememberDockTelemetrySnapshot(enabled: Boolean): DockTelemetrySnapshot {
    val ctx = LocalContext.current
    var snapshot by remember { mutableStateOf(DockTelemetrySnapshot()) }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        var prevCpu: CpuTicks? = null
        var prevRx = TrafficStats.getTotalRxBytes()
        var prevTx = TrafficStats.getTotalTxBytes()
        var prevTimeMs = SystemClock.elapsedRealtime()
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val zhDateFmt = SimpleDateFormat("M/d EEE", Locale.SIMPLIFIED_CHINESE)
        val enDateFmt = SimpleDateFormat("MMM d", Locale.ENGLISH)

        while (true) {
            val next = withContext(Dispatchers.IO) {
                val now = Date()
                val nowMs = SystemClock.elapsedRealtime()
                val dtSec = ((nowMs - prevTimeMs).coerceAtLeast(250L)) / 1000.0

                val intent = runCatching {
                    ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                }.getOrNull()
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
                val pct = if (level >= 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else -1
                val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
                val watts = readBatteryPowerWatts(ctx, intent)

                val curCpu = runCatching {
                    File("/proc/stat").useLines { it.firstOrNull() }
                }.getOrNull()?.let { DockTelemetryMath.parseCpuTicks(it) }
                val cpuPct = DockTelemetryMath.computeCpuPercent(prevCpu, curCpu)
                prevCpu = curCpu

                val gpuPct = readGpuUtilizationPercent()
                val ramPct = readRamPercent(ctx)
                val effectiveCpu = cpuPct ?: -1

                val curRx = TrafficStats.getTotalRxBytes()
                val curTx = TrafficStats.getTotalTxBytes()
                val rxRate = if (curRx >= prevRx && prevRx >= 0) ((curRx - prevRx) / dtSec).toLong() else -1L
                val txRate = if (curTx >= prevTx && prevTx >= 0) ((curTx - prevTx) / dtSec).toLong() else -1L
                prevRx = curRx
                prevTx = curTx
                prevTimeMs = nowMs

                val hz = runCatching {
                    ctx.display?.refreshRate?.roundToInt()?.coerceIn(24, 240)
                }.getOrNull() ?: 0
                val online = isNetworkOnline(ctx)

                DockTelemetrySnapshot(
                    timeText = timeFmt.format(now),
                    dateShortZh = zhDateFmt.format(now),
                    dateShortEn = enDateFmt.format(now),
                    batteryPercent = pct,
                    isCharging = charging,
                    powerWatts = watts,
                    tempCelsius = if (tempTenths == Int.MIN_VALUE) Float.NaN else tempTenths / 10f,
                    cpuPercent = effectiveCpu,
                    gpuPercent = gpuPct,
                    ramPercent = ramPct,
                    rxBytesPerSec = rxRate,
                    txBytesPerSec = txRate,
                    refreshRateHz = hz,
                    networkOnline = online,
                )
            }
            snapshot = next
            delay(2_000L)
        }
    }

    return snapshot
}

internal fun readBatteryPowerWatts(context: Context, batteryIntent: Intent?): Float {
    val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
    val currentNow = runCatching {
        (context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
    }.getOrDefault(Int.MIN_VALUE)
    return if (currentNow == Int.MIN_VALUE || voltageMv <= 0) Float.NaN
    else DockTelemetryMath.computePowerWatts(currentNow, voltageMv)
}

private fun readGpuUtilizationPercent(): Int? {
    val candidates = listOf(
        "/sys/class/kgsl/kgsl-3d0/gpubusy",
        "/sys/class/misc/mali0/device/utilization",
        "/sys/devices/platform/gpu/utilization",
    )
    for (path in candidates) {
        val raw = runCatching { File(path).takeIf { it.canRead() }?.readText() }.getOrNull()
        val parsed = DockTelemetryMath.parseGpuBusyPercent(raw)
        if (parsed != null) return parsed
    }
    return null
}

private fun readRamPercent(context: Context): Int {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return -1
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    val total = info.totalMem.coerceAtLeast(1L)
    val used = (total - info.availMem).coerceAtLeast(0L)
    return ((used * 100.0) / total).roundToInt().coerceIn(1, 100)
}

private fun isNetworkOnline(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
