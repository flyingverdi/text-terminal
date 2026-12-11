package dev.textterminal.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Only the IR parts do anything; the rest of the launcher is not used here. */
private class IrFakeActions(var blaster: IrInfo? = IrInfo(listOf(30_000..60_000))) : LauncherActions {
    val sent = mutableListOf<IrSignal>()
    var fails = false
    override fun irInfo() = blaster
    override fun transmitIr(signal: IrSignal): Boolean {
        if (fails) return false
        sent += signal
        return true
    }

    override fun launch(app: AppEntry) = error("unused")
    override fun uninstall(app: AppEntry) = error("unused")
    override fun showInfo(app: AppEntry) = error("unused")
    override fun openSettings() = error("unused")
    override fun setFlashlight(on: Boolean?): Boolean? = error("unused")
    override fun volumePercent(): Int = error("unused")
    override fun setVolumePercent(percent: Int) = error("unused")
    override fun brightnessPercent(): Int = error("unused")
    override fun setBrightnessPercent(percent: Int): Outcome = error("unused")
    override fun setRinger(mode: RingerMode): Outcome = error("unused")
    override fun ledStatus(): List<Pair<String, String>>? = error("unused")
    override fun openLedSettings(): Boolean = error("unused")
    override fun startTimer(seconds: Int, label: String?): Boolean = error("unused")
    override fun showTimers(): Boolean = error("unused")
    override fun nextAlarm(): java.time.LocalDateTime? = error("unused")
    override fun setAlarm(spec: AlarmSpec): Boolean = error("unused")
    override fun showAlarms(): Boolean = error("unused")
    override fun dismissAlarm(target: AlarmTarget): Boolean = error("unused")
    override fun snoozeAlarm(): Boolean = error("unused")
}

/** Every IR pattern starts with "on", ends with "on", and has no zero or negative times. */
private fun assertWellFormed(s: IrSignal) {
    assertTrue(s.pattern.size % 2 == 1, "pattern must end on 'on': ${s.pattern.size}")
    assertTrue(s.pattern.all { it > 0 })
    assertTrue(s.durationUs <= IrCodes.MAX_DURATION_US)
}

/** Reads the bits back out of a pulse-distance (NEC/Samsung) pattern, LSB first. */
private fun pulseDistanceBits(s: IrSignal, bits: Int): Long {
    var v = 0L
    for (i in 0 until bits) if (s.pattern[3 + 2 * i] > 1000) v = v or (1L shl i)
    return v
}

class IrCodeTest {
    @Test
    fun necSendsAddressCommandAndTheirInverses() {
        val s = IrCode.Nec(0x04, 0x08).signal()
        assertWellFormed(s)
        assertEquals(38_000, s.frequencyHz)
        assertEquals(listOf(9000, 4500), s.pattern.take(2))
        assertEquals(2 + 32 * 2 + 1, s.pattern.size)
        assertEquals(0xF708FB04L, pulseDistanceBits(s, 32))
    }

    @Test
    fun extendedNecSendsSixteenBitAddressAsIs() {
        val s = IrCode.Nec(0x7F00, 0x15).signal()
        assertEquals(0xEA157F00L, pulseDistanceBits(s, 32))
    }

    @Test
    fun samsungSendsAddressTwice() {
        val s = IrCode.Samsung32(0x07, 0x02).signal()
        assertWellFormed(s)
        assertEquals(listOf(4500, 4500), s.pattern.take(2))
        assertEquals(0xFD020707L, pulseDistanceBits(s, 32))
    }

    @Test
    fun sonyRepeatsThreeFrames45msApart() {
        val s = IrCode.Sirc(12, 0x01, 0x15).signal()
        assertWellFormed(s)
        assertEquals(40_000, s.frequencyHz)
        val frame = 2 + 12 * 2 - 1
        assertEquals(frame * 3 + 2, s.pattern.size)
        assertEquals(IrCode.SIRC_PERIOD_US, s.pattern.take(frame + 1).sum())
        // Command 0x15 then address 1, LSB first: 1010100 10000.
        val marks = (0 until 12).map { s.pattern[2 + 2 * it] == 1200 }
        assertEquals("101010010000", marks.joinToString("") { if (it) "1" else "0" })
        assertEquals(s.pattern.subList(0, frame), s.pattern.subList(frame + 1, 2 * frame + 1))
    }

    @Test
    fun sony15And20UseLongerAddresses() {
        assertEquals((2 + 15 * 2 - 1) * 3 + 2, IrCode.Sirc(15, 0xA4, 0x0B).signal().pattern.size)
        assertEquals((2 + 20 * 2 - 1) * 3 + 2, IrCode.Sirc(20, 0x1A4, 0x0B).signal().pattern.size)
    }

    /** Expands a Manchester pattern back into half-bit levels and reads the 14 RC5 bits. */
    private fun rc5Bits(s: IrSignal): String {
        val halves = mutableListOf(false) // the start bit's leading "off" is not sent
        s.pattern.forEachIndexed { i, t ->
            assertEquals(0, t % IrCode.RC5_HALF_US, "time $t is not whole half-bits")
            repeat(t / IrCode.RC5_HALF_US) { halves += i % 2 == 0 }
        }
        while (halves.size < 28) halves += false
        assertEquals(28, halves.size)
        return halves.chunked(2).joinToString("") { (a, b) -> if (!a && b) "1" else if (a && !b) "0" else "?" }
    }

    @Test
    fun rc5IsManchesterAndFlipsToggle() {
        val code = IrCode.Rc5(0x00, 0x0C)
        val off = code.signal(toggle = false)
        assertWellFormed(off)
        assertEquals(36_000, off.frequencyHz)
        assertEquals("11" + "0" + "00000" + "001100", rc5Bits(off))
        assertEquals("11" + "1" + "00000" + "001100", rc5Bits(code.signal(toggle = true)))
    }

    @Test
    fun rc5xClearsTheFieldBit() {
        assertEquals("10" + "0" + "00101" + "000001", rc5Bits(IrCode.Rc5(0x05, 0x41).signal()))
    }

    @Test
    fun prontoUsesItsOwnClock() {
        val code = IrCodes.parse("pronto 0000 006D 0002 0000 0158 00AC 0015 0689")
        val s = code.signal()
        assertWellFormed(s)
        assertTrue(abs(s.frequencyHz - 38_029) < 5, "freq ${s.frequencyHz}")
        val unit = 0x6D * IrCode.PRONTO_CLOCK_US
        assertEquals(listOf(0x158, 0xAC, 0x15).map { Math.round(it * unit).toInt() }, s.pattern)
    }

    @Test
    fun prontoWithOnlyARepeatPartSendsThat() {
        val s = IrCodes.parse("pronto 0000 006D 0000 0001 0010 0020").signal()
        assertEquals(1, s.pattern.size)
    }

    @Test
    fun rawDropsATrailingGap() {
        assertEquals(IrSignal(38_000, listOf(9000, 4500, 560)), IrCodes.parse("raw 38k 9000 4500 560 560").signal())
        assertEquals(IrSignal(36_000, listOf(889, 889, 1778)), IrCodes.parse("raw 36000 +889 -889 +1778").signal())
    }

    @Test
    fun everyCodeFormatsBackToItself() {
        listOf(
            "nec 04 08", "nec 7f00 15", "samsung32 07 02", "sirc 01 15", "sirc15 a4 0b", "sirc20 1a4 0b",
            "rc5 00 0c", "pronto 0000 006d 0001 0000 0158 00ac", "raw 38000 9000 4500 560",
        ).forEach { text ->
            val code = IrCodes.parse(text)
            assertEquals(text, code.format())
            assertEquals(code, IrCodes.parse(code.format()))
            assertWellFormed(code.signal())
        }
    }

    @Test
    fun acceptsFlipperNamesAnd0xPrefixes() {
        assertEquals(IrCode.Nec(0x04, 0x08), IrCodes.parse("NEC 0x04 0x08"))
        assertEquals(IrCode.Nec(0x7F00, 0x15), IrCodes.parse("NECext 7F00 15"))
        assertEquals(IrCode.Samsung32(7, 2), IrCodes.parse("samsung 07 02"))
        assertEquals(IrCode.Sirc(12, 1, 0x15), IrCodes.parse("SIRC 01 15"))
    }

    @Test
    fun badCodesSayWhyInOneShortLine() {
        mapOf(
            "" to "ir: missing code",
            "jvc 01 02" to "ir: unknown type 'jvc'",
            "nec 04" to "ir: nec <addr> <cmd>",
            "nec zz 08" to "ir: bad hex 'zz'",
            "samsung32 100 02" to "ir: address over ff",
            "sirc 01 80" to "ir: command over 7f",
            "pronto 0100 006d 0001 0000 0010 0020" to "ir: only pronto 0000",
            "pronto 0000 006d 0002 0000 0010 0020" to "ir: pronto length off",
            "raw 2 100" to "ir: bad freq '2'",
            "raw 38000 100 0 100" to "ir: bad time '0'",
            "raw 38000 1500000 1500000 100" to "ir: code over 2s",
        ).forEach { (text, message) ->
            val e = assertFailsWith<IllegalArgumentException>(text) { IrCodes.parse(text) }
            assertEquals(message, e.message)
            assertTrue(message.length <= 22, "too wide: $message")
        }
    }
}

class IrRemotesTest {
    @Test
    fun builtInsAreThereFromTheStart() {
        val names = IrRemotes().all.map { it.name }
        assertEquals(listOf("samsung", "lg", "sony", "vizio", "pioneer"), names)
        IrRemotes.PRESETS.take(3).forEach { r ->
            assertEquals(listOf("power", "vol+", "vol-", "mute", "ch+", "ch-"), r.buttons.map { it.name })
        }
        IrRemotes.PRESETS.forEach { r ->
            assertTrue(r.builtIn)
            assertTrue(IrRemotes.NAME.matches(r.name))
            assertTrue(r.buttons.isNotEmpty())
            assertEquals(r.buttons.size, r.buttons.map { it.name }.toSet().size, "duplicate button in ${r.name}")
            r.buttons.forEach {
                assertTrue(IrRemotes.NAME.matches(it.name), "bad name ${r.name} ${it.name}")
                assertWellFormed(it.code.signal())
            }
        }
    }

    @Test
    fun builtInFilesLoadEveryButton() {
        val vizio = IrRemotes().find("vizio")!!
        assertEquals(38, vizio.buttons.size)
        val power = vizio.button("power")!!.code.signal()
        assertEquals(38_000, power.frequencyHz)
        assertEquals(listOf(9019, 4523, 552), power.pattern.take(3))
        assertEquals(71, power.pattern.size) // the file's 72 times, less the trailing gap
        val pioneer = IrRemotes().find("pioneer")!!
        assertEquals(56, pioneer.buttons.size)
        listOf("power", "vol+", "vol-", "mute", "input", "hdmi1", "up", "enter").forEach { assertNotNull(pioneer.button(it), it) }
        // Its HDMI codes are two NEC frames back to back.
        assertEquals(135, pioneer.button("hdmi1")!!.code.signal().pattern.size)
    }

    @Test
    fun addingAButtonMakesARemote() {
        val r = IrRemotes().put("tv", "power", IrCode.Nec(4, 8)).put("tv", "mute", IrCode.Nec(4, 9))
        assertEquals(listOf("power", "mute"), r.find("tv")!!.buttons.map { it.name })
        val replaced = r.put("tv", "power", IrCode.Nec(4, 0x40))
        assertEquals(IrCode.Nec(4, 0x40), replaced.find("TV")!!.button("POWER")!!.code)
        assertEquals(2, replaced.find("tv")!!.buttons.size)
    }

    @Test
    fun changingABuiltInSavesACopyAndRemovingItRestoresTheBuiltIn() {
        val r = IrRemotes().put("lg", "input", IrCode.Nec(4, 0x0B))
        val lg = r.find("lg")!!
        assertEquals(7, lg.buttons.size)
        assertEquals(false, lg.builtIn)
        assertEquals(1, r.all.count { it.name == "lg" })
        assertEquals(IrRemotes.PRESETS[1], r.remove("lg", null).find("lg"))
    }

    @Test
    fun removingTheLastButtonRemovesTheRemote() {
        val r = IrRemotes().put("tv", "power", IrCode.Nec(4, 8))
        assertNull(r.remove("tv", "power").find("tv"))
    }

    @Test
    fun savesAndLoadsAsText() {
        val r = IrRemotes()
            .put("tv", "power", IrCode.Nec(4, 8))
            .put("amp", "vol+", IrCode.Rc5(0x10, 0x10))
            .put("amp", "raw", IrCode.Raw(38_000, listOf(100, 200, 300)))
        val text = r.serialize()
        assertEquals("tv power nec 04 08\namp vol+ rc5 10 10\namp raw raw 38000 100 200 300", text)
        assertEquals(r, IrRemotes.parse(text))
    }

    @Test
    fun loadingSkipsLinesItCannotRead() {
        val r = IrRemotes.parse("tv power nec 04 08\ngarbage\ntv mute jvc 1 2\n\ntv vol+ nec 04 02")
        assertEquals(listOf("power", "vol+"), r.find("tv")!!.buttons.map { it.name })
        assertEquals(IrRemotes(), IrRemotes.parse(""))
    }

    @Test
    fun helpFitsTheScreen() {
        IrRemotes.HELP.forEach { assertTrue(it.length <= 22, "too wide: $it") }
    }
}

class IrCommandTest {
    private val fake = IrFakeActions()
    private val runner = CommandRunner(fake)
    private fun run(line: String) = runner.run(line, emptyList())
    private fun texts(r: CommandRunner.Result) = r.lines.map { it.text }

    @Test
    fun parsesEachForm() {
        assertEquals(Command.Ir(IrAction.Status), CommandParser.parse("ir"))
        assertEquals(Command.Ir(IrAction.Help), CommandParser.parse("ir help"))
        assertEquals(Command.Ir(IrAction.Open("tv")), CommandParser.parse("ir TV"))
        assertEquals(Command.Ir(IrAction.Send("tv", "vol+")), CommandParser.parse("remote tv Vol+"))
        assertEquals(Command.Ir(IrAction.Show("tv")), CommandParser.parse("ir show tv"))
        assertEquals(Command.Ir(IrAction.Add("tv", "power", IrCode.Nec(4, 8))), CommandParser.parse("ir add tv power nec 04 08"))
        assertEquals(Command.Ir(IrAction.Remove("tv", null)), CommandParser.parse("ir rm tv"))
        assertEquals(Command.Ir(IrAction.Remove("tv", "power")), CommandParser.parse("ir rm tv power"))
    }

    @Test
    fun badLinesGiveUsage() {
        assertEquals(Command.Usage("usage: ir <remote> <btn>"), CommandParser.parse("ir tv power now"))
        assertEquals(Command.Usage("usage: ir add <r> <btn> <code>"), CommandParser.parse("ir add tv power"))
        assertEquals(Command.Usage("ir: unknown type 'jvc'"), CommandParser.parse("ir add tv power jvc 1 2"))
        assertEquals(Command.Usage("ir: 'help' is a command"), CommandParser.parse("ir add help power nec 1 2"))
        assertEquals(Command.Usage("ir: names: 1-10 of a-z0-9+-_."), CommandParser.parse("ir add tv/den power nec 1 2"))
        assertEquals(Command.Usage("usage: ir show <remote>"), CommandParser.parse("ir show"))
    }

    @Test
    fun irListsRemotesAndTheBlaster() {
        assertEquals(
            listOf(
                "> ir", "ir: ready 30-60 kHz", "  samsung    6 btn", "  lg         6 btn", "  sony       6 btn",
                "  vizio      38 btn", "  pioneer    56 btn", "'ir help' for more",
            ),
            texts(run("ir")),
        )
        fake.blaster = null
        assertEquals("ir: no IR blaster", texts(run("ir"))[1])
        assertEquals(OutputLine.Kind.ERROR, run("ir").lines[1].kind)
    }

    @Test
    fun sendsAButton() {
        assertEquals(listOf("> ir lg power", "ir: lg power"), texts(run("ir lg power")))
        assertEquals(listOf(IrCode.Nec(4, 8).signal()), fake.sent)
    }

    @Test
    fun rc5TogglesBetweenPresses() {
        run("ir add tv power rc5 00 0c")
        run("ir tv power")
        run("ir tv power")
        assertEquals(listOf(IrCode.Rc5(0, 0x0C).signal(false), IrCode.Rc5(0, 0x0C).signal(true)), fake.sent)
    }

    @Test
    fun saysWhyNothingWasSent() {
        assertEquals(listOf("> ir tv power", "ir: no remote 'tv'", "'ir' lists them"), texts(run("ir tv power")))
        assertEquals(listOf("> ir lg input", "ir: no button 'input'", "'ir show lg' lists them"), texts(run("ir lg input")))
        fake.blaster = IrInfo(listOf(30_000..38_000))
        assertEquals("ir: 40 kHz unsupported", texts(run("ir sony power"))[1])
        fake.blaster = IrInfo(emptyList())
        fake.fails = true
        assertEquals("ir: send failed", texts(run("ir sony power"))[1])
        fake.blaster = null
        assertEquals("ir: no IR blaster", texts(run("ir sony power"))[1])
        assertTrue(fake.sent.isEmpty())
    }

    @Test
    fun openingARemoteShowsItsScreen() {
        val r = run("ir samsung")
        assertEquals(listOf("> ir samsung"), texts(r))
        assertEquals(IrRemotes.PRESETS[0], r.remote)
        assertNull(run("ir nope").remote)
        assertNull(run("help").remote)
    }

    @Test
    fun addShowAndRemove() {
        assertEquals(listOf("> ir add tv power nec 04 08", "ir: saved tv power"), texts(run("ir add tv power nec 04 08")))
        run("ir add tv long raw 38000 9000 4500 560 560 560 1690 560")
        assertEquals(listOf("> ir show tv", "power  nec 04 08", "long   raw 38000 9000…"), texts(run("ir show tv")))
        assertNotNull(runner.irRemotes.find("tv"))
        assertEquals("ir: removed tv power", texts(run("ir rm tv power"))[1])
        assertEquals("ir: no button 'power'", texts(run("ir rm tv power"))[1])
        assertEquals("ir: removed tv", texts(run("ir rm tv"))[1])
        assertEquals("ir: no remote 'tv'", texts(run("ir rm tv"))[1])
        assertEquals("ir: built-in remote", texts(run("ir rm lg"))[1])
        assertEquals(IrRemotes(), runner.irRemotes)
    }

    @Test
    fun theRemoteScreenSendsThroughTheRunner() {
        val lg = runner.irRemotes.find("lg")!!
        val line = runner.pressIr(lg, lg.button("vol+")!!)
        assertEquals(OutputLine("ir: lg vol+", OutputLine.Kind.INFO), line)
        assertIs<IrSignal>(fake.sent.single())
    }

    @Test
    fun heliNeedsTheBlaster() {
        val r = run("ir heli b")
        assertEquals(listOf("> ir heli b", "heli: channel b"), texts(r))
        assertEquals(SymaChannel.B, r.heli)
        fake.blaster = null
        assertEquals(listOf("> ir heli", "ir: no IR blaster"), texts(run("ir heli")))
        assertNull(run("ir heli").heli)
    }

    @Test
    fun mainHelpMentionsIr() {
        assertTrue(CommandRunner.HELP.any { it.startsWith("ir ") })
        assertEquals(listOf("> ir help") + IrRemotes.HELP, texts(run("ir help")))
    }
}

class FlipperIrTest {
    private val file = """
        Filetype: IR signals file
        Version: 1
        #
        # A test remote
        #
        name: Power
        type: raw
        frequency: 38000
        duty_cycle: 0.33
        data: 9000 4500 560 560 560 40000
        #
        name: Vol_up
        type: parsed
        protocol: NEC
        address: 04 00 00 00
        command: 02 00 00 00
        #
        name: Sony
        type: parsed
        protocol: SIRC15
        address: A4 00 00 00
        command: 0B 00 00 00
        #
        name: Ext
        type: parsed
        protocol: NECext
        address: 00 7F 00 00
        command: 15 EA 00 00
        #
        name: Power
        type: raw
        frequency: 36000
        data: 100 100 100
        #
        name: Broken
        type: raw
        frequency: 38000
        data: 100 0 100
        #
        name: Weird
        type: parsed
        protocol: Kaseikyo
        address: 01 00 00 00
        command: 01 00 00 00
    """.trimIndent()

    @Test
    fun readsRawAndParsedButtons() {
        val parsed = FlipperIr.parse(file)
        assertEquals(listOf("Power", "Vol_up", "Sony", "Ext"), parsed.buttons.map { it.name })
        assertEquals(IrCode.Raw(38_000, listOf(9000, 4500, 560, 560, 560)), parsed.buttons[0].code)
        assertEquals(IrCode.Nec(0x04, 0x02), parsed.buttons[1].code)
        assertEquals(IrCode.Sirc(15, 0xA4, 0x0B), parsed.buttons[2].code)
        assertEquals(IrCode.Nec(0x7F00, 0xEA15), parsed.buttons[3].code)
    }

    @Test
    fun skipsWhatItCannotSend() {
        assertEquals(listOf("Broken", "Weird"), FlipperIr.parse(file).skipped)
        assertEquals(FlipperIr.Parsed(emptyList(), emptyList()), FlipperIr.parse(""))
    }
}
