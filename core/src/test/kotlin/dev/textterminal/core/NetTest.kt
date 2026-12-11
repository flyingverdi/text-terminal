package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class NetActions(var available: Boolean = true) : LauncherActions {
    val opened = mutableListOf<Pair<NetTab?, String?>>()
    override fun launch(app: AppEntry) = Unit
    override fun uninstall(app: AppEntry) = Unit
    override fun showInfo(app: AppEntry) = Unit
    override fun openSettings() = Unit
    override fun setFlashlight(on: Boolean?): Boolean? = null
    override fun volumePercent() = 0
    override fun setVolumePercent(percent: Int) = Unit
    override fun brightnessPercent() = 0
    override fun setBrightnessPercent(percent: Int) = Outcome.DONE
    override fun setRinger(mode: RingerMode) = Outcome.DONE
    override fun ledStatus(): List<Pair<String, String>>? = null
    override fun openLedSettings() = false
    override fun startTimer(seconds: Int, label: String?) = false
    override fun showTimers() = false
    override fun nextAlarm(): java.time.LocalDateTime? = null
    override fun setAlarm(spec: AlarmSpec) = false
    override fun showAlarms() = false
    override fun dismissAlarm(target: AlarmTarget) = false
    override fun snoozeAlarm() = false
    override fun openNetTools(tab: NetTab?, host: String?): Boolean {
        if (available) opened += tab to host
        return available
    }
}

class NetTest {
    private fun fits(lines: List<NetLine>) =
        lines.forEach { assertTrue(it.text.length <= NetFormat.WIDTH, "too wide (${it.text.length}): '${it.text}'") }

    // -- command ------------------------------------------------------------

    @Test
    fun nettoolsTakesATabAndHost() {
        assertEquals(Command.NetTools(null, null), CommandParser.parse("nettools"))
        assertEquals(Command.NetTools(NetTab.PING, null), CommandParser.parse("nettools ping"))
        assertEquals(Command.NetTools(NetTab.PING, "1.1.1.1"), CommandParser.parse("NETTOOLS Ping 1.1.1.1"))
        assertEquals(Command.NetTools(NetTab.TRACE, "example.com"), CommandParser.parse("nettools traceroute example.com"))
        assertEquals(Command.NetTools(NetTab.DNS, "example.com"), CommandParser.parse("nettools dig example.com"))
        assertEquals(Command.NetTools(NetTab.LAN, null), CommandParser.parse("nettools scan"))
        assertEquals(Command.NetTools(NetTab.IP, null), CommandParser.parse("nettools myip"))
        assertIs<Command.Usage>(CommandParser.parse("nettools frobnicate"))
        assertIs<Command.Usage>(CommandParser.parse("nettools lan 10.0.0.1"))
        assertEquals("", CommandParser.filterText("nettools ping"))
    }

    @Test
    fun netAndNetflixAreStillSearches() {
        assertEquals(Command.Search("net"), CommandParser.parse("net"))
        assertEquals(Command.Search("netflix"), CommandParser.parse("netflix"))
    }

    @Test
    fun nettoolsOpensTheApp() {
        val actions = NetActions()
        val runner = CommandRunner(actions) { 0L }
        assertEquals(listOf("> nettools ping 8.8.8.8"), runner.run("nettools ping 8.8.8.8", emptyList()).lines.map { it.text })
        assertEquals(listOf<Pair<NetTab?, String?>>(NetTab.PING to "8.8.8.8"), actions.opened)
        actions.available = false
        assertEquals("nettools: not available", runner.run("nettools", emptyList()).lines.last().text)
    }

    @Test
    fun helpLineFits() {
        CommandRunner.HELP.forEach { assertTrue(it.length <= 22, "too wide: $it") }
        assertTrue(CommandRunner.HELP.any { it.startsWith("nettools") })
    }

    // -- ping ---------------------------------------------------------------

    @Test
    fun parsesPingReplies() {
        assertEquals(
            PingEvent.Reply(1, "1.1.1.1", 57, 12.3),
            PingOutput.parse("64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=12.3 ms"),
        )
        assertEquals(
            PingEvent.Reply(3, "93.184.216.34", 54, 0.9),
            PingOutput.parse("64 bytes from example.com (93.184.216.34): icmp_seq=3 ttl=54 time=0.9 ms"),
        )
        assertEquals(
            PingEvent.Reply(2, "2606:4700:4700::1111", 57, 14.0),
            PingOutput.parse("64 bytes from 2606:4700:4700::1111: icmp_seq=2 ttl=57 time=14.0 ms"),
        )
        assertEquals(PingEvent.Exceeded(1, "192.168.1.1"), PingOutput.parse("From 192.168.1.1: icmp_seq=1 Time to live exceeded"))
        assertEquals(PingEvent.Exceeded(1, "10.0.0.1"), PingOutput.parse("From 10.0.0.1 icmp_seq=1 Time to live exceeded"))
        assertEquals(PingEvent.Summary(4, 3), PingOutput.parse("4 packets transmitted, 3 received, 25% packet loss, time 3004ms"))
        assertIs<PingEvent.Failure>(PingOutput.parse("ping: unknown host nope.invalid"))
        assertNull(PingOutput.parse("PING 1.1.1.1 (1.1.1.1) 56(84) bytes of data."))
    }

    @Test
    fun pingStatsAndLoss() {
        val replies = listOf(PingEvent.Reply(1, "a", 57, 10.0), PingEvent.Reply(2, "a", 57, 20.0), PingEvent.Reply(4, "a", 57, 30.0))
        val run = PingRun("a", replies, sent = 4, running = false)
        assertEquals(listOf(3), run.lost())
        val s = PingStats.of(replies, 4)
        assertEquals(25, s.lossPercent)
        assertEquals(10.0, s.min)
        assertEquals(20.0, s.avg)
        assertEquals(30.0, s.max)
        assertEquals(10.0, s.jitter)
        val lines = NetFormat.ping(run)
        fits(lines)
        assertTrue(lines.any { it.text.contains("loss 25%") })
        assertTrue(lines.any { it.kind == NetLine.Kind.BAD && it.text.contains("lost") })
        assertEquals(4, NetFormat.latencyLevel(12.0))
        assertEquals(0, NetFormat.latencyLevel(900.0))
    }

    // -- trace --------------------------------------------------------------

    @Test
    fun traceFits() {
        val run = TraceRun(
            "one.one.one.one", "1.1.1.1",
            listOf(
                TraceHop(1, "192.168.1.1", "router.lan", 2.1),
                TraceHop(2),
                TraceHop(3, "100.64.0.1", "a-very-long-hostname.isp.example.net", 9999.0),
                TraceHop(4, "2606:4700:4700:0:0:0:0:1111", null, 14.0),
                TraceHop(5, "1.1.1.1", "one.one.one.one", 14.2, reached = true),
            ),
            running = false,
        )
        val lines = NetFormat.trace(run)
        fits(lines)
        assertTrue(lines.any { it.text == "  5 hops" })
        assertTrue(lines.any { it.text == "  2 *" })
    }

    // -- dns ----------------------------------------------------------------

    /** A reply for example.com with an A, an MX and a TXT record, using name compression. */
    private fun sampleReply(): ByteArray {
        val q = DnsWire.query("example.com", DnsType.A).toMutableList()
        q[2] = 0x81.toByte(); q[3] = 0x80.toByte() // response, no error
        q[7] = 3 // ANCOUNT
        fun u16(v: Int) = listOf((v shr 8).toByte(), v.toByte())
        fun u32(v: Long) = u16((v shr 16).toInt()) + u16(v.toInt())
        val ptr = u16(0xc00c) // name at offset 12
        val a = ptr + u16(1) + u16(1) + u32(300) + u16(4) + listOf(93, 184, 216, 34).map { it.toByte() }
        val mxName = listOf(4) + "mail".toByteArray().map { it.toInt() } + listOf(0xc0, 12)
        val mx = ptr + u16(15) + u16(1) + u32(3600) + u16(2 + mxName.size) + u16(10) + mxName.map { it.toByte() }
        val txt = "v=spf1 -all".toByteArray()
        val t = ptr + u16(16) + u16(1) + u32(86400) + u16(txt.size + 1) + listOf(txt.size.toByte()) + txt.toList()
        return (q + a + mx + t).toByteArray()
    }

    @Test
    fun parsesDnsReplies() {
        val r = DnsWire.parse(sampleReply())
        assertEquals(0, r.rcode)
        assertEquals(
            listOf(
                DnsRecord("A", "example.com", 300, "93.184.216.34"),
                DnsRecord("MX", "example.com", 3600, "10 mail.example.com"),
                DnsRecord("TXT", "example.com", 86400, "v=spf1 -all"),
            ),
            r.records,
        )
        val lines = NetFormat.dns(DnsRun("example.com", r.records, ms = 23, running = false))
        fits(lines)
        assertTrue(lines.any { it.text == "A     93.184.216.34" })
        assertTrue(lines.any { it.text == "      ttl 1h" })
    }

    @Test
    fun dnsQueryEncodesNames() {
        val q = DnsWire.query("a.bc", DnsType.AAAA)
        assertEquals(listOf(1, 'a'.code, 2, 'b'.code, 'c'.code, 0, 0, 28, 0, 1), q.drop(12).map { it.toInt() and 0xff })
    }

    @Test
    fun reverseNames() {
        assertEquals("4.3.2.1.in-addr.arpa", DnsWire.reverseName("1.2.3.4"))
        assertEquals(
            "1.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.8.b.d.0.1.0.0.2.ip6.arpa",
            DnsWire.reverseName("2001:db8::1"),
        )
        assertNull(DnsWire.reverseName("example.com"))
    }

    @Test
    fun longDnsRecordsWrap() {
        val long = DnsRecord("TXT", "example.com", 60, "google-site-verification=abcdefghijklmnopqrstuvwxyz0123456789")
        fits(NetFormat.dns(DnsRun("example.com", listOf(long), running = false)))
    }

    // -- addresses ----------------------------------------------------------

    @Test
    fun ipv6FormatAndParse() {
        val b = Ipv6.parse("2001:0db8:0000:0000:0000:ff00:0042:8329")!!
        assertEquals("2001:db8::ff00:42:8329", Ipv6.format(b))
        assertEquals("::1", Ipv6.format(Ipv6.parse("::1")!!))
        assertEquals("fe80::1", Ipv6.format(Ipv6.parse("fe80::1%wlan0")!!))
        assertNull(Ipv6.parse("1.2.3.4"))
        assertNull(Ipv6.parse("1::2::3"))
    }

    @Test
    fun scanRangeStaysSmall() {
        val (subnet, hosts) = Ipv4.scanRange("192.168.1.23", 24)!!
        assertEquals("192.168.1.0/24", subnet)
        assertEquals(254, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        val (big, bigHosts) = Ipv4.scanRange("10.20.30.40", 16)!!
        assertEquals("10.20.30.0/24", big)
        assertEquals(254, bigHosts.size)
        assertEquals("172.16.0.4/30", Ipv4.scanRange("172.16.0.5", 30)!!.first)
        assertTrue(Ipv4.key("192.168.1.2") < Ipv4.key("192.168.1.10"))
        assertTrue(Ipv4.key("200.0.0.1") > Ipv4.key("10.0.0.1"))
    }

    @Test
    fun cleansPastedHosts() {
        assertEquals("example.com", cleanHost(" https://Example.com:8443/path?q=1 "))
        assertEquals("1.1.1.1", cleanHost("1.1.1.1"))
        assertEquals("2001:db8::1", cleanHost("2001:db8::1"))
        assertEquals("2001:db8::1", cleanHost("http://[2001:db8::1]:80/"))
    }

    // -- ip and lan ---------------------------------------------------------

    @Test
    fun parsesIpinfo() {
        val p = IpInfo.parse(
            """{"ip":"203.0.113.5","hostname":"c-203-0-113-5.hsd1.co.comcast.net","city":"Denver","region":"Colorado",""" +
                """"country":"US","org":"AS7922 Comcast Cable Communications, LLC"}""",
        )
        assertEquals("203.0.113.5", p.ip)
        val lines = NetFormat.ip(
            NetPart(LocalNet("wifi", "wlan0", "192.168.1.23", 24, listOf("2601:280:5a00:1234:abcd:ef01:2345:6789"), "192.168.1.1", listOf("192.168.1.1"))),
            NetPart(p),
        )
        fits(lines)
        assertTrue(lines.any { it.text == "  ip   192.168.1.23/24" })
        assertTrue(lines.any { it.text == "  asn  AS7922" })
        assertTrue(lines.any { it.text == "  loc  Denver, Colorado, US" })
    }

    @Test
    fun lanSortsAndFits() {
        val run = LanRun(
            "192.168.1.0/24", 254, 254,
            listOf(
                LanDevice("192.168.1.10", "Living-Room-TV.lan", 4.2, listOf(8009, 8080)),
                LanDevice("192.168.1.2", null, 120.0, listOf(62078), self = false),
                LanDevice("192.168.1.1", "router.lan", 1.1, listOf(53, 80, 443), gateway = true),
                LanDevice("192.168.1.23", self = true),
            ),
            running = false,
        )
        val lines = NetFormat.lan(run)
        fits(lines)
        val rows = lines.filter { it.text.startsWith("*") || it.text.startsWith(" 192") }.map { it.text.trim().substringBefore(' ').trimStart('*') }
        assertEquals(listOf("192.168.1.1", "192.168.1.2", "192.168.1.10", "192.168.1.23"), rows)
        assertTrue(lines.any { it.text == "  cast http-alt" })
        assertTrue(lines.any { it.text == "  4 devices" })
    }
}
