package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NdefTest {
    private fun wk(type: String, payload: ByteArray) = NdefRecordData(NdefRecordData.TNF_WELL_KNOWN, type.toByteArray(), ByteArray(0), payload)

    @Test
    fun uriRecordsExpandTheirPrefix() {
        val r = wk("U", byteArrayOf(0x04) + "example.com/a".toByteArray())
        assertEquals(Ndef.Decoded("uri", listOf("https://example.com/a")), Ndef.decode(r))
        assertEquals("tel:+15551234", Ndef.uri(byteArrayOf(0x05) + "+15551234".toByteArray()))
        assertEquals("plain", Ndef.uri(byteArrayOf(0x00) + "plain".toByteArray()))
    }

    @Test
    fun textRecordsShowTheirLanguage() {
        val r = wk("T", byteArrayOf(0x02) + "en".toByteArray() + "hello".toByteArray())
        assertEquals(Ndef.Decoded("text en", listOf("hello")), Ndef.decode(r))
    }

    @Test
    fun parsesARawMessageAndSmartPosters() {
        // Two short records: U "https://a.io" and T "en" "hi".
        val msg = unhex("91 01 05 55 04 61 2E 69 6F") + unhex("51 01 05 54 02 65 6E 68 69")
        val records = Ndef.parseMessage(msg)
        assertEquals(2, records.size)
        assertEquals("https://a.io", Ndef.decode(records[0]).value.single())
        val poster = Ndef.decode(wk("Sp", msg))
        assertEquals("poster", poster.kind)
        assertEquals(listOf("uri:", "  https://a.io", "text en:", "  hi"), poster.value)
    }

    @Test
    fun truncatedMessagesKeepWhatWasRead() {
        val msg = unhex("91 01 05 55 04 61 2E 69 6F") + unhex("51 01 09 54 02")
        assertEquals(1, Ndef.parseMessage(msg).size)
    }

    @Test
    fun appRecordsMimeAndBinary() {
        val app = NdefRecordData(NdefRecordData.TNF_EXTERNAL, "android.com:pkg".toByteArray(), ByteArray(0), "com.example".toByteArray())
        assertEquals(Ndef.Decoded("app", listOf("com.example")), Ndef.decode(app))
        val mime = NdefRecordData(NdefRecordData.TNF_MIME, "text/plain".toByteArray(), ByteArray(0), "note".toByteArray())
        assertEquals(Ndef.Decoded("text/plain", listOf("note")), Ndef.decode(mime))
        assertEquals("00 FF 10", Ndef.payloadText(byteArrayOf(0, -1, 16)))
    }

    @Test
    fun wifiRecordsShowTheNetworkButNotTheKey() {
        val ssid = unhex("10 45 00 04") + "home".toByteArray()
        val auth = unhex("10 03 00 02 00 20")
        val key = unhex("10 27 00 08") + "secret12".toByteArray()
        val cred = ssid + auth + key
        val payload = unhex("10 0E") + byteArrayOf(0, cred.size.toByte()) + cred
        val r = NdefRecordData(NdefRecordData.TNF_MIME, "application/vnd.wfa.wsc".toByteArray(), ByteArray(0), payload)
        val d = Ndef.decode(r)
        assertEquals(listOf("ssid home", "auth wpa2", "key (8 chars, hidden)"), d.value)
        assertTrue(d.value.none { "secret" in it })
    }
}

class TlvTest {
    @Test
    fun readsPaymentAppsFromAPpseAnswer() {
        // 6F > A5 > BF0C > 61 (4F aid, 50 label, 87 priority), twice.
        val visa = unhex("61 13 4F 07 A0 00 00 00 03 10 10 50 05") + "DEBIT".toByteArray() + unhex("87 01 02")
        val mc = unhex("61 12 4F 07 A0 00 00 00 04 10 10 50 04") + "MAST".toByteArray() + unhex("87 01 01")
        val bf0c = unhex("BF 0C") + byteArrayOf((visa.size + mc.size).toByte()) + visa + mc
        val dfName = unhex("84 0E") + "2PAY.SYS.DDF01".toByteArray()
        val a5 = unhex("A5") + byteArrayOf(bf0c.size.toByte()) + bf0c
        val fci = unhex("6F") + byteArrayOf((dfName.size + a5.size).toByte()) + dfName + a5
        val apps = Tlv.ppseApps(fci)
        assertEquals(listOf(CardApp("A0000000041010", "MAST", 1), CardApp("A0000000031010", "DEBIT", 2)), apps)
        assertEquals("Visa", NfcChips.paymentScheme(apps[1].aid))
    }

    @Test
    fun junkDoesNotThrow() {
        assertEquals(emptyList(), Tlv.ppseApps(unhex("6F 20 84")))
        assertEquals(emptyList(), Tlv.parse(unhex("9F")))
    }
}

class NfcChipsTest {
    @Test
    fun namesNtagAndUltralightFromGetVersion() {
        assertEquals(NfcChips.Version("NTAG215", 135), NfcChips.fromVersion(unhex("00 04 04 02 01 00 11 03")))
        assertEquals(NfcChips.Version("NTAG213", 45), NfcChips.fromVersion(unhex("00 04 04 02 01 00 0F 03")))
        assertEquals(NfcChips.Version("Ultralight EV1 48B", 20), NfcChips.fromVersion(unhex("00 04 03 01 01 00 0B 03")))
        assertNull(NfcChips.fromVersion(unhex("00 04")))
    }

    @Test
    fun readsVicinityMemorySize() {
        // ICODE SLIX: DSFID, AFI and memory (28 blocks of 4 bytes) present.
        val r = unhex("00 0F 11 22 33 44 55 66 04 E0 00 00 1B 03 01")
        assertEquals(28 to 4, NfcChips.vicinityMemory(r))
        assertNull(NfcChips.vicinityMemory(unhex("00 03 11 22 33 44 55 66 04 E0 00 00")))
    }

    @Test
    fun guessesFromSak() {
        assertEquals("MIFARE Classic 1K", NfcChips.fromSak(0x08))
        assertNull(NfcChips.fromSak(0x77))
    }
}

class NfcFormatTest {
    private val ntag = NfcTag(
        uid = unhex("04 A2 3B 1C 5D 80 00"),
        techs = listOf("NfcA", "MifareUltralight", "Ndef"),
        chip = "NTAG215",
        details = listOf("atqa" to "0044", "sak" to "00"),
        ndef = NdefInfo(
            "org.nfcforum.ndef.type2", 496, writable = true, canLock = true,
            records = listOf(
                NdefRecordData(1, "U".toByteArray(), ByteArray(0), byteArrayOf(0x04) + "example.com/a/really/long/path/that/wraps".toByteArray()),
            ),
        ),
        memory = NfcMemory(
            "page",
            listOf(MemoryRow(0, unhex("04 A2 3B 95")), MemoryRow(4, unhex("03 2D D1 01")), MemoryRow(5, unhex("29 55 04 65")), MemoryRow(6, null)),
        ),
    )

    private fun texts(state: NfcState) = NfcFormat.lines(state).map { it.text }

    @Test
    fun everyLineFits() {
        val classic = NfcTag(
            uid = unhex("DE AD BE EF"), techs = listOf("NfcA", "MifareClassic"), chip = "MIFARE Classic 1K",
            memory = NfcMemory("block", listOf(MemoryRow(0, ByteArray(16) { it.toByte() }, group = "sector 0 key A"), MemoryRow(4, null, group = "sector 1 locked"))),
            apps = listOf(CardApp("A0000000031010", null)),
            problem = "card moved away before the read finished",
        )
        val long = NfcTag(uid = ByteArray(10) { 0x11 }, techs = listOf("NfcA", "IsoDep"))
        listOf(ntag, classic, long).forEach { tag ->
            NfcFormat.lines(NfcState(NfcStatus.READY, tag, 3)).forEach { assertTrue(it.text.length <= NfcFormat.WIDTH, "too wide: '${it.text}'") }
        }
    }

    @Test
    fun showsTheTag() {
        val lines = texts(NfcState(NfcStatus.READY, ntag, 1))
        assertEquals("  tap another card", lines[0])
        assertTrue("-- tag ---------------------" in lines)
        assertTrue("  NTAG215" in lines)
        assertTrue("  uid 04:A2:3B:1C:5D:80:00" in lines)
        assertTrue("  atqa 0044" in lines)
        assertTrue("  tech NfcA MifareUltralight" in lines && "    Ndef" in lines, lines.toString())
        assertTrue("  type 2 ~46/496 bytes" in lines, lines.toString())
        assertTrue("1 uri" in lines)
        assertTrue(lines.any { it.startsWith("  https://example.com/a/") })
        assertTrue(lines.any { it.endsWith("wraps") })
        assertTrue("-- memory 3/4 pages --------" in lines, lines.toString())
        assertTrue("000 04 A2 3B 95  ..;." in lines)
        assertTrue("004 03 2D D1 01  .-.." in lines)
        assertTrue("006 locked" in lines)
    }

    @Test
    fun longUidsDropTheColons() {
        assertEquals("11111111111111111111", NfcFormat.uid(ByteArray(10) { 0x11 }))
    }

    @Test
    fun sixteenByteBlocksSplitInTwo() {
        val rows = NfcFormat.memoryRow(MemoryRow(12, ByteArray(16) { it.toByte() }))
        assertEquals(listOf("012 00 01 02 03 04 05 06 07", "    08 09 0A 0B 0C 0D 0E 0F"), rows.map { it.text })
    }

    @Test
    fun statusLines() {
        assertEquals(listOf("  this phone has no NFC"), texts(NfcState(NfcStatus.MISSING)))
        assertEquals(NfcLine.Kind.PROBLEM, NfcFormat.lines(NfcState(NfcStatus.OFF)).first().kind)
        assertEquals(listOf("  hold a card to the back"), texts(NfcState()))
    }

    @Test
    fun wrapsAtSpaces() {
        assertEquals(listOf("one two", "three"), NfcFormat.wrapText("one two three", 9))
        assertEquals(listOf("abcdefgh", "ij"), NfcFormat.wrapText("abcdefghij", 8))
    }
}
