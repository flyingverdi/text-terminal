package dev.textterminal.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoTdscdma
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import dev.textterminal.core.BtDevice
import dev.textterminal.core.CellTower
import dev.textterminal.core.Constellation
import dev.textterminal.core.GnssFix
import dev.textterminal.core.Handoff
import dev.textterminal.core.LogStatus
import dev.textterminal.core.Satellite
import dev.textterminal.core.SignalCharts
import dev.textterminal.core.SignalLog
import dev.textterminal.core.SignalPart
import dev.textterminal.core.SignalSample
import dev.textterminal.core.SignalSnapshot
import dev.textterminal.core.Units
import dev.textterminal.core.WifiNetwork
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import android.bluetooth.le.ScanResult as BleResult
import android.net.wifi.ScanResult as WifiResult

/**
 * Listens to every radio for the signal screen. Nothing runs until [start],
 * and [stop] turns it all off again, so the radios only do extra work while
 * the screen is visible:
 *
 * - cell: asks the modem for fresh cell info every [CELL_POLL_MS]
 * - gnss: turns GPS on and reads satellite status about once a second
 * - wifi: a scan every [WIFI_SCAN_MS] (Android allows 4 per 2 minutes)
 * - bluetooth: one balanced BLE scan, shown once a second
 *
 * There is one scanner per app, shared by the screen and the walk/drive log:
 * each [acquire]s it while it needs it, and it stops when neither does.
 */
class SignalScanner private constructor(private val context: Context) {
    private val _snapshot = MutableStateFlow(SignalSnapshot(units = units()))
    val snapshot: StateFlow<SignalSnapshot> = _snapshot.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val executor = context.mainExecutor
    private val stops = mutableListOf<() -> Unit>()
    private var running = false
    private val users = mutableSetOf<String>()

    /** The serving cell last seen, to notice handoffs. */
    private var servingKey: String? = null
    private var servingLabel: String? = null

    /** Starts scanning for [who] (such as the screen or the log) if nothing else has. */
    fun acquire(who: String) {
        users += who
        start()
    }

    /** [who] is done; scanning stops once nobody needs it. */
    fun release(who: String) {
        users -= who
        if (users.isEmpty()) stop()
    }

    /**
     * Shown in the log line on the screen. A stopped log's "saved ..." note or
     * error clears itself after [LOG_NOTE_MS], leaving just "tap to record".
     */
    fun setLog(log: LogStatus) {
        _snapshot.update { it.copy(log = log) }
        main.removeCallbacks(clearLogNote)
        if (!log.recording && (log.file != null || log.error != null)) main.postDelayed(clearLogNote, LOG_NOTE_MS)
    }

    private val clearLogNote = Runnable {
        _snapshot.update { if (it.log.recording) it else it.copy(log = LogStatus()) }
    }

    private fun units() = Units.forCountry(Locale.getDefault().country)

    private fun start() {
        if (running) return
        running = true
        // Keep the history, handoffs and log across a restart; the radios start fresh.
        val old = _snapshot.value
        _snapshot.value = SignalSnapshot(
            nowMillis = SystemClock.elapsedRealtime(), history = old.history, handoffs = old.handoffs,
            units = units(), log = old.log,
        )
        servingKey = null
        startClock()
        // One radio failing (a missing chip, a vendor quirk) must not take the others down.
        guard({ _snapshot.update { s -> s.copy(cells = SignalPart(problem = it)) } }) { startCell() }
        guard({ _snapshot.update { s -> s.copy(satellites = SignalPart(problem = it)) } }) { startGnss() }
        guard({ _snapshot.update { s -> s.copy(wifi = SignalPart(problem = it)) } }) { startWifi() }
        guard({ _snapshot.update { s -> s.copy(bluetooth = SignalPart(problem = it)) } }) { startBluetooth() }
    }

    private fun stop() {
        running = false
        stops.forEach { runCatching(it) }
        stops.clear()
        main.removeCallbacksAndMessages(null)
    }

    /**
     * Once a second: move the clock on so ages stay current, and every
     * [SAMPLE_MS] add a point to the strength history.
     */
    private fun startClock() {
        val wm = context.getSystemService(WifiManager::class.java)
        var lastSample = 0L
        val tick = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.elapsedRealtime()
                if (now - lastSample < SAMPLE_MS) {
                    _snapshot.update { it.copy(nowMillis = now) }
                } else {
                    lastSample = now
                    val current = _snapshot.value
                    val sample = SignalSample(now, current.cells.items.firstOrNull { it.registered }?.dbm, connectedRssi(wm, current))
                    _snapshot.update { s ->
                        s.copy(nowMillis = now, history = s.history.filter { now - it.atMillis <= SignalCharts.HISTORY_MS } + sample)
                    }
                }
                main.postDelayed(this, 1000)
            }
        }
        main.post(tick)
        stops += { main.removeCallbacks(tick) }
    }

    /** The connected network's RSSI, fresher than the last scan; null when not connected. */
    @Suppress("DEPRECATION")
    private fun connectedRssi(wm: WifiManager?, s: SignalSnapshot): Int? = try {
        val info = wm?.connectionInfo
        info?.rssi?.takeIf { info.networkId != -1 && it > -127 && it < 0 } ?: s.wifi.items.firstOrNull { it.connected }?.rssi
    } catch (e: RuntimeException) {
        null
    }

    /** After a permission change. */
    fun restart() {
        if (!running) return
        stop()
        start()
    }

    private inline fun guard(onError: (String) -> Unit, block: () -> Unit) {
        try {
            block()
        } catch (e: SecurityException) {
            onError(NEEDS_PERMISSION)
        } catch (e: RuntimeException) {
            onError("error: ${e.javaClass.simpleName}")
        }
    }

    private fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    // -- cell --------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun startCell() {
        val tm = context.getSystemService(TelephonyManager::class.java)
        if (tm == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            _snapshot.update { it.copy(cells = SignalPart(problem = "no cell radio")) }
            return
        }
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            _snapshot.update { it.copy(cells = SignalPart(problem = NEEDS_PERMISSION)) }
            return
        }
        fun show(infos: List<CellInfo>?) {
            if (!running) return
            val towers = infos.orEmpty().mapNotNull(::cellTower)
            val handoff = towers.firstOrNull { it.registered }?.let { serving ->
                val key = SignalLog.cellKey(serving)
                val label = SignalLog.cellLabel(serving)
                val from = servingLabel
                val changed = servingKey != null && key != servingKey
                servingKey = key
                servingLabel = label
                if (changed && from != null) Handoff(SystemClock.elapsedRealtime(), from, label) else null
            }
            _snapshot.update {
                it.copy(
                    cells = SignalPart(towers),
                    handoffs = if (handoff == null) it.handoffs else (it.handoffs + handoff).takeLast(MAX_HANDOFFS),
                )
            }
        }
        show(tm.allCellInfo)
        val poll = object : Runnable {
            override fun run() {
                tm.requestCellInfoUpdate(
                    executor,
                    object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) = show(cellInfo)
                    },
                )
                main.postDelayed(this, CELL_POLL_MS)
            }
        }
        main.postDelayed(poll, CELL_POLL_MS)
        stops += { main.removeCallbacks(poll) }
    }

    // -- gnss --------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun startGnss() {
        val lm = context.getSystemService(LocationManager::class.java)
        if (lm == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)) {
            _snapshot.update { it.copy(satellites = SignalPart(problem = "no gps")) }
            return
        }
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            _snapshot.update { it.copy(satellites = SignalPart(problem = NEEDS_PERMISSION)) }
            return
        }
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            _snapshot.update { it.copy(satellites = SignalPart(problem = "location is off")) }
            return
        }
        var last: Location? = null
        fun fix() = last?.let {
            GnssFix(
                it.accuracy.toDouble(),
                (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000_000,
                it.altitude.takeIf { _ -> it.hasAltitude() },
                speedMps = it.speed.toDouble().takeIf { _ -> it.hasSpeed() },
                bearingDegrees = it.bearing.toDouble().takeIf { _ -> it.hasBearing() },
                verticalAccuracyMeters = it.verticalAccuracyMeters.toDouble().takeIf { _ -> it.hasVerticalAccuracy() },
                latitude = it.latitude,
                longitude = it.longitude,
            )
        }
        _snapshot.update { it.copy(ttffMillis = null) }
        val status = object : GnssStatus.Callback() {
            override fun onFirstFix(ttffMillis: Int) {
                if (running) _snapshot.update { it.copy(ttffMillis = ttffMillis.toLong()) }
            }

            override fun onSatelliteStatusChanged(status: GnssStatus) {
                if (!running) return
                val sats = (0 until status.satelliteCount).map { i ->
                    Satellite(
                        constellation = constellation(status.getConstellationType(i)),
                        svid = status.getSvid(i),
                        cn0 = status.getCn0DbHz(i).toDouble(),
                        elevation = status.getElevationDegrees(i).toDouble(),
                        azimuth = status.getAzimuthDegrees(i).toDouble(),
                        usedInFix = status.usedInFix(i),
                        carrierHz = if (status.hasCarrierFrequencyHz(i)) status.getCarrierFrequencyHz(i).toDouble() else null,
                    )
                }
                _snapshot.update { it.copy(satellites = SignalPart(sats, scanning = true), fix = fix()) }
            }
        }
        // Satellite status only flows while something asks GPS for a location.
        val listener = LocationListener { last = it }
        lm.registerGnssStatusCallback(executor, status)
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, executor, listener)
        stops += {
            lm.unregisterGnssStatusCallback(status)
            lm.removeUpdates(listener)
        }
    }

    // -- wifi --------------------------------------------------------------

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startWifi() {
        val wm = context.getSystemService(WifiManager::class.java)
        if (wm == null) {
            _snapshot.update { it.copy(wifi = SignalPart(problem = "no wifi")) }
            return
        }
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            _snapshot.update { it.copy(wifi = SignalPart(problem = NEEDS_PERMISSION)) }
            return
        }
        fun show() {
            if (!running) return
            try {
                showWifi(wm)
            } catch (e: SecurityException) {
                _snapshot.update { it.copy(wifi = SignalPart(problem = NEEDS_PERMISSION)) }
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = show()
        }
        // System broadcasts still arrive at a not-exported receiver.
        context.registerReceiver(receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), Context.RECEIVER_NOT_EXPORTED)
        show()
        val scan = object : Runnable {
            override fun run() {
                wm.startScan() // false when Android throttles it; the last results stay up
                main.postDelayed(this, WIFI_SCAN_MS)
            }
        }
        scan.run()
        stops += {
            main.removeCallbacks(scan)
            context.unregisterReceiver(receiver)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun showWifi(wm: WifiManager) {
        if (!wm.isWifiEnabled && !wm.isScanAlwaysAvailable) {
            _snapshot.update { it.copy(wifi = SignalPart(problem = "wifi is off")) }
            return
        }
        val connected = wm.connectionInfo?.bssid
        val nets = wm.scanResults.map { r ->
            WifiNetwork(
                ssid = r.wifiSsid?.toString()?.removeSurrounding("\"").orEmpty(),
                bssid = r.BSSID.orEmpty(),
                rssi = r.level,
                frequencyMhz = r.frequency,
                widthMhz = channelWidth(r.channelWidth),
                connected = connected != null && r.BSSID.equals(connected, ignoreCase = true),
                centerMhz = r.centerFreq0.takeIf { it > 0 },
            )
        }
        _snapshot.update { it.copy(wifi = SignalPart(nets, scanning = true)) }
    }

    // -- bluetooth ---------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun startBluetooth() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            _snapshot.update { it.copy(bluetooth = SignalPart(problem = "no bluetooth")) }
            return
        }
        if (!has(Manifest.permission.BLUETOOTH_SCAN)) {
            _snapshot.update { it.copy(bluetooth = SignalPart(problem = NEEDS_PERMISSION)) }
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (!adapter.isEnabled || scanner == null) {
            _snapshot.update { it.copy(bluetooth = SignalPart(problem = "bluetooth is off")) }
            return
        }
        // Address to (device, when last heard). Adverts arrive many times a
        // second, so they are collected here and shown once a second.
        val seen = HashMap<String, Pair<BtDevice, Long>>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: BleResult) {
                val address = result.device.address
                // The advertised name needs no BLUETOOTH_CONNECT, unlike device.name.
                val name = result.scanRecord?.deviceName ?: seen[address]?.first?.name
                seen[address] = BtDevice(name, address, result.rssi) to SystemClock.elapsedRealtime()
            }

            override fun onBatchScanResults(results: MutableList<BleResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                _snapshot.update { it.copy(bluetooth = SignalPart(problem = "bt scan failed ($errorCode)")) }
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build()
        scanner.startScan(null, settings, callback)
        val tick = object : Runnable {
            override fun run() {
                if (!running) return
                val cutoff = SystemClock.elapsedRealtime() - BT_FORGET_MS
                seen.values.removeAll { it.second < cutoff }
                if (_snapshot.value.bluetooth.problem == null) {
                    _snapshot.update { it.copy(bluetooth = SignalPart(seen.values.map { v -> v.first }, scanning = true)) }
                }
                main.postDelayed(this, 1000)
            }
        }
        main.postDelayed(tick, 1000)
        stops += {
            main.removeCallbacks(tick)
            scanner.stopScan(callback)
        }
    }

    companion object {
        @Volatile private var instance: SignalScanner? = null

        /** The app's one scanner. */
        fun get(context: Context): SignalScanner =
            instance ?: synchronized(this) { instance ?: SignalScanner(context.applicationContext).also { instance = it } }

        const val SAMPLE_MS = 5_000L

        /** How long the "saved ..." note or error stays after a log stops. */
        const val LOG_NOTE_MS = 15_000L
        const val MAX_HANDOFFS = 50
        const val CELL_POLL_MS = 5_000L
        const val WIFI_SCAN_MS = 30_000L
        const val BT_FORGET_MS = 30_000L

        /** Shown in a section until its permission is granted. Tapping it asks. */
        const val NEEDS_PERMISSION = "allow access (tap)"

        /** What the screen asks for. Coarse goes with fine, as Android requires. */
        val PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.BLUETOOTH_SCAN,
        )
    }
}

private fun Int.known(): Int? = takeIf { it != CellInfo.UNAVAILABLE }
private fun Long.known(): Long? = takeIf { it != CellInfo.UNAVAILABLE_LONG }

private fun plmn(mcc: String?, mnc: String?) = if (mcc != null && mnc != null) "$mcc-$mnc" else null

/** Android's cell info as a [CellTower], or null for kinds this screen does not show. */
internal fun cellTower(info: CellInfo): CellTower? {
    val level = info.cellSignalStrength.level
    return when (info) {
        is CellInfoLte -> {
            val id = info.cellIdentity
            val s = info.cellSignalStrength
            CellTower(
                "LTE", info.isRegistered, plmn(id.mccString, id.mncString), id.tac.known(), id.ci.known()?.toLong(),
                id.pci.known(), id.earfcn.known(), id.bands.firstOrNull(), s.rsrp.known(), s.rsrq.known(),
                s.rssnr.known()?.toDouble(), level, s.timingAdvance.known(),
            )
        }
        is CellInfoNr -> {
            val id = info.cellIdentity as CellIdentityNr
            val s = info.cellSignalStrength as CellSignalStrengthNr
            CellTower(
                "NR", info.isRegistered, plmn(id.mccString, id.mncString), id.tac.known(), id.nci.known(),
                id.pci.known(), id.nrarfcn.known(), id.bands.firstOrNull(), s.ssRsrp.known() ?: s.csiRsrp.known(),
                s.ssRsrq.known() ?: s.csiRsrq.known(), (s.ssSinr.known() ?: s.csiSinr.known())?.toDouble(), level,
            )
        }
        is CellInfoGsm -> {
            val id = info.cellIdentity
            CellTower(
                "GSM", info.isRegistered, plmn(id.mccString, id.mncString), id.lac.known(), id.cid.known()?.toLong(),
                id.bsic.known(), id.arfcn.known(), null, info.cellSignalStrength.dbm.known(), level = level,
            )
        }
        is CellInfoWcdma -> {
            val id = info.cellIdentity
            val s = info.cellSignalStrength
            CellTower(
                "WCDM", info.isRegistered, plmn(id.mccString, id.mncString), id.lac.known(), id.cid.known()?.toLong(),
                id.psc.known(), id.uarfcn.known(), null, s.dbm.known(), s.ecNo.known(), level = level,
            )
        }
        is CellInfoTdscdma -> {
            val id = info.cellIdentity
            CellTower(
                "TDS", info.isRegistered, plmn(id.mccString, id.mncString), id.lac.known(), id.cid.known()?.toLong(),
                id.cpid.known(), id.uarfcn.known(), null, info.cellSignalStrength.dbm.known(), level = level,
            )
        }
        else -> null
    }
}

private fun constellation(type: Int): Constellation = when (type) {
    GnssStatus.CONSTELLATION_GPS -> Constellation.GPS
    GnssStatus.CONSTELLATION_GLONASS -> Constellation.GLONASS
    GnssStatus.CONSTELLATION_GALILEO -> Constellation.GALILEO
    GnssStatus.CONSTELLATION_BEIDOU -> Constellation.BEIDOU
    GnssStatus.CONSTELLATION_QZSS -> Constellation.QZSS
    GnssStatus.CONSTELLATION_SBAS -> Constellation.SBAS
    GnssStatus.CONSTELLATION_IRNSS -> Constellation.IRNSS
    else -> Constellation.UNKNOWN
}

private fun channelWidth(width: Int): Int? = when (width) {
    WifiResult.CHANNEL_WIDTH_20MHZ -> 20
    WifiResult.CHANNEL_WIDTH_40MHZ -> 40
    WifiResult.CHANNEL_WIDTH_80MHZ -> 80
    WifiResult.CHANNEL_WIDTH_160MHZ, WifiResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
    WifiResult.CHANNEL_WIDTH_320MHZ -> 320
    else -> null
}
