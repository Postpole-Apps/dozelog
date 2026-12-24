package com.postpole.dozelog.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AutoBackupRetentionTest {
    private fun names(count: Int) = (1..count).map { AutoBackupRetention.fileName(LocalDate.of(2026, 1, 1).plusDays(7L * it)) }

    @Test fun threeFilesAreAllKept() = assertEquals(emptyList<String>(), AutoBackupRetention.toDelete(names(3)))

    @Test fun fourFilesAreAllKept() = assertEquals(emptyList<String>(), AutoBackupRetention.toDelete(names(4)))

    @Test fun fiveFilesRemoveTheOldest() {
        val all = names(5)
        assertEquals(listOf(all.first()), AutoBackupRetention.toDelete(all))
    }

    @Test fun tenFilesKeepTheNewestFourWhateverTheOrder() {
        val all = names(10)
        val doomed = AutoBackupRetention.toDelete(all.shuffled(java.util.Random(7)))
        assertEquals(all.take(6).sortedDescending(), doomed)
        assertTrue(all.takeLast(4).none { it in doomed })
    }

    @Test fun otherNamesAreNeverSelectedAndDoNotCountTowardsTheFour() {
        val auto = names(5)
        val others = listOf(
            "dozelog-backup.json", "dozelog-backup-2020-01-01.json.bak", "dozelog-backup-2020-1-1.json",
            "dozelog-backup-2020-13-45.json", "my-dozelog-backup-2020-01-01.json", "photo.jpg",
            "dozelog-backup-2020-01-01 (1).json", "DOZELOG-BACKUP-2020-01-01.JSON", "dozelog-export-2020-01-01.csv",
        )
        assertEquals(listOf(auto.first()), AutoBackupRetention.toDelete(others + auto))
        assertEquals(emptyList<String>(), AutoBackupRetention.toDelete(others))
    }

    @Test fun sameDayGivesTheSameNameAndIsRecognised() {
        val d = LocalDate.of(2026, 3, 9)
        assertEquals("dozelog-backup-2026-03-09.json", AutoBackupRetention.fileName(d))
        assertEquals(AutoBackupRetention.fileName(d), AutoBackupRetention.fileName(LocalDate.of(2026, 3, 9)))
        assertTrue(AutoBackupRetention.isAutoBackupName(AutoBackupRetention.fileName(d)))
        assertFalse(AutoBackupRetention.isAutoBackupName("dozelog-backup.json"))
    }

    @Test fun duplicateNamesCountOnce() {
        val all = names(4)
        assertEquals(emptyList<String>(), AutoBackupRetention.toDelete(all + all.first()))
    }
}
