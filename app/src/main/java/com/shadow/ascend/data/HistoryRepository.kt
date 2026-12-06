package com.shadow.ascend.data

import com.shadow.ascend.data.db.AscendDatabase
import com.shadow.ascend.data.db.EventEntity
import com.shadow.ascend.data.db.WakeRecordEntity
import com.shadow.ascend.domain.WakeRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Room-backed history. Only touched once the user is unlocked. */
class HistoryRepository(
    private val database: () -> AscendDatabase,
    private val state: EngineStateStore,
) {
    fun records(): Flow<List<WakeRecord>> = database().wakeRecords().observeAll().map { list -> list.map { it.toDomain() } }

    fun events(limit: Int = 50): Flow<List<EventEntity>> = database().events().observeRecent(limit)

    suspend fun allRecords(): List<WakeRecord> = database().wakeRecords().all().map { it.toDomain() }

    /** Moves queued records and events from device-protected storage into Room. */
    suspend fun flushPending() {
        val records = state.takePendingRecords()
        if (records.isNotEmpty()) {
            try {
                database().wakeRecords().upsertAll(records.map(WakeRecordEntity::from))
            } catch (e: Exception) {
                state.requeueRecords(records)
                throw e
            }
        }
        val events = state.takePendingEvents()
        if (events.isNotEmpty()) {
            database().events().insertAll(events.map { EventEntity(atMs = it.atMs, type = it.type, message = it.message) })
            database().events().deleteOlderThan(System.currentTimeMillis() - 90L * 24 * 3600 * 1000)
        }
    }
}
