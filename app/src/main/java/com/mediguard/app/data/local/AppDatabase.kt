package com.mediguard.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mediguard.app.data.local.dao.DoseHistoryDao
import com.mediguard.app.data.local.dao.MedicineDao
import com.mediguard.app.data.local.dao.MessageDao
import com.mediguard.app.data.local.dao.UserDao
import com.mediguard.app.data.local.dao.ScheduleDao
import com.mediguard.app.data.local.dao.DocumentDao
import com.mediguard.app.data.local.dao.MedicalMemoryDao
import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.MessageEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import com.mediguard.app.data.local.entity.UserEntity
import com.mediguard.app.data.local.entity.DocumentEntity
import com.mediguard.app.data.local.entity.MedicalMemoryEntity
import com.mediguard.app.data.local.entity.MedicalMemorySummaryEntity

@Database(
    entities = [
        UserEntity::class,
        MedicineEntity::class,
        ScheduleEntity::class,
        MessageEntity::class,
        DoseHistoryEntity::class,
        DocumentEntity::class,
        MedicalMemoryEntity::class,
        MedicalMemorySummaryEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun medicineDao(): MedicineDao
    abstract fun messageDao(): MessageDao
    abstract fun doseHistoryDao(): DoseHistoryDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun documentDao(): DocumentDao
    abstract fun medicalMemoryDao(): MedicalMemoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `medicineId` INTEGER NOT NULL, `scheduleId` INTEGER NOT NULL, `scheduledTimeMs` INTEGER NOT NULL, `actualActionTimeMs` INTEGER, `status` TEXT NOT NULL, FOREIGN KEY(`medicineId`) REFERENCES `medicines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`scheduleId`) REFERENCES `schedules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_history_medicineId` ON `dose_history` (`medicineId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_history_scheduleId` ON `dose_history` (`scheduleId`)")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `documents` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `medicineId` TEXT, `fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `objectPath` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))"
                )

                // 1. Migrate Users Table
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `users_new` (`id` TEXT NOT NULL, `fullName` TEXT NOT NULL, `email` TEXT NOT NULL, `gender` TEXT NOT NULL, `phone` TEXT NOT NULL, `bloodGroup` TEXT, `passwordHash` TEXT NOT NULL, `preferredLanguage` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "INSERT INTO `users_new` (id, fullName, email, gender, phone, bloodGroup, passwordHash, preferredLanguage, syncStatus, createdAt, updatedAt) " +
                    "SELECT CAST(id AS TEXT), fullName, email, gender, phone, bloodGroup, passwordHash, 'English', 'LOCAL_ONLY', ${System.currentTimeMillis()}, ${System.currentTimeMillis()} FROM `users`"
                )
                db.execSQL("DROP TABLE `users`")
                db.execSQL("ALTER TABLE `users_new` RENAME TO `users`")

                // 2. Migrate Medicines Table
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `medicines_new` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `name` TEXT NOT NULL, `strength` TEXT NOT NULL, `dose` TEXT NOT NULL, `unit` TEXT NOT NULL, `frequency` TEXT NOT NULL, `startDate` INTEGER NOT NULL, `endDate` INTEGER, `instructions` TEXT NOT NULL, `notes` TEXT, `remindersEnabled` INTEGER NOT NULL, `status` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "INSERT INTO `medicines_new` (id, userId, name, strength, dose, unit, frequency, startDate, endDate, instructions, notes, remindersEnabled, status, syncStatus, createdAt, updatedAt, deletedAt) " +
                    "SELECT CAST(id AS TEXT), 'legacy_local_user', name, strength, dose, unit, frequency, startDate, endDate, instructions, notes, remindersEnabled, status, 'LOCAL_ONLY', ${System.currentTimeMillis()}, ${System.currentTimeMillis()}, NULL FROM `medicines`"
                )
                db.execSQL("DROP TABLE `medicines`")
                db.execSQL("ALTER TABLE `medicines_new` RENAME TO `medicines`")

                // 3. Migrate Schedules Table
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `schedules_new` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `medicineId` TEXT NOT NULL, `timeOfDay` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`medicineId`) REFERENCES `medicines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "INSERT INTO `schedules_new` (id, userId, medicineId, timeOfDay, syncStatus, createdAt, updatedAt, deletedAt) " +
                    "SELECT CAST(id AS TEXT), 'legacy_local_user', CAST(medicineId AS TEXT), timeOfDay, 'LOCAL_ONLY', ${System.currentTimeMillis()}, ${System.currentTimeMillis()}, NULL FROM `schedules`"
                )
                db.execSQL("DROP TABLE `schedules`")
                db.execSQL("ALTER TABLE `schedules_new` RENAME TO `schedules`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_schedules_medicineId` ON `schedules` (`medicineId`)")

                // 4. Migrate Dose History Table
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_history_new` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `medicineId` TEXT NOT NULL, `scheduleId` TEXT, `scheduledTimeMs` INTEGER NOT NULL, `actualActionTimeMs` INTEGER, `status` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`medicineId`) REFERENCES `medicines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`scheduleId`) REFERENCES `schedules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "INSERT INTO `dose_history_new` (id, userId, medicineId, scheduleId, scheduledTimeMs, actualActionTimeMs, status, syncStatus, createdAt, updatedAt) " +
                    "SELECT CAST(id AS TEXT), 'legacy_local_user', CAST(medicineId AS TEXT), CAST(scheduleId AS TEXT), scheduledTimeMs, actualActionTimeMs, status, 'LOCAL_ONLY', ${System.currentTimeMillis()}, ${System.currentTimeMillis()} FROM `dose_history`"
                )
                db.execSQL("DROP TABLE `dose_history`")
                db.execSQL("ALTER TABLE `dose_history_new` RENAME TO `dose_history`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_history_medicineId` ON `dose_history` (`medicineId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_history_scheduleId` ON `dose_history` (`scheduleId`)")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Add new columns to users
                db.execSQL("ALTER TABLE `users` ADD COLUMN `dob` TEXT")
                db.execSQL("ALTER TABLE `users` ADD COLUMN `profilePhotoPath` TEXT")

                // Add userId to messages to fix chat history leak. Assign existing messages to legacy_local_user.
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `userId` TEXT NOT NULL DEFAULT 'legacy_local_user'")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `localPath` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `title` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `patientName` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `diagnosis` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `prescriptionDate` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `ocrText` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `summaryJson` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `medicinesJson` TEXT")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `medicinesCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'UPLOADED'")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING_INSERT'")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `patient_medical_memory` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `contentJson` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `sourceId` TEXT, `confidence` REAL NOT NULL, `verificationStatus` TEXT NOT NULL, `recordedAt` INTEGER NOT NULL, `effectiveDate` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `deletedAt` INTEGER, `syncStatus` TEXT NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_medical_memory_userId_category` ON `patient_medical_memory` (`userId`, `category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_medical_memory_userId_recordedAt` ON `patient_medical_memory` (`userId`, `recordedAt`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `patient_memory_summaries` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `summaryMarkdown` TEXT NOT NULL, `summaryJson` TEXT NOT NULL, `version` INTEGER NOT NULL, `generatedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_patient_memory_summaries_userId` ON `patient_memory_summaries` (`userId`)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mediguard_database"
                )
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
