package dev.textterminal.launcher

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import dev.textterminal.core.BatteryInfo
import dev.textterminal.core.ChargeStatus
import dev.textterminal.core.CpuCore
import dev.textterminal.core.MemInfo
import dev.textterminal.core.StorageVol
import dev.textterminal.core.SysFormat
import dev.textterminal.core.SysInfo
import dev.textterminal.core.SysPart
import dev.textterminal.core.SysSnapshot
import dev.textterminal.core.ThermalZone
import java.io.File

/**
 * Reads the phone's vital signs for System Monitor. Call [sample] off the main
 * thread, about once a second. Without root Android hides a lot (other apps'
 * processes, often /proc/stat and the thermal zones), so every read is
 * allowed to fail and the screen shows what was readable.
 */
class SysMonSampler(private val context: Context) {
    private val activity = context.getSystemService(ActivityManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val storageManager = context.getSystemService(StorageManager::class.java)
    private val designMah: Int? by lazy { readDesignCapacity() }

    /** The previous /proc/stat counters per core, for working out load between samples. */
    private var lastStat: Map<Int, LongArray> = emptyMap()

    /** Android allows a thermal headroom reading about once every 10 seconds. */
    private var headroom: Double? = null
    private var headroomAt = 0L

    fun sample(): SysSnapshot {
        val battery = runCatching { battery() }
        return SysSnapshot(
            info = info(),
            cores = runCatching { SysPart(cores()) }.getOrElse { SysPart<List<CpuCore>>(problem = "cpu files hidden") },
            mem = runCatching { SysPart(mem()) }.getOrElse { SysPart<MemInfo>(problem = "memory unreadable") },
            storage = runCatching { SysPart(storage()) }.getOrElse { SysPart<List<StorageVol>>(problem = "storage unreadable") },
            thermalStatus = runCatching { thermalStatus() }.getOrNull(),
            thermalHeadroom = runCatching { thermalHeadroom() }.getOrNull(),
            zones = zones(),
            battery = battery.map { SysPart(it) }.getOrElse { SysPart<BatteryInfo>(problem = "battery unreadable") },
        )
    }

    private fun info() = SysInfo(
        model = Build.MODEL.orEmpty(),
        android = Build.VERSION.RELEASE.orEmpty(),
        soc = Build.SOC_MODEL.takeUnless { it.isNullOrBlank() || it == Build.UNKNOWN },
        kernel = System.getProperty("os.version"),
        uptimeSeconds = SystemClock.elapsedRealtime() / 1000,
    )

    // -- cpu -----------------------------------------------------------------

    private fun read(path: String): String? = runCatching { File(path).readText().trim() }.getOrNull()
    private fun readLong(path: String): Long? = read(path)?.toLongOrNull()

    /** `0-7` or `0-3,4-7` from /sys/devices/system/cpu/possible, as core numbers. */
    private fun possibleCores(): List<Int> {
        val spec = read("/sys/devices/system/cpu/possible")
            ?: return (0 until Runtime.getRuntime().availableProcessors()).toList()
        return spec.split(',').flatMap { part ->
            val ends = part.split('-').mapNotNull { it.trim().toIntOrNull() }
            if (ends.size == 2) (ends[0]..ends[1]).toList() else ends
        }
    }

    private fun cores(): List<CpuCore> {
        val usage = usage()
        return possibleCores().map { i ->
            val dir = "/sys/devices/system/cpu/cpu$i"
            // cpu0 usually has no `online` file because it can't be turned off.
            val online = read("$dir/online")?.let { it == "1" } ?: true
            CpuCore(
                index = i,
                online = online,
                curKhz = if (online) readLong("$dir/cpufreq/scaling_cur_freq") else null,
                minKhz = readLong("$dir/cpufreq/cpuinfo_min_freq"),
                maxKhz = readLong("$dir/cpufreq/cpuinfo_max_freq"),
                usage = if (online) usage[i] else null,
            )
        }
    }

    /**
     * Per-core load since the last sample, from /proc/stat. Android 8 and
     * later keep that file from apps, so this is usually empty.
     */
    private fun usage(): Map<Int, Double> {
        val lines = runCatching { File("/proc/stat").readLines() }.getOrNull() ?: return emptyMap()
        val now = lines.filter { it.startsWith("cpu") && it.length > 3 && it[3].isDigit() }.associate { line ->
            val parts = line.split(Regex("\\s+"))
            parts[0].removePrefix("cpu").toInt() to parts.drop(1).mapNotNull { it.toLongOrNull() }.toLongArray()
        }
        val out = now.mapNotNull { (i, t) ->
            val before = lastStat[i] ?: return@mapNotNull null
            // idle + iowait are fields 3 and 4.
            fun idle(a: LongArray) = a.getOrElse(3) { 0L } + a.getOrElse(4) { 0L }
            val total = t.sum() - before.sum()
            if (total <= 0) return@mapNotNull null
            i to (1.0 - (idle(t) - idle(before)).toDouble() / total).coerceIn(0.0, 1.0)
        }.toMap()
        lastStat = now
        return out
    }

    // -- memory and storage --------------------------------------------------

    private fun mem(): MemInfo {
        val info = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
        val meminfo = runCatching {
            File("/proc/meminfo").readLines().associate { line ->
                line.substringBefore(':') to (line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L) * 1024
            }
        }.getOrDefault(emptyMap())
        return MemInfo(
            totalBytes = info.totalMem,
            availBytes = info.availMem,
            thresholdBytes = info.threshold,
            low = info.lowMemory,
            swapTotalBytes = meminfo["SwapTotal"],
            swapFreeBytes = meminfo["SwapFree"],
        )
    }

    private fun stat(name: String, dir: File): StorageVol {
        val fs = StatFs(dir.path)
        return StorageVol(name, fs.totalBytes, fs.availableBytes)
    }

    /** Internal storage, then any SD card or USB drive that is mounted. */
    private fun storage(): List<StorageVol> {
        val out = mutableListOf(stat("data", Environment.getDataDirectory()))
        storageManager.storageVolumes
            .filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }
            .forEach { v ->
                val dir = v.directory ?: return@forEach
                runCatching { out += stat(if (v.getDescription(context).contains("usb", ignoreCase = true)) "usb" else "sd", dir) }
            }
        return out
    }

    // -- temperature ---------------------------------------------------------

    private fun thermalStatus(): String = when (power.currentThermalStatus) {
        PowerManager.THERMAL_STATUS_NONE -> "none"
        PowerManager.THERMAL_STATUS_LIGHT -> "light"
        PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
        PowerManager.THERMAL_STATUS_SEVERE -> "severe"
        PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
        else -> "unknown"
    }

    private fun thermalHeadroom(): Double? {
        val now = SystemClock.elapsedRealtime()
        if (now - headroomAt >= 10_000) {
            headroomAt = now
            power.getThermalHeadroom(0).takeUnless { it.isNaN() }?.let { headroom = it.toDouble() }
        }
        return headroom
    }

    /** The kernel's thermal zones, where readable. Many phones hide them from apps. */
    private fun zones(): SysPart<List<ThermalZone>> {
        val dirs = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }.orEmpty()
        val raw = dirs.mapNotNull { d ->
            val type = read("${d.path}/type") ?: return@mapNotNull null
            val temp = readLong("${d.path}/temp") ?: return@mapNotNull null
            ThermalZone(type, SysFormat.zoneCelsius(temp))
        }
        val zones = SysFormat.zones(raw)
        return if (zones.isEmpty()) SysPart<List<ThermalZone>>(problem = "cpu zones hidden") else SysPart(zones)
    }

    // -- battery -------------------------------------------------------------

    private fun battery(): BatteryInfo {
        val i: Intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
            ?: error("no battery")
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
        val status = when (i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> ChargeStatus.CHARGING
            BatteryManager.BATTERY_STATUS_DISCHARGING -> ChargeStatus.DISCHARGING
            BatteryManager.BATTERY_STATUS_FULL -> ChargeStatus.FULL
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> ChargeStatus.NOT_CHARGING
            else -> ChargeStatus.UNKNOWN
        }
        val plug = when (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "dock"
            else -> null
        }
        val health = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "overvolt"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failure"
            else -> null
        }
        val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val mv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        // Android 14's EXTRA_CYCLE_COUNT, by name so it still compiles for 13.
        val cycles = i.getIntExtra("android.os.extra.CYCLE_COUNT", -1)
        val counter = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        return BatteryInfo(
            percent = if (level < 0) 0 else level * 100 / scale,
            status = status,
            plug = plug,
            health = health,
            celsius = temp.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 },
            millivolts = mv.takeIf { it > 0 },
            currentRaw = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            chargeCounterUah = counter.takeIf { it > 0 && it != Int.MIN_VALUE }?.toLong(),
            cycles = cycles.takeIf { it >= 0 },
            technology = i.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() },
            designMah = designMah,
            chargeTimeLeftMs = batteryManager.computeChargeTimeRemaining().takeIf { it > 0 },
        )
    }

    /**
     * The rated capacity from the phone's power profile. It is a hidden API,
     * so this may fail; 1000 mAh is the framework's placeholder, not a real value.
     */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun readDesignCapacity(): Int? = runCatching {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val profile = cls.getConstructor(Context::class.java).newInstance(context)
        (cls.getMethod("getBatteryCapacity").invoke(profile) as Double).toInt()
    }.getOrNull()?.takeIf { it > 1000 }
}
