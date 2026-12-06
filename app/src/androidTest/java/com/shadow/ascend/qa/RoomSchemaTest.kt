package com.shadow.ascend.qa

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.data.HistoryRepository
import com.shadow.ascend.data.db.AscendDatabase
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The exported schema matches the code, migrations validate, and queued records reach Room. */
@RunWith(AndroidJUnit4::class)
class RoomSchemaTest {
    private val name = "qa-migration.db"

    @get:Rule val helper = MigrationTestHelper(Qa.inst, AscendDatabase::class.java)

    @Test fun everyVersionMigratesToTheCurrentSchema() {
        helper.createDatabase(name, 1).close()
        helper.runMigrationsAndValidate(name, AscendDatabase.VERSION, true, *AscendDatabase.MIGRATIONS).close()
    }

    @Test fun queuedRecordsFlushIntoRoom() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(Qa.ctx, AscendDatabase::class.java).build()
        Qa.reset()
        val record = WakeRecord(epochDay = 20_000, outcome = WakeOutcome.CLEAN, kind = DayKind.NORMAL, scheduledAtMs = 1L)
        Qa.c.state.putRecord(record)
        val repo = HistoryRepository({ db }, Qa.c.state)
        repo.flushPending()
        assertEquals(listOf(record), repo.allRecords())
        db.close()
    }
}
