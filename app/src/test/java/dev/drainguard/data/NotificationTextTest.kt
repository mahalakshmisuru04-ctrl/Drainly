package dev.drainguard.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTextTest {
    @Test fun replacesEverySupportedToken() {
        assertEquals("1 ч: 10.0%/ч / 8.0%/ч", NotificationText.render("{slot}: {value} / {threshold}", "1 ч", "10.0%/ч", "8.0%/ч"))
    }

    @Test fun preservesUnknownTokens() {
        assertEquals("{unknown} — Slot", NotificationText.render("{unknown} — {slot}", "Slot", "1", "2"))
    }

    @Test fun capsLongUserTemplateForNotificationUi() {
        assertEquals(NotificationText.MAX_LENGTH, NotificationText.render("x".repeat(200), "", "", "").length)
    }
}
