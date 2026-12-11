package dev.textterminal.core

import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * The Network Tools side app (`nettools`): your addresses, ping, traceroute,
 * DNS lookups and a scan of the devices on your Wi-Fi. The app runs the
 * probes and fills the state classes here; parsing (ping output, DNS replies,
 * ipinfo JSON) and [NetFormat] live in core so they are tested without a phone.
 */
enum class NetTab(val title: String, val names: List<String>) {
    IP("ip", listOf("ip", "myip", "public", "addr")),
    PING("ping", listOf("ping")),
    TRACE("trace", listOf("trace", "traceroute", "tracert", "tr")),
    DNS("dns", listOf("dns", "dig", "lookup", "nslookup", "host")),
    LAN("lan", listOf("lan", "scan", "devices", "wifi")),
    ;

    /** Tabs that take a host name. */
    val takesHost: Boolean get() = this == PING || this == TRACE || this == DNS

    companion object {
        fun named(word: String): NetTab? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/** One line of the network tools screen; [level] 0 to 4 colours its `#` bar red to green. */
data class NetLine(val text: String, val kind: Kind, val level: Int? = null) {
    enum class Kind { HEADER, COLUMNS, STAT, ACTIVE, ROW, DIM, BAD, PROBLEM }
}

/** A result that may still be loading or may have failed with a short [problem]. */
data class NetPart<T>(val value: T? = null, val problem: String? = null, val loading: Boolean = false)

// -- ip -----------------------------------------------------------------

/** The network Android is using now. */
data class LocalNet(
    /** `wifi`, `cell`, `eth`, `vpn`. */
    val transport: String,
    val iface: String? = null,
    val ipv4: String? = null,
    val prefix: Int? = null,
    val ipv6: List<String> = emptyList(),
    val gateway: String? = null,
    val dns: List<String> = emptyList(),
    val privateDns: String? = null,
    val metered: Boolean = false,
)

data class PublicIp(
    val ip: String,
    val hostname: String? = null,
    val city: String? = null,
    val region: String? = null,
    val country: String? = null,
    /** `AS7922 Comcast Cable Communications, LLC`. */
    val org: String? = null,
)

/** ipinfo.io's free lookup: no key, and it answers with the caller's own address. */
object IpInfo {
    const val URL = "https://ipinfo.io/json"

    fun parse(json: String): PublicIp {
        val o = JSONObject(json)
        fun s(k: String) = o.optString(k, "").trim().ifEmpty { null }
        return PublicIp(o.getString("ip"), s("hostname"), s("city"), s("region"), s("country"), s("org"))
    }
}

// -- ping ---------------------------------------------------------------

sealed interface PingEvent {
    data class Reply(val seq: Int, val from: String, val ttl: Int?, val ms: Double) : PingEvent

    /** A router on the way gave up on the packet (how traceroute finds hops). */
    data class Exceeded(val seq: Int?, val from: String) : PingEvent

    data class Summary(val sent: Int, val received: Int) : PingEvent

    /** `ping: unknown host`, `Network is unreachable` and such. */
    data class Failure(val message: String) : PingEvent
}

/** Reads the lines Android's `ping` prints (iputils style). */
object PingOutput {
    private val reply = Regex("""bytes from (?:\S+ \()?([0-9a-fA-F.:%]+)\)?:.*?icmp_seq=(\d+)(?:.*?ttl=(\d+))?.*?time[=<]([\d.]+) ?ms""")
    private val exceeded = Regex("""From (?:\S+ \()?([0-9a-fA-F.:%]+)\)?:? (?:icmp_seq=(\d+) )?Time to live exceeded""", RegexOption.IGNORE_CASE)
    private val summary = Regex("""(\d+) packets transmitted, (\d+) (?:packets )?received""")
    private val failure = Regex("""(unknown host|Name or service not known|unreachable|No address associated|Temporary failure|bad address)""", RegexOption.IGNORE_CASE)

    fun parse(line: String): PingEvent? {
        reply.find(line)?.let { m ->
            return PingEvent.Reply(m.groupValues[2].toInt(), m.groupValues[1], m.groupValues[3].toIntOrNull(), m.groupValues[4].toDouble())
        }
        exceeded.find(line)?.let { m -> return PingEvent.Exceeded(m.groupValues[2].toIntOrNull(), m.groupValues[1].trimEnd(':')) }
        summary.find(line)?.let { m -> return PingEvent.Summary(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        if (failure.containsMatchIn(line)) return PingEvent.Failure(line.substringAfter("ping: ").trim())
        return null
    }
}

data class PingStats(val sent: Int, val received: Int, val min: Double, val avg: Double, val max: Double, val jitter: Double) {
    val lossPercent: Int get() = if (sent == 0) 0 else ((sent - received) * 100.0 / sent).roundToInt()

    companion object {
        /** [sent] counts packets sent so far, including ones still waiting. Jitter is the mean gap between replies. */
        fun of(replies: List<PingEvent.Reply>, sent: Int): PingStats {
            val ms = replies.map { it.ms }
            if (ms.isEmpty()) return PingStats(sent, 0, 0.0, 0.0, 0.0, 0.0)
            val jitter = if (ms.size < 2) 0.0 else ms.zipWithNext { a, b -> kotlin.math.abs(b - a) }.average()
            return PingStats(maxOf(sent, ms.size), ms.size, ms.min(), ms.average(), ms.max(), jitter)
        }
    }
}

data class PingRun(
    val target: String,
    val replies: List<PingEvent.Reply> = emptyList(),
    /** Packets sent so far. */
    val sent: Int = 0,
    val running: Boolean = true,
    val problem: String? = null,
) {
    /** Sequence numbers that got no reply, up to the last one that has had time to come back. */
    fun lost(): List<Int> {
        val got = replies.map { it.seq }.toSet()
        val upTo = if (running) (replies.maxOfOrNull { it.seq } ?: 0) else sent
        return (1..upTo).filter { it !in got }
    }
}

// -- traceroute -----------------------------------------------------------

data class TraceHop(val ttl: Int, val ip: String? = null, val name: String? = null, val ms: Double? = null, val reached: Boolean = false)

data class TraceRun(
    val target: String,
    val resolved: String? = null,
    val hops: List<TraceHop> = emptyList(),
    val running: Boolean = true,
    val problem: String? = null,
) {
    companion object {
        const val MAX_HOPS = 30

        /** Stop after this many silent hops in a row: the rest of the path drops probes. */
        const val GIVE_UP_AFTER = 5
    }
}

// -- dns ----------------------------------------------------------------

enum class DnsType(val code: Int) {
    A(1), NS(2), CNAME(5), SOA(6), PTR(12), MX(15), TXT(16), AAAA(28), SRV(33), CAA(257);

    companion object {
        fun of(code: Int): DnsType? = entries.firstOrNull { it.code == code }

        /** What a lookup of a name asks for. */
        val FOR_NAME = listOf(A, AAAA, CNAME, MX, NS, TXT)
    }
}

data class DnsRecord(val type: String, val name: String, val ttl: Long, val data: String)

data class DnsReply(val rcode: Int, val records: List<DnsRecord>) {
    val rcodeName: String get() = when (rcode) {
        0 -> "ok"; 1 -> "format error"; 2 -> "server failure"; 3 -> "no such name"; 4 -> "not implemented"; 5 -> "refused"
        else -> "rcode $rcode"
    }
}

/** Parses a raw DNS reply (RFC 1035 wire format), such as Android's DnsResolver.rawQuery returns. */
object DnsWire {
    fun parse(msg: ByteArray): DnsReply {
        require(msg.size >= 12) { "short reply" }
        fun u8(i: Int) = msg[i].toInt() and 0xff
        fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        fun u32(i: Int) = (u16(i).toLong() shl 16) or u16(i + 2).toLong()

        /** The name at [start] and the offset just past it (compression pointers followed, but not counted). */
        fun name(start: Int): Pair<String, Int> {
            val labels = mutableListOf<String>()
            var i = start
            var end = -1
            var jumps = 0
            while (true) {
                val len = u8(i)
                when {
                    len == 0 -> { if (end < 0) end = i + 1; break }
                    len and 0xc0 == 0xc0 -> {
                        if (end < 0) end = i + 2
                        i = ((len and 0x3f) shl 8) or u8(i + 1)
                        require(++jumps < 64) { "pointer loop" }
                    }
                    else -> {
                        labels += String(msg, i + 1, len, Charsets.UTF_8)
                        i += len + 1
                    }
                }
            }
            return (labels.joinToString(".").ifEmpty { "." }) to end
        }

        val rcode = u16(2) and 0xf
        val qd = u16(4)
        val an = u16(6)
        var p = 12
        repeat(qd) { p = name(p).second + 4 }
        val records = mutableListOf<DnsRecord>()
        repeat(an) {
            val (owner, after) = name(p)
            val type = u16(after)
            val ttl = u32(after + 4)
            val len = u16(after + 8)
            val r = after + 10
            p = r + len
            val t = DnsType.of(type)
            val data = when (t) {
                DnsType.A -> (0 until 4).joinToString(".") { u8(r + it).toString() }
                DnsType.AAAA -> Ipv6.format(msg.copyOfRange(r, r + 16))
                DnsType.NS, DnsType.CNAME, DnsType.PTR -> name(r).first
                DnsType.MX -> "${u16(r)} ${name(r + 2).first}"
                DnsType.SRV -> "${u16(r)} ${u16(r + 2)} ${u16(r + 4)} ${name(r + 6).first}"
                DnsType.SOA -> {
                    val (mname, a) = name(r)
                    val (rname, b) = name(a)
                    "$mname $rname ${u32(b)}"
                }
                DnsType.TXT -> buildString {
                    var i = r
                    while (i < r + len) {
                        val l = u8(i)
                        append(String(msg, i + 1, l, Charsets.UTF_8))
                        i += l + 1
                    }
                }
                DnsType.CAA -> {
                    val tagLen = u8(r + 1)
                    "${u8(r)} ${String(msg, r + 2, tagLen, Charsets.US_ASCII)} \"${String(msg, r + 2 + tagLen, len - 2 - tagLen, Charsets.UTF_8)}\""
                }
                null -> "${len}B"
            }
            records += DnsRecord(t?.name ?: "T$type", owner, ttl, data)
        }
        return DnsReply(rcode, records)
    }

    /** A query for [name], for tests and for resolvers that only take raw packets. */
    fun query(name: String, type: DnsType, id: Int = 0x1234): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v shr 8 and 0xff); out.write(v and 0xff) }
        u16(id); u16(0x0100); u16(1); u16(0); u16(0); u16(0)
        name.trimEnd('.').split('.').filter { it.isNotEmpty() }.forEach { label ->
            val b = label.toByteArray(Charsets.UTF_8)
            out.write(b.size); out.write(b)
        }
        out.write(0)
        u16(type.code); u16(1)
        return out.toByteArray()
    }

    /** `1.2.3.4` to `4.3.2.1.in-addr.arpa`; IPv6 to its nibble `ip6.arpa` name. Null if [ip] is not an address. */
    fun reverseName(ip: String): String? {
        Ipv4.parse(ip)?.let { return Ipv4.format(it).split('.').reversed().joinToString(".") + ".in-addr.arpa" }
        val v6 = Ipv6.parse(ip) ?: return null
        return v6.joinToString("") { "%02x".format(it.toInt() and 0xff) }.reversed().toCharArray().joinToString(".") + ".ip6.arpa"
    }
}

data class DnsRun(
    val query: String,
    val records: List<DnsRecord> = emptyList(),
    val ms: Long? = null,
    val running: Boolean = true,
    val problem: String? = null,
)

// -- lan ----------------------------------------------------------------

data class LanDevice(
    val ip: String,
    val name: String? = null,
    val ms: Double? = null,
    val ports: List<Int> = emptyList(),
    val self: Boolean = false,
    val gateway: Boolean = false,
)

data class LanRun(
    val subnet: String,
    val total: Int,
    val scanned: Int = 0,
    val devices: List<LanDevice> = emptyList(),
    val running: Boolean = true,
    val problem: String? = null,
) {
    companion object {
        /** Ports tried on each address: a refused or accepted connection means something is there. */
        val PROBE_PORTS = listOf(80, 443, 22, 445, 62078, 8080, 8009, 554, 631, 9100, 53, 139, 5000, 7000, 1883, 8443)

        /** What a port usually means, for the hint under each device. */
        val PORT_NAMES = mapOf(
            22 to "ssh", 53 to "dns", 80 to "http", 139 to "netbios", 443 to "https", 445 to "smb",
            554 to "rtsp", 631 to "ipp", 1883 to "mqtt", 5000 to "upnp", 7000 to "airplay",
            8009 to "cast", 8080 to "http-alt", 8443 to "https-alt", 9100 to "printer", 62078 to "iphone",
        )
    }
}

object Ipv4 {
    fun parse(s: String): Int? {
        val parts = s.trim().split('.')
        if (parts.size != 4) return null
        var v = 0
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            if (n !in 0..255 || p.length > 3) return null
            v = (v shl 8) or n
        }
        return v
    }

    fun format(v: Int): String = (3 downTo 0).joinToString(".") { (v ushr (it * 8) and 0xff).toString() }

    /**
     * Addresses to scan around [ip]/[prefix]: the hosts of the subnet, or of
     * the /24 around [ip] when the subnet is bigger, so a scan stays quick.
     * Leaves out the network and broadcast addresses.
     */
    fun scanRange(ip: String, prefix: Int): Pair<String, List<String>>? {
        val addr = parse(ip) ?: return null
        val bits = prefix.coerceIn(24, 30)
        val mask = (-1 shl (32 - bits))
        val net = addr and mask
        val size = 1 shl (32 - bits)
        val hosts = (1 until size - 1).map { format(net + it) }
        return "${format(net)}/$bits" to hosts
    }

    /** For sorting: compares addresses numerically, unsigned. */
    fun key(ip: String): Long = parse(ip)?.toLong()?.and(0xffffffffL) ?: Long.MAX_VALUE
}

object Ipv6 {
    /** Shortest form: `2001:db8::1`. */
    fun format(b: ByteArray): String {
        val words = (0 until 8).map { ((b[it * 2].toInt() and 0xff) shl 8) or (b[it * 2 + 1].toInt() and 0xff) }
        // Longest run of zero words (at least 2) becomes "::".
        var bestStart = -1
        var bestLen = 0
        var i = 0
        while (i < 8) {
            if (words[i] == 0) {
                var j = i
                while (j < 8 && words[j] == 0) j++
                if (j - i > bestLen) { bestStart = i; bestLen = j - i }
                i = j
            } else {
                i++
            }
        }
        val hex = words.map { Integer.toHexString(it) }
        if (bestLen < 2) return hex.joinToString(":")
        return hex.subList(0, bestStart).joinToString(":") + "::" + hex.subList(bestStart + bestLen, 8).joinToString(":")
    }

    fun parse(s: String): ByteArray? {
        val t = s.trim().substringBefore('%')
        if (':' !in t || t.any { !(it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':') }) return null
        val halves = t.split("::")
        if (halves.size > 2) return null
        fun words(part: String): List<Int>? {
            if (part.isEmpty()) return emptyList()
            return part.split(':').map { w -> w.toIntOrNull(16)?.takeIf { w.length <= 4 } ?: return null }
        }
        val head = words(halves[0]) ?: return null
        val tail = if (halves.size == 2) words(halves[1]) ?: return null else emptyList()
        val fill = 8 - head.size - tail.size
        if (fill < 0 || (halves.size == 1 && fill != 0) || (halves.size == 2 && fill < 1)) return null
        val all = head + List(fill) { 0 } + tail
        return ByteArray(16) { i -> (all[i / 2] shr (if (i % 2 == 0) 8 else 0) and 0xff).toByte() }
    }
}

/** Host names a user might type: trims `https://`, paths and ports, so a pasted link works. */
fun cleanHost(input: String): String {
    var h = input.trim()
    h = h.substringAfter("://")
    h = h.substringBefore('/').substringBefore('?').substringBefore('#')
    if (h.startsWith('[')) return h.substringAfter('[').substringBefore(']')
    if (h.count { it == ':' } == 1) h = h.substringBefore(':')
    return h.lowercase(Locale.US)
}

// -- formatting -----------------------------------------------------------

object NetFormat {
    /** Same width as Signal Viewer, so the screens match. */
    const val WIDTH = 28

    private val BLANK = NetLine("", NetLine.Kind.DIM)

    fun header(title: String, detail: String = ""): NetLine {
        val head = "-- $title${if (detail.isEmpty()) "" else " $detail"} "
        return NetLine(head.padEnd(WIDTH, '-').take(WIDTH), NetLine.Kind.HEADER)
    }

    private fun fit(text: String) = if (text.length <= WIDTH) text else text.take(WIDTH - 1) + "~"

    /** [text] broken across lines of [WIDTH], every line after the first indented by [indent]. */
    fun wrap(text: String, indent: Int, kind: NetLine.Kind, firstPrefix: String = ""): List<NetLine> {
        val pad = " ".repeat(indent)
        val out = mutableListOf<NetLine>()
        var rest = firstPrefix + text
        var prefix = ""
        while (true) {
            val line = prefix + rest
            if (line.length <= WIDTH) { out += NetLine(line, kind); break }
            val room = WIDTH - prefix.length
            val cut = rest.lastIndexOf(' ', room).takeIf { it > room / 2 } ?: room
            out += NetLine(prefix + rest.take(cut).trimEnd(), kind)
            rest = rest.drop(cut).trimStart()
            prefix = pad
            if (out.size >= 12) break
        }
        return out
    }

    private fun field(label: String, value: String, kind: NetLine.Kind = NetLine.Kind.ROW) =
        wrap(value, 7, kind, "  ${label.padEnd(5)}")

    private fun loading(text: String) = NetLine("  $text", NetLine.Kind.DIM)
    private fun problem(text: String) = NetLine(fit("  $text"), NetLine.Kind.PROBLEM)
    private fun stat(text: String) = NetLine(fit(text), NetLine.Kind.STAT)

    /** Latency in 0 to 4 steps, for colour: green under 50 ms, red over 500. */
    fun latencyLevel(ms: Double): Int = when {
        ms < 50 -> 4
        ms < 100 -> 3
        ms < 200 -> 2
        ms < 500 -> 1
        else -> 0
    }

    fun ms(v: Double): String = when {
        v < 10 -> "%.1f".format(Locale.US, v)
        else -> v.roundToInt().toString()
    }

    // -- ip ---------------------------------------------------------------

    fun ip(local: NetPart<LocalNet>, public: NetPart<PublicIp>): List<NetLine> {
        val out = mutableListOf<NetLine>()
        val l = local.value
        out += header("local", l?.let { listOfNotNull(it.transport, it.iface).joinToString(" ") } ?: "")
        when {
            local.problem != null -> out += problem(local.problem)
            l == null -> out += loading(if (local.loading) "reading..." else "not connected")
            else -> {
                l.ipv4?.let { out += field("ip", it + (l.prefix?.let { p -> "/$p" } ?: ""), NetLine.Kind.ACTIVE) }
                l.gateway?.let { out += field("gw", it) }
                l.dns.forEach { out += field("dns", it) }
                l.privateDns?.let { out += field("dot", it) }
                l.ipv6.forEach { out += field("v6", it, NetLine.Kind.DIM) }
                if (l.metered) out += NetLine("  metered", NetLine.Kind.DIM)
            }
        }
        out += BLANK
        out += header("public")
        val p = public.value
        when {
            p != null -> {
                out += field("ip", p.ip, NetLine.Kind.ACTIVE)
                p.hostname?.let { out += field("host", it, NetLine.Kind.DIM) }
                p.org?.let { org ->
                    val asn = org.substringBefore(' ').takeIf { it.startsWith("AS") }
                    asn?.let { out += field("asn", it) }
                    out += field("isp", if (asn != null) org.substringAfter(' ') else org)
                }
                listOfNotNull(p.city, p.region, p.country).distinct().joinToString(", ").ifEmpty { null }?.let { out += field("loc", it) }
            }
            public.problem != null -> out += problem(public.problem)
            public.loading -> out += loading("asking ipinfo.io...")
            else -> out += loading("tap to look up")
        }
        return out
    }

    // -- ping -------------------------------------------------------------

    fun ping(run: PingRun?): List<NetLine> {
        if (run == null) return listOf(header("ping"), loading("enter a host"))
        val out = mutableListOf(header("ping", run.target))
        run.problem?.let { out += problem(it); if (run.replies.isEmpty()) return out }
        val lost = run.lost()
        val s = PingStats.of(run.replies, maxOf(run.sent, run.replies.size + lost.size))
        if (run.replies.isEmpty() && lost.isEmpty()) {
            out += loading(if (run.running) "waiting..." else "no replies")
            return out
        }
        out += stat("  sent ${s.sent} recv ${s.received} loss ${s.lossPercent}%")
        if (s.received > 0) {
            out += stat("  min ${ms(s.min)} avg ${ms(s.avg)} max ${ms(s.max)}")
            out += stat("  jitter ${ms(s.jitter)} ms")
        }
        out += NetLine("  seq ttl     ms", NetLine.Kind.COLUMNS)
        val scale = maxOf(s.max, 1.0)
        val rows = run.replies.map { it.seq to it } + lost.map { it to null }
        rows.sortedBy { it.first }.forEach { (seq, r) ->
            val n = seq.toString().takeLast(5).padStart(5)
            if (r == null) {
                out += NetLine("$n   --   lost", NetLine.Kind.BAD, 0)
            } else {
                val bar = "#".repeat(((r.ms / scale) * 10).roundToInt().coerceIn(1, 10))
                out += NetLine(fit("$n ${(r.ttl?.toString() ?: "-").padStart(3)} ${ms(r.ms).padStart(6)} $bar"), NetLine.Kind.ROW, latencyLevel(r.ms))
            }
        }
        if (!run.running) out += NetLine("  done", NetLine.Kind.DIM)
        return out
    }

    // -- trace ------------------------------------------------------------

    fun trace(run: TraceRun?): List<NetLine> {
        if (run == null) return listOf(header("trace"), loading("enter a host"))
        val reached = run.hops.any { it.reached }
        val out = mutableListOf(header("trace", run.target))
        run.problem?.let { out += problem(it); if (run.hops.isEmpty()) return out }
        run.resolved?.takeIf { it != run.target }?.let { out += stat("  to $it") }
        if (run.hops.isNotEmpty()) {
            out += stat(
                when {
                    reached -> "  ${run.hops.size} hops"
                    run.running -> "  hop ${run.hops.size + 1}..."
                    else -> "  not reached in ${run.hops.size}"
                },
            )
        }
        out += NetLine("hop ip".padEnd(WIDTH - 2) + "ms", NetLine.Kind.COLUMNS)
        run.hops.forEach { h ->
            val n = h.ttl.toString().padStart(3)
            if (h.ip == null) {
                out += NetLine("$n *", NetLine.Kind.DIM)
            } else {
                val time = h.ms?.let { ms(it) } ?: ""
                val ip = h.ip.take(WIDTH - 4 - 1 - time.length)
                out += NetLine("$n ${ip.padEnd(WIDTH - 4 - time.length)}$time", if (h.reached) NetLine.Kind.ACTIVE else NetLine.Kind.ROW, h.ms?.let(::latencyLevel))
                h.name?.takeIf { it != h.ip }?.let { out += NetLine(fit("    $it"), NetLine.Kind.DIM) }
            }
        }
        if (run.running) out += loading("probing...")
        return out
    }

    // -- dns --------------------------------------------------------------

    fun dns(run: DnsRun?): List<NetLine> {
        if (run == null) return listOf(header("dns"), loading("enter a name or ip"))
        val out = mutableListOf(header("dns", run.query))
        run.problem?.let { out += problem(it) }
        if (run.records.isEmpty()) {
            if (run.problem == null) out += loading(if (run.running) "looking up..." else "no records")
            return out
        }
        val types = run.records.groupingBy { it.type }.eachCount()
        out += stat("  " + types.entries.joinToString(" ") { "${it.key} ${it.value}" })
        run.ms?.let { out += stat("  answered in $it ms") }
        val query = run.query.trimEnd('.')
        run.records.forEach { r ->
            // Records for another name (a CNAME's target) say whose they are.
            if (!r.name.trimEnd('.').equals(query, true) && r.type != "PTR") out += NetLine(fit("  ${r.name}:"), NetLine.Kind.DIM)
            out += wrap(r.data, 6, NetLine.Kind.ROW, r.type.padEnd(6))
            out += NetLine("      ttl ${ttl(r.ttl)}", NetLine.Kind.DIM)
        }
        return out
    }

    /** `45s`, `5m`, `1h`, `2d`, rounded down. */
    fun ttl(s: Long): String = when {
        s < 120 -> "${s}s"
        s < 3600 -> "${s / 60}m"
        s < 172800 -> "${s / 3600}h"
        else -> "${s / 86400}d"
    }

    // -- lan --------------------------------------------------------------

    fun lan(run: LanRun?): List<NetLine> {
        if (run == null) return listOf(header("lan"), loading("tap scan"))
        val devices = run.devices.sortedBy { Ipv4.key(it.ip) }
        val out = mutableListOf(header("lan", run.subnet))
        run.problem?.let { out += problem(it); if (devices.isEmpty()) return out }
        out += stat(
            if (run.running) "  scanning ${run.scanned}/${run.total}, ${devices.size} found" else "  ${devices.size} devices",
        )
        out += NetLine(" ip".padEnd(19) + "ms who", NetLine.Kind.COLUMNS)
        devices.forEach { d ->
            val tag = when {
                d.self -> "you"
                d.gateway -> "router"
                else -> ""
            }
            val time = d.ms?.let { ms(it) } ?: "-"
            val line = (if (d.self || d.gateway) "*" else " ") + d.ip.padEnd(15) + time.padStart(5) + " " + tag
            out += NetLine(fit(line), if (d.self || d.gateway) NetLine.Kind.ACTIVE else NetLine.Kind.ROW, d.ms?.let(::latencyLevel))
            d.name?.let { out += NetLine(fit("  $it"), NetLine.Kind.DIM) }
            if (d.ports.isNotEmpty()) {
                out += wrap(d.ports.sorted().joinToString(" ") { LanRun.PORT_NAMES[it] ?: it.toString() }, 2, NetLine.Kind.DIM, "  ")
            }
        }
        if (!run.running && devices.isEmpty()) out += loading("nothing answered")
        return out
    }
}
