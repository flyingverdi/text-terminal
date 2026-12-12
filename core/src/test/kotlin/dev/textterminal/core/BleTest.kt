package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BleTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /** One AD structure: length, type, data. */
    private fun ad(type: Int, vararg data: Int) = intArrayOf(data.size + 1, type) + data

    private fun advert(vararg structures: IntArray) = BleAdvert.parse(bytes(*structures.reduce(IntArray::plus)))

    private val buds = advert(
        ad(0x01, 0x06),
        ad(0x09, *"Pixel Buds Pro".map { it.code }.toIntArray()),
        ad(0x03, 0x2C, 0xFE, 0x0F, 0x18),
        ad(0x16, 0x2C, 0xFE, 0x00, 0x01, 0x02),
        ad(0x0A, 0xF8),
    )

    /** An AirTag away from its owner: Find My type 0x12, 25 bytes. */
    private val airTagAway = advert(ad(0xFF, 0x4C, 0x00, 0x12, 0x19, 0x10, *IntArray(24) { it }))
    private val airTagHome = advert(ad(0xFF, 0x4C, 0x00, 0x12, 0x02, 0x00, 0x01))
    private val smartTag = advert(ad(0x16, 0x5A, 0xFD, 0x01, 0x02))
    private val tile = advert(ad(0x03, 0xED, 0xFE))
    private val findHub = advert(ad(0x16, 0xAA, 0xFE, 0x41, 0x00))

    @Test
    fun parsesTheCommonStructures() {
        assertEquals("Pixel Buds Pro", buds.name)
        assertEquals(6, buds.flags)
        assertEquals(-8, buds.txPower)
        assertEquals(listOf("FE2C", "180F"), buds.services)
        assertEquals(mapOf("FE2C" to listOf(0, 1, 2)), buds.serviceData)
    }

    @Test
    fun malformedBytesStopQuietly() {
        val a = BleAdvert.parse(bytes(0x02, 0x01, 0x06, 0x09, 0xFF, 0x4C))
        assertEquals(6, a.flags)
        assertTrue(a.manufacturer.isEmpty())
        assertEquals(BleAdvert(), BleAdvert.parse(ByteArray(0)))
        assertEquals(BleAdvert(), BleAdvert.parse(bytes(0, 0, 0)))
    }

    @Test
    fun uuidsOnTheBluetoothBaseBecomeShort() {
        val base = listOf(0xFB, 0x34, 0x9B, 0x5F, 0x80, 0x00, 0x00, 0x80, 0x00, 0x10, 0x00, 0x00, 0x0D, 0x18, 0x00, 0x00)
        assertEquals("180D", BleAdvert.uuid(base))
        val custom = (1..16).toList()
        assertEquals("100f0e0d-0c0b-0a09-0807-060504030201", BleAdvert.uuid(custom))
    }

    @Test
    fun identifiesMakersAndKinds() {
        assertEquals(BleIdentity("Google", "FastPair"), BleIdentify.identify(buds))
        assertEquals("AirPods", BleIdentify.identify(advert(ad(0xFF, 0x4C, 0x00, 0x07, 0x19, 0x01))).kind)
        assertEquals("SwiftPair", BleIdentify.identify(advert(ad(0xFF, 0x06, 0x00, 0x03, 0x00))).kind)
        assertEquals(BleIdentity("co 1234", null), BleIdentify.identify(advert(ad(0xFF, 0x34, 0x12, 0x00))))
        assertEquals("watch", BleIdentify.identify(advert(ad(0x19, 0xC1, 0x00))).kind)
        assertEquals("HeartRate", BleIdentify.identify(advert(ad(0x03, 0x00, 0x18, 0x0D, 0x18))).kind)
    }

    @Test
    fun detectsTrackers() {
        assertEquals(BleIdentity("Apple", "Find My", TrackerType.FIND_MY, away = true), BleIdentify.identify(airTagAway))
        assertEquals(false, BleIdentify.identify(airTagHome).away)
        assertEquals(TrackerType.SMART_TAG, BleIdentify.identify(smartTag).tracker)
        assertEquals(TrackerType.TILE, BleIdentify.identify(tile).tracker)
        assertEquals(TrackerType.FIND_HUB, BleIdentify.identify(findHub).tracker)
        assertEquals(TrackerType.DULT, BleIdentify.identify(advert(ad(0x16, 0xB2, 0xFC, 0x01))).tracker)
        assertNull(BleIdentify.identify(buds).tracker)
        assertNull(BleIdentify.identify(advert(ad(0x16, 0xAA, 0xFE, 0x10, 0x00, 0x01))).tracker)
    }

    @Test
    fun readsBeacons() {
        val ib = advert(ad(0xFF, 0x4C, 0x00, 0x02, 0x15, *IntArray(16) { 0x11 * (it % 16) }, 0x00, 0x01, 0x00, 0x02, 0xC5))
        assertEquals("iBeacon", BleIdentify.identify(ib).kind)
        val b = BleIdentify.iBeacon(ib)!!
        assertEquals(1, b.major)
        assertEquals(2, b.minor)
        assertEquals(-59, b.power)
        assertEquals("00112233-4455-6677-8899-aabbccddeeff", b.uuid)
        // At the 1 m power the distance is 1 m; 20 dB weaker is 10 m.
        assertEquals(1.0, BleIdentify.distanceMeters(BleDevice("a", -59, ib))!!, 0.01)
        assertEquals(10.0, BleIdentify.distanceMeters(BleDevice("a", -79, ib))!!, 0.01)

        val url = advert(ad(0x16, 0xAA, 0xFE, 0x10, 0xEB, 0x03, *"example".map { it.code }.toIntArray(), 0x00))
        assertEquals("https://example.com/", BleIdentify.eddystoneUrl(url))
    }

    private val now = 20 * 60_000L

    private val snapshot = BleSnapshot(
        devices = listOf(
            BleDevice("00:11:22:33:44:55", -52, buds, firstSeenMs = now - 30_000, lastSeenMs = now, heard = 300),
            BleDevice("4C:11:22:33:9A:1F", -90, BleAdvert(), connectable = false, firstSeenMs = now - 5_000, lastSeenMs = now),
            BleDevice("D0:01:02:03:04:05", -61, airTagAway, firstSeenMs = now - 14 * 60_000, lastSeenMs = now),
            BleDevice("D1:01:02:03:04:05", -70, airTagHome, firstSeenMs = 0, lastSeenMs = now),
        ),
        nowMs = now,
    )

    private fun texts(lines: List<BleLine>) = lines.map { it.text }

    @Test
    fun everyLineFitsTheScreen() {
        val wild = snapshot.copy(
            devices = snapshot.devices + BleDevice(
                "AA:BB:CC:DD:EE:FF", -127,
                advert(ad(0x09, *IntArray(29) { 'x'.code }), ad(0x07, *IntArray(16) { it }), ad(0xFF, 0xFF, 0xFF, *IntArray(20) { 0xFF })),
                firstSeenMs = -100L * 3600_000,
            ),
        )
        val all = BleFormat.list(wild) + BleFormat.list(wild, trackersOnly = true) +
            wild.devices.flatMap { BleFormat.detail(it, now) }
        all.forEach { assertTrue(it.text.length <= BleFormat.WIDTH, "too wide (${it.text.length}): '${it.text}'") }
    }

    @Test
    fun listShowsStatsTrackersThenDevices() {
        val lines = texts(BleFormat.list(snapshot))
        assertEquals("-- ble 4 " + "-".repeat(19), lines[0])
        assertEquals("  near 1  named 1  trk 2", lines[1])
        assertEquals("  Apple 2  Google 1", lines[2])
        assertTrue("!Find My away       -61 ###." in lines, lines.joinToString("\n"))
        assertTrue("! with you 14m. yours?" in lines)
        assertTrue(" Find My home       -70 ##.." in lines)
        assertTrue(" Pixel Buds Pro     -52 ####" in lines)
        assertTrue("   Google FastPair Battery" in lines)
        assertTrue(" 4C:..:9A:1F        -90 ...." in lines)
        assertTrue("   beacon" in lines)
        assertTrue(lines.indexOf("-- trackers 2 " + "-".repeat(14)) < lines.indexOf("-- devices " + "-".repeat(17)))
    }

    @Test
    fun ownersTagAndNewTagsAreNotWarnedAbout() {
        val ids = snapshot.devices.map { it to BleIdentify.identify(it.advert) }
        assertEquals(listOf(false, false, true, false), ids.map { (d, id) -> BleFormat.following(d, id, now) })
        val fresh = snapshot.devices[2].copy(firstSeenMs = now - 60_000)
        assertFalse(BleFormat.following(fresh, BleIdentify.identify(fresh.advert), now))
    }

    @Test
    fun trackerTabShowsOnlyTrackers() {
        val lines = texts(BleFormat.list(snapshot, trackersOnly = true))
        assertEquals("-- trackers 2 ", lines[0].take(14))
        assertFalse(lines.any { "Pixel" in it })
        val none = texts(BleFormat.list(BleSnapshot(nowMs = now), trackersOnly = true))
        assertEquals("  none heard yet", none[1])
    }

    @Test
    fun rowsCarryTheirAddressForTapping() {
        val lines = BleFormat.list(snapshot)
        val buds = lines.filter { it.address == "00:11:22:33:44:55" }
        assertEquals(2, buds.size)
        assertEquals(4, buds[0].level)
    }

    @Test
    fun problemsAndEmptyScans() {
        assertEquals(listOf("-- ble " + "-".repeat(21), "  bluetooth is off"), texts(BleFormat.list(BleSnapshot(problem = "bluetooth is off"))))
        assertEquals(BleLine.Kind.PROBLEM, BleFormat.list(BleSnapshot(problem = "x"))[1].kind)
        assertEquals("  scanning...", texts(BleFormat.list(BleSnapshot()))[1])
    }

    @Test
    fun detailShowsEverything() {
        val lines = texts(BleFormat.detail(snapshot.devices[0], now))
        assertEquals("< back", lines[0])
        assertTrue(" addr  00:11:22:33:44:55" in lines)
        assertTrue(" maker Google" in lines)
        assertTrue(" kind  FastPair" in lines)
        assertTrue(" rssi  -52  best -52  ####" in lines)
        assertTrue(" tx    -8dBm  ~1.4m" in lines, lines.joinToString("\n"))
        assertTrue(" seen  30s  ads 300  10/s" in lines)
        assertTrue("  180F Battery" in lines)
        assertTrue("  FE2C FastPair  3B" in lines)
        assertTrue("  00 01 02" in lines)

        val tag = texts(BleFormat.detail(snapshot.devices[2], now))
        assertTrue(" track Find My (owner away)" in tag, tag.joinToString("\n"))
        assertTrue("! with you 14m. yours?" in tag)
        assertTrue("  12 19 10 00 01 02 03 04" in tag)
    }

    @Test
    fun spans() {
        assertEquals("40s", BleFormat.span(40_000))
        assertEquals("14m", BleFormat.span(14 * 60_000L))
        assertEquals("2h5m", BleFormat.span(125 * 60_000L))
        assertEquals("3h", BleFormat.span(180 * 60_000L))
    }
}
