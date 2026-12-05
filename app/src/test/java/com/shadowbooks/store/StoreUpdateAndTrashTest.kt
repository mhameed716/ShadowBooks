package com.shadowbooks.store

import com.shadowbooks.ui.formatQuizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreUpdateAndTrashTest {
    private val oldSha = "a".repeat(64)
    private val newSha = "b".repeat(64)

    @Test
    fun restoreGrantsCatalogRevOnlyWhenBothSizeAndShaMatch() {
        assertEquals(
            3,
            TrashBin.resolveRestoredRev(
                savedRev = 0,
                restoredSize = 10_000L,
                restoredSha256 = newSha.uppercase(),
                catalogSize = 10_000L,
                catalogRev = 3,
                catalogSha256 = newSha,
            ),
        )
    }

    @Test
    fun restoreKeepsOldFileBelowCatalogRevWhenDigestDiffers() {
        assertEquals(
            1,
            TrashBin.resolveRestoredRev(
                savedRev = 1,
                restoredSize = 10_000L,
                restoredSha256 = oldSha,
                catalogSize = 10_000L,
                catalogRev = 2,
                catalogSha256 = newSha,
            ),
        )
        // Even if the catalog kept the same rev=1 with modified content, downgrade below it.
        assertEquals(
            0,
            TrashBin.resolveRestoredRev(
                savedRev = 1,
                restoredSize = 10_000L,
                restoredSha256 = oldSha,
                catalogSize = 10_000L,
                catalogRev = 1,
                catalogSha256 = newSha,
            ),
        )
    }

    @Test
    fun restoreKeepsOldFileBelowCatalogRevWhenSizeDiffers() {
        assertEquals(
            0,
            TrashBin.resolveRestoredRev(
                savedRev = 0,
                restoredSize = 9_500L,
                restoredSha256 = oldSha,
                catalogSize = 10_000L,
                catalogRev = 2,
                catalogSha256 = newSha,
            ),
        )
    }

    @Test
    fun restoreWithoutCatalogPreservesSavedRevWithoutPromoting() {
        assertEquals(
            1,
            TrashBin.resolveRestoredRev(
                savedRev = 1,
                restoredSize = 10_000L,
                restoredSha256 = oldSha,
                catalogSize = null,
                catalogRev = null,
                catalogSha256 = null,
            ),
        )
        assertEquals(
            0,
            TrashBin.resolveRestoredRev(
                savedRev = 0,
                restoredSize = 10_000L,
                restoredSha256 = oldSha,
                catalogSize = 10_000L,
                catalogRev = 2,
                catalogSha256 = "",
            ),
        )
    }

    @Test
    fun needsUpdateDetectsRevSizeAndDigestChanges() {
        assertFalse(StoreContent.needsUpdate(false, 0L, 0, "", 100L, 2, newSha))
        assertFalse(StoreContent.needsUpdate(true, 100L, 2, newSha.uppercase(), 100L, 2, newSha))
        // Revision increased
        assertTrue(StoreContent.needsUpdate(true, 100L, 1, oldSha, 100L, 2, newSha))
        // File size changed even if rev matched (previously broke because isInstalled returned false)
        assertTrue(StoreContent.needsUpdate(true, 95L, 2, newSha, 100L, 2, newSha))
        // Same rev and size, but different SHA-256
        assertTrue(StoreContent.needsUpdate(true, 100L, 2, oldSha, 100L, 2, newSha))
        // Legacy registry without recorded sha256 stays up to date when rev and size match
        assertFalse(StoreContent.needsUpdate(true, 100L, 2, "", 100L, 2, newSha))
    }

    @Test
    fun trashReasonParsesUnknownAndKnownValuesSafely() {
        assertEquals(TrashReason.DELETED, TrashReason.fromStored(null))
        assertEquals(TrashReason.DELETED, TrashReason.fromStored(""))
        assertEquals(TrashReason.DELETED, TrashReason.fromStored("UNKNOWN"))
        assertEquals(TrashReason.REPLACED_BY_UPDATE, TrashReason.fromStored("REPLACED_BY_UPDATE"))
        assertEquals(TrashReason.SWAPPED_ON_RESTORE, TrashReason.fromStored("SWAPPED_ON_RESTORE"))
    }

    @Test
    fun trashRemainingDaysComputesCountdownAndDisablesWhenZero() {
        val dayMs = 24L * 60L * 60L * 1000L
        val deletedAt = 10_000_000L
        assertEquals(null, TrashBin.remainingDays(deletedAt, retentionDays = 0, nowMillis = deletedAt + 5 * dayMs))
        assertEquals(30, TrashBin.remainingDays(deletedAt, retentionDays = 30, nowMillis = deletedAt))
        assertEquals(25, TrashBin.remainingDays(deletedAt, retentionDays = 30, nowMillis = deletedAt + 5 * dayMs))
        assertEquals(1, TrashBin.remainingDays(deletedAt, retentionDays = 7, nowMillis = deletedAt + 6 * dayMs + 1_000L))
        assertEquals(0, TrashBin.remainingDays(deletedAt, retentionDays = 7, nowMillis = deletedAt + 8 * dayMs))
    }

    @Test
    fun formatQuizTimeDisplaysHoursAndMinutes() {
        assertEquals("3:00", formatQuizTime(3 * 60 * 60))
        assertEquals("2:59", formatQuizTime(3 * 60 * 60 - 1))
        assertEquals("2:59", formatQuizTime(2 * 60 * 60 + 59 * 60))
        assertEquals("1:30", formatQuizTime(90 * 60))
        assertEquals("1:00", formatQuizTime(60 * 60))
        assertEquals("0:59", formatQuizTime(59 * 60 + 59))
        assertEquals("0:45", formatQuizTime(45 * 60))
        assertEquals("0:01", formatQuizTime(60))
        assertEquals("0:00", formatQuizTime(0))
        assertEquals("0:00", formatQuizTime(-120))
    }
}
