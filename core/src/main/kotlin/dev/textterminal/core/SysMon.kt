package dev.textterminal.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The `sysmon` side app: a `top`-style look at the phone itself. The app fills
 * a [SysSnapshot] from /proc, /sys, StatFs and BatteryManager; [SysFormat]
 * turns it into terminal lines. Without root Android hides other apps'
 * processes and often the CPU load and thermal zones, so every field is
 * optional and the screen says what it could not read.
 */
enum class SysSection(val title: String, val names: List<String>) {
    CPU("cpu", listOf("cpu", "cores")),
    MEM("mem", listOf("mem", "ram", "memory")),
    DISK("disk", listOf("disk", "storage", "df")),
    TEMP("temp", listOf("temp", "temps", "thermal", "heat")),
    BATT("batt", listOf("batt", "bat", "battery", "power")),
    ;

    companion object {
        fun named(word: String): SysSection? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/** One CPU core. Frequencies are in kHz, as the kernel gives them; [usage] is 0 to 1. */
data class CpuCore(
    val index: Int,
    val online: Boolean = true,
    val curKhz: Long? = null,
    val minKhz: Long? = null,
    val maxKhz: Long? = null,
    val usage: Double? = null,
)

data class MemInfo(
    val totalBytes: Long,
    val availBytes: Long,
    /** Below this Android starts killing background apps. */
    val thresholdBytes: Long? = null,
    val low: Boolean = false,
    val swapTotalBytes: Long? = null,
    val swapFreeBytes: Long? = null,
)

data class StorageVol(val name: String, val totalBytes: Long, val freeBytes: Long)

data class ThermalZone(val name: String, val celsius: Double)

enum class ChargeStatus(val word: String) {
    CHARGING("charging"), DISCHARGING("on battery"), FULL("full"), NOT_CHARGING("not charging"), UNKNOWN("unknown")
}

data class BatteryInfo(
    val percent: Int,
    val status: ChargeStatus = ChargeStatus.UNKNOWN,
    /** `ac`, `usb`, `wireless`, `dock`, or null when unplugged. */
    val plug: String? = null,
    /** Android's health word: good, overheat, dead, cold... */
    val health: String? = null,
    val celsius: Double? = null,
    val millivolts: Int? = null,
    /** BatteryManager CURRENT_NOW as reported: µA on most phones, mA on some. Sign varies by maker. */
    val currentRaw: Int? = null,
    /** Charge left in µAh. */
    val chargeCounterUah: Long? = null,
    val cycles: Int? = null,
    val technology: String? = null,
    /** The battery's rated capacity, if the phone says. */
    val designMah: Int? = null,
    val chargeTimeLeftMs: Long? = null,
)

data class SysInfo(
    val model: String = "",
    val android: String = "",
    val soc: String? = null,
    val kernel: String? = null,
    val uptimeSeconds: Long = 0,
)

/** A section that could not be read gives [problem] instead of data. */
data class SysPart<T>(val value: T? = null, val problem: String? = null)

data class SysSnapshot(
    val info: SysInfo = SysInfo(),
    val cores: SysPart<List<CpuCore>> = SysPart(),
    val mem: SysPart<MemInfo> = SysPart(),
    val storage: SysPart<List<StorageVol>> = SysPart(),
    /** Android's overall thermal status: none, light, moderate, severe... */
    val thermalStatus: String? = null,
    /** 1.0 means throttling now; lower is cooler. */
    val thermalHeadroom: Double? = null,
    val zones: SysPart<List<ThermalZone>> = SysPart(),
    val battery: SysPart<BatteryInfo> = SysPart(),
    /** Recent CPU speed (0 to 1 of max) and battery current (mA, + charging), oldest first. */
    val cpuHistory: List<Double> = emptyList(),
    val currentHistory: List<Int> = emptyList(),
)

/** One line of the sysmon screen. [level] 0 (calm) to 4 (busy, hot, nearly full) colours its bar. */
data class SysLine(val text: String, val kind: Kind, val level: Int? = null) {
    enum class Kind { HEADER, STAT, ROW, DIM, GOOD, PROBLEM }
}

/** Keeps the last [size] samples for the sparklines. */
class SysHistory(private val size: Int = SysFormat.SPARK) {
    private val cpu = ArrayDeque<Double>()
    private val current = ArrayDeque<Int>()

    fun add(s: SysSnapshot): SysSnapshot {
        SysFormat.cpuLoad(s.cores.value.orEmpty())?.let { push(cpu, it) }
        s.battery.value?.let { SysFormat.currentMa(it) }?.let { push(current, it) }
        return s.copy(cpuHistory = cpu.toList(), currentHistory = current.toList())
    }

    private fun <T> push(q: ArrayDeque<T>, v: T) {
        q.addLast(v)
        while (q.size > size) q.removeFirst()
    }
}

object SysFormat {
    /** Every line fits the Jelly Star's screen at 13sp, like `sigview`. */
    const val WIDTH = 28

    /** Sparkline width: 2 spaces of indent, then this many samples. */
    const val SPARK = WIDTH - 2

    /** ASCII only: the phone's monospace font has no block characters. */
    private const val RAMP = "_.,:-=+*#%@"

    fun lines(s: SysSnapshot, sections: Set<SysSection> = SysSection.entries.toSet()): List<SysLine> {
        val out = mutableListOf<SysLine>()
        if (sections.size > 1) out += summary(s.info)
        SysSection.entries.filter { it in sections }.forEach { section ->
            if (out.isNotEmpty()) out += BLANK
            out += when (section) {
                SysSection.CPU -> cpu(s.cores, s.cpuHistory)
                SysSection.MEM -> mem(s.mem)
                SysSection.DISK -> disk(s.storage)
                SysSection.TEMP -> temp(s)
                SysSection.BATT -> battery(s.battery, s.currentHistory)
            }
        }
        return out
    }

    private val BLANK = SysLine("", SysLine.Kind.DIM)

    fun header(title: String, detail: String = ""): SysLine {
        val head = "-- $title${if (detail.isEmpty()) "" else " $detail"} "
        return SysLine(head.padEnd(WIDTH, '-').take(WIDTH), SysLine.Kind.HEADER)
    }

    private fun fit(text: String) = if (text.length <= WIDTH) text else text.take(WIDTH - 1) + "~"
    private fun stat(text: String) = SysLine(fit(text), SysLine.Kind.STAT)
    private fun row(text: String, level: Int? = null) = SysLine(fit(text), SysLine.Kind.ROW, level)
    private fun dim(text: String) = SysLine(fit(text), SysLine.Kind.DIM)
    private fun problem(text: String) = SysLine(fit("  $text"), SysLine.Kind.PROBLEM)

    // -- summary -----------------------------------------------------------

    fun summary(info: SysInfo): List<SysLine> = listOfNotNull(
        header("sys"),
        stat("  ${listOf(info.model, info.android.takeIf { it.isNotEmpty() }?.let { "android $it" }).filter { !it.isNullOrEmpty() }.joinToString("  ")}"),
        dim("  up ${uptime(info.uptimeSeconds)}${info.soc?.let { "  $it" } ?: ""}"),
        info.kernel?.let { dim("  linux ${it.substringBefore('-')}") },
    )

    /** `3d 04:12`, `04:12` (hours:minutes). */
    fun uptime(seconds: Long): String {
        val d = seconds / 86400
        val h = seconds % 86400 / 3600
        val m = seconds % 3600 / 60
        val hm = fmt("%02d:%02d", h, m)
        return if (d > 0) "${d}d $hm" else hm
    }

    // -- cpu ---------------------------------------------------------------

    /**
     * How busy the CPU is, 0 to 1: the real load when the kernel shares it,
     * otherwise how fast the cores are clocked against their maximum, which
     * tracks load closely on a phone because idle cores slow right down.
     */
    fun cpuLoad(cores: List<CpuCore>): Double? {
        val online = cores.filter { it.online }
        val loads = online.mapNotNull { it.usage }
        if (loads.isNotEmpty()) return loads.sum() / cores.size
        val speeds = online.mapNotNull(::speed)
        return if (speeds.isEmpty()) null else speeds.sum() / cores.size
    }

    /** Clock speed as 0 to 1 of the core's range. */
    private fun speed(c: CpuCore): Double? {
        val cur = c.curKhz ?: return null
        val max = c.maxKhz ?: return null
        if (max <= 0) return null
        return (cur.toDouble() / max).coerceIn(0.0, 1.0)
    }

    fun cpu(part: SysPart<List<CpuCore>>, history: List<Double>): List<SysLine> {
        val cores = part.value.orEmpty()
        val out = mutableListOf(header("cpu", if (cores.isEmpty()) "" else "${cores.size} cores"))
        if (part.problem != null) return out + problem(part.problem)
        if (cores.isEmpty()) return out + dim("  reading...")

        val hasUsage = cores.any { it.usage != null }
        val load = cpuLoad(cores)
        val online = cores.count { it.online }
        out += stat("  ${if (hasUsage) "load" else "speed"} ${load?.let { pct(it) } ?: "--"}  on $online/${cores.size}")
        if (history.size > 1) out += SysLine("  " + spark(history.map { it * 100 }, 0.0, 100.0), SysLine.Kind.GOOD)
        cores.forEach { c ->
            val name = "  c${c.index}".padEnd(5)
            if (!c.online) {
                out += dim("$name offline")
                return@forEach
            }
            val f = c.usage ?: speed(c)
            val clock = c.curKhz?.let { cur -> "${ghz(cur)}/${c.maxKhz?.let { ghz(it) } ?: "?"}G" } ?: "--"
            out += row("$name${bar(f, 10)} $clock", f?.let(::level))
        }
        if (!hasUsage) out += dim("  load hidden: bar = clock")
        return out
    }

    /** kHz to GHz with two decimals: `1.80`. */
    fun ghz(khz: Long): String = fmt("%.2f", khz / 1_000_000.0)

    // -- mem ---------------------------------------------------------------

    fun mem(part: SysPart<MemInfo>): List<SysLine> {
        val out = mutableListOf(header("mem"))
        if (part.problem != null) return out + problem(part.problem)
        val m = part.value ?: return out + dim("  reading...")
        val used = (m.totalBytes - m.availBytes).coerceAtLeast(0)
        val f = if (m.totalBytes > 0) used.toDouble() / m.totalBytes else 0.0
        out += row("  ${bar(f, 18)} ${pct(f)}", level(f))
        out += stat("  used ${bytes(used)} of ${bytes(m.totalBytes)}")
        out += dim("  free ${bytes(m.availBytes)}${m.thresholdBytes?.let { "  kill<${bytes(it)}" } ?: ""}")
        if (m.low) out += problem("memory low")
        val swapTotal = m.swapTotalBytes
        if (swapTotal != null && swapTotal > 0) {
            val swapUsed = swapTotal - (m.swapFreeBytes ?: swapTotal)
            out += dim("  zram ${bytes(swapUsed)} of ${bytes(swapTotal)}")
        }
        return out
    }

    // -- disk --------------------------------------------------------------

    fun disk(part: SysPart<List<StorageVol>>): List<SysLine> {
        val out = mutableListOf(header("disk"))
        if (part.problem != null) return out + problem(part.problem)
        val vols = part.value ?: return out + dim("  reading...")
        if (vols.isEmpty()) return out + dim("  no storage found")
        vols.forEach { v ->
            val used = (v.totalBytes - v.freeBytes).coerceAtLeast(0)
            val f = if (v.totalBytes > 0) used.toDouble() / v.totalBytes else 0.0
            out += row("  ${v.name.take(4).padEnd(5)}${bar(f, 13)} ${pct(f)}", level(f))
            out += dim("       ${bytes(v.freeBytes)} free of ${bytes(v.totalBytes)}")
        }
        return out
    }

    // -- temp --------------------------------------------------------------

    fun temp(s: SysSnapshot): List<SysLine> {
        val out = mutableListOf(header("temp"))
        s.thermalStatus?.let { out += SysLine(fit("  status   $it"), if (it == "none" || it == "light") SysLine.Kind.STAT else SysLine.Kind.PROBLEM) }
        s.thermalHeadroom?.let { h -> out += row("  headroom ${bar(h, 10)} ${fmt("%.2f", h)}", level(h)) }
        s.battery.value?.celsius?.let { out += row("  ${"battery".padEnd(9)}${celsius(it)}", heat(it)) }
        val zones = s.zones.value.orEmpty()
        zones.forEach { z -> out += row("  ${z.name.take(9).padEnd(9)}${celsius(z.celsius)}", heat(z.celsius)) }
        if (zones.isEmpty()) {
            out += if (s.zones.problem != null) dim("  ${s.zones.problem}") else dim("  cpu zones: reading...")
        }
        return out
    }

    fun celsius(c: Double): String = fmt("%.1fC", c)

    /** 0 to 4 for a phone part's temperature. */
    private fun heat(c: Double): Int = when {
        c >= 55 -> 4
        c >= 45 -> 3
        c >= 40 -> 2
        c >= 35 -> 1
        else -> 0
    }

    /**
     * Thermal zone names cut down to fit: `mtktscpu` to `cpu`,
     * `soc_max` to `soc`, `battery` stays. Unknown names pass through.
     */
    fun zoneName(type: String): String {
        val t = type.lowercase().removePrefix("mtkts").removeSuffix("-thermal").removeSuffix("_therm")
        return when {
            t.startsWith("cpu") || t.contains("cpu") -> "cpu"
            t.startsWith("gpu") || t.contains("gpu") -> "gpu"
            t.startsWith("soc") -> "soc"
            t.startsWith("bat") -> "battery"
            t.startsWith("pmic") -> "pmic"
            t.contains("ap") -> "ap"
            t.contains("skin") || t.contains("board") -> "skin"
            else -> t
        }
    }

    /**
     * One reading per kind of zone, the hottest, sorted by name, dropping
     * values that are plainly not temperatures.
     */
    fun zones(raw: List<ThermalZone>): List<ThermalZone> =
        raw.filter { it.celsius in -30.0..150.0 && it.celsius != 0.0 }
            .groupBy { zoneName(it.name) }
            .map { (name, zs) -> ThermalZone(name, zs.maxOf { it.celsius }) }
            .sortedBy { it.name }

    /** Kernel temperature files give millidegrees on most phones, degrees on a few. */
    fun zoneCelsius(raw: Long): Double = if (abs(raw) >= 1000) raw / 1000.0 else raw.toDouble()

    // -- battery -----------------------------------------------------------

    /**
     * Battery current in mA, positive while charging. Phones disagree on both
     * the unit (µA or mA) and the sign, so the size decides the unit and the
     * charging status decides the sign.
     */
    fun currentMa(b: BatteryInfo): Int? {
        val raw = b.currentRaw ?: return null
        if (raw == 0 || raw == Int.MIN_VALUE) return null
        val ma = if (abs(raw) > 20_000) (raw / 1000.0).roundToInt() else raw
        return when (b.status) {
            ChargeStatus.CHARGING -> abs(ma)
            ChargeStatus.DISCHARGING, ChargeStatus.NOT_CHARGING -> -abs(ma)
            else -> ma
        }
    }

    /** Full capacity worked out from the charge counter and the percentage, in mAh. */
    fun estimatedFullMah(b: BatteryInfo): Int? {
        val counter = b.chargeCounterUah ?: return null
        if (counter <= 0 || b.percent < 10) return null
        return (counter / 1000.0 / (b.percent / 100.0)).roundToInt()
    }

    fun battery(part: SysPart<BatteryInfo>, history: List<Int>): List<SysLine> {
        val b = part.value
        val out = mutableListOf(header("batt", b?.let { "${it.percent}%" } ?: ""))
        if (part.problem != null) return out + problem(part.problem)
        if (b == null) return out + dim("  reading...")
        val f = b.percent / 100.0
        out += row("  ${bar(f, 18)} ${b.percent}%", (4 - level(f)).coerceIn(0, 4))

        val ma = currentMa(b)
        val watts = if (ma != null && b.millivolts != null) abs(ma) * b.millivolts / 1_000_000.0 else null
        val state = listOfNotNull(b.status.word, b.plug?.takeIf { b.status != ChargeStatus.DISCHARGING })
        out += SysLine(fit("  ${state.joinToString(" ")}"), if (b.status == ChargeStatus.CHARGING || b.status == ChargeStatus.FULL) SysLine.Kind.GOOD else SysLine.Kind.STAT)
        if (ma != null) {
            out += stat("  ${if (ma > 0) "+" else ""}${ma}mA${watts?.let { fmt("  %.2fW", it) } ?: ""}")
        } else {
            out += dim("  current: not reported")
        }
        if (history.size > 1) {
            val lo = minOf(0, history.min()).toDouble()
            val hi = maxOf(0, history.max()).toDouble()
            out += SysLine("  " + spark(history.map { it.toDouble() }, lo, hi), SysLine.Kind.GOOD)
        }
        b.chargeTimeLeftMs?.takeIf { it > 0 && b.status == ChargeStatus.CHARGING }?.let {
            out += dim("  full in ${formatDuration(((it / 60_000.0).roundToLong() * 60).toInt()).ifEmpty { "<1m" }}")
        }
        if (ma != null && ma < 0 && b.chargeCounterUah != null && b.chargeCounterUah > 0) {
            val hours = b.chargeCounterUah / 1000.0 / -ma
            out += dim("  empty in ~${formatDuration(((hours * 60).roundToLong() * 60).toInt()).ifEmpty { "<1m" }} at this rate")
        }
        out += dim("  " + listOfNotNull(b.millivolts?.let { fmt("%.2fV", it / 1000.0) }, b.celsius?.let(::celsius), b.technology).joinToString("  "))
        val health = listOfNotNull(b.health?.let { "health $it" }, b.cycles?.let { "cycles $it" })
        if (health.isNotEmpty()) out += SysLine(fit("  ${health.joinToString("  ")}"), if (b.health == null || b.health == "good") SysLine.Kind.STAT else SysLine.Kind.PROBLEM)
        val full = estimatedFullMah(b)
        when {
            full != null && b.designMah != null && b.designMah > 0 ->
                out += row("  cap ~$full/${b.designMah}mAh ${pct(full.toDouble() / b.designMah)}")
            full != null -> out += row("  cap ~${full}mAh")
            b.designMah != null -> out += row("  rated ${b.designMah}mAh")
        }
        return out
    }

    // -- helpers -----------------------------------------------------------

    /** Numbers always with a dot, whatever the phone's language. */
    private fun fmt(pattern: String, vararg args: Any): String = String.format(Locale.ROOT, pattern, *args)

    /** `[#####.....]`, [width] cells inside the brackets. Null draws an empty bar. */
    fun bar(fraction: Double?, width: Int): String {
        val n = fraction?.let { (it.coerceIn(0.0, 1.0) * width).roundToInt() } ?: 0
        return "[" + "#".repeat(n) + ".".repeat(width - n) + "]"
    }

    /** 0 to 4 for a 0 to 1 fraction where higher is busier. */
    fun level(fraction: Double): Int = when {
        fraction >= 0.9 -> 4
        fraction >= 0.75 -> 3
        fraction >= 0.5 -> 2
        fraction >= 0.25 -> 1
        else -> 0
    }

    fun pct(fraction: Double): String = "${(fraction * 100).roundToInt()}%"

    /** Bytes as `512M`, `3.7G`, `118G`. */
    fun bytes(b: Long): String {
        val gb = b / 1_073_741_824.0
        val mb = b / 1_048_576.0
        return when {
            gb >= 100 -> "${gb.roundToInt()}G"
            gb >= 1 -> fmt("%.1fG", gb)
            else -> "${mb.roundToInt()}M"
        }
    }

    /** One ASCII character per value, from `_` at [min] to `@` at [max]. */
    fun spark(values: List<Double>, min: Double, max: Double): String {
        val span = (max - min).takeIf { it > 0 } ?: 1.0
        return values.joinToString("") { v ->
            val i = (((v - min) / span).coerceIn(0.0, 1.0) * (RAMP.length - 1)).roundToInt()
            RAMP[i].toString()
        }
    }
}
