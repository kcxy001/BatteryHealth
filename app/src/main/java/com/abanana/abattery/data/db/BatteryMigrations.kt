package com.abanana.abattery.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Both supported upgrade paths keep samples and charge history intact. */
object BatteryMigrations {
    val FROM_3_TO_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE sessions ADD COLUMN profileId TEXT NOT NULL DEFAULT 'original'")
            db.execSQL("ALTER TABLE sessions ADD COLUMN crossesProfileBoundary INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE sessions SET uuid = 'legacy-session-' || id || '-' || startTs")
            db.execSQL("CREATE UNIQUE INDEX index_sessions_uuid ON sessions(uuid)")
            db.execSQL("CREATE INDEX index_sessions_type_profileId_startTs_id ON sessions(type, profileId, startTs, id)")
            db.execSQL("CREATE INDEX index_sessions_type_startTs_id ON sessions(type, startTs, id)")
            db.execSQL("CREATE INDEX index_session_samples_sessionId_ts ON session_samples(sessionId, ts)")
            db.execSQL("CREATE INDEX index_session_app_usage_sessionId_packageName_startOffsetMs ON session_app_usage(sessionId, packageName, startOffsetMs)")
            db.execSQL("""CREATE TABLE battery_profiles (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL,
                effectiveFromMs INTEGER NOT NULL, effectiveToMs INTEGER, designCapacityMah INTEGER,
                capacitySource TEXT NOT NULL, notes TEXT NOT NULL, createdAtMs INTEGER NOT NULL, archived INTEGER NOT NULL)""")
            db.execSQL("""INSERT INTO battery_profiles SELECT 'original', '原电池',
                COALESCE(MIN(startTs),0), NULL, NULL, 'unknown', '', 0, 0 FROM sessions""")
            db.execSQL("CREATE TABLE battery_profile_state (id INTEGER NOT NULL PRIMARY KEY, activeProfileId TEXT NOT NULL)")
            db.execSQL("INSERT INTO battery_profile_state VALUES (1, 'original')")
            db.execSQL("""CREATE TABLE session_quality (sessionId INTEGER NOT NULL PRIMARY KEY, version INTEGER NOT NULL,
                eligible INTEGER NOT NULL, reasonCodes TEXT NOT NULL, evidence TEXT NOT NULL,
                evaluatedAtMs INTEGER NOT NULL, sampleCount INTEGER NOT NULL, coverageRatio REAL NOT NULL)""")
        }
    }
    val FROM_1_TO_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Rebuild for Android 8 SQLite, which does not support RENAME COLUMN.
            db.execSQL("""CREATE TABLE IF NOT EXISTS sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, type INTEGER NOT NULL,
                startTs INTEGER NOT NULL, endTs INTEGER, startSoc INTEGER, endSoc INTEGER,
                startCounterUah INTEGER, endCounterUah INTEGER, mahDelta INTEGER, deltaSoc INTEGER,
                avgTempDeciC REAL, screenOnRatio REAL, sampleCount INTEGER NOT NULL,
                maxGapSec INTEGER NOT NULL, interrupted INTEGER NOT NULL, sumTempDeciC INTEGER NOT NULL,
                tempSamples INTEGER NOT NULL, screenOnMs INTEGER NOT NULL, activeMs INTEGER NOT NULL,
                lastSampleTs INTEGER NOT NULL, weight REAL, capacityEstMah INTEGER)""")
            db.execSQL("""INSERT INTO sessions SELECT id, 0, startTs, endTs, startSoc, endSoc,
                startCounterUah, endCounterUah, mahIn, deltaSoc, avgTempDeciC, screenOnRatio,
                sampleCount, maxGapSec, interrupted, sumTempDeciC, tempSamples, screenOnMs,
                activeMs, lastSampleTs, weight, capacityEstMah FROM charge_sessions""")
            db.execSQL("DROP TABLE charge_sessions")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sessions_startTs ON sessions(startTs)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sessions_type ON sessions(type)")
            db.execSQL("""CREATE TABLE IF NOT EXISTS session_samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL,
                ts INTEGER NOT NULL, soc INTEGER, chargeCounterUah INTEGER, currentUa INTEGER,
                voltageMv INTEGER, tempDeciC INTEGER, screenOn INTEGER NOT NULL)""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_session_samples_sessionId ON session_samples(sessionId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_session_samples_ts ON session_samples(ts)")
            db.execSQL("""CREATE TABLE IF NOT EXISTS session_app_usage (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL,
                packageName TEXT NOT NULL, startOffsetMs INTEGER NOT NULL, endOffsetMs INTEGER NOT NULL)""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_session_app_usage_sessionId ON session_app_usage(sessionId)")
        }
    }

    val FROM_2_TO_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN healthDesignMah INTEGER")
            db.execSQL("ALTER TABLE sessions ADD COLUMN healthPercent REAL")
            db.execSQL("ALTER TABLE sessions ADD COLUMN healthEstimateVersion INTEGER")
            db.execSQL("ALTER TABLE sessions ADD COLUMN healthBackfilled INTEGER")
        }
    }
}
