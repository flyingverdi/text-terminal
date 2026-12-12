package dev.textterminal.launcher

import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import android.nfc.tech.TagTechnology
import dev.textterminal.core.CardApp
import dev.textterminal.core.MemoryRow
import dev.textterminal.core.NdefInfo
import dev.textterminal.core.NdefRecordData
import dev.textterminal.core.NfcChips
import dev.textterminal.core.NfcMemory
import dev.textterminal.core.NfcTag
import dev.textterminal.core.Tlv
import dev.textterminal.core.hex
import java.io.IOException

/**
 * Reads everything it safely can from one [Tag]: IDs, the NDEF records, and
 * a memory dump where the chip allows it. Only reads, never writes. Runs on
 * the NFC reader-mode thread, so blocking I/O is fine here.
 */
object TagReader {
    /** No dump goes past this many pages or blocks. */
    private const val MAX_ROWS = 256

    private val PPSE = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, 0x0E) + "2PAY.SYS.DDF01".toByteArray() + byteArrayOf(0x00)

    fun read(tag: Tag): NfcTag {
        val techs = tag.techList.map { it.substringAfterLast('.') }
        val details = mutableListOf<Pair<String, String>>()
        var chip: String? = null
        var memory: NfcMemory? = null
        var apps = emptyList<CardApp>()
        var problem: String? = null

        try {
            NfcA.get(tag)?.let { a ->
                // ATQA arrives least significant byte first; it is usually written the other way round.
                details += "atqa" to hex(a.atqa.reversedArray())
                details += "sak" to "%02X".format(a.sak.toInt() and 0xFF)
                chip = NfcChips.fromSak(a.sak.toInt() and 0xFF)
            }
            NfcB.get(tag)?.let { b ->
                chip = "ISO 14443-B"
                details += "appdata" to hex(b.applicationData)
                details += "protocol" to hex(b.protocolInfo)
            }
            NfcF.get(tag)?.let { f ->
                chip = "FeliCa"
                details += "pmm" to hex(f.manufacturer)
                details += "system" to hex(f.systemCode)
            }
            NfcV.get(tag)?.let { v ->
                val maker = tag.id.getOrNull(6)?.let { NfcChips.vicinityMaker(it.toInt() and 0xFF) }
                chip = "ISO 15693" + (maker?.let { " ($it)" } ?: "")
                details += "dsfid" to "%02X".format(v.dsfId.toInt() and 0xFF)
                memory = readVicinity(v, tag.id)
            }
            MifareUltralight.get(tag)?.let { u ->
                val (name, dump) = readUltralight(u)
                chip = name
                memory = dump
            }
            MifareClassic.get(tag)?.let { c ->
                chip = when (c.type) {
                    MifareClassic.TYPE_PLUS -> "MIFARE Plus"
                    MifareClassic.TYPE_PRO -> "MIFARE Pro"
                    else -> "MIFARE Classic " + when (c.size) {
                        MifareClassic.SIZE_MINI -> "Mini"
                        MifareClassic.SIZE_2K -> "2K"
                        MifareClassic.SIZE_4K -> "4K"
                        else -> "1K"
                    }
                }
                memory = readClassic(c)
            }
            if (memory == null && "MifareClassic" !in techs && chip?.contains("Classic") == true) {
                memory = NfcMemory("block", emptyList(), "this phone's NFC chip can't read MIFARE Classic")
            }
            IsoDep.get(tag)?.let { d ->
                d.historicalBytes?.takeIf { it.isNotEmpty() }?.let { details += "hist" to hex(it) }
                d.hiLayerResponse?.takeIf { it.isNotEmpty() }?.let { details += "hilayer" to hex(it) }
                apps = readPaymentApps(d)
                if (apps.isNotEmpty()) {
                    chip = (apps.firstNotNullOfOrNull { NfcChips.paymentScheme(it.aid) } ?: "payment") + " card"
                }
            }
        } catch (e: TagLostException) {
            problem = "card moved away: hold it still and tap again"
        } catch (e: IOException) {
            problem = "read failed: ${e.message ?: e.javaClass.simpleName}"
        } catch (e: SecurityException) {
            // Thrown when the tag is out of date, i.e. it left the field and came back.
            problem = "card moved away: hold it still and tap again"
        }

        return NfcTag(
            uid = tag.id,
            techs = techs,
            chip = chip,
            details = details,
            ndef = readNdef(tag),
            memory = memory,
            apps = apps,
            problem = problem,
        )
    }

    /** The NDEF message Android read when the tag arrived; no extra I/O. */
    private fun readNdef(tag: Tag): NdefInfo? {
        val ndef = Ndef.get(tag) ?: return null
        val records = ndef.cachedNdefMessage?.records.orEmpty().map {
            NdefRecordData(it.tnf.toInt(), it.type, it.id, it.payload)
        }
        return NdefInfo(ndef.type, ndef.maxSize, ndef.isWritable, ndef.canMakeReadOnly(), records)
    }

    private inline fun <T : TagTechnology, R> T.session(block: (T) -> R): R {
        connect()
        try {
            return block(this)
        } finally {
            try { close() } catch (_: IOException) {}
        }
    }

    /** NTAG and Ultralight: four 4-byte pages per read, up to the chip's size. */
    private fun readUltralight(u: MifareUltralight): Pair<String, NfcMemory> = u.session {
        // GET_VERSION. Chips that don't know it go quiet, so reconnect after a NAK.
        val version = try {
            NfcChips.fromVersion(u.transceive(byteArrayOf(0x60)))
        } catch (_: IOException) {
            u.close()
            u.connect()
            null
        }
        val name = version?.name ?: when (u.type) {
            MifareUltralight.TYPE_ULTRALIGHT_C -> "MIFARE Ultralight C"
            MifareUltralight.TYPE_ULTRALIGHT -> "MIFARE Ultralight"
            else -> "Ultralight/NTAG"
        }
        val pages = version?.pages ?: if (u.type == MifareUltralight.TYPE_ULTRALIGHT_C) 44 else 16
        val rows = mutableListOf<MemoryRow>()
        var page = 0
        var note: String? = null
        while (page < pages) {
            val block = try {
                u.readPages(page)
            } catch (e: TagLostException) {
                throw e
            } catch (_: IOException) {
                note = "pages from $page are password protected"
                null
            }
            if (block == null) break
            for (i in 0 until 4) {
                if (page + i < pages) rows += MemoryRow(page + i, block.copyOfRange(i * 4, i * 4 + 4))
            }
            page += 4
        }
        while (rows.size < pages) rows += MemoryRow(rows.size, null)
        name to NfcMemory("page", rows, note)
    }

    /** MIFARE Classic: each sector is tried with the well-known keys; others show as locked. */
    private fun readClassic(c: MifareClassic): NfcMemory = c.session {
        val keys = listOf(
            "default" to MifareClassic.KEY_DEFAULT,
            "MAD" to MifareClassic.KEY_MIFARE_APPLICATION_DIRECTORY,
            "NFC" to MifareClassic.KEY_NFC_FORUM,
        )
        val rows = mutableListOf<MemoryRow>()
        var open = 0
        for (sector in 0 until c.sectorCount) {
            val first = c.sectorToBlock(sector)
            val count = c.getBlockCountInSector(sector)
            val key = keys.firstOrNull { (_, k) ->
                try {
                    c.authenticateSectorWithKeyA(sector, k)
                } catch (e: TagLostException) {
                    throw e
                } catch (_: IOException) {
                    false
                }
            }
            if (key == null) {
                for (b in 0 until count) rows += MemoryRow(first + b, null, if (b == 0) "sector $sector locked" else null)
                continue
            }
            open++
            for (b in 0 until count) {
                val data = try {
                    c.readBlock(first + b)
                } catch (e: TagLostException) {
                    throw e
                } catch (_: IOException) {
                    null
                }
                rows += MemoryRow(first + b, data, if (b == 0) "sector $sector key ${key.first}" else null)
            }
        }
        NfcMemory("block", rows, if (open < c.sectorCount) "${c.sectorCount - open} sectors use private keys" else null)
    }

    /** ISO 15693: GET SYSTEM INFO for the size, then READ SINGLE BLOCK, addressed to this tag. */
    private fun readVicinity(v: NfcV, uid: ByteArray): NfcMemory = v.session {
        fun cmd(code: Int, vararg args: Byte): ByteArray? = try {
            v.transceive(byteArrayOf(0x22, code.toByte()) + uid + args)
        } catch (e: TagLostException) {
            throw e
        } catch (_: IOException) {
            null
        }
        val size = NfcChips.vicinityMemory(cmd(0x2B))
        val blocks = (size?.first ?: MAX_ROWS).coerceAtMost(MAX_ROWS)
        val rows = mutableListOf<MemoryRow>()
        for (b in 0 until blocks) {
            val r = cmd(0x20, b.toByte())
            if (r == null || r.isEmpty() || r[0].toInt() and 0x01 != 0) {
                if (size == null) break
                rows += MemoryRow(b, null)
            } else {
                rows += MemoryRow(b, r.copyOfRange(1, r.size))
            }
        }
        NfcMemory("block", rows, if (size == null) "size unknown: read until the tag stopped" else null)
    }

    /** Payment cards list their apps in the PPSE. Only names and AIDs are read, never card numbers. */
    private fun readPaymentApps(d: IsoDep): List<CardApp> = d.session {
        d.timeout = 2000
        val r = try {
            d.transceive(PPSE)
        } catch (e: TagLostException) {
            throw e
        } catch (_: IOException) {
            return@session emptyList()
        }
        val ok = r.size >= 2 && r[r.size - 2] == 0x90.toByte() && r[r.size - 1] == 0x00.toByte()
        if (ok) Tlv.ppseApps(r.copyOfRange(0, r.size - 2)) else emptyList()
    }
}
