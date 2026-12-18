package com.abanana.abattery.data.backup

import com.abanana.abattery.domain.model.BatteryCapacityRules

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.abanana.abattery.data.db.*
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.data.monitor.MonitorSettings
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.storage.StorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class BackupResult(val filename: String, val location: String, val recordCount: Long)
data class RestoreResult(val added: Int, val duplicates: Int, val skipped: Int, val settingsRestored: Boolean)
data class BackupPreview(val records: Long, val newRecords: Int, val requiredLimitMb: Int, val requiresCapacity: Boolean,
    val expiringSessions: Int = 0, val expiringRawSamples: Int = 0)
class BackupException(val code: String, cause: Throwable? = null) : IOException(code, cause)

/** Version 1 is a checksummed, streaming logical Room-v4 snapshot. No active DB file copying. */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val dao: BatteryDao,
    private val gate: DatabaseOperationGate,
    private val profiles: ProfileRepository,
    private val storage: StorageRepository,
) {
    suspend fun createToUri(uri: Uri): BackupResult=createBackup(uri)
    suspend fun restore(uri: Uri, restoreSettings: Boolean = false, confirmedRetention: Boolean = false): RestoreResult=restoreBackup(uri,restoreSettings,confirmedRetention)
    suspend fun inspect(uri: Uri): BackupPreview=inspectBackup(uri)

    suspend fun inspectBackup(uri: Uri): BackupPreview = withContext(Dispatchers.IO) {
        val stage=stageDirectory()
        try {
            val manifest=extractAndVerify(uri,stage)
            readSettings(File(stage,"settings.json"))
            val staged=SQLiteDatabase.openOrCreateDatabase(File(stage,"validated.db"),null)
            try {
                createStagingSchema(staged)
                populateStaging(staged,stage)
                validateReferences(staged)
                val entries=manifest.getJSONObject("entries")
                val records=entries.keys().asSequence().sumOf { entries.getJSONObject(it).getLong("records") }
                gate.run { preflight(staged,records,MonitorPreferences.settings(context).logLimitBytes) }
            } finally { staged.close() }
        } finally { stage.deleteRecursively() }
    }
    suspend fun createBackup(destination: Uri? = null): BackupResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT<29 && destination==null) throw BackupException("save_destination_required")
        val stage=stageDirectory()
        try {
            val zipFile=File(stage,"backup.zip")
            val quota=BackupQuotaCounter()
            var total=0L
            gate.run {
                profiles.activeProfile()
                db.withTransaction {
                    val manifest=JSONObject().put("formatVersion",FORMAT_VERSION).put("databaseVersion",4)
                        .put("estimatorVersion",3).put("qualityVersion",2).put("createdAtMs",System.currentTimeMillis())
                        .put("units",JSONObject().put("capacity","mAh").put("counter","uAh").put("storage","decimal MB"))
                    val entries=JSONObject()
                    ZipOutputStream(QuotaOutputStream(BufferedOutputStream(FileOutputStream(zipFile)),quota)).use { zip ->
                        val sqlite=db.openHelper.readableDatabase
                        for(table in TABLES) {
                            val name="$table.jsonl"
                            quota.beginTable()
                            zip.putNextEntry(ZipEntry(name))
                            val digest=MessageDigest.getInstance("SHA-256")
                            val stream=BufferedOutputStream(DigestOutputStream(NonClosingOutputStream(zip),digest))
                            var count=0L
                            sqlite.query("SELECT * FROM $table ORDER BY ${if(table=="session_quality") "sessionId" else "id"}").use { rows ->
                                while(rows.moveToNext()) {
                                    ensureActive()
                                    stream.write(quota.encodeRow(rowJson(rows).toString()));stream.write(10);count++
                                }
                            }
                            stream.flush();zip.closeEntry()
                            entries.put(name,JSONObject().put("sha256",digest.digest().hex()).put("records",count));total+=count
                        }
                        val settings=JSONObject().apply {
                            val s=MonitorPreferences.settings(context)
                            put("chargeIntervalSec",s.chargeIntervalSec);put("screenOnIntervalSec",s.screenOnIntervalSec)
                            put("screenOffIntervalSec",s.screenOffIntervalSec);put("logLimitMb",s.logLimitMb)
                            put("chargeAlertEnabled",s.chargeAlertEnabled);put("chargeAlertPercent",s.chargeAlertPercent)
                            put("temperatureAlertEnabled",s.temperatureAlertEnabled);put("lowTemperatureC",s.lowTemperatureC)
                            put("highTemperatureC",s.highTemperatureC)
                        }.toString().toByteArray(Charsets.UTF_8)
                        quota.metadata(settings)
                        zip.putNextEntry(ZipEntry("settings.json"));zip.write(settings);zip.closeEntry()
                        entries.put("settings.json",JSONObject().put("sha256",sha256(settings)).put("records",1))
                        manifest.put("entries",entries)
                        val manifestBytes=manifest.toString().toByteArray(Charsets.UTF_8)
                        quota.metadata(manifestBytes)
                        zip.putNextEntry(ZipEntry("manifest.json"));zip.write(manifestBytes);zip.closeEntry()
                    }
                }
            }
            quota.checkCompressedSize(zipFile.length())
            val filename="ABattery-${SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(Date())}.zip"
            if(destination!=null) {
                context.contentResolver.openOutputStream(destination,"w")?.use { output -> zipFile.inputStream().use { it.copyTo(output) } }
                    ?: throw BackupException("destination_unavailable")
                BackupResult(actualFilename(destination,filename),destination.toString(),total)
            } else {
                val values=ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME,filename);put(MediaStore.Downloads.MIME_TYPE,"application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);put(MediaStore.Downloads.IS_PENDING,1)
                }
                val uri=context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)
                    ?: throw BackupException("destination_unavailable")
                try {
                    context.contentResolver.openOutputStream(uri,"w")?.use { output -> zipFile.inputStream().use { it.copyTo(output) } }
                        ?: throw BackupException("destination_unavailable")
                    context.contentResolver.update(uri,ContentValues().apply { put(MediaStore.Downloads.IS_PENDING,0) },null,null)
                    val actual=context.contentResolver.query(uri,arrayOf(MediaStore.Downloads.DISPLAY_NAME),null,null,null)
                        ?.use { if(it.moveToFirst()) it.getString(0) else filename } ?: filename
                    BackupResult(actual,"Download/$actual",total)
                } catch(error:Throwable) { context.contentResolver.delete(uri,null,null);throw error }
            }
        } finally { stage.deleteRecursively() }
    }

    suspend fun restoreBackup(uri: Uri, restoreSettings: Boolean = false, confirmedRetention: Boolean = false): RestoreResult = withContext(Dispatchers.IO) {
        val stage=stageDirectory()
        try {
            extractAndVerify(uri,stage)
            val settings=readSettings(File(stage,"settings.json"))
            val staged=SQLiteDatabase.openOrCreateDatabase(File(stage,"validated.db"),null)
            try {
                createStagingSchema(staged)
                populateStaging(staged,stage)
                validateReferences(staged)
                gate.run {
                    // Preflight is conservative: import cannot immediately evict existing history.
                    val limit=if(restoreSettings) settings.logLimitBytes else MonitorPreferences.settings(context).logLimitBytes
                    val preview=preflight(staged,0,limit)
                    if(preview.requiresCapacity) throw BackupException("restore_capacity_required:${preview.requiredLimitMb}")
                    if(!confirmedRetention && (preview.expiringSessions>0 || preview.expiringRawSamples>0))
                        throw BackupException("restore_retention_confirmation_required:${preview.expiringSessions}:${preview.expiringRawSamples}")
                    if (restoreSettings) storage.validateLimitMb(settings.logLimitMb)
                    val result=db.withTransaction { merge(staged) }
                    if(restoreSettings) MonitorPreferences.saveSettings(context,settings)
                    gate.invalidate()
                    result.copy(settingsRestored=restoreSettings)
                }
            } finally { staged.close() }
        } finally { stage.deleteRecursively() }
    }

    private suspend fun extractAndVerify(uri: Uri, stage: File): JSONObject {
        val cancellation=currentCoroutineContext()
        val allowed=TABLES.map { "$it.jsonl" }.toSet()+setOf("settings.json","manifest.json")
        val seen=mutableSetOf<String>()
        val hashes=mutableMapOf<String,String>()
        var total=0L
        val input=context.contentResolver.openInputStream(uri) ?: throw BackupException("backup_unavailable")
        try { ZipInputStream(BufferedInputStream(LimitedInputStream(input,BackupLimits.DEFAULT.maxCompressedBytes))).use { zip ->
            while(true) {
                val entry=zip.nextEntry ?: break
                if(entry.isDirectory || entry.name !in allowed || !seen.add(entry.name)) throw BackupException("invalid_backup_path")
                val digest=MessageDigest.getInstance("SHA-256")
                val cap=if(entry.name.endsWith(".json")) BackupLimits.DEFAULT.maxJsonBytes.toLong() else BackupLimits.DEFAULT.maxExpandedBytes
                var bytes=0L
                FileOutputStream(File(stage,entry.name)).use { output ->
                    val buffer=ByteArray(32768)
                    while(true) {
                        cancellation.ensureActive()
                        val n=zip.read(buffer);if(n<0) break
                        bytes+=n;total+=n
                        if(bytes>cap || total>BackupLimits.DEFAULT.maxExpandedBytes) throw BackupException("backup_too_large")
                        digest.update(buffer,0,n);output.write(buffer,0,n)
                    }
                }
                hashes[entry.name]=digest.digest().hex();zip.closeEntry()
            }
        } } catch(error:ZipException) {
            // Android 14+ may reject unsafe paths before nextEntry returns a value to our allow-list.
            val code=if(error.message.orEmpty().contains("zip entry path",ignoreCase=true)) "invalid_backup_path"
                else "backup_checksum_failed"
            throw BackupException(code,error)
        }
        if(seen!=allowed) throw BackupException("incomplete_backup")
        val manifest=try { JSONObject(File(stage,"manifest.json").readText(Charsets.UTF_8)) } catch(e:Exception) { throw BackupException("invalid_manifest",e) }
        if(manifest.optInt("formatVersion")!=FORMAT_VERSION || manifest.optInt("databaseVersion")!=4) throw BackupException("unsupported_backup_version")
        if(manifest.optInt("estimatorVersion") !in 1..3 || manifest.optInt("qualityVersion") !in 1..2) throw BackupException("unsupported_backup_version")
        val units=manifest.optJSONObject("units") ?: throw BackupException("invalid_manifest")
        if(units.optString("capacity")!="mAh" || units.optString("counter")!="uAh" || units.optString("storage")!="decimal MB") throw BackupException("invalid_backup_units")
        val entries=manifest.optJSONObject("entries") ?: throw BackupException("invalid_manifest")
        if(entries.keys().asSequence().toSet()!=allowed-"manifest.json") throw BackupException("invalid_manifest")
        for(name in allowed-"manifest.json") {
            val info=entries.optJSONObject(name) ?: throw BackupException("invalid_manifest")
            if(info.optString("sha256")!=hashes[name]) throw BackupException("backup_checksum_failed")
            var count=0L
            if(name.endsWith(".jsonl")) readRows(File(stage,name)) { cancellation.ensureActive();count++ } else count=1
            if(count!=info.optLong("records",-1)) throw BackupException("backup_count_failed")
        }
        return manifest
    }

    private fun createStagingSchema(staged: SQLiteDatabase) {
        val sqlite=db.openHelper.readableDatabase
        for(table in TABLES) sqlite.query("SELECT sql FROM sqlite_master WHERE type='table' AND name=?",arrayOf(table)).use { cursor ->
            if(!cursor.moveToFirst()) throw BackupException("schema_missing")
            staged.execSQL(cursor.getString(0))
        }
        staged.execSQL("CREATE UNIQUE INDEX staged_session_uuid ON sessions(uuid)")
    }
    private suspend fun populateStaging(staged: SQLiteDatabase,stage: File) {
        val cancellation=currentCoroutineContext()
        staged.beginTransaction()
        try {
            for(table in TABLES) {
                val columns=staged.rawQuery("PRAGMA table_info($table)",null).use { c -> buildList {
                    while(c.moveToNext()) add(c.getString(1) to (c.getInt(3)!=0))
                } }
                val keys=columns.map {it.first}
                val requiredColumns=columns.filter {it.second}.map {it.first}
                val known=keys.toSet()
                val statement=staged.compileStatement("INSERT INTO $table (${keys.joinToString()}) VALUES (${keys.joinToString { "?" }})")
                try {
                    readRows(File(stage,"$table.jsonl")) { row ->
                        cancellation.ensureActive()
                        if(row.keys().asSequence().toSet()!=known) throw BackupException("invalid_backup_columns")
                        if(requiredColumns.any {row.isNull(it)}) throw BackupException("invalid_backup_values")
                        statement.clearBindings()
                        for((index,key) in keys.withIndex()) when(val value=jsonValue(row,key)) {
                            null -> statement.bindNull(index+1)
                            is String -> statement.bindString(index+1,value)
                            is Float -> statement.bindDouble(index+1,value.toDouble())
                            is Double -> statement.bindDouble(index+1,value)
                            is Number -> statement.bindLong(index+1,value.toLong())
                            else -> throw BackupException("invalid_backup_value")
                        }
                        try {statement.executeInsert()} catch(e:Exception) {throw BackupException("invalid_backup_record",e)}
                    }
                } finally {statement.close()}
            }
            staged.setTransactionSuccessful()
        } finally {staged.endTransaction()}
    }
    private fun validateReferences(staged: SQLiteDatabase) {
        fun invalid(sql:String)=staged.rawQuery(sql,null).use { it.moveToFirst();it.getLong(0)>0 }
        // SQLite INTEGER affinity alone accepts fractional REAL values; Room would silently truncate them.
        for(table in TABLES) {
            val integerColumns=staged.rawQuery("PRAGMA table_info($table)",null).use { c -> buildList {
                while(c.moveToNext()) if(c.getString(2).equals("INTEGER",ignoreCase=true)) add(c.getString(1))
            } }
            val predicates=integerColumns.map {"typeof($it) NOT IN('integer','null')"} +
                ROOM_INT_COLUMNS[table].orEmpty().map {"($it < ${Int.MIN_VALUE} OR $it > ${Int.MAX_VALUE})"}
            if(predicates.isNotEmpty() && invalid("SELECT COUNT(*) FROM $table WHERE ${predicates.joinToString(" OR ")}"))
                throw BackupException("invalid_backup_values")
        }
        if(invalid("SELECT COUNT(*) FROM sessions s LEFT JOIN battery_profiles p ON s.profileId=p.id WHERE p.id IS NULL") ||
            invalid("SELECT COUNT(*) FROM session_samples d LEFT JOIN sessions s ON s.id=d.sessionId WHERE s.id IS NULL") ||
            invalid("SELECT COUNT(*) FROM session_app_usage d LEFT JOIN sessions s ON s.id=d.sessionId WHERE s.id IS NULL") ||
            invalid("SELECT COUNT(*) FROM session_quality d LEFT JOIN sessions s ON s.id=d.sessionId WHERE s.id IS NULL") ||
            invalid("SELECT COUNT(*) FROM battery_profile_state s LEFT JOIN battery_profiles p ON s.activeProfileId=p.id WHERE p.id IS NULL OR p.archived<>0 OR p.effectiveToMs IS NOT NULL") ||
            invalid("SELECT COUNT(*) FROM sessions WHERE uuid='' OR startTs<0 OR (endTs IS NOT NULL AND endTs<startTs) OR type NOT IN(0,1)") ||
            invalid("SELECT COUNT(*) FROM battery_profile_state WHERE id<>1")) throw BackupException("invalid_backup_references")
        if(invalid("SELECT ABS(COUNT(*)-1) FROM battery_profile_state") ||
            invalid("SELECT COUNT(*) FROM battery_profiles WHERE length(id) NOT BETWEEN 1 AND 128 OR length(name) NOT BETWEEN 1 AND 100 OR length(notes)>2000 OR effectiveFromMs<0 OR createdAtMs<0 OR (effectiveToMs IS NOT NULL AND effectiveToMs<effectiveFromMs) OR archived NOT IN(0,1) OR capacitySource NOT IN('system','fallback','user','unknown') OR (designCapacityMah IS NOT NULL AND designCapacityMah NOT BETWEEN ${BatteryCapacityRules.MIN_MAH} AND ${BatteryCapacityRules.MAX_MAH})") ||
            invalid("SELECT COUNT(*) FROM sessions WHERE length(uuid) NOT BETWEEN 1 AND 128 OR (startSoc IS NOT NULL AND startSoc NOT BETWEEN 0 AND 100) OR (endSoc IS NOT NULL AND endSoc NOT BETWEEN 0 AND 100) OR (startCounterUah IS NOT NULL AND startCounterUah NOT BETWEEN 1 AND 100000000) OR (endCounterUah IS NOT NULL AND endCounterUah NOT BETWEEN 1 AND 100000000) OR (mahDelta IS NOT NULL AND mahDelta NOT BETWEEN 0 AND ${BatteryCapacityRules.MAX_MAH}) OR (deltaSoc IS NOT NULL AND deltaSoc NOT BETWEEN -100 AND 100) OR sampleCount<0 OR maxGapSec<0 OR tempSamples<0 OR activeMs<0 OR screenOnMs<0 OR lastSampleTs<startTs OR interrupted NOT IN(0,1) OR crossesProfileBoundary NOT IN(0,1) OR (screenOnRatio IS NOT NULL AND screenOnRatio NOT BETWEEN 0 AND 1) OR (healthDesignMah IS NOT NULL AND healthDesignMah NOT BETWEEN ${BatteryCapacityRules.MIN_MAH} AND ${BatteryCapacityRules.MAX_MAH})") ||
            invalid("SELECT COUNT(*) FROM session_samples WHERE ts<0 OR (soc IS NOT NULL AND soc NOT BETWEEN 0 AND 100) OR (chargeCounterUah IS NOT NULL AND chargeCounterUah NOT BETWEEN 1 AND 100000000) OR (tempDeciC IS NOT NULL AND tempDeciC NOT BETWEEN -400 AND 1000) OR screenOn NOT IN(0,1)") ||
            invalid("SELECT COUNT(*) FROM battery_samples WHERE timestampMs<0 OR (soc IS NOT NULL AND soc NOT BETWEEN 0 AND 100) OR (chargeCounterUah IS NOT NULL AND chargeCounterUah NOT BETWEEN 1 AND 100000000) OR (tempDeciC IS NOT NULL AND tempDeciC NOT BETWEEN -400 AND 1000) OR screenOn NOT IN(0,1)") ||
            invalid("SELECT COUNT(*) FROM session_app_usage WHERE startOffsetMs<0 OR endOffsetMs<startOffsetMs OR length(packageName) NOT BETWEEN 1 AND 512") ||
            invalid("SELECT COUNT(*) FROM session_quality WHERE version NOT BETWEEN 1 AND 2 OR eligible NOT IN(0,1) OR sampleCount<0 OR coverageRatio NOT BETWEEN 0 AND 1 OR length(reasonCodes)>4096 OR length(evidence)>1048576 OR evaluatedAtMs<0")) throw BackupException("invalid_backup_values")
    }
    private suspend fun preflight(staged: SQLiteDatabase,records: Long,limit: Long): BackupPreview {
        val sqlite=db.openHelper.readableDatabase
        var newRecords=0;var newBytes=0L;var expiringRaw=0
        val now=System.currentTimeMillis()
        fun add(row:JSONObject) {newRecords++;newBytes+=row.toString().toByteArray(Charsets.UTF_8).size*2+128}
        staged.execSQL("CREATE TABLE preview_map(oldId INTEGER PRIMARY KEY,newId INTEGER,skipChildren INTEGER NOT NULL)")
        val previewMapBatch=ArrayList<StagingMapRow>(100)
        staged.rawQuery("SELECT * FROM battery_profiles",null).use { c -> while(c.moveToNext()) {val row=rowJson(c);if(dao.profileById(row.getString("id"))==null) add(row)} }
        staged.rawQuery("SELECT * FROM sessions",null).use { c ->
            while(c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val row=rowJson(c);val existing=dao.sessionByUuid(row.getString("uuid"))
                if(existing==null) add(row)
                val skip=existing!=null && (existing.endTs==null || existing.profileId!=row.getString("profileId") || existing.startTs!=row.getLong("startTs") || existing.type!=row.getInt("type"))
                previewMapBatch+=StagingMapRow(row.getLong("id"),existing?.id,if(skip) 1 else 0)
                if(previewMapBatch.size==100) writeMapBatch(staged,"preview_map",previewMapBatch)
            }
        }
        writeMapBatch(staged,"preview_map",previewMapBatch)
        for(table in listOf("session_samples","session_app_usage")) staged.rawQuery("SELECT d.*,m.newId,m.skipChildren FROM $table d JOIN preview_map m ON d.sessionId=m.oldId",null).use { c ->
            while(c.moveToNext()) {
                val row=rowJson(c);val skip=row.getInt("skipChildren")!=0;val parentMissing=row.isNull("newId");val parent=row.optLong("newId")
                row.remove("newId");row.remove("skipChildren");row.remove("id");row.put("sessionId",parent)
                if(skip) continue
                val keys=if(table=="session_samples") listOf("sessionId","ts")
                    else if(table=="session_app_usage") listOf("sessionId","packageName","startOffsetMs") else listOf("sessionId")
                if(parentMissing || !exists(sqlite,table,row,keys)) add(row)
            }
        }
        staged.rawQuery("SELECT * FROM battery_samples",null).use { c -> while(c.moveToNext()) {
            val row=rowJson(c);row.remove("id")
            if(!exists(sqlite,"battery_samples",row,listOf("timestampMs"))) {
                add(row);if(row.getLong("timestampMs")<now-AppDatabase.BUFFER_RETENTION_MS) expiringRaw++
            }
        } }
        val expiringSessions=staged.rawQuery("SELECT COUNT(*) FROM sessions s JOIN preview_map m ON s.id=m.oldId WHERE m.newId IS NULL AND s.endTs IS NOT NULL AND s.endTs<?",
            arrayOf((now-AppDatabase.SESSION_RETENTION_MS).toString())).use { it.moveToFirst();it.getInt(0) }
        staged.execSQL("DROP TABLE preview_map")
        val estimate=storage.sizeBytes()+if(newRecords>0) newBytes+65536 else 0
        return BackupPreview(records,newRecords,((estimate+999999)/1000000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),newRecords>0 && estimate>limit,expiringSessions,expiringRaw)
    }

    private suspend fun merge(staged: SQLiteDatabase): RestoreResult {
        val cancellation=currentCoroutineContext()
        val sqlite=db.openHelper.writableDatabase
        val hadLocal=sqlite.query("SELECT COUNT(*) FROM sessions").use { it.moveToFirst();it.getLong(0)>0 }
        val localActive=dao.activeProfile()
        var added=0;var duplicates=0;var skipped=0
        staged.rawQuery("SELECT * FROM battery_profiles",null).use { rows ->
            while(rows.moveToNext()) {
                cancellation.ensureActive()
                val row=rowJson(rows)
                if(dao.profileById(row.getString("id"))==null) { insertRaw(sqlite,"battery_profiles",row);added++ }
            }
        }
        // UUID map stays in SQLite staging, so memory is bounded even for millions of children.
        staged.execSQL("CREATE TABLE id_map(oldId INTEGER PRIMARY KEY,newId INTEGER NOT NULL,skipChildren INTEGER NOT NULL,invalidateQuality INTEGER NOT NULL DEFAULT 0)")
        staged.execSQL("CREATE INDEX id_map_newId ON id_map(newId)")
        val idMapBatch=ArrayList<StagingMapRow>(100)
        staged.rawQuery("SELECT * FROM sessions ORDER BY id",null).use { rows ->
            while(rows.moveToNext()) {
                cancellation.ensureActive()
                val row=rowJson(rows);val oldId=row.getLong("id")
                val existing=dao.sessionByUuid(row.getString("uuid"))
                if(existing!=null) {
                    // Never overwrite a local completed snapshot; protect a currently open local activity.
                    val collision=existing.profileId!=row.getString("profileId") || existing.startTs!=row.getLong("startTs") || existing.type!=row.getInt("type")
                    if(collision) skipped++ else duplicates++
                    idMapBatch+=StagingMapRow(oldId,existing.id,if(collision || existing.endTs==null) 1 else 0)
                } else {
                    row.remove("id")
                    // An unfinished backup is archived interrupted at its last actual reading; never adopted.
                    val unfinished=row.isNull("endTs")
                    if(unfinished) {
                        row.put("endTs",maxOf(row.optLong("lastSampleTs"),row.getLong("startTs")))
                        row.put("interrupted",1)
                    }
                    val newId=insertRaw(sqlite,"sessions",row)
                    // Imported qualification is derived; re-evaluate all newly imported activity locally.
                    idMapBatch+=StagingMapRow(oldId,newId,0,1);added++
                }
                if(idMapBatch.size==100) writeMapBatch(staged,"id_map",idMapBatch)
            }
        }
        writeMapBatch(staged,"id_map",idMapBatch)
        for(table in listOf("session_samples","session_app_usage","session_quality")) {
            staged.rawQuery("SELECT d.*,m.newId,m.skipChildren FROM $table d JOIN id_map m ON d.sessionId=m.oldId",null).use { rows ->
                while(rows.moveToNext()) {
                    cancellation.ensureActive()
                    val row=rowJson(rows);val mapped=row.getLong("newId");val skip=row.getInt("skipChildren")!=0
                    row.remove("newId");row.remove("skipChildren");row.remove("id");row.put("sessionId",mapped)
                    if(skip) { skipped++;continue }
                    if(table=="session_quality") {
                        val current=dao.sessionQuality(mapped)
                        if(current==null || current.version<row.getInt("version")) {
                            insertRaw(sqlite,table,row,replace=true)
                            staged.execSQL("UPDATE id_map SET invalidateQuality=1 WHERE newId=? AND invalidateQuality=0",arrayOf(mapped))
                        } else duplicates++
                    } else {
                        val keys=if(table=="session_samples") listOf("sessionId","ts")
                            else listOf("sessionId","packageName","startOffsetMs")
                        if(exists(sqlite,table,row,keys)) {
                            if(exists(sqlite,table,row,row.keys().asSequence().toList())) duplicates++ else skipped++
                        } else {
                            insertRaw(sqlite,table,row);added++
                            if(table=="session_samples") staged.execSQL("UPDATE id_map SET invalidateQuality=1 WHERE newId=? AND invalidateQuality=0",arrayOf(mapped))
                        }
                    }
                }
            }
        }
        staged.rawQuery("SELECT * FROM battery_samples",null).use { rows ->
            while(rows.moveToNext()) {
                cancellation.ensureActive()
                val row=rowJson(rows);row.remove("id")
                if(exists(sqlite,"battery_samples",row,listOf("timestampMs"))) {
                    if(exists(sqlite,"battery_samples",row,row.keys().asSequence().toList())) duplicates++ else skipped++
                } else {insertRaw(sqlite,"battery_samples",row);added++}
            }
        }
        staged.rawQuery("SELECT newId FROM id_map WHERE invalidateQuality=1",null).use { c ->
            while(c.moveToNext()) dao.deleteQuality(listOf(c.getLong(0)))
        }
        // Existing active identity wins; an empty installation can resume the backed-up profile identity.
        if(!hadLocal && (localActive==null || localActive.id=="original")) {
            staged.rawQuery("SELECT activeProfileId FROM battery_profile_state WHERE id=1",null).use { c ->
                if(c.moveToFirst()) dao.setProfileState(BatteryProfileStateEntity(activeProfileId=c.getString(0)))
            }
        }
        return RestoreResult(added,duplicates,skipped,false)
    }
    private fun exists(sqlite: androidx.sqlite.db.SupportSQLiteDatabase, table: String, row: JSONObject, keys: List<String>): Boolean =
        sqlite.query("SELECT 1 FROM $table WHERE ${keys.joinToString(" AND ") { "$it IS ?" }} LIMIT 1",keys.map { jsonValue(row,it) }.toTypedArray()).use { it.moveToFirst() }
    private data class StagingMapRow(val oldId:Long,val newId:Long?,val skipChildren:Int,val invalidateQuality:Int=0)
    /** This synchronous batch never holds an Android SQLite transaction across a suspend/DAO call. */
    private fun writeMapBatch(staged:SQLiteDatabase,table:String,rows:MutableList<StagingMapRow>) {
        if(rows.isEmpty()) return
        check(rows.size<=100)
        val sql=when(table) {
            "preview_map"->"INSERT INTO preview_map(oldId,newId,skipChildren) VALUES(?,?,?)"
            "id_map"->"INSERT INTO id_map(oldId,newId,skipChildren,invalidateQuality) VALUES(?,?,?,?)"
            else->error("Unknown staging mapping")
        }
        staged.beginTransaction()
        try {
            val statement=staged.compileStatement(sql)
            try {
                for(row in rows) {
                    statement.clearBindings();statement.bindLong(1,row.oldId)
                    if(row.newId==null) statement.bindNull(2) else statement.bindLong(2,row.newId)
                    statement.bindLong(3,row.skipChildren.toLong())
                    if(table=="id_map") statement.bindLong(4,row.invalidateQuality.toLong())
                    statement.executeInsert()
                }
                staged.setTransactionSuccessful()
            } finally {statement.close()}
        } finally {staged.endTransaction()}
        rows.clear()
    }
    private fun insertRaw(sqlite: androidx.sqlite.db.SupportSQLiteDatabase, table: String, row: JSONObject, replace: Boolean=false): Long {
        val keys=row.keys().asSequence().toList()
        sqlite.execSQL("INSERT ${if(replace) "OR REPLACE " else ""}INTO $table (${keys.joinToString()}) VALUES (${keys.joinToString { "?" }})",keys.map { jsonValue(row,it) }.toTypedArray())
        return sqlite.query("SELECT last_insert_rowid()").use { it.moveToFirst();it.getLong(0) }
    }
    private fun rowJson(cursor: Cursor): JSONObject=JSONObject().apply {
        for(i in 0 until cursor.columnCount) put(cursor.getColumnName(i),when(cursor.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i)
            Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
            else -> throw BackupException("unsupported_backup_value")
        })
    }
    private fun jsonValue(row:JSONObject,key:String):Any?=if(row.isNull(key)) null else when(val v=row.get(key)) {
        is Boolean -> if(v) 1 else 0
        is String,is Number -> v
        else -> throw BackupException("invalid_backup_value")
    }
    private fun readRows(file:File, block:(JSONObject)->Unit) {
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            var count=0L
            // Bounded line builder rejects a malicious single-line allocation before it grows large.
            val line=StringBuilder()
            while(true) {
                val ch=reader.read();if(ch<0) break
                if(ch==10) {
                    if(line.isNotEmpty()) {
                        if(++count>BackupLimits.DEFAULT.maxRecordsPerTable) throw BackupException("backup_too_many_records")
                        try {block(JSONObject(line.toString()))} catch(e:CancellationException){throw e} catch(e:BackupException){throw e} catch(e:Exception){throw BackupException("invalid_backup_record",e)}
                        line.setLength(0)
                    }
                } else { if(line.length>=BackupLimits.DEFAULT.maxRowChars) throw BackupException("backup_row_too_large");line.append(ch.toChar()) }
            }
            if(line.isNotEmpty()) throw BackupException("invalid_backup_record")
        }
    }
    private fun readSettings(file:File):MonitorSettings {
        val s=try {JSONObject(file.readText(Charsets.UTF_8))} catch(e:Exception) {throw BackupException("invalid_backup_settings",e)}
        val known=setOf("chargeIntervalSec","screenOnIntervalSec","screenOffIntervalSec","logLimitMb","chargeAlertPercent","lowTemperatureC","highTemperatureC","chargeAlertEnabled","temperatureAlertEnabled")
        if(s.keys().asSequence().toSet()!=known || s.get("chargeAlertEnabled") !is Boolean || s.get("temperatureAlertEnabled") !is Boolean) throw BackupException("invalid_backup_settings")
        for(key in listOf("chargeIntervalSec","screenOnIntervalSec","screenOffIntervalSec","logLimitMb","chargeAlertPercent","lowTemperatureC","highTemperatureC")) {
            if(s.get(key) !is Number || s.getDouble(key)!=s.getInt(key).toDouble()) throw BackupException("invalid_backup_settings")
        }
        val settings=MonitorSettings(s.getInt("chargeIntervalSec"),s.getInt("screenOnIntervalSec"),s.getInt("screenOffIntervalSec"),s.getInt("logLimitMb"),
            s.getBoolean("chargeAlertEnabled"),s.getInt("chargeAlertPercent"),s.getBoolean("temperatureAlertEnabled"),s.getInt("lowTemperatureC"),s.getInt("highTemperatureC"))
        try {settings.validate()} catch(e:IllegalArgumentException) {throw BackupException("invalid_backup_settings",e)}
        return settings
    }
    private fun stageDirectory():File=File(context.filesDir,"backup-staging/${UUID.randomUUID()}").apply { if(!mkdirs()) throw BackupException("staging_unavailable") }
    private fun actualFilename(uri:Uri,fallback:String):String {
        if(uri.scheme=="file") return File(uri.path ?: return fallback).name
        return try {context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
            ?.use { if(it.moveToFirst()) it.getString(0) else fallback } ?: fallback} catch(_:Exception) {fallback}
    }
    private fun sha256(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    private fun ByteArray.hex()=joinToString("") { "%02x".format(it.toInt() and 255) }
    private class NonClosingOutputStream(private val target:OutputStream):OutputStream() {
        override fun write(b:Int)=target.write(b)
        override fun write(b:ByteArray,off:Int,len:Int)=target.write(b,off,len)
        override fun flush()=target.flush()
    }
    private class QuotaOutputStream(private val target:OutputStream,private val quota:BackupQuotaCounter):OutputStream() {
        override fun write(b:Int) {quota.addCompressed(1);target.write(b)}
        override fun write(b:ByteArray,off:Int,len:Int) {quota.addCompressed(len.toLong());target.write(b,off,len)}
        override fun flush()=target.flush()
        override fun close()=target.close()
    }
    private class LimitedInputStream(input:InputStream,private val limit:Long):FilterInputStream(input) {
        private var total=0L
        override fun read():Int {val n=super.read();if(n>=0 && ++total>limit) throw BackupException("backup_too_large");return n}
        override fun read(b:ByteArray,off:Int,len:Int):Int {val n=`in`.read(b,off,len);if(n>0) {total+=n;if(total>limit) throw BackupException("backup_too_large")};return n}
    }
    companion object {
        const val FORMAT_VERSION=1
        private val TABLES=listOf("battery_profiles","battery_profile_state","sessions","session_samples","session_app_usage","battery_samples","session_quality")
        /** These fields are Kotlin Int; IDs, counters, timestamps and durations remain full SQLite Long. */
        private val ROOM_INT_COLUMNS=mapOf(
            "battery_profiles" to listOf("designCapacityMah"),
            "battery_profile_state" to listOf("id"),
            "sessions" to listOf("type","startSoc","endSoc","mahDelta","deltaSoc","sampleCount","maxGapSec",
                "tempSamples","capacityEstMah","healthDesignMah","healthEstimateVersion"),
            "session_samples" to listOf("soc","currentUa","voltageMv","tempDeciC"),
            "battery_samples" to listOf("soc","currentUa","voltageMv","tempDeciC","chargeStatus","plugged"),
            "session_quality" to listOf("version","sampleCount"),
        )
    }
}
