package com.abanana.abattery.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BatteryDao {
    @Upsert suspend fun upsertProfile(profile: BatteryProfileEntity)
    @Query("UPDATE battery_profiles SET designCapacityMah=:capacityMah,capacitySource=:source WHERE id=:id " +
        "AND designCapacityMah IS NULL AND id=(SELECT activeProfileId FROM battery_profile_state WHERE id=1)")
    suspend fun initializeProfileCapacity(id: String, capacityMah: Int, source: String): Int
    @Query("SELECT * FROM battery_profiles ORDER BY effectiveFromMs DESC, id DESC")
    fun observeProfiles(): Flow<List<BatteryProfileEntity>>
    @Query("SELECT * FROM battery_profiles ORDER BY effectiveFromMs DESC, id DESC")
    suspend fun profiles(): List<BatteryProfileEntity>
    @Query("SELECT * FROM battery_profiles WHERE id = :id")
    suspend fun profileById(id: String): BatteryProfileEntity?
    @Query("SELECT * FROM battery_profiles WHERE id = (SELECT activeProfileId FROM battery_profile_state WHERE id = 1)")
    suspend fun activeProfile(): BatteryProfileEntity?
    @Query("SELECT * FROM battery_profiles WHERE id = (SELECT activeProfileId FROM battery_profile_state WHERE id = 1)")
    fun observeActiveProfile(): Flow<BatteryProfileEntity?>
    @Upsert suspend fun setProfileState(state: BatteryProfileStateEntity)

    @Upsert suspend fun upsertSessionQuality(quality: SessionQualityEntity)
    @Query("SELECT * FROM session_quality WHERE sessionId = :sessionId")
    suspend fun sessionQuality(sessionId: Long): SessionQualityEntity?
    @Query("SELECT * FROM session_quality WHERE sessionId IN (:ids)")
    suspend fun sessionQualities(ids: List<Long>): List<SessionQualityEntity>
    @Query("SELECT sessions.* FROM sessions LEFT JOIN session_quality q ON q.sessionId = sessions.id " +
        "WHERE endTs IS NOT NULL AND (q.sessionId IS NULL OR q.version < :version) ORDER BY startTs DESC, sessions.id DESC LIMIT :limit")
    suspend fun pendingSessionQuality(version: Int, limit: Int): List<SessionEntity>
    @Query("SELECT * FROM session_samples WHERE sessionId = :sessionId AND " +
        "(ts > :afterTs OR (ts = :afterTs AND id > :afterId)) ORDER BY ts, id LIMIT :limit")
    suspend fun qualitySamplePage(sessionId: Long, afterTs: Long, afterId: Long, limit: Int): List<SessionSampleEntity>
    @Query("SELECT COUNT(*) AS total, COALESCE(SUM(CASE WHEN q.version = :version THEN 1 ELSE 0 END),0) AS evaluated, " +
        "COALESCE(SUM(CASE WHEN q.version = :version AND q.eligible = 1 THEN 1 ELSE 0 END),0) AS eligible, " +
        "COALESCE(SUM(CASE WHEN q.version = :version AND q.eligible = 0 THEN 1 ELSE 0 END),0) AS excluded " +
        "FROM sessions s LEFT JOIN session_quality q ON s.id=q.sessionId " +
        "WHERE s.profileId=:profileId AND s.type=:type AND s.endTs IS NOT NULL AND s.endTs>=:sinceMs")
    suspend fun qualityCounts(profileId: String, type: Int, version: Int, sinceMs: Long): QualityCounts
    @Query("SELECT COUNT(*) FROM sessions s JOIN session_quality q ON s.id=q.sessionId " +
        "WHERE s.profileId=:profileId AND s.type=0 AND s.endTs>=:sinceMs AND q.version=:version AND q.eligible=0 AND (" +
        "q.reasonCodes LIKE '%counter_jump%' OR q.reasonCodes LIKE '%counter_reversed%' OR q.reasonCodes LIKE '%counter_invalid%' OR " +
        "q.reasonCodes LIKE '%soc_invalid%' OR q.reasonCodes LIKE '%soc_reversed%' OR q.reasonCodes LIKE '%soc_jump%' OR " +
        "q.reasonCodes LIKE '%sample_gap%' OR q.reasonCodes LIKE '%time_order%' OR q.reasonCodes LIKE '%profile_boundary%')")
    suspend fun anomalousQualityCount(profileId: String, version: Int, sinceMs: Long): Int
    @Query("SELECT s.* FROM sessions s JOIN session_quality q ON s.id=q.sessionId " +
        "WHERE s.profileId=:profileId AND s.type=:type AND s.endTs IS NOT NULL AND q.eligible=1 AND q.version=:version " +
        "AND s.crossesProfileBoundary=0 AND (q.version>=2 OR (s.deltaSoc>=:minDeltaSoc AND s.mahDelta IS NOT NULL)) ORDER BY s.startTs DESC,s.id DESC LIMIT :limit")
    suspend fun healthEligibleSessionsForProfile(profileId: String, type: Int, minDeltaSoc: Int, version: Int, limit: Int): List<SessionEntity>
    @Query("SELECT s.* FROM sessions s JOIN session_quality q ON s.id=q.sessionId " +
        "WHERE s.profileId=:profileId AND s.type=0 AND s.endTs>=:sinceMs AND q.eligible=1 AND q.version=:version " +
        "AND s.crossesProfileBoundary=0 AND s.healthPercent IS NOT NULL ORDER BY s.endTs,s.id")
    fun observeHealthHistoryForProfile(profileId: String, sinceMs: Long, version: Int = 2): Flow<List<SessionEntity>>
    @Query("SELECT s.*,q.evidence AS measurementEvidence FROM sessions s JOIN session_quality q ON s.id=q.sessionId " +
        "WHERE s.profileId=:profileId AND s.type=0 AND s.endTs>=:sinceMs AND q.eligible=1 AND q.version=:version " +
        "AND s.crossesProfileBoundary=0 AND s.healthPercent IS NOT NULL ORDER BY s.endTs,s.id")
    fun observeHealthMeasurements(profileId: String, sinceMs: Long, version: Int): Flow<List<HealthMeasurementRow>>
    @Query("SELECT s.* FROM sessions s JOIN session_quality q ON s.id=q.sessionId " +
        "WHERE s.profileId=:profileId AND s.type=0 AND s.endTs IS NOT NULL AND s.healthPercent IS NULL AND q.eligible=1 " +
        "AND (q.version>=2 OR s.deltaSoc>=:minDeltaSoc) AND q.version=:estimateVersion ORDER BY s.endTs,s.id LIMIT :limit")
    suspend fun healthSnapshotsPendingBatch(profileId: String, minDeltaSoc: Int, estimateVersion: Int, limit: Int): List<SessionEntity>
    @Query("SELECT * FROM sessions WHERE profileId=:profileId AND type=:type AND endTs IS NOT NULL AND interrupted=0 " +
        "AND crossesProfileBoundary=0 AND ABS(deltaSoc)>=:minDeltaSoc AND mahDelta IS NOT NULL AND activeMs>0 ORDER BY startTs DESC,id DESC LIMIT :limit")
    suspend fun drainEligibleSessionsForProfile(profileId: String, type: Int, minDeltaSoc: Int, limit: Int): List<SessionEntity>

    // History uses stable (startTs,id) keys; pages and graph windows never read child tables.
    @Query("SELECT * FROM sessions WHERE endTs IS NOT NULL AND type=:type AND (:profileId IS NULL OR profileId=:profileId) " +
        "AND (:beforeTs IS NULL OR startTs<:beforeTs OR (startTs=:beforeTs AND id<:beforeId)) ORDER BY startTs DESC,id DESC LIMIT :limit")
    suspend fun historyPage(type: Int, profileId: String?, beforeTs: Long?, beforeId: Long?, limit: Int): List<SessionEntity>
    @Query("SELECT * FROM sessions WHERE endTs IS NOT NULL AND type=:type AND (:profileId IS NULL OR profileId=:profileId) " +
        "AND (startTs>:afterTs OR (startTs=:afterTs AND id>:afterId)) ORDER BY startTs,id LIMIT :limit")
    suspend fun historyNewer(type: Int, profileId: String?, afterTs: Long, afterId: Long, limit: Int): List<SessionEntity>
    @Query("SELECT COUNT(*) AS count,MIN(startTs) AS earliestMs,MAX(startTs) AS latestMs FROM sessions " +
        "WHERE endTs IS NOT NULL AND type=:type AND (:profileId IS NULL OR profileId=:profileId)")
    suspend fun historyBounds(type: Int, profileId: String?): HistoryBounds
    @Query("SELECT COUNT(*) AS count,MIN(startTs) AS earliestMs,MAX(startTs) AS latestMs FROM sessions " +
        "WHERE endTs IS NOT NULL AND type=:type AND (:profileId IS NULL OR profileId=:profileId)")
    fun observeHistoryBounds(type: Int, profileId: String?): Flow<HistoryBounds>
    @Query("SELECT * FROM sessions WHERE id IN (:ids) AND endTs IS NOT NULL ORDER BY startTs DESC,id DESC")
    fun observeHistoryRows(ids: List<Long>): Flow<List<SessionEntity>>
    @Query("SELECT * FROM sessions WHERE endTs IS NOT NULL AND type=:type AND (:profileId IS NULL OR profileId=:profileId) " +
        "AND startTs<:timestamp ORDER BY startTs DESC,id DESC LIMIT 1")
    suspend fun historyBeforeTime(type: Int, profileId: String?, timestamp: Long): SessionEntity?
    @Query("SELECT * FROM sessions WHERE endTs IS NOT NULL AND type=:type AND (:profileId IS NULL OR profileId=:profileId) " +
        "AND startTs>=:timestamp ORDER BY startTs,id DESC LIMIT 1")
    suspend fun historyAfterTime(type: Int, profileId: String?, timestamp: Long): SessionEntity?
    @Query("SELECT COUNT(*) FROM sessions WHERE startTs>=:boundary AND profileId=:profileId")
    suspend fun boundaryAfterCount(profileId: String, boundary: Long): Int
    @Query("SELECT * FROM sessions WHERE profileId=:profileId AND startTs<:boundary AND (endTs>:boundary OR endTs IS NULL)")
    suspend fun boundaryCrossing(profileId: String, boundary: Long): List<SessionEntity>
    @Query("UPDATE sessions SET profileId=:newId WHERE profileId=:oldId AND startTs>=:boundary")
    suspend fun reassignAfter(oldId: String, newId: String, boundary: Long): Int
    @Query("UPDATE sessions SET crossesProfileBoundary=1 WHERE id IN (:ids)")
    suspend fun markBoundaryCrossing(ids: List<Long>)
    @Query("DELETE FROM session_quality WHERE sessionId IN (:ids)")
    suspend fun deleteQuality(ids: List<Long>)
    @Query("SELECT id FROM sessions WHERE endTs IS NOT NULL AND endTs<:before ORDER BY startTs,id LIMIT :limit")
    suspend fun deletableSessionIds(before: Long, limit: Int): List<Long>
    @Query("DELETE FROM session_samples WHERE sessionId IN (:ids)") suspend fun deleteSamplesFor(ids: List<Long>): Int
    @Query("DELETE FROM session_app_usage WHERE sessionId IN (:ids)") suspend fun deleteUsagesFor(ids: List<Long>): Int
    @Query("DELETE FROM sessions WHERE id IN (:ids) AND endTs IS NOT NULL") suspend fun deleteSessions(ids: List<Long>): Int
    @Query("SELECT * FROM sessions WHERE uuid=:uuid") suspend fun sessionByUuid(uuid: String): SessionEntity?

    @Insert
    suspend fun insertSample(sample: BatterySampleEntity)

    @Query("SELECT COUNT(*) FROM battery_samples WHERE timestampMs >= :since")
    suspend fun sampleCountSince(since: Long): Int

    @Query("DELETE FROM battery_samples WHERE timestampMs < :before")
    suspend fun pruneSamplesBefore(before: Long): Int

    @Query("SELECT * FROM battery_samples WHERE timestampMs >= :since ORDER BY timestampMs ASC")
    suspend fun samplesSince(since: Long): List<BatterySampleEntity>

    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Update
    suspend fun updateSession(session: SessionEntity)

    @Query("SELECT * FROM sessions WHERE endTs IS NULL AND type = :type ORDER BY startTs DESC,id DESC LIMIT 1")
    suspend fun openSession(type: Int): SessionEntity?

    @Query("SELECT * FROM sessions WHERE endTs IS NOT NULL AND type = :type ORDER BY startTs DESC,id DESC LIMIT :limit")
    fun observeRecentSessions(type: Int, limit: Int): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun sessionById(id: Long): SessionEntity?

    @Query("SELECT COUNT(*) FROM sessions WHERE type = :type AND endTs IS NOT NULL")
    suspend fun completedSessionCount(type: Int): Int

    @Insert
    suspend fun insertSessionSample(sample: SessionSampleEntity)

    @Query("SELECT * FROM session_samples WHERE sessionId = :sessionId ORDER BY ts ASC")
    suspend fun sessionSamples(sessionId: Long): List<SessionSampleEntity>
    @Query("SELECT a.*,s.type AS sessionType FROM session_samples a JOIN sessions s ON a.sessionId=s.id " +
        "WHERE a.ts>=:sinceMs AND a.ts<=:untilMs AND (a.ts>:afterTs OR (a.ts=:afterTs AND a.id>:afterId)) " +
        "ORDER BY a.ts,a.id LIMIT :limit")
    suspend fun collectionSamplePage(sinceMs: Long, untilMs: Long, afterTs: Long, afterId: Long, limit: Int): List<CollectionSampleRow>
    @Query("SELECT MAX(ts) FROM session_samples")
    suspend fun lastCollectionSampleTime(): Long?

    @Query("SELECT * FROM session_samples WHERE sessionId = :sessionId ORDER BY ts DESC LIMIT :limit")
    suspend fun recentSessionSamples(sessionId: Long, limit: Int): List<SessionSampleEntity>

    @Insert
    suspend fun insertAppUsages(rows: List<SessionAppUsageEntity>)

    @Query("SELECT * FROM session_app_usage WHERE sessionId = :sessionId ORDER BY startOffsetMs ASC")
    suspend fun appUsages(sessionId: Long): List<SessionAppUsageEntity>

}

data class HistoryBounds(val count: Int, val earliestMs: Long?, val latestMs: Long?)
data class QualityCounts(val total: Int, val evaluated: Int, val eligible: Int, val excluded: Int)

data class HealthMeasurementRow(@androidx.room.Embedded val session: SessionEntity, val measurementEvidence: String)
data class CollectionSampleRow(@androidx.room.Embedded val sample: SessionSampleEntity, val sessionType: Int)
