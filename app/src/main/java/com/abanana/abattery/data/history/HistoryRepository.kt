package com.abanana.abattery.data.history

import com.abanana.abattery.data.db.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class HistoryCursor(val startTs: Long, val id: Long) {
    companion object { fun of(row: SessionEntity) = HistoryCursor(row.startTs,row.id) }
}
data class HistoryLocation(val session: SessionEntity, val actualDate: LocalDate)

@Singleton
class HistoryRepository @Inject constructor(private val dao: BatteryDao, private val gate: DatabaseOperationGate) {
    val revision get()=gate.revision
    suspend fun page(type: Int, profileId: String? = null, before: HistoryCursor? = null, limit: Int = 80): List<SessionEntity> =
        dao.historyPage(type, profileId, before?.startTs, before?.id, limit.coerceIn(1,100))
    suspend fun newer(type: Int, profileId: String?, after: HistoryCursor, limit: Int = 80): List<SessionEntity> =
        dao.historyNewer(type,profileId,after.startTs,after.id,limit.coerceIn(1,100)).reversed()
    suspend fun bounds(type: Int, profileId: String? = null): HistoryBounds = dao.historyBounds(type,profileId)

    /** Calendar-day distance, with newer dates winning ties; never assumes a 24-hour local day. */
    suspend fun locateDate(type: Int, profileId: String?, target: LocalDate, zone: ZoneId = ZoneId.systemDefault()): HistoryLocation? {
        val start = target.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = target.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val later = dao.historyAfterTime(type, profileId, start)
        val earlier = dao.historyBeforeTime(type, profileId, start)
        if (later != null && later.startTs < end) return HistoryLocation(later, target)
        val row = when {
            later == null -> earlier
            earlier == null -> later
            else -> {
                val oldDay = Instant.ofEpochMilli(earlier.startTs).atZone(zone).toLocalDate()
                val newDay = Instant.ofEpochMilli(later.startTs).atZone(zone).toLocalDate()
                if (abs(ChronoUnit.DAYS.between(target,newDay)) <= abs(ChronoUnit.DAYS.between(target,oldDay))) later else earlier
            }
        } ?: return null
        return HistoryLocation(row, Instant.ofEpochMilli(row.startTs).atZone(zone).toLocalDate())
    }

    suspend fun aroundSession(type: Int, profileId: String?, sessionId: Long, limit: Int = 80,
        fallbackTimestampMs: Long? = null): List<SessionEntity> {
        val found = dao.sessionById(sessionId)?.takeIf {
            it.type == type && it.endTs != null && (profileId == null || it.profileId == profileId)
        }
        val row = found ?: fallbackTimestampMs?.let { timestamp ->
            val older = dao.historyBeforeTime(type, profileId, timestamp)
            val newer = dao.historyAfterTime(type, profileId, timestamp)
            when {
                older == null -> newer
                newer == null -> older
                abs(newer.startTs - timestamp) <= abs(older.startTs - timestamp) -> newer
                else -> older
            }
        } ?: return page(type,profileId,limit=limit)
        val half = (limit.coerceIn(2,100)/2)
        val newer = newer(type,profileId,HistoryCursor.of(row),half)
        val remaining=limit.coerceIn(2,100)-newer.size-1
        return newer + row + if(remaining>0) page(type,profileId,HistoryCursor.of(row),remaining) else emptyList()
    }
}
