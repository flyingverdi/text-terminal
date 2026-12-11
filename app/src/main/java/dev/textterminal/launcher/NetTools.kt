package dev.textterminal.launcher

import android.annotation.SuppressLint
import android.app.Application
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.os.CancellationSignal
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.textterminal.core.DnsRun
import dev.textterminal.core.DnsType
import dev.textterminal.core.DnsWire
import dev.textterminal.core.IpInfo
import dev.textterminal.core.Ipv4
import dev.textterminal.core.Ipv6
import dev.textterminal.core.LanDevice
import dev.textterminal.core.LanRun
import dev.textterminal.core.LocalNet
import dev.textterminal.core.NetPart
import dev.textterminal.core.NetTab
import dev.textterminal.core.PingEvent
import dev.textterminal.core.PingOutput
import dev.textterminal.core.PingRun
import dev.textterminal.core.PublicIp
import dev.textterminal.core.TraceHop
import dev.textterminal.core.TraceRun
import dev.textterminal.core.cleanHost
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Everything the network tools screen shows. */
data class NetState(
    val tab: NetTab = NetTab.IP,
    val host: String = "1.1.1.1",
    val local: NetPart<LocalNet> = NetPart(loading = true),
    val public: NetPart<PublicIp> = NetPart(),
    val ping: PingRun? = null,
    val trace: TraceRun? = null,
    val dns: DnsRun? = null,
    val lan: LanRun? = null,
) {
    fun running(t: NetTab): Boolean = when (t) {
        NetTab.IP -> local.loading || public.loading
        NetTab.PING -> ping?.running == true
        NetTab.TRACE -> trace?.running == true
        NetTab.DNS -> dns?.running == true
        NetTab.LAN -> lan?.running == true
    }
}

/**
 * Runs the network tools. Ping and traceroute use Android's own `ping`
 * binary (apps may send ICMP through it); DNS uses [DnsResolver.rawQuery] so
 * any record type can be asked for; the LAN scan tries ICMP and a few common
 * TCP ports on every address of the Wi-Fi subnet.
 */
class NetViewModel(app: Application) : AndroidViewModel(app) {
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(NetState())
    val state: StateFlow<NetState> = _state.asStateFlow()
    private val jobs = mutableMapOf<NetTab, Job>()

    fun select(tab: NetTab) {
        _state.update { it.copy(tab = tab) }
        when (tab) {
            NetTab.IP -> if (_state.value.public.value == null && !_state.value.public.loading) refreshIp()
            NetTab.LAN -> if (_state.value.lan == null) run(NetTab.LAN)
            else -> Unit
        }
    }

    fun setHost(host: String) = _state.update { it.copy(host = host) }

    /** Opens on [tab], running it on [host] when given. */
    fun open(tab: NetTab?, host: String?) {
        if (host != null) setHost(host)
        val t = tab ?: NetTab.IP
        select(t)
        if (host != null && t.takesHost) run(t)
    }

    fun run(tab: NetTab) {
        stop(tab)
        val host = cleanHost(_state.value.host)
        if (tab.takesHost && host.isEmpty()) return
        jobs[tab] = viewModelScope.launch(Dispatchers.IO) {
            when (tab) {
                NetTab.IP -> loadIp()
                NetTab.PING -> ping(host)
                NetTab.TRACE -> trace(host)
                NetTab.DNS -> dns(host)
                NetTab.LAN -> lan()
            }
        }
    }

    fun refreshIp() = run(NetTab.IP)

    fun stop(tab: NetTab) {
        jobs.remove(tab)?.cancel()
        _state.update {
            when (tab) {
                NetTab.PING -> it.copy(ping = it.ping?.copy(running = false))
                NetTab.TRACE -> it.copy(trace = it.trace?.copy(running = false))
                NetTab.DNS -> it.copy(dns = it.dns?.copy(running = false))
                NetTab.LAN -> it.copy(lan = it.lan?.copy(running = false))
                NetTab.IP -> it.copy(local = it.local.copy(loading = false), public = it.public.copy(loading = false))
            }
        }
    }

    /** Stops the probes that would otherwise run forever, when the screen is hidden. */
    fun pause() {
        stop(NetTab.PING)
        stop(NetTab.TRACE)
    }

    // -- ip ---------------------------------------------------------------

    private suspend fun loadIp() {
        _state.update { it.copy(local = NetPart(it.local.value, loading = true), public = NetPart(it.public.value, loading = true)) }
        _state.update { it.copy(local = localNet()) }
        val public = try {
            NetPart(IpInfo.parse(httpGet(IpInfo.URL)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetPart(problem = if (e is IOException) "offline? lookup failed" else "lookup failed")
        }
        _state.update { it.copy(public = public) }
    }

    private fun localNet(): NetPart<LocalNet> {
        val network = connectivity.activeNetwork ?: return NetPart(problem = "not connected")
        val link: LinkProperties = connectivity.getLinkProperties(network) ?: return NetPart(problem = "not connected")
        val caps = connectivity.getNetworkCapabilities(network)
        val transport = when {
            caps == null -> "net"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
            else -> "net"
        }
        val v4 = link.linkAddresses.firstOrNull { it.address is Inet4Address }
        val v6 = link.linkAddresses.map { it.address }.filterIsInstance<Inet6Address>()
            .filter { !it.isLinkLocalAddress }
            .map { Ipv6.format(it.address) }
        val gateway = link.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
            ?: link.routes.firstOrNull { it.isDefaultRoute && it.gateway != null && !it.gateway!!.isAnyLocalAddress }?.gateway
        return NetPart(
            LocalNet(
                transport = transport,
                iface = link.interfaceName,
                ipv4 = v4?.address?.hostAddress,
                prefix = v4?.prefixLength,
                ipv6 = v6,
                gateway = gateway?.let { addr(it) },
                dns = link.dnsServers.map { addr(it) },
                privateDns = link.privateDnsServerName ?: if (link.isPrivateDnsActive) "auto" else null,
                metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false,
            ),
        )
    }

    private fun addr(a: InetAddress): String = if (a is Inet6Address) Ipv6.format(a.address) else a.hostAddress ?: "?"

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    // -- ping -------------------------------------------------------------

    private fun pingCommand(host: String, vararg args: String): List<String> {
        val v6 = Ipv6.parse(host) != null
        return listOf(if (v6) "/system/bin/ping6" else "/system/bin/ping", "-n", *args, host)
    }

    /** Runs [cmd], handing each line of output to [onLine]. The process is killed if the coroutine is cancelled. */
    private suspend fun lines(cmd: List<String>, onLine: (String) -> Unit) {
        val job = currentCoroutineContext()[Job]
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val handle = job?.invokeOnCompletion { p.destroy() }
        try {
            p.inputStream.bufferedReader().useLines { seq ->
                for (line in seq) {
                    currentCoroutineContext().ensureActive()
                    onLine(line)
                }
            }
            p.waitFor()
        } finally {
            handle?.dispose()
            p.destroy()
        }
    }

    private suspend fun ping(host: String) {
        _state.update { it.copy(ping = PingRun(host)) }
        fun edit(f: (PingRun) -> PingRun) = _state.update { s -> s.copy(ping = s.ping?.let(f)) }
        try {
            lines(pingCommand(host, "-c", "500", "-W", "2")) { line ->
                when (val e = PingOutput.parse(line)) {
                    is PingEvent.Reply -> edit { it.copy(replies = it.replies + e, sent = maxOf(it.sent, e.seq)) }
                    is PingEvent.Summary -> edit { it.copy(sent = e.sent) }
                    is PingEvent.Failure -> edit { it.copy(problem = e.message) }
                    is PingEvent.Exceeded, null -> Unit
                }
            }
        } catch (e: IOException) {
            edit { it.copy(problem = "ping not available") }
        } finally {
            edit { it.copy(running = false) }
        }
    }

    // -- traceroute -------------------------------------------------------

    private suspend fun trace(host: String) {
        _state.update { it.copy(trace = TraceRun(host)) }
        fun edit(f: (TraceRun) -> TraceRun) = _state.update { s -> s.copy(trace = s.trace?.let(f)) }
        try {
            val target = try {
                InetAddress.getByName(host)
            } catch (e: IOException) {
                edit { it.copy(problem = "unknown host") }
                return
            }
            val ip = addr(target)
            edit { it.copy(resolved = ip) }
            var silent = 0
            // Probe a few hops at once, so a long path takes seconds, not half a minute.
            for (batch in (1..TraceRun.MAX_HOPS).chunked(BATCH)) {
                val hops = coroutineScope { batch.map { ttl -> async { probeHop(ip, ttl) } }.awaitAll() }
                val end = hops.indexOfFirst { it.reached }
                val keep = if (end >= 0) hops.take(end + 1) else hops
                edit { it.copy(hops = it.hops + keep) }
                keep.filter { it.ip != null && !it.reached }.forEach { hop -> resolveHopName(hop) }
                if (end >= 0) break
                silent = if (keep.all { it.ip == null }) silent + keep.size else keep.takeLastWhile { it.ip == null }.size
                if (silent >= TraceRun.GIVE_UP_AFTER) break
            }
            edit { t -> t.copy(hops = t.hops.map { if (it.reached && it.name == null && host != ip) it.copy(name = host) else it }) }
        } catch (e: IOException) {
            edit { it.copy(problem = "ping not available") }
        } finally {
            edit { it.copy(running = false) }
        }
    }

    private suspend fun probeHop(ip: String, ttl: Int): TraceHop {
        val start = System.nanoTime()
        var hop = TraceHop(ttl)
        lines(pingCommand(ip, "-c", "1", "-W", "2", "-t", ttl.toString())) { line ->
            when (val e = PingOutput.parse(line)) {
                is PingEvent.Reply -> hop = TraceHop(ttl, e.from, ms = e.ms, reached = true)
                is PingEvent.Exceeded -> if (hop.ip == null) hop = TraceHop(ttl, e.from, ms = (System.nanoTime() - start) / 1e6)
                else -> Unit
            }
        }
        return hop
    }

    private fun resolveHopName(hop: TraceHop) {
        viewModelScope.launch(Dispatchers.IO) {
            val name = reverseName(hop.ip ?: return@launch) ?: return@launch
            _state.update { s ->
                s.copy(trace = s.trace?.let { t -> t.copy(hops = t.hops.map { if (it.ttl == hop.ttl && it.ip == hop.ip) it.copy(name = name) else it }) })
            }
        }
    }

    private fun reverseName(ip: String): String? =
        runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()?.takeIf { it != ip && Ipv4.parse(it) == null }

    // -- dns --------------------------------------------------------------

    private suspend fun dns(query: String) {
        _state.update { it.copy(dns = DnsRun(query)) }
        val start = System.nanoTime()
        val reverse = DnsWire.reverseName(query)
        val asks = if (reverse != null) listOf(reverse to DnsType.PTR) else DnsType.FOR_NAME.map { query to it }
        val replies = coroutineScope { asks.map { (name, type) -> async { rawQuery(name, type) } }.awaitAll() }
        val ms = (System.nanoTime() - start) / 1_000_000
        val records = replies.mapNotNull { it.getOrNull() }.flatMap { it.records }.distinct()
            .sortedBy { r -> DnsType.entries.indexOfFirst { it.name == r.type }.takeIf { it >= 0 } ?: 99 }
        val problem = when {
            records.isNotEmpty() -> null
            replies.all { it.isFailure } -> "lookup failed: " + (replies.first().exceptionOrNull()?.message ?: "offline?")
            else -> replies.mapNotNull { it.getOrNull() }.firstOrNull { it.rcode != 0 }?.rcodeName
        }
        _state.update { it.copy(dns = DnsRun(query, records, ms, running = false, problem = problem)) }
    }

    /** One raw DNS query through the system resolver (private DNS and all). */
    @SuppressLint("WrongConstant") // Any record type may be asked for, not just A and AAAA.
    private suspend fun rawQuery(name: String, type: DnsType): Result<dev.textterminal.core.DnsReply> =
        suspendCancellableCoroutine { cont ->
            val cancel = CancellationSignal()
            cont.invokeOnCancellation { cancel.cancel() }
            DnsResolver.getInstance().rawQuery(
                null, name, DnsResolver.CLASS_IN, type.code, DnsResolver.FLAG_EMPTY, DIRECT, cancel,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        if (cont.isActive) cont.resume(runCatching { DnsWire.parse(answer) })
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        if (cont.isActive) cont.resume(Result.failure(error))
                    }
                },
            )
        }

    // -- lan --------------------------------------------------------------

    private suspend fun lan() {
        val local = localNet().value
        val ip = local?.ipv4
        val prefix = local?.prefix
        if (local == null || ip == null || prefix == null || local.transport == "cell") {
            _state.update { it.copy(lan = LanRun("", 0, running = false, problem = "join wi-fi to scan")) }
            return
        }
        val (subnet, hosts) = Ipv4.scanRange(ip, prefix) ?: return
        _state.update { it.copy(lan = LanRun(subnet, hosts.size, devices = listOf(LanDevice(ip, self = true)))) }
        fun edit(f: (LanRun) -> LanRun) = _state.update { s -> s.copy(lan = s.lan?.let(f)) }
        try {
            val permits = Semaphore(SCAN_PARALLEL)
            coroutineScope {
                hosts.filter { it != ip }.forEach { host ->
                    launch {
                        val found = permits.withPermit { probeHost(host) }
                        edit { r ->
                            r.copy(scanned = r.scanned + 1, devices = if (found != null) r.devices + found.copy(gateway = host == local.gateway) else r.devices)
                        }
                    }
                }
            }
            edit { r -> r.copy(scanned = r.total, devices = r.devices.map { if (it.self) it.copy(name = reverseName(ip)) else it }) }
        } finally {
            edit { it.copy(running = false) }
        }
    }

    private enum class Port { OPEN, REFUSED, SILENT }

    /** A device at [ip] if anything answers: ICMP echo, or a TCP port that accepts or refuses. */
    private suspend fun probeHost(ip: String): LanDevice? = coroutineScope {
        val addr = InetAddress.getByName(ip)
        val start = System.nanoTime()
        val pinged = runCatching { addr.isReachable(PING_MS) }.getOrDefault(false)
        val pingMs = if (pinged) (System.nanoTime() - start) / 1e6 else null
        // Silent to ping: try the ports phones and PCs most often leave open
        // (or refuse) before giving up; answering hosts get the full list.
        val ports = if (pinged) LanRun.PROBE_PORTS else QUICK_PORTS
        val results = ports.map { port -> async { port to tcp(addr, port) } }.awaitAll()
        if (!pinged && results.all { it.second == Port.SILENT }) return@coroutineScope null
        LanDevice(
            ip = ip,
            name = reverseName(ip),
            ms = pingMs,
            ports = results.filter { it.second == Port.OPEN }.map { it.first },
        )
    }

    private fun tcp(addr: InetAddress, port: Int): Port = try {
        Socket().use { it.connect(InetSocketAddress(addr, port), TCP_MS) }
        Port.OPEN
    } catch (e: ConnectException) {
        if (e.message?.contains("refused", ignoreCase = true) == true) Port.REFUSED else Port.SILENT
    } catch (e: IOException) {
        Port.SILENT
    }

    companion object {
        private const val BATCH = 5
        private const val SCAN_PARALLEL = 32
        private const val PING_MS = 700
        private const val TCP_MS = 500
        private val QUICK_PORTS = listOf(80, 443, 62078, 445, 22, 8080)
        private val DIRECT = Executor { it.run() }
    }
}
