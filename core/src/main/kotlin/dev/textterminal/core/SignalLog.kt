package dev.textterminal.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The walk/drive log: one CSV row every few seconds with where the phone
 * was and what every radio heard there, ready for a spreadsheet or a map.
 */
object SignalLog {
    val HEADER = listOf(
        "time", "lat", "lon", "accuracy_m", "altitude_m", "speed_mps", "bearing",
        "sats_used", "sats_seen", "l5_sats",
        "cell_tech", "plmn", "area", "cell_id", "pci", "band", "channel", "dbm", "quality", "snr", "timing_advance",
        "neighbours", "wifi_ssid", "wifi_dbm", "wifi_count", "bt_count",
    ).joinToString(",")

    /** `sigview-1211-2315.csv` for a log started at [epochMillis]: short enough for one screen line. */
    fun fileName(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        "sigview-" + DateTimeFormatter.ofPattern("MMdd-HHmm", Locale.US).withZone(zone).format(Instant.ofEpochMilli(epochMillis)) + ".csv"

    /** One row for [s] at wall-clock [epochMillis], in the columns of [HEADER]. */
    fun row(s: SignalSnapshot, epochMillis: Long): String {
        val fix = s.fix
        val sats = s.satellites.items
        val serving = s.cells.items.firstOrNull { it.registered }
        val wifi = s.wifi.items.firstOrNull { it.connected }
        val connectedRssi = s.history.lastOrNull()?.wifiRssi ?: wifi?.rssi
        return listOf(
            Instant.ofEpochMilli(epochMillis).toString(),
            fix?.latitude?.let { num(it, 6) },
            fix?.longitude?.let { num(it, 6) },
            fix?.let { num(it.accuracyMeters, 1) },
            fix?.altitudeMeters?.let { num(it, 1) },
            fix?.speedMps?.let { num(it, 2) },
            fix?.bearingDegrees?.let { num(it, 0) },
            "${sats.count { it.usedInFix }}",
            "${sats.size}",
            "${sats.count { SignalFormat.band(it.carrierHz) == "L5" || SignalFormat.band(it.carrierHz) == "E5" }}",
            serving?.tech,
            serving?.plmn,
            serving?.area?.toString(),
            serving?.cellId?.toString(),
            serving?.pci?.toString(),
            serving?.band?.toString(),
            serving?.channel?.toString(),
            serving?.dbm?.toString(),
            serving?.quality?.toString(),
            serving?.snr?.let { num(it, 1) },
            serving?.timingAdvance?.toString(),
            "${s.cells.items.count { !it.registered }}",
            wifi?.ssid?.let(::quote),
            connectedRssi?.takeIf { wifi != null }?.toString(),
            "${s.wifi.items.size}",
            "${s.bluetooth.items.size}",
        ).joinToString(",") { it.orEmpty() }
    }

    private fun num(d: Double, places: Int) = String.format(Locale.US, "%.${places}f", d)

    /** CSV-quotes a value that has a comma, quote or line break in it. */
    fun quote(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    /** A short label for a serving cell in the handoff list: `LTE 301`, or the cell ID when there's no PCI. */
    fun cellLabel(t: CellTower): String = "${t.tech} ${t.pci ?: t.cellId ?: "?"}"

    /**
     * What identifies a serving cell, to notice when it changes. PCI and
     * channel rather than the cell ID, which some modems drop now and then.
     */
    fun cellKey(t: CellTower): String = if (t.pci != null) "${t.tech}/${t.pci}/${t.channel}" else "${t.tech}/id${t.cellId}"
}
