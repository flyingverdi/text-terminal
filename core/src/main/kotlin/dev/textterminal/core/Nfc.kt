package dev.textterminal.core

/**
 * The NFC Reader side app (`nfcview`): tap a card or tag to see what it is,
 * its ID and whatever data it gives up. The app reads the tag with Android's
 * NFC APIs into an [NfcTag]; parsing (NDEF, EMV TLV, chip versions) and
 * [NfcFormat] live here so they are tested without a phone.
 */

/** One NDEF record as stored on the tag. */
class NdefRecordData(val tnf: Int, val type: ByteArray, val id: ByteArray, val payload: ByteArray) {
    companion object {
        const val TNF_EMPTY = 0
        const val TNF_WELL_KNOWN = 1
        const val TNF_MIME = 2
        const val TNF_ABSOLUTE_URI = 3
        const val TNF_EXTERNAL = 4
        const val TNF_UNKNOWN = 5
        const val TNF_UNCHANGED = 6
    }
}

/** The tag's NDEF area. [type] is Android's name for it, such as `org.nfcforum.ndef.type2`. */
data class NdefInfo(
    val type: String,
    val maxSize: Int,
    val writable: Boolean,
    val canLock: Boolean,
    val records: List<NdefRecordData>,
)

/** One row of a memory dump: a page or block, or null [data] when it could not be read. [group] starts a sector. */
class MemoryRow(val index: Int, val data: ByteArray?, val group: String? = null)

/** What could be read of the tag's memory. [unit] is `page` or `block`. */
data class NfcMemory(val unit: String, val rows: List<MemoryRow>, val note: String? = null)

/** A payment or transit application found on an ISO-DEP card. */
data class CardApp(val aid: String, val label: String?, val priority: Int? = null)

/**
 * Everything read from one tap. [details] are short name/value pairs, such as
 * `atqa` to `0044`. [problem] says why the read stopped early, if it did.
 */
data class NfcTag(
    val uid: ByteArray,
    val techs: List<String>,
    val chip: String? = null,
    val details: List<Pair<String, String>> = emptyList(),
    val ndef: NdefInfo? = null,
    val memory: NfcMemory? = null,
    val apps: List<CardApp> = emptyList(),
    val problem: String? = null,
)

enum class NfcStatus {
    /** The phone has no NFC chip. */
    MISSING,

    /** NFC is turned off in settings. */
    OFF,

    /** Waiting for a tag. */
    READY,

    /** A tag is being read. */
    READING,
}

/** The screen's state: the reader's status, the last tag read and how many have been read since it opened. */
data class NfcState(val status: NfcStatus = NfcStatus.READY, val tag: NfcTag? = null, val count: Int = 0)

fun hex(bytes: ByteArray, separator: String = ""): String = bytes.joinToString(separator) { "%02X".format(it.toInt() and 0xFF) }

/** `4A6F` to bytes. Spaces are ignored. */
fun unhex(s: String): ByteArray = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/** Reads NDEF records and decodes the common kinds into words. */
object Ndef {
    /** NFC Forum URI prefixes, by the record's first byte. */
    private val URI_PREFIXES = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:", "ftp://anonymous:anonymous@",
        "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://", "ftp://", "dav://", "news:", "telnet://", "imap:",
        "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:", "btspp://", "btl2cap://", "btgoep://", "tcpobex://",
        "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )

    /** Parses a raw NDEF message (as found in a smart poster). Chunked records are not supported and end the parse. */
    fun parseMessage(bytes: ByteArray): List<NdefRecordData> {
        val out = mutableListOf<NdefRecordData>()
        var i = 0
        fun u8(): Int = bytes[i++].toInt() and 0xFF
        try {
            while (i < bytes.size) {
                val header = u8()
                val tnf = header and 0x07
                val short = header and 0x10 != 0
                val hasId = header and 0x08 != 0
                if (header and 0x20 != 0) break
                val typeLen = u8()
                val payloadLen = if (short) u8() else (u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8()
                val idLen = if (hasId) u8() else 0
                if (payloadLen < 0 || i + typeLen + idLen + payloadLen > bytes.size) break
                val type = bytes.copyOfRange(i, i + typeLen).also { i += typeLen }
                val id = bytes.copyOfRange(i, i + idLen).also { i += idLen }
                val payload = bytes.copyOfRange(i, i + payloadLen).also { i += payloadLen }
                out += NdefRecordData(tnf, type, id, payload)
                if (header and 0x40 != 0) break
            }
        } catch (_: IndexOutOfBoundsException) {
            // A truncated message: keep the records read so far.
        }
        return out
    }

    /** A decoded record: a short [kind] such as `uri` or `text en`, and its [value] lines. */
    data class Decoded(val kind: String, val value: List<String>)

    fun decode(r: NdefRecordData): Decoded {
        val type = String(r.type, Charsets.US_ASCII)
        return when (r.tnf) {
            NdefRecordData.TNF_EMPTY -> Decoded("empty", emptyList())
            NdefRecordData.TNF_WELL_KNOWN -> when (type) {
                "T" -> text(r.payload)
                "U" -> Decoded("uri", listOf(uri(r.payload)))
                "Sp" -> Decoded("poster", parseMessage(r.payload).flatMap { inner ->
                    val d = decode(inner)
                    listOf("${d.kind}:") + d.value.map { "  $it" }
                })
                else -> Decoded("nfc:$type", listOf(payloadText(r.payload)))
            }
            NdefRecordData.TNF_MIME -> when {
                type.equals("application/vnd.wfa.wsc", ignoreCase = true) -> Decoded("wifi", wifi(r.payload))
                else -> Decoded(type.lowercase(), listOf(payloadText(r.payload)))
            }
            NdefRecordData.TNF_ABSOLUTE_URI -> Decoded("uri", listOf(type))
            NdefRecordData.TNF_EXTERNAL -> when (type) {
                "android.com:pkg" -> Decoded("app", listOf(String(r.payload, Charsets.UTF_8)))
                else -> Decoded(type, listOf(payloadText(r.payload)))
            }
            else -> Decoded("tnf ${r.tnf}", listOf(payloadText(r.payload)))
        }
    }

    fun uri(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val prefix = URI_PREFIXES.getOrElse(payload[0].toInt() and 0xFF) { "" }
        return prefix + String(payload, 1, payload.size - 1, Charsets.UTF_8)
    }

    private fun text(payload: ByteArray): Decoded {
        if (payload.isEmpty()) return Decoded("text", listOf(""))
        val status = payload[0].toInt() and 0xFF
        val langLen = (status and 0x3F).coerceAtMost(payload.size - 1)
        val lang = String(payload, 1, langLen, Charsets.US_ASCII)
        val charset = if (status and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
        val body = String(payload, 1 + langLen, payload.size - 1 - langLen, charset)
        return Decoded(if (lang.isEmpty()) "text" else "text $lang", listOf(body))
    }

    /** The network name from a Wi-Fi Simple Config record. The key is not shown. */
    private fun wifi(payload: ByteArray): List<String> {
        val out = mutableListOf<String>()
        fun walk(b: ByteArray) {
            var i = 0
            while (i + 4 <= b.size) {
                val t = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
                val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
                if (i + 4 + len > b.size) return
                val v = b.copyOfRange(i + 4, i + 4 + len)
                when (t) {
                    0x100E -> walk(v) // credential
                    0x1045 -> out += "ssid ${String(v, Charsets.UTF_8)}"
                    0x1003 -> out += "auth ${wifiAuth(v)}"
                    0x1027 -> out += "key (${v.size} chars, hidden)"
                }
                i += 4 + len
            }
        }
        walk(payload)
        return out.ifEmpty { listOf(payloadText(payload)) }
    }

    private fun wifiAuth(v: ByteArray): String {
        val bits = v.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
        return when {
            bits and 0x0020 != 0 -> "wpa2"
            bits and 0x0002 != 0 -> "wpa"
            bits and 0x0001 != 0 -> "open"
            else -> "0x%04X".format(bits)
        }
    }

    /** UTF-8 text when it all prints, otherwise hex. */
    fun payloadText(payload: ByteArray): String {
        if (payload.isEmpty()) return "(empty)"
        val text = String(payload, Charsets.UTF_8)
        val printable = text.none { it == '�' || (it.isISOControl() && it != '\n' && it != '\t') }
        return if (printable) text else hex(payload, " ")
    }
}

/** BER-TLV, as used by EMV payment cards. */
object Tlv {
    data class Item(val tag: Int, val value: ByteArray, val children: List<Item>)

    fun parse(bytes: ByteArray): List<Item> {
        val out = mutableListOf<Item>()
        var i = 0
        while (i < bytes.size) {
            val first = bytes[i].toInt() and 0xFF
            if (first == 0x00 || first == 0xFF) { i++; continue }
            var tag = first
            i++
            if (first and 0x1F == 0x1F) {
                do {
                    if (i >= bytes.size) return out
                    val b = bytes[i++].toInt() and 0xFF
                    tag = (tag shl 8) or b
                } while (b and 0x80 != 0)
            }
            if (i >= bytes.size) return out
            var len = bytes[i++].toInt() and 0xFF
            if (len and 0x80 != 0) {
                val n = len and 0x7F
                if (n > 3 || i + n > bytes.size) return out
                len = 0
                repeat(n) { len = (len shl 8) or (bytes[i++].toInt() and 0xFF) }
            }
            if (i + len > bytes.size) return out
            val value = bytes.copyOfRange(i, i + len)
            i += len
            // Bit 6 of a tag's first byte marks a constructed value: more TLVs inside.
            out += Item(tag, value, if (first and 0x20 != 0) parse(value) else emptyList())
        }
        return out
    }

    fun flatten(items: List<Item>): List<Item> = items.flatMap { listOf(it) + flatten(it.children) }

    /** The apps in a PPSE (`2PAY.SYS.DDF01`) answer: each `61` entry's AID, label and priority. */
    fun ppseApps(response: ByteArray): List<CardApp> =
        flatten(parse(response)).filter { it.tag == 0x61 }.mapNotNull { entry ->
            val aid = entry.children.firstOrNull { it.tag == 0x4F } ?: return@mapNotNull null
            val label = entry.children.firstOrNull { it.tag == 0x50 }?.let { String(it.value, Charsets.US_ASCII).trim() }
            val priority = entry.children.firstOrNull { it.tag == 0x87 }?.value?.firstOrNull()?.let { it.toInt() and 0x0F }
            CardApp(hex(aid.value), label, priority)
        }.sortedBy { it.priority ?: Int.MAX_VALUE }
}

/** Names chips from what they answer. */
object NfcChips {
    /** Pages per chip, from the storage byte of an NXP GET_VERSION answer. */
    data class Version(val name: String, val pages: Int?)

    /**
     * Decodes the 8-byte answer to GET_VERSION (`60`) that NTAG and
     * Ultralight EV1 chips give. Null if it is not one of those.
     */
    fun fromVersion(v: ByteArray?): Version? {
        if (v == null || v.size < 8) return null
        val vendor = v[1].toInt() and 0xFF
        val type = v[2].toInt() and 0xFF
        val storage = v[6].toInt() and 0xFF
        if (vendor != 0x04) return Version("vendor %02X chip".format(vendor), null)
        return when (type) {
            0x04 -> when (storage) {
                0x0B -> Version("NTAG210", 20)
                0x0E -> Version("NTAG212", 41)
                0x0F -> Version("NTAG213", 45)
                0x11 -> Version("NTAG215", 135)
                0x13 -> Version("NTAG216", 231)
                else -> Version("NTAG", null)
            }
            0x03 -> when (storage) {
                0x0B -> Version("Ultralight EV1 48B", 20)
                0x0E -> Version("Ultralight EV1 128B", 41)
                0x0F -> Version("Ultralight Nano", 14)
                else -> Version("Ultralight EV1", null)
            }
            else -> Version("NXP type %02X".format(type), null)
        }
    }

    /** A best guess at the chip from an ISO 14443-A SAK byte. */
    fun fromSak(sak: Int): String? = when (sak) {
        0x00 -> "Ultralight/NTAG"
        0x08 -> "MIFARE Classic 1K"
        0x09 -> "MIFARE Mini"
        0x10, 0x11 -> "MIFARE Plus"
        0x18 -> "MIFARE Classic 4K"
        0x20 -> "ISO 14443-4 card"
        0x28 -> "SmartMX + Classic 1K"
        0x38 -> "SmartMX + Classic 4K"
        else -> null
    }

    /** ISO 15693 chip makers, from the second byte of the UID (most significant first). */
    fun vicinityMaker(code: Int): String? = when (code) {
        0x02 -> "ST"
        0x04 -> "NXP"
        0x05 -> "Infineon"
        0x07 -> "TI"
        0x16 -> "EM Micro"
        else -> null
    }

    /**
     * Block count and size from an ISO 15693 GET SYSTEM INFO (`2B`) answer:
     * flags, info flags, 8-byte UID, then DSFID, AFI and memory size when
     * their info bits are set. Null if the answer has no memory size.
     */
    fun vicinityMemory(r: ByteArray?): Pair<Int, Int>? {
        if (r == null || r.size < 10 || r[0].toInt() and 0x01 != 0) return null
        val info = r[1].toInt()
        var i = 10
        if (info and 0x01 != 0) i++
        if (info and 0x02 != 0) i++
        if (info and 0x04 == 0 || i + 2 > r.size) return null
        return ((r[i].toInt() and 0xFF) + 1) to ((r[i + 1].toInt() and 0x1F) + 1)
    }

    /** Well-known payment AIDs, by prefix. */
    fun paymentScheme(aid: String): String? = when {
        aid.startsWith("A000000003") -> "Visa"
        aid.startsWith("A000000004") -> "Mastercard"
        aid.startsWith("A000000025") -> "Amex"
        aid.startsWith("A000000152") -> "Discover"
        aid.startsWith("A000000065") -> "JCB"
        aid.startsWith("A000000333") -> "UnionPay"
        aid.startsWith("A000000277") -> "Interac"
        else -> null
    }
}

/** One line of the NFC screen, coloured by [kind] like the signal screen. */
data class NfcLine(val text: String, val kind: Kind) {
    enum class Kind { HEADER, COLUMNS, STAT, ROW, DIM, PROBLEM, VALUE }
}

object NfcFormat {
    /** Every line fits the Jelly Star's screen at 12sp, like `hack` and `sigview`. */
    const val WIDTH = 28

    fun lines(state: NfcState): List<NfcLine> {
        val out = mutableListOf<NfcLine>()
        out += when (state.status) {
            NfcStatus.MISSING -> problem("this phone has no NFC")
            NfcStatus.OFF -> problem("NFC is off: tap to turn on")
            NfcStatus.READING -> NfcLine("  reading... hold still", NfcLine.Kind.STAT)
            NfcStatus.READY -> NfcLine(
                if (state.tag == null) "  hold a card to the back" else "  tap another card",
                NfcLine.Kind.DIM,
            )
        }
        if (state.count > 0) out += NfcLine("  read this session: ${state.count}", NfcLine.Kind.DIM)
        state.tag?.let { out += BLANK; out += tag(it) }
        return out
    }

    private val BLANK = NfcLine("", NfcLine.Kind.DIM)

    private fun problem(text: String) = NfcLine(fit("  $text"), NfcLine.Kind.PROBLEM)

    /** `-- tag ---------------------` filling [WIDTH]. */
    fun header(title: String): NfcLine = NfcLine("-- $title ".padEnd(WIDTH, '-').take(WIDTH), NfcLine.Kind.HEADER)

    fun tag(t: NfcTag): List<NfcLine> {
        val out = mutableListOf(header("tag"))
        t.chip?.let { out += wrap(it, NfcLine.Kind.VALUE) }
        out += labelled("uid", uid(t.uid), NfcLine.Kind.STAT)
        out += NfcLine("  ${t.uid.size} bytes", NfcLine.Kind.DIM)
        t.details.forEach { (name, value) -> out += labelled(name, value, NfcLine.Kind.ROW) }
        out += labelled("tech", t.techs.joinToString(" "), NfcLine.Kind.DIM)
        t.problem?.let { out += wrap(it, NfcLine.Kind.PROBLEM) }

        t.ndef?.let { out += BLANK; out += ndef(it) }
        if (t.apps.isNotEmpty()) { out += BLANK; out += apps(t.apps) }
        t.memory?.let { out += BLANK; out += memory(it) }
        return out
    }

    /** `04:A2:3B:1C:5D:80:00` when it fits, otherwise plain hex. */
    fun uid(bytes: ByteArray): String {
        val colons = hex(bytes, ":")
        return if (colons.length <= WIDTH - 7) colons else hex(bytes)
    }

    fun ndef(n: NdefInfo): List<NfcLine> {
        val out = mutableListOf(header("ndef ${n.records.size}"))
        val used = n.records.sumOf { it.type.size + it.id.size + it.payload.size + 3 }
        out += NfcLine(fit("  ${shortType(n.type)} ~$used/${n.maxSize} bytes"), NfcLine.Kind.STAT)
        out += NfcLine(
            fit("  " + listOf(if (n.writable) "writable" else "read-only", if (n.canLock) "lockable" else "").filter { it.isNotEmpty() }.joinToString(" ")),
            NfcLine.Kind.DIM,
        )
        if (n.records.isEmpty()) out += NfcLine("  no records", NfcLine.Kind.DIM)
        n.records.forEachIndexed { i, r ->
            val d = Ndef.decode(r)
            out += NfcLine(fit("${i + 1} ${d.kind}"), NfcLine.Kind.COLUMNS)
            d.value.forEach { out += wrap(it, NfcLine.Kind.VALUE) }
        }
        return out
    }

    /** `org.nfcforum.ndef.type2` as `type 2`, `com.nxp.ndef.mifareclassic` as `mifareclassic`. */
    fun shortType(type: String): String {
        val last = type.substringAfterLast('.')
        return if (last.startsWith("type")) "type ${last.removePrefix("type")}" else last
    }

    fun apps(apps: List<CardApp>): List<NfcLine> {
        val out = mutableListOf(header("apps ${apps.size}"))
        apps.forEach { a ->
            val name = a.label ?: NfcChips.paymentScheme(a.aid) ?: "app"
            out += NfcLine(fit("  $name"), NfcLine.Kind.VALUE)
            out += wrap("aid ${a.aid}", NfcLine.Kind.DIM)
        }
        return out
    }

    fun memory(m: NfcMemory): List<NfcLine> {
        val read = m.rows.count { it.data != null }
        val out = mutableListOf(header("memory $read/${m.rows.size} ${m.unit}s"))
        m.note?.let { out += wrap(it, NfcLine.Kind.DIM) }
        if (m.rows.isEmpty()) return out
        val size = m.rows.firstNotNullOfOrNull { it.data }?.size ?: 4
        out += NfcLine(if (size <= 4) "pg  00 01 02 03  text" else "blk 00 01 02 03 04 05 06 07", NfcLine.Kind.COLUMNS)
        m.rows.forEach { row ->
            row.group?.let { out += NfcLine(fit("  $it"), NfcLine.Kind.STAT) }
            out += memoryRow(row)
        }
        return out
    }

    /**
     * `004 E1 10 3E 00  ..>.` for 4-byte pages; longer blocks are split into
     * 8-byte lines, the first with the block number.
     */
    fun memoryRow(row: MemoryRow): List<NfcLine> {
        val num = "%03d".format(row.index)
        val data = row.data ?: return listOf(NfcLine("$num locked", NfcLine.Kind.DIM))
        if (data.size <= 4) {
            val text = data.joinToString("") { b -> (b.toInt() and 0xFF).let { if (it in 0x20..0x7E) it.toChar().toString() else "." } }
            return listOf(NfcLine("$num ${hex(data, " ").padEnd(11)}  $text", NfcLine.Kind.ROW))
        }
        return data.toList().chunked(8).mapIndexed { i, chunk ->
            NfcLine("${if (i == 0) num else "   "} ${hex(chunk.toByteArray(), " ")}", if (i == 0) NfcLine.Kind.ROW else NfcLine.Kind.DIM)
        }
    }

    /** `  name value`, with a long value carried onto further lines. */
    private fun labelled(name: String, value: String, kind: NfcLine.Kind): List<NfcLine> {
        val head = "  $name "
        val first = WIDTH - head.length
        if (value.length <= first) return listOf(NfcLine(head + value, kind))
        val start = wrapText(value, first).first()
        val more = wrapText(value.substring(start.length).trimStart(), WIDTH - 4)
        return listOf(NfcLine(head + start, kind)) + more.map { NfcLine("    $it", kind) }
    }

    /** [text] over as many indented lines as it needs: raw data is wrapped, not cut. */
    private fun wrap(text: String, kind: NfcLine.Kind): List<NfcLine> =
        text.split('\n').flatMap { wrapText(it, WIDTH - 2) }.map { NfcLine("  $it".trimEnd(), kind) }

    /** Breaks at spaces where it can, otherwise mid-word. */
    fun wrapText(text: String, width: Int): List<String> {
        if (text.isEmpty()) return listOf("")
        val out = mutableListOf<String>()
        var rest = text
        while (rest.length > width) {
            val cut = rest.lastIndexOf(' ', width).takeIf { it > width / 2 } ?: width
            out += rest.substring(0, cut).trimEnd()
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isNotEmpty() || out.isEmpty()) out += rest
        return out
    }

    /** Clipped to [WIDTH], marking the cut with `~`. */
    private fun fit(s: String): String {
        val t = s.trimEnd()
        return if (t.length <= WIDTH) t else t.take(WIDTH - 1).trimEnd() + "~"
    }
}
