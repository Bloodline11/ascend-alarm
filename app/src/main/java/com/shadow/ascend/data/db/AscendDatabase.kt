package com.shadow.ascend.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "wake_records")
data class WakeRecordEntity(
    @PrimaryKey val epochDay: Long,
    val outcome: String,
    val kind: String,
    val scheduledAtMs: Long,
    val firstRingAtMs: Long?,
    val dismissedAtMs: Long?,
    val snoozes: Int,
    val wakeChecksPassed: Int,
    val wakeCheckMissed: Boolean,
    val reason: String,
    val checklistDone: Int,
) {
    fun toDomain() = WakeRecord(
        epochDay = epochDay,
        outcome = runCatching { WakeOutcome.valueOf(outcome) }.getOrDefault(WakeOutcome.FAIL),
        kind = runCatching { DayKind.valueOf(kind) }.getOrDefault(DayKind.NORMAL),
        scheduledAtMs = scheduledAtMs,
        firstRingAtMs = firstRingAtMs,
        dismissedAtMs = dismissedAtMs,
        snoozes = snoozes,
        wakeChecksPassed = wakeChecksPassed,
        wakeCheckMissed = wakeCheckMissed,
        reason = reason,
        checklistDone = checklistDone,
    )

    companion object {
        fun from(r: WakeRecord) = WakeRecordEntity(
            epochDay = r.epochDay,
            outcome = r.outcome.name,
            kind = r.kind.name,
            scheduledAtMs = r.scheduledAtMs,
            firstRingAtMs = r.firstRingAtMs,
            dismissedAtMs = r.dismissedAtMs,
            snoozes = r.snoozes,
            wakeChecksPassed = r.wakeChecksPassed,
            wakeCheckMissed = r.wakeCheckMissed,
            reason = r.reason,
            checklistDone = r.checklistDone,
        )
    }
}

@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMs: Long,
    val type: String,
    val message: String,
)

@Dao
interface WakeRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<WakeRecordEntity>)

    @Query("SELECT * FROM wake_records ORDER BY epochDay DESC")
    fun observeAll(): Flow<List<WakeRecordEntity>>

    @Query("SELECT * FROM wake_records ORDER BY epochDay DESC")
    suspend fun all(): List<WakeRecordEntity>
}

@Dao
interface EventDao {
    @Insert
    suspend fun insertAll(events: List<EventEntity>)

    @Query("SELECT * FROM events ORDER BY atMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<EventEntity>>

    @Query("DELETE FROM events WHERE atMs < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)
}

@Database(entities = [WakeRecordEntity::class, EventEntity::class], version = AscendDatabase.VERSION, exportSchema = true)
abstract class AscendDatabase : RoomDatabase() {
    abstract fun wakeRecords(): WakeRecordDao
    abstract fun events(): EventDao

    companion object {
        const val VERSION = 1
        const val NAME = "ascend.db"

        /**
         * Credential-protected storage: only open after the user has unlocked.
         *
         * Migration policy: the schema is exported to app/schemas and every version bump must ship
         * a Migration (or AutoMigration) tested by the instrumented RoomSchemaTest; there is no
         * destructive fallback on upgrade, so history is never silently wiped. Only a downgrade
         * (installing an older build by hand) drops the history tables. The alarm itself never
         * depends on Room: plan, progress and the recent ledger live in device-protected prefs.
         */
        fun create(context: Context): AscendDatabase =
            Room.databaseBuilder(context, AscendDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()

        /** Add each new Migration here when VERSION goes up. */
        val MIGRATIONS: Array<androidx.room.migration.Migration> = emptyArray()
    }
}
