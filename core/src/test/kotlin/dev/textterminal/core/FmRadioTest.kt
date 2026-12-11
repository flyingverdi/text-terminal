package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FmRadioTest {
    private fun app(label: String, pkg: String = "pkg.$label") = AppEntry(label, pkg, "Main")

    @Test
    fun knownPackageWinsOverLabel() {
        val apps = listOf(app("Radio Garden"), app("Radio", "com.example.radio"), app("FM Radio", "com.android.fmradio"))
        assertEquals("com.android.fmradio", FmRadio.pickApp(apps)?.packageName)
    }

    @Test
    fun mediatekPackageIsKnown() {
        assertEquals("Tuner", FmRadio.pickApp(listOf(app("Tuner", "com.mediatek.fmradio")))?.label)
    }

    @Test
    fun fallsBackToTheLabel() {
        assertEquals("FM", FmRadio.pickApp(listOf(app("Calculator"), app("FM")))?.label)
        assertEquals("Radio", FmRadio.pickApp(listOf(app("Radio Garden"), app("Radio")))?.label)
        assertEquals("My FM Radio", FmRadio.pickApp(listOf(app("My FM Radio")))?.label)
    }

    @Test
    fun streamingAppsAreNotMistakenForTheTuner() {
        assertNull(FmRadio.pickApp(listOf(app("Radio Garden"), app("TuneIn Radio"), app("Calculator"))))
    }
}
