package com.abanana.abattery.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatteryMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test fun versionOneChargeHistoryAndRawSamplesSurviveBothMigrations() {
        val name = "migration-from-one"
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO battery_samples VALUES (1, 1000, 50, 2000000, -400000, 4000, 250, 3, 0, 1)")
            execSQL("""INSERT INTO charge_sessions VALUES
                (7, 1000, 2000, 20, 40, 1000000, 1800000, 800, 20, 250, 0.5, 100, 30, 0,
                25000, 100, 500, 1000, 2000, 1.5, 4000)""")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, BatteryMigrations.FROM_1_TO_2, BatteryMigrations.FROM_2_TO_3, BatteryMigrations.FROM_3_TO_4)
        db.query("SELECT id, type, mahDelta, capacityEstMah, healthPercent FROM sessions").use {
            assertTrue(it.moveToFirst())
            assertEquals(7L, it.getLong(0))
            assertEquals(0, it.getInt(1))
            assertEquals(800, it.getInt(2))
            assertEquals(4000, it.getInt(3))
            assertTrue(it.isNull(4))
        }
        db.query("SELECT currentUa FROM battery_samples").use {
            assertTrue(it.moveToFirst()); assertEquals(-400000, it.getInt(0))
        }
        db.close()
    }

    @Test fun versionTwoKeepsSessionDetailsAndUsageIntervals() {
        val name = "migration-from-two"
        helper.createDatabase(name, 2).apply {
            execSQL("""INSERT INTO sessions VALUES
                (8, 1, 1000, 2000, 80, 60, 3000000, 2200000, 800, -20, 250, 0.5, 100, 30, 0,
                25000, 100, 500, 1000, 2000, NULL, NULL)""")
            execSQL("INSERT INTO session_samples VALUES (1, 8, 1500, 70, 2600000, -400000, 4000, 250, 1)")
            execSQL("INSERT INTO session_app_usage VALUES (1, 8, 'sample.app', 0, 500)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, BatteryMigrations.FROM_2_TO_3, BatteryMigrations.FROM_3_TO_4)
        db.query("SELECT type, mahDelta FROM sessions WHERE id = 8").use {
            assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)); assertEquals(800, it.getInt(1))
        }
        db.query("SELECT COUNT(*) FROM session_samples WHERE sessionId = 8").use {
            assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0))
        }
        db.query("SELECT packageName FROM session_app_usage WHERE sessionId = 8").use {
            assertTrue(it.moveToFirst()); assertEquals("sample.app", it.getString(0))
        }
        db.close()
    }

    @Test fun versionThreePreservesEverySnapshotAndStableIdentity() {
        val name="migration-from-three"
        helper.createDatabase(name,3).apply {
            execSQL("""INSERT INTO sessions VALUES
                (32,0,1000,2000,20,100,1000000,4700000,3700,80,252.5,0.35,200,15,0,
                50500,200,350,1000,2000,1.0,4625,4610,100.325,2,1)""")
            execSQL("INSERT INTO session_samples VALUES(3,32,1500,65,2800000,750000,4000,251,1)")
            execSQL("INSERT INTO session_app_usage VALUES(4,32,'sample.app',0,500)")
            close()
        }
        val db=helper.runMigrationsAndValidate(name,4,true,BatteryMigrations.FROM_3_TO_4)
        db.query("SELECT uuid,profileId,crossesProfileBoundary,healthDesignMah,healthPercent,healthEstimateVersion,healthBackfilled,capacityEstMah,weight FROM sessions WHERE id=32").use {
            assertTrue(it.moveToFirst());assertEquals("legacy-session-32-1000",it.getString(0));assertEquals("original",it.getString(1))
            assertEquals(0,it.getInt(2));assertEquals(4610,it.getInt(3));assertEquals(100.325,it.getDouble(4),0.001)
            assertEquals(2,it.getInt(5));assertEquals(1,it.getInt(6));assertEquals(4625,it.getInt(7));assertEquals(1.0,it.getDouble(8),0.001)
        }
        db.query("SELECT activeProfileId FROM battery_profile_state WHERE id=1").use {assertTrue(it.moveToFirst());assertEquals("original",it.getString(0))}
        db.query("SELECT COUNT(*) FROM session_samples WHERE sessionId=32").use {assertTrue(it.moveToFirst());assertEquals(1,it.getInt(0))}
        db.query("SELECT COUNT(*) FROM session_app_usage WHERE sessionId=32").use {assertTrue(it.moveToFirst());assertEquals(1,it.getInt(0))}
        db.close()
    }
}
