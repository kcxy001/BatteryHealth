package com.abanana.abattery.data.db

import android.net.Uri
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abanana.abattery.data.backup.*
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.history.*
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.data.monitor.MonitorSettings
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.storage.StorageRepository
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.zip.*
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith

/** All writes use test-package files and isolated Room databases, never the user's app database. */
@RunWith(AndroidJUnit4::class)
class BatteryFeatureDataTest {
    private val context=IsolatedTestContext()
    @After fun cleanTestContext() {context.cleanUp()}
    private fun database()=Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).build()
    private fun session(id:Long,time:Long,type:Int=0,profile:String="original",uuid:String="test-$id-$time")=SessionEntity(
        id=id,type=type,startTs=time,endTs=time+600000,startSoc=20,endSoc=80,startCounterUah=1000000,endCounterUah=3766000,
        mahDelta=2766,deltaSoc=60,avgTempDeciC=250f,screenOnRatio=0.5f,sampleCount=2,maxGapSec=15,interrupted=false,
        activeMs=600000,lastSampleTs=time+600000,healthDesignMah=4610,healthPercent=100f,capacityEstMah=4610,weight=1f,
        healthEstimateVersion=2,healthBackfilled=false,profileId=profile,uuid=uuid)
    private fun backup(db:AppDatabase):BackupRepository {
        val gate=DatabaseOperationGate();val dao=db.batteryDao()
        val profiles=ProfileRepository(db,dao,BatteryDataSource(context,dao),gate)
        return BackupRepository(context,db,dao,gate,profiles,StorageRepository(context,db,dao,gate))
    }
    private fun file()=File(context.filesDir,"feature-test-${UUID.randomUUID()}.zip")

    @Test fun tenThousandHistoryRowsUseStablePagesAndDirectDateQueries()=runBlocking {
        val db=database()
        try {
            val dao=db.batteryDao();val repo=HistoryRepository(dao,DatabaseOperationGate())
            db.withTransaction {
                for(type in 0..1) for(i in 1..5000) dao.insertSession(session((type*5000+i).toLong(),1_000_000L+(i/2)*60_000L,type))
            }
            for(type in 0..1) {
                var cursor:HistoryCursor?=null;val ids=mutableSetOf<Long>();var pages=0
                while(true) {
                    val page=repo.page(type,before=cursor)
                    if(page.isEmpty()) break
                    assertTrue(page.size<=80);assertTrue(page.all { ids.add(it.id) })
                    cursor=HistoryCursor.of(page.last());pages++
                }
                assertEquals(5000,ids.size);assertEquals(63,pages)
                assertEquals(5000,repo.bounds(type).count)
                val earliest=repo.locateDate(type,null,LocalDate.of(1970,1,1),ZoneId.of("UTC"))!!
                assertEquals(LocalDate.of(1970,1,1),earliest.actualDate)
                val jump=repo.aroundSession(type,null,(type*5000+1).toLong())
                assertTrue(jump.any { it.id==(type*5000+1).toLong() })
            }
        } finally { db.close() }
    }

    @Test fun calendarLocationHonorsDstYearBoundaryNewerTieAndProfileScope()=runBlocking {
        val db=database()
        try {
            val dao=db.batteryDao();val repo=HistoryRepository(dao,DatabaseOperationGate());val zone=ZoneId.of("America/New_York")
            fun ms(day:String)=LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli()
            dao.insertSession(session(1,ms("2026-03-07")));dao.insertSession(session(2,ms("2026-03-09")))
            dao.insertSession(session(3,ms("2025-12-31"),profile="old"))
            assertEquals(23L*3600000,ms("2026-03-09")-ms("2026-03-08"))
            val result=repo.locateDate(0,"original",LocalDate.parse("2026-03-08"),zone)!!
            assertEquals(2L,result.session.id);assertEquals(LocalDate.parse("2026-03-09"),result.actualDate)
            assertEquals(3L,repo.locateDate(0,"old",LocalDate.parse("2026-01-01"),zone)!!.session.id)
            assertNull(repo.locateDate(1,null,LocalDate.now(),zone))
        } finally {db.close()}
    }

    @Test fun pastBoundaryRequiresReviewedImpactAndPreservesOldSnapshot()=runBlocking {
        val db=database()
        try {
            val dao=db.batteryDao();val gate=DatabaseOperationGate();val repo=ProfileRepository(db,dao,BatteryDataSource(context,dao),gate)
            val original=repo.activeProfile();val now=System.currentTimeMillis()
            dao.insertSession(session(1,now-1200000).copy(endTs=now-1000000));dao.insertSession(session(2,now-600000))
            val cross=session(3,now-1500000).copy(endTs=now-300000)
            dao.insertSession(cross)
            val boundary=now-900000;val preview=repo.previewBoundary(boundary)
            assertEquals(1,preview.reassignedCount);assertEquals(listOf(3L),preview.crossingSessionIds)
            val next=gate.run { db.withTransaction {repo.replaceLocked("New",4795,boundary,"",preview)} }
            assertEquals(next.id,repo.activeProfile().id);assertEquals(4795,repo.activeProfile().designCapacityMah)
            assertEquals(original.id,dao.sessionById(1)!!.profileId);assertEquals(next.id,dao.sessionById(2)!!.profileId)
            assertTrue(dao.sessionById(3)!!.crossesProfileBoundary);assertEquals(4610,dao.sessionById(3)!!.healthDesignMah)
            repo.updateCapacity(next.id,4800)
            assertEquals(4610,dao.sessionById(2)!!.healthDesignMah)
            try {gate.run {db.withTransaction {repo.replaceLocked("Again",4795,boundary,"",preview)}};fail("stale preview accepted")} catch(_:IllegalArgumentException) {}
        } finally {db.close()}
    }

    @Test fun backupMergeRemapsIdsIsIdempotentAndProtectsActivityAndPreferences()=runBlocking {
        val source=database();val target=database();val archive=file()
        try {
            val dao=source.batteryDao()
            val repo=backup(source)
            dao.insertSession(session(42,100000));dao.insertSessionSample(SessionSampleEntity(1,42,100000,20,1000000,100000,4000,250,true))
            dao.insertAppUsages(listOf(SessionAppUsageEntity(1,42,"sample.app",0,30000)))
            dao.upsertSessionQuality(SessionQualityEntity(42,1,true,"","evidence",100000,1,1f))
            dao.insertSample(BatterySampleEntity(1,100000,20,1000000,100000,4000,250,2,1,true))
            dao.insertSession(session(77,200000,type=1).copy(endTs=null,lastSampleTs=220000))
            repo.createToUri(Uri.fromFile(archive))
            val targetDao=target.batteryDao();val gate=DatabaseOperationGate();val profiles=ProfileRepository(target,targetDao,BatteryDataSource(context,targetDao),gate)
            profiles.activeProfile()
            targetDao.upsertProfile(BatteryProfileEntity("local","Local",0,designCapacityMah=4795,capacitySource="user",createdAtMs=1))
            targetDao.setProfileState(BatteryProfileStateEntity(activeProfileId="local"))
            targetDao.insertSession(session(42,10000,profile="local",uuid="local-history"))
            targetDao.insertSession(session(44,300000,profile="local",uuid="local-open").copy(endTs=null))
            MonitorPreferences.setEnabled(context,false)
            val targetRepo=backup(target)
            assertTrue(targetRepo.inspect(Uri.fromFile(archive)).newRecords>0)
            val inspection=targetRepo.inspect(Uri.fromFile(archive));assertEquals(1,inspection.expiringSessions)
            try {targetRepo.restore(Uri.fromFile(archive));fail("retention warning ignored")} catch(e:BackupException) {assertTrue(e.code.startsWith("restore_retention_confirmation_required:"))}
            val result=targetRepo.restore(Uri.fromFile(archive),confirmedRetention=true);assertTrue(result.added>0)
            val imported=targetDao.sessionByUuid("test-42-100000")!!
            assertNotEquals(42L,imported.id);assertEquals(1,targetDao.sessionSamples(imported.id).size)
            assertEquals(1,targetDao.appUsages(imported.id).size);assertEquals(100f,imported.healthPercent)
            val formerlyOpen=targetDao.sessionByUuid("test-77-200000")!!
            assertEquals(220000L,formerlyOpen.endTs);assertTrue(formerlyOpen.interrupted)
            assertNull(targetDao.sessionByUuid("local-open")!!.endTs);assertEquals("local",targetDao.activeProfile()!!.id)
            assertFalse(MonitorPreferences.enabled(context))
            val again=targetRepo.restore(Uri.fromFile(archive),confirmedRetention=true)
            assertEquals(0,again.added);assertTrue(again.duplicates>0)
            assertEquals(1,targetDao.sessionSamples(imported.id).size);assertEquals(2,targetDao.completedSessionCount(0))
        } finally {source.close();target.close();archive.delete()}
    }

    @Test fun corruptUnsafeAndDanglingBackupsFailBeforeAnyLocalWrite()=runBlocking {
        val source=database();val target=database();val archive=file();val malicious=file()
        try {
            source.batteryDao().insertSession(session(1,100000));backup(source).createToUri(Uri.fromFile(archive))
            val originalEntries=linkedMapOf<String,ByteArray>()
            ZipInputStream(archive.inputStream()).use {zip -> while(true) {val entry=zip.nextEntry ?: break;originalEntries[entry.name]=zip.readBytes()} }
            fun write(entries:Map<String,ByteArray>) {ZipOutputStream(malicious.outputStream()).use {z -> for((name,bytes) in entries) {z.putNextEntry(ZipEntry(name));z.write(bytes);z.closeEntry()}}}
            val targetRepo=backup(target)
            write(originalEntries+mapOf("../escape" to byteArrayOf(1)))
            try {targetRepo.restore(Uri.fromFile(malicious));fail("unsafe path accepted")} catch(e:BackupException) {assertEquals("invalid_backup_path",e.code)}
            write(originalEntries+mapOf("sessions.jsonl" to "changed\n".toByteArray()))
            try {targetRepo.restore(Uri.fromFile(malicious));fail("corrupt checksum accepted")} catch(e:BackupException) {assertEquals("backup_checksum_failed",e.code)}
            val unknown=JSONObject(originalEntries.getValue("manifest.json").toString(Charsets.UTF_8)).put("formatVersion",999)
            write(originalEntries+mapOf("manifest.json" to unknown.toString().toByteArray()))
            try {targetRepo.restore(Uri.fromFile(malicious));fail("unknown version accepted")} catch(e:BackupException) {assertEquals("unsupported_backup_version",e.code)}
            val sessionLine=JSONObject(originalEntries.getValue("sessions.jsonl").toString(Charsets.UTF_8).trim()).put("profileId","missing").toString()+"\n"
            val bytes=sessionLine.toByteArray();val manifest=JSONObject(originalEntries.getValue("manifest.json").toString(Charsets.UTF_8))
            manifest.getJSONObject("entries").getJSONObject("sessions.jsonl").put("sha256",MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {"%02x".format(it.toInt() and 255)})
            write(originalEntries+mapOf("sessions.jsonl" to bytes,"manifest.json" to manifest.toString().toByteArray()))
            try {targetRepo.restore(Uri.fromFile(malicious));fail("dangling profile accepted")} catch(e:BackupException) {assertEquals("invalid_backup_references",e.code)}
            assertEquals(0,target.batteryDao().completedSessionCount(0));assertNull(target.batteryDao().activeProfile())
            assertTrue(File(context.filesDir,"backup-staging").listFiles().orEmpty().isEmpty())
        } finally {source.close();target.close();archive.delete();malicious.delete()}
    }

    @Test fun conflictingStableSampleKeyIsSkippedAndMissingSamplesInvalidateQuality()=runBlocking {
        val source=database();val target=database();val archive=file()
        try {
            val sdao=source.batteryDao();sdao.insertSession(session(1,100000))
            sdao.insertSessionSample(SessionSampleEntity(1,1,100000,20,1000000,100000,4000,250,true))
            sdao.insertSessionSample(SessionSampleEntity(2,1,115000,21,1050000,100000,4000,250,true))
            backup(source).createToUri(Uri.fromFile(archive))
            val tdao=target.batteryDao();tdao.insertSession(session(50,100000,uuid="test-1-100000"))
            tdao.insertSessionSample(SessionSampleEntity(1,50,100000,22,1200000,100000,4000,250,true))
            tdao.upsertSessionQuality(SessionQualityEntity(50,1,true,"","old",1,1,1f))
            val result=backup(target).restore(Uri.fromFile(archive),confirmedRetention=true)
            assertTrue(result.skipped>0);assertEquals(2,tdao.sessionSamples(50).size)
            assertEquals(22,tdao.sessionSamples(50).first().soc);assertNull(tdao.sessionQuality(50))
            assertEquals(100f,tdao.sessionById(50)!!.healthPercent)
        } finally {source.close();target.close();archive.delete()}
    }

    @Test fun capacityPreflightCoversChildOnlyImportsAndCancellationLeavesNoRows()=runBlocking {
        val source=database();val target=database();val archive=file()
        val previous=MonitorPreferences.settings(context)
        try {
            MonitorPreferences.saveSettings(context,MonitorSettings(logLimitMb=1))
            source.batteryDao().insertSession(session(1,100000))
            source.withTransaction {
                for(i in 0 until 8000) source.batteryDao().insertSessionSample(SessionSampleEntity(i+1L,1,100000+i*15000L,20,1000000,100000,4000,250,true))
            }
            backup(source).createToUri(Uri.fromFile(archive))
            target.batteryDao().insertSession(session(50,100000,uuid="test-1-100000"))
            val repo=backup(target);val preview=repo.inspect(Uri.fromFile(archive))
            assertTrue(preview.requiresCapacity);assertTrue(preview.requiredLimitMb>1);assertEquals(8001,preview.newRecords)
            try {repo.restore(Uri.fromFile(archive));fail("over-capacity children accepted")} catch(e:BackupException) {assertTrue(e.code.startsWith("restore_capacity_required:"))}
            assertEquals(0,target.batteryDao().sessionSamples(50).size)
            try {withTimeout(1) {repo.restore(Uri.fromFile(archive))};fail("restore did not cancel")} catch(_:TimeoutCancellationException) {}
            assertEquals(0,target.batteryDao().sessionSamples(50).size)
            assertTrue(File(context.filesDir,"backup-staging").listFiles().orEmpty().isEmpty())
        } finally {MonitorPreferences.saveSettings(context,previous);source.close();target.close();archive.delete()}
    }

    @Test fun storageMaintenanceReclaimsRealFilesAndProtectsActiveAndLastDay()=runBlocking {
        val name="feature-storage-${UUID.randomUUID()}.db"
        val db=Room.databaseBuilder(context,AppDatabase::class.java,name).build()
        val previous=MonitorPreferences.settings(context)
        try {
            MonitorPreferences.saveSettings(context,MonitorSettings(logLimitMb=1))
            val dao=db.batteryDao();val now=System.currentTimeMillis();val gate=DatabaseOperationGate()
            dao.upsertProfile(BatteryProfileEntity("original","Original",0,createdAtMs=0))
            db.withTransaction {
                for(i in 1..10000) dao.insertSession(session(i.toLong(),now-3*86400000L+i*1000L))
                dao.insertSession(session(20000,now-3600000))
                dao.insertSession(session(20001,now-10*86400000L).copy(endTs=null))
            }
            val repo=StorageRepository(context,db,dao,gate);val before=repo.sizeBytes()
            assertTrue(before>1000000)
            val maintenanceStarted=android.os.SystemClock.elapsedRealtime()
            val result=repo.maintain(true)
            val maintenanceElapsedMs=android.os.SystemClock.elapsedRealtime()-maintenanceStarted
            assertTrue(result.deletedSessions>0);assertTrue(result.usedBytes<before)
            val target=MonitorPreferences.settings(context).logTargetBytes
            val diagnostics=repo.diagnostics()
            val evidence="before=$before used=${result.usedBytes} target=$target elapsedMs=$maintenanceElapsedMs deleted=${result.deletedSessions} $diagnostics"
            android.util.Log.i("ABatteryStorageTest",evidence)
            assertTrue(evidence,result.usedBytes<=target);assertFalse(result.unreachable)
            assertNotNull(dao.sessionById(20000));assertNull(dao.sessionById(20001)!!.endTs)
            assertNotNull(dao.profileById("original"))
        } finally {MonitorPreferences.saveSettings(context,previous);db.close();context.deleteDatabase(name)}
    }

    @Test fun protectedFloorRejectsUndersizedLimitAndMaintenanceStopsWithoutDataLoss()=runBlocking {
        val name="feature-protected-${UUID.randomUUID()}.db"
        val db=Room.databaseBuilder(context,AppDatabase::class.java,name).build()
        val previous=MonitorPreferences.settings(context)
        try {
            MonitorPreferences.saveSettings(context,MonitorSettings(logLimitMb=1))
            val now=System.currentTimeMillis();val dao=db.batteryDao()
            db.withTransaction {for(i in 1..10000) dao.insertSession(session(i.toLong(),now-7200000L+i*500L))}
            val repo=StorageRepository(context,db,dao,DatabaseOperationGate())
            try {repo.validateLimitMb(1);fail("protected floor accepted")} catch(e:IllegalArgumentException) {assertTrue(e.message.orEmpty().startsWith("protected_data_limit:"))}
            val started=android.os.SystemClock.elapsedRealtime();val result=repo.maintain(true)
            assertTrue(android.os.SystemClock.elapsedRealtime()-started<30000)
            assertTrue(result.unreachable);assertEquals(0,result.deletedSessions);assertEquals(10000,dao.completedSessionCount(0))
        } finally {MonitorPreferences.saveSettings(context,previous);db.close();context.deleteDatabase(name)}
    }

    @Test fun delayedCapacityInitializationPreservesUserEditsAndProfileReplacement()=runBlocking {
        val db=database()
        try {
            val dao=db.batteryDao()
            val original=BatteryProfileEntity("original","Original",0,createdAtMs=1)
            dao.upsertProfile(original);dao.setProfileState(BatteryProfileStateEntity(activeProfileId=original.id))
            // Interleave a user edit after a background caller observed a missing capacity.
            val userEdit=original.copy(name="Edited",notes="Keep notes",designCapacityMah=4795,capacitySource="user")
            dao.upsertProfile(userEdit)
            assertEquals(0,dao.initializeProfileCapacity(original.id,4610,"fallback"))
            assertEquals(userEdit,dao.activeProfile())
            // Filling only missing capacity also preserves newer fields unrelated to that value.
            val changed=original.copy(name="Renamed",notes="New notes")
            dao.upsertProfile(changed)
            assertEquals(1,dao.initializeProfileCapacity(original.id,4610,"fallback"))
            assertEquals(changed.copy(designCapacityMah=4610,capacitySource="fallback"),dao.activeProfile())
            // A replacement that commits while the hardware read runs cannot be undone by that read.
            val archived=changed.copy(archived=true,effectiveToMs=1000)
            val next=BatteryProfileEntity("replacement","New",1000,designCapacityMah=4795,capacitySource="user",createdAtMs=1000)
            db.withTransaction {dao.upsertProfile(archived);dao.upsertProfile(next);dao.setProfileState(BatteryProfileStateEntity(activeProfileId=next.id))}
            assertEquals(0,dao.initializeProfileCapacity(original.id,4610,"fallback"))
            assertEquals(archived,dao.profileById(original.id));assertEquals(next,dao.activeProfile())
        } finally {db.close()}
    }

    @Test fun checksummedFractionalSocAndOverflowCountFailWithoutLocalWrites()=runBlocking {
        val source=database();val target=database();val archive=file();val invalidArchive=file()
        try {
            val now=System.currentTimeMillis()
            // Real timestamp Long values remain valid; only Kotlin Int metadata is capped at Int.MAX_VALUE.
            source.batteryDao().insertSession(session(1,now-1200000))
            backup(source).createToUri(Uri.fromFile(archive))
            val entries=linkedMapOf<String,ByteArray>()
            ZipInputStream(archive.inputStream()).use {zip -> while(true) {val entry=zip.nextEntry ?: break;entries[entry.name]=zip.readBytes()} }
            fun mutated(field:String,value:Number) {
                val bytes=(JSONObject(entries.getValue("sessions.jsonl").toString(Charsets.UTF_8).trim()).put(field,value).toString()+"\n").toByteArray(Charsets.UTF_8)
                val manifest=JSONObject(entries.getValue("manifest.json").toString(Charsets.UTF_8))
                manifest.getJSONObject("entries").getJSONObject("sessions.jsonl").put("sha256",MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {"%02x".format(it.toInt() and 255)})
                ZipOutputStream(invalidArchive.outputStream()).use {zip -> for((name,data) in entries) {
                    zip.putNextEntry(ZipEntry(name));zip.write(when(name) {"sessions.jsonl"->bytes;"manifest.json"->manifest.toString().toByteArray(Charsets.UTF_8);else->data});zip.closeEntry()
                } }
            }
            val repo=backup(target)
            for((field,value) in listOf<Pair<String,Number>>("startSoc" to 20.5,"sampleCount" to 3_000_000_000L)) {
                mutated(field,value)
                try {repo.restore(Uri.fromFile(invalidArchive));fail("Invalid $field accepted")} catch(error:BackupException) {assertEquals("invalid_backup_values",error.code)}
                assertEquals(0,target.batteryDao().completedSessionCount(0));assertNull(target.batteryDao().activeProfile())
            }
            assertTrue(repo.restore(Uri.fromFile(archive)).added>0)
            assertEquals(now-1200000,target.batteryDao().sessionByUuid("test-1-${now-1200000}")!!.startTs)
        } finally {source.close();target.close();archive.delete();invalidArchive.delete()}
    }
}
