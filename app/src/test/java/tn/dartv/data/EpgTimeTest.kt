package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class EpgTimeTest {
    private val amsterdam = TimeZone.getTimeZone("Europe/Amsterdam")

    // 29/11/2026 17:30 à Paris/Amsterdam = 16:30 UTC.
    private val realStart = 1_795_973_400_000L - 3_600_000L

    @Test fun localTimeWrittenAsUtcIsCorrected() {
        val wrong = 1_795_973_400_000L // 17:30 UTC, ce qu'envoie le serveur
        assertEquals(realStart, EpgTime.fix(wrong, "2026-11-29 17:30:00", amsterdam))
    }

    @Test fun correctTimestampIsKept() {
        assertEquals(realStart, EpgTime.fix(realStart, "2026-11-29 17:30:00", amsterdam))
    }

    @Test fun unknownZoneOrTextKeepsTimestamp() {
        assertEquals(42L, EpgTime.fix(42L, "2026-11-29 17:30:00", null))
        assertEquals(42L, EpgTime.fix(42L, "", amsterdam))
        assertEquals(42L, EpgTime.fix(42L, "n'importe quoi", amsterdam))
    }
}
