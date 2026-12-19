// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.heartline.shared.model.RecordKind
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordDao {
    @Query("SELECT * FROM records WHERE startedAtMs >= :fromMs AND startedAtMs < :untilMs ORDER BY startedAtMs DESC, id")
    fun observeRange(fromMs: Long, untilMs: Long): Flow<List<RecordEntity>>

    /** Latest reading before the visible history page, even if several months were skipped. */
    @Query(
        """
        SELECT MAX(atMs) FROM (
            SELECT MAX(startedAtMs) AS atMs FROM records WHERE startedAtMs < :beforeMs
            UNION ALL SELECT MAX(minuteStartMs) FROM hr_minutes WHERE minuteStartMs < :beforeMs
            UNION ALL SELECT MAX(tsMs) FROM spo2_samples WHERE tsMs < :beforeMs
            UNION ALL SELECT MAX(tsMs) FROM skin_temp_samples WHERE tsMs < :beforeMs
            UNION ALL SELECT MAX(tsMs) FROM stress_samples WHERE tsMs < :beforeMs
            UNION ALL SELECT MAX(atMs) FROM alerts WHERE atMs < :beforeMs
            UNION ALL SELECT MAX(tsMs) FROM spo2_attempts WHERE tsMs < :beforeMs
            UNION ALL SELECT MAX(startMs) FROM stand_probes WHERE startMs < :beforeMs
            UNION ALL SELECT MAX(atMs) FROM bp_validations WHERE atMs < :beforeMs
            UNION ALL SELECT MAX(createdAtMs) FROM bp_calibrations WHERE createdAtMs < :beforeMs
        )
        """,
    )
    fun previousReading(beforeMs: Long): Flow<Long?>

    @Query("SELECT * FROM records WHERE kind = :kind ORDER BY startedAtMs DESC")
    fun observe(kind: RecordKind): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE id = :id")
    fun observeById(id: String): Flow<RecordEntity?>

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun get(id: String): RecordEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM records WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: RecordEntity)

    @Query("UPDATE records SET summaryJson = :summaryJson, note = :note WHERE id = :id")
    suspend fun updateSummary(id: String, summaryJson: String, note: String?)

    @Query("DELETE FROM records WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM records WHERE id LIKE 'demo-%'")
    suspend fun deleteDemo(): Int

    @Query("DELETE FROM records")
    suspend fun deleteAll()

    @Query("SELECT * FROM records ORDER BY startedAtMs")
    suspend fun all(): List<RecordEntity>

    @Query("SELECT COUNT(*) FROM records")
    suspend fun count(): Int
}
