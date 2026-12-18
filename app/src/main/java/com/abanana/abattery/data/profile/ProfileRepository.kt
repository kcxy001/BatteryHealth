package com.abanana.abattery.data.profile

import com.abanana.abattery.domain.model.BatteryCapacityRules

import androidx.room.withTransaction
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.db.*
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.io.File
import android.os.Build

data class BoundaryPreview(
    val activeProfileId: String,
    val effectiveFromMs: Long,
    val reassignedCount: Int,
    val crossingSessionIds: List<Long>,
)

@Singleton
class ProfileRepository @Inject constructor(
    private val db: AppDatabase,
    private val dao: BatteryDao,
    private val battery: BatteryDataSource,
    private val gate: DatabaseOperationGate,
) {
    fun observeProfiles(): Flow<List<BatteryProfileEntity>> = dao.observeProfiles()
    fun observeActiveProfile(): Flow<BatteryProfileEntity> = dao.observeActiveProfile().map { it ?: activeProfile() }
    suspend fun profile(id: String): BatteryProfileEntity? = dao.profileById(id)

    /** Must also work on a newly-created Room database (no migration runs there). */
    suspend fun activeProfile(): BatteryProfileEntity {
        val current = dao.activeProfile()
        if (current != null) {
            if (current.id == "original" && current.designCapacityMah == null) {
                val (capacity,source) = originalCapacity()
                if (capacity != null) {
                    // A delayed hardware read must not overwrite a user edit or reactivate an archived profile.
                    dao.initializeProfileCapacity(current.id,capacity,source)
                }
                return dao.activeProfile() ?: current
            }
            return current
        }
        return db.withTransaction {
            val (capacity,source)=originalCapacity()
            dao.activeProfile() ?: BatteryProfileEntity("original", "原电池", 0,
                designCapacityMah=capacity, capacitySource=source, createdAtMs=System.currentTimeMillis())
                .also { dao.upsertProfile(it); dao.setProfileState(BatteryProfileStateEntity(activeProfileId=it.id)) }
        }
    }

    suspend fun updateCapacity(id: String, capacityMah: Int, source: String = "user") = gate.run {
        require(capacityMah in BatteryCapacityRules.MAH_RANGE) { "invalid_capacity" }
        require(source in setOf("user", "system", "fallback", "unknown"))
        val row = dao.profileById(id) ?: error("profile_missing")
        dao.upsertProfile(row.copy(designCapacityMah=capacityMah, capacitySource=source))
        gate.invalidate()
        // Historical healthDesignMah/healthPercent are intentionally immutable.
    }

    suspend fun previewBoundary(atMs: Long): BoundaryPreview {
        val active = activeProfile()
        require(atMs >= active.effectiveFromMs && atMs <= System.currentTimeMillis()) { "invalid_boundary" }
        return BoundaryPreview(active.id, atMs, dao.boundaryAfterCount(active.id, atMs),
            dao.boundaryCrossing(active.id, atMs).map { it.id })
    }

    /** Caller holds DatabaseOperationGate and closes/reopens live sessions in this transaction. */
    suspend fun replaceLocked(name: String, capacityMah: Int, atMs: Long, notes: String,
        preview: BoundaryPreview?): BatteryProfileEntity {
        require(name.isNotBlank() && name.length <= 100 && notes.length <= 2000)
        require(capacityMah in BatteryCapacityRules.MAH_RANGE) { "invalid_capacity" }
        val actual = previewBoundary(atMs)
        if (atMs < System.currentTimeMillis()-5000L) require(preview == actual) { "boundary_preview_changed" }
        val old = activeProfile()
        val next = BatteryProfileEntity(UUID.randomUUID().toString(), name.trim(), atMs,
            designCapacityMah=capacityMah, capacitySource="user", notes=notes.trim(), createdAtMs=System.currentTimeMillis())
        dao.upsertProfile(old.copy(effectiveToMs=atMs, archived=true))
        dao.upsertProfile(next)
        dao.reassignAfter(old.id, next.id, atMs)
        if (actual.crossingSessionIds.isNotEmpty()) {
            dao.markBoundaryCrossing(actual.crossingSessionIds)
            dao.deleteQuality(actual.crossingSessionIds)
        }
        dao.setProfileState(BatteryProfileStateEntity(activeProfileId=next.id))
        return next
    }

    private fun originalCapacity(): Pair<Int?,String> {
        val system=try { File("/sys/class/power_supply/battery/charge_full_design").readText().trim().toLongOrNull()
            ?.let { (if(it>100_000) it/BatteryCapacityRules.UAH_PER_MAH else it).toInt() }?.takeIf { it in BatteryCapacityRules.MAH_RANGE } } catch(_:Exception) { null }
        if(system!=null) return system to "system"
        val fallback=battery.designCapacityMahFallback() ?: mapOf("23127PN0CC" to 4610,"23127PN0CG" to 4610,"MI 9" to 3300)[Build.MODEL]
        return fallback to if(fallback==null) "unknown" else "fallback"
    }
}
