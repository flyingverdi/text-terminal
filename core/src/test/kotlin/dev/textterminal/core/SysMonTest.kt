package dev.textterminal.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SysMonTest {
    private val g = 1_073_741_824L

    private val cores = listOf(
        CpuCore(0, curKhz = 500_000, minKhz = 500_000, maxKhz = 2_000_000),
        CpuCore(1, curKhz = 2_000_000, minKhz = 500_000, maxKhz = 2_000_000),
        CpuCore(2, online = false),
        CpuCore(3, curKhz = 1_100_000, maxKhz = 2_200_000),
    )

    private val battery = BatteryInfo(
        percent = 80, status = ChargeStatus.CHARGING, plug = "usb", health = "good", celsius = 31.5,
        millivolts = 4200, currentRaw = 850_000, chargeCounterUah = 1_600_000, cycles = 112,
        technology = "Li-ion", designMah = 2000, chargeTimeLeftMs = 42 * 60_000L,
    )

    private val snapshot = SysSnapshot(
        info = SysInfo("Jelly Star", "13", "MT6789", "5.10.198-android12-9", 3 * 86400 + 4 * 3600 + 12 * 60),
        cores = SysPart(cores),
        mem = SysPart(MemInfo(6 * g, 2 * g, g / 4, swapTotalBytes = 3 * g, swapFreeBytes = 2 * g)),
        storage = SysPart(listOf(StorageVol("data", 118 * g, 61 * g))),
        thermalStatus = "none",
        thermalHeadroom = 0.42,
        zones = SysPart(listOf(ThermalZone("cpu", 48.0))),
        battery = SysPart(battery),
        cpuHistory = listOf(0.1, 0.5, 1.0),
        currentHistory = listOf(-300, 0, 850),
    )

    @Test
    fun everyLineFitsTheScreen() {
        val all = SysFormat.lines(snapshot) + SysFormat.lines(SysSnapshot()) +
            SysFormat.lines(SysSnapshot(cores = SysPart(problem = "cpu files hidden"), battery = SysPart(BatteryInfo(5))))
        all.forEach { assertTrue(it.text.length <= SysFormat.WIDTH, "too wide: '${it.text}'") }
        // A preview for reading the layout by eye.
        File("build/sysmon-preview.txt").apply { parentFile.mkdirs() }.writeText(SysFormat.lines(snapshot).joinToString("\n") { it.text })
    }

    @Test
    fun summaryShowsPhoneAndUptime() {
        val text = SysFormat.lines(snapshot).map { it.text }
        assertEquals("-- sys ---------------------", text[0])
        assertEquals("  Jelly Star  android 13", text[1])
        assertEquals("  up 3d 04:12  MT6789", text[2])
        assertEquals("  linux 5.10.198", text[3])
    }

    @Test
    fun oneSectionHasNoSummary() {
        val text = SysFormat.lines(snapshot, setOf(SysSection.MEM)).map { it.text }
        assertEquals("-- mem ---------------------", text[0])
        assertEquals("  [############......] 67%", text[1])
        assertEquals("  used 4.0G of 6.0G", text[2])
        assertEquals("  free 2.0G  kill<256M", text[3])
        assertEquals("  zram 1.0G of 3.0G", text[4])
    }

    @Test
    fun cpuShowsClockBarsWhenLoadIsHidden() {
        val text = SysFormat.cpu(SysPart(cores), emptyList()).map { it.text }
        assertEquals("-- cpu 4 cores -------------", text[0])
        // (0.25 + 1 + 0 + 0.5) / 4 cores
        assertEquals("  speed 44%  on 3/4", text[1])
        assertEquals("  c0 [###.......] 0.50/2.00G", text[2])
        assertEquals("  c1 [##########] 2.00/2.00G", text[3])
        assertEquals("  c2  offline", text[4])
        assertEquals("  c3 [#####.....] 1.10/2.20G", text[5])
        assertEquals("  load hidden: bar = clock", text.last())
    }

    @Test
    fun cpuUsesRealLoadWhenReadable() {
        val busy = listOf(CpuCore(0, usage = 0.5), CpuCore(1, usage = 1.0))
        assertEquals(0.75, SysFormat.cpuLoad(busy))
        assertEquals("  load 75%  on 2/2", SysFormat.cpu(SysPart(busy), emptyList())[1].text)
        assertNull(SysFormat.cpuLoad(listOf(CpuCore(0))))
    }

    @Test
    fun batteryWhileCharging() {
        val text = SysFormat.battery(SysPart(battery), listOf(-300, 0, 850)).map { it.text }
        assertEquals("-- batt 80% ----------------", text[0])
        assertEquals("  [##############....] 80%", text[1])
        assertEquals("  charging usb", text[2])
        assertEquals("  +850mA  3.57W", text[3])
        assertEquals("  _:@", text[4])
        assertEquals("  full in 42m", text[5])
        assertEquals("  4.20V  31.5C  Li-ion", text[6])
        assertEquals("  health good  cycles 112", text[7])
        assertEquals("  cap ~2000/2000mAh 100%", text[8])
    }

    @Test
    fun batteryOnBatteryEstimatesTimeLeft() {
        val b = BatteryInfo(50, ChargeStatus.DISCHARGING, plug = "usb", currentRaw = 250, chargeCounterUah = 1_000_000)
        val text = SysFormat.battery(SysPart(b), emptyList()).map { it.text }
        assertEquals("  on battery", text[2])
        assertEquals("  -250mA", text[3])
        assertEquals("  empty in ~4h at this rate", text[4])
        assertEquals("  cap ~2000mAh", text.last())
    }

    @Test
    fun currentUnitAndSignAreNormalised() {
        assertEquals(850, SysFormat.currentMa(BatteryInfo(50, ChargeStatus.CHARGING, currentRaw = -850_000)))
        assertEquals(-400, SysFormat.currentMa(BatteryInfo(50, ChargeStatus.DISCHARGING, currentRaw = 400)))
        assertEquals(-120, SysFormat.currentMa(BatteryInfo(50, currentRaw = -120_000)))
        assertNull(SysFormat.currentMa(BatteryInfo(50, currentRaw = 0)))
        assertNull(SysFormat.currentMa(BatteryInfo(50, currentRaw = Int.MIN_VALUE)))
    }

    @Test
    fun thermalZonesAreNamedAndDeduplicated() {
        val raw = listOf(
            ThermalZone("mtktscpu", 47.0), ThermalZone("cpu-big-thermal", 52.5), ThermalZone("battery", 31.0),
            ThermalZone("gpu0", 44.0), ThermalZone("bogus", 0.0), ThermalZone("broken", 999.0),
        )
        assertEquals(listOf(ThermalZone("battery", 31.0), ThermalZone("cpu", 52.5), ThermalZone("gpu", 44.0)), SysFormat.zones(raw))
        assertEquals(48.5, SysFormat.zoneCelsius(48500))
        assertEquals(48.0, SysFormat.zoneCelsius(48))
    }

    @Test
    fun tempShowsStatusHeadroomAndZones() {
        val text = SysFormat.temp(snapshot).map { it.text }
        assertEquals("  status   none", text[1])
        assertEquals("  headroom [####......] 0.42", text[2])
        assertEquals("  battery  31.5C", text[3])
        assertEquals("  cpu      48.0C", text[4])
        val hidden = SysFormat.temp(SysSnapshot(zones = SysPart(problem = "zones hidden"))).map { it.text }
        assertEquals("  zones hidden", hidden.last())
    }

    @Test
    fun diskShowsEachVolume() {
        val text = SysFormat.disk(snapshot.storage).map { it.text }
        assertEquals("  data [######.......] 48%", text[1])
        assertEquals("       61.0G free of 118G", text[2])
    }

    @Test
    fun historyKeepsTheLastSamples() {
        val h = SysHistory(size = 2)
        repeat(3) { h.add(snapshot) }
        val s = h.add(snapshot.copy(battery = SysPart(battery.copy(currentRaw = 100_000))))
        assertEquals(2, s.cpuHistory.size)
        assertEquals(listOf(850, 100), s.currentHistory)
    }

    @Test
    fun helpers() {
        assertEquals("[#####.....]", SysFormat.bar(0.5, 10))
        assertEquals("[..........]", SysFormat.bar(null, 10))
        assertEquals("512M", SysFormat.bytes(512L * 1_048_576))
        assertEquals("_%@", SysFormat.spark(listOf(0.0, 90.0, 100.0), 0.0, 100.0))
        assertEquals("04:12", SysFormat.uptime(4 * 3600 + 12 * 60L))
    }
}
