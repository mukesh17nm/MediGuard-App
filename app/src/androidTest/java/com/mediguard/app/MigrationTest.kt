package com.mediguard.app

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mediguard.app.data.local.AppDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import org.junit.Assert.assertEquals

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val TEST_DB = "migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java.canonicalName,
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    @Throws(IOException::class)
    fun migrate4To5() {
        // 1. Create the database in version 4
        var db = helper.createDatabase(TEST_DB, 4)

        // 2. Insert legacy records using the version 4 schema
        // users (id is INTEGER PRIMARY KEY in V4)
        db.execSQL("INSERT INTO users (id, fullName, email, gender, phone, bloodGroup, passwordHash) VALUES (101, 'John Doe', 'john@example.com', 'Male', '1234567890', 'O+', 'hash')")

        // medicines
        db.execSQL("INSERT INTO medicines (id, name, strength, dose, unit, frequency, startDate, endDate, instructions, notes, remindersEnabled, status) VALUES (201, 'Aspirin', '500', '1', 'tablet', 'Once daily', 1000000, 2000000, 'After meals', NULL, 1, 'Active')")

        // schedules
        db.execSQL("INSERT INTO schedules (id, medicineId, timeOfDay) VALUES (301, 201, '08:00 AM')")

        // dose_history
        db.execSQL("INSERT INTO dose_history (id, medicineId, scheduleId, scheduledTimeMs, actualActionTimeMs, status) VALUES (401, 201, 301, 1500000, 1600000, 'Taken')")
        
        db.close()

        // 3. Run the migration to version 5
        db = helper.runMigrationsAndValidate(TEST_DB, 5, true, AppDatabase.MIGRATION_4_5)

        // 4. Verify migrated data
        val cursorUsers = db.query("SELECT * FROM users")
        assertEquals(1, cursorUsers.count)
        cursorUsers.moveToFirst()
        assertEquals("101", cursorUsers.getString(cursorUsers.getColumnIndex("id")))
        assertEquals("LOCAL_ONLY", cursorUsers.getString(cursorUsers.getColumnIndex("syncStatus")))
        assertEquals("English", cursorUsers.getString(cursorUsers.getColumnIndex("preferredLanguage")))

        val cursorMeds = db.query("SELECT * FROM medicines")
        assertEquals(1, cursorMeds.count)
        cursorMeds.moveToFirst()
        assertEquals("201", cursorMeds.getString(cursorMeds.getColumnIndex("id")))
        assertEquals("legacy_local_user", cursorMeds.getString(cursorMeds.getColumnIndex("userId")))
        assertEquals("LOCAL_ONLY", cursorMeds.getString(cursorMeds.getColumnIndex("syncStatus")))

        val cursorSchedules = db.query("SELECT * FROM schedules")
        assertEquals(1, cursorSchedules.count)
        cursorSchedules.moveToFirst()
        assertEquals("301", cursorSchedules.getString(cursorSchedules.getColumnIndex("id")))
        assertEquals("201", cursorSchedules.getString(cursorSchedules.getColumnIndex("medicineId")))
        assertEquals("legacy_local_user", cursorSchedules.getString(cursorSchedules.getColumnIndex("userId")))
        assertEquals("LOCAL_ONLY", cursorSchedules.getString(cursorSchedules.getColumnIndex("syncStatus")))

        val cursorDoseHistory = db.query("SELECT * FROM dose_history")
        assertEquals(1, cursorDoseHistory.count)
        cursorDoseHistory.moveToFirst()
        assertEquals("401", cursorDoseHistory.getString(cursorDoseHistory.getColumnIndex("id")))
        assertEquals("201", cursorDoseHistory.getString(cursorDoseHistory.getColumnIndex("medicineId")))
        assertEquals("301", cursorDoseHistory.getString(cursorDoseHistory.getColumnIndex("scheduleId")))
        assertEquals("legacy_local_user", cursorDoseHistory.getString(cursorDoseHistory.getColumnIndex("userId")))
        assertEquals("LOCAL_ONLY", cursorDoseHistory.getString(cursorDoseHistory.getColumnIndex("syncStatus")))
    }
}
