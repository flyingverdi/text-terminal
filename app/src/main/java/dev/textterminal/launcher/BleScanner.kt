package dev.textterminal.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.textterminal.core.BleAdvert
import dev.textterminal.core.BleDevice
import dev.textterminal.core.BleSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Listens for BLE adverts for the BLE Scanner screen. One low-latency scan
 * runs between [start] and [stop] (only while the screen is visible), and the
 * snapshot is refreshed once a second.
 *
 * A device stays listed for [SHOW_MS] after it was last heard, and is kept in
 * memory for [KEEP_MS], so a tag that drops out for a moment keeps its
 * first-seen time and the tracker detector can tell how long it has been near.
 */
class BleScanner(private val context: Context) {
    private val _snapshot = MutableStateFlow(BleSnapshot())
    val snapshot: StateFlow<BleSnapshot> = _snapshot.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val seen = HashMap<String, BleDevice>()
    private var stopScan: (() -> Unit)? = null
    private var running = false

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val now = SystemClock.elapsedRealtime()
            val address = result.device.address
            val parsed = result.scanRecord?.bytes?.let(BleAdvert::parse) ?: BleAdvert()
            val old = seen[address]
            // A scan response may arrive without the name the advert had, so keep it.
            val advert = if (parsed.name == null && old?.advert?.name != null) parsed.copy(name = old.advert.name) else parsed
            seen[address] = BleDevice(
                address = address,
                rssi = result.rssi,
                advert = advert,
                connectable = result.isConnectable,
                firstSeenMs = old?.firstSeenMs ?: now,
                lastSeenMs = now,
                heard = (old?.heard ?: 0) + 1,
                bestRssi = maxOf(old?.bestRssi ?: result.rssi, result.rssi),
            )
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            _snapshot.value = BleSnapshot(problem = "scan failed ($errorCode)", scanning = false)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            seen.values.removeAll { now - it.lastSeenMs > KEEP_MS }
            if (_snapshot.value.problem == null) {
                _snapshot.value = BleSnapshot(seen.values.filter { now - it.lastSeenMs <= SHOW_MS }, nowMs = now)
            }
            main.postDelayed(this, 1000)
        }
    }

    fun start() {
        if (running) return
        running = true
        try {
            startScan()
        } catch (e: SecurityException) {
            _snapshot.value = BleSnapshot(problem = NEEDS_PERMISSION, scanning = false)
        }
        main.post(tick)
    }

    fun stop() {
        running = false
        main.removeCallbacks(tick)
        try {
            stopScan?.invoke()
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
            // Bluetooth was turned off while scanning.
        }
        stopScan = null
    }

    fun restart() {
        stop()
        _snapshot.value = BleSnapshot(seen.values.toList(), nowMs = SystemClock.elapsedRealtime())
        start()
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            _snapshot.value = BleSnapshot(problem = "no bluetooth le", scanning = false)
            return
        }
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            _snapshot.value = BleSnapshot(problem = NEEDS_PERMISSION, scanning = false)
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (!adapter.isEnabled || scanner == null) {
            _snapshot.value = BleSnapshot(problem = "bluetooth is off (tap)", scanning = false)
            return
        }
        if (_snapshot.value.problem != null) _snapshot.value = BleSnapshot()
        // Low latency: the screen is only open for short looks, and it makes
        // RSSI follow you as you walk towards a device.
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, callback)
        stopScan = { scanner.stopScan(callback) }
    }

    companion object {
        const val SHOW_MS = 60_000L
        const val KEEP_MS = 5 * 60_000L

        /** Shown until the permission is granted. Tapping it asks. */
        const val NEEDS_PERMISSION = "allow nearby devices (tap)"

        /** Coarse goes with fine, as Android requires; location lets beacons through. */
        val PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
