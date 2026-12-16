package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BadgesTest {
    private fun p(pkg: String, group: String? = null, summary: Boolean = false, ongoing: Boolean = false, number: Int = 0, badge: Boolean = true) =
        Badges.Posted(pkg, group, summary, ongoing, number, badge)

    @Test fun countsOnePerNotification() {
        assertEquals(mapOf("mail" to 2, "chat" to 1), Badges.count(listOf(p("mail"), p("mail"), p("chat"))))
    }

    @Test fun usesNumberWhenSet() {
        assertEquals(mapOf("mail" to 12), Badges.count(listOf(p("mail", number = 12))))
    }

    @Test fun skipsOngoingAndBadgeOff() {
        assertEquals(emptyMap(), Badges.count(listOf(p("music", ongoing = true), p("promo", badge = false))))
    }

    @Test fun summaryLeftOutWhenGroupHasChildren() {
        val posted = listOf(p("chat", "g", summary = true), p("chat", "g"), p("chat", "g"), p("chat", "g"))
        assertEquals(mapOf("chat" to 3), Badges.count(posted))
    }

    @Test fun loneSummaryStillCounts() {
        assertEquals(mapOf("chat" to 1), Badges.count(listOf(p("chat", "g", summary = true))))
    }

    @Test fun summaryOfOtherGroupNotHidden() {
        val posted = listOf(p("chat", "a", summary = true), p("chat", "b"))
        assertEquals(mapOf("chat" to 2), Badges.count(posted))
    }

    @Test fun labels() {
        assertNull(Badges.label(null))
        assertNull(Badges.label(0))
        assertEquals("7", Badges.label(7))
        assertEquals("99", Badges.label(99))
        assertEquals("99+", Badges.label(100))
    }

    @Test fun appUsesItsPackage() {
        val app = AppEntry("Mail", "mail", "mail.Main")
        assertEquals("4", Badges.forApp(mapOf("mail" to 4), app))
        assertNull(Badges.forApp(mapOf("chat" to 4), app))
    }
}
