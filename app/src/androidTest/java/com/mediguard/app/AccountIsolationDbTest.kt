package com.mediguard.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.local.entity.DocumentEntity
import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.MessageEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import com.mediguard.app.data.local.entity.UserEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AccountIsolationDbTest {

    private lateinit var db: AppDatabase
    private val userA = "11111111-1111-1111-1111-111111111111"
    private val userB = "22222222-2222-2222-2222-222222222222"
    private val guestUser = "local_user"

    @Before
    fun createDb() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun testMedicineAccountIsolation() = runBlocking {
        val medDao = db.medicineDao()

        val medA = MedicineEntity(
            id = "med_a_1",
            userId = userA,
            name = "Paracetamol (User A)",
            strength = "500mg",
            dose = "1 tablet",
            unit = "tablet",
            frequency = "Daily",
            startDate = 1000L,
            endDate = null,
            instructions = "With water",
            notes = null,
            remindersEnabled = true,
            status = "Active",
            syncStatus = "SYNCED",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        val medB = MedicineEntity(
            id = "med_b_1",
            userId = userB,
            name = "Metformin (User B)",
            strength = "850mg",
            dose = "1 tablet",
            unit = "tablet",
            frequency = "Twice daily",
            startDate = 1000L,
            endDate = null,
            instructions = "With meals",
            notes = null,
            remindersEnabled = true,
            status = "Active",
            syncStatus = "SYNCED",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        val medGuest = MedicineEntity(
            id = "med_guest_1",
            userId = guestUser,
            name = "Aspirin (Guest)",
            strength = "81mg",
            dose = "1 pill",
            unit = "pill",
            frequency = "Daily",
            startDate = 1000L,
            endDate = null,
            instructions = "With food",
            notes = null,
            remindersEnabled = false,
            status = "Active",
            syncStatus = "LOCAL_ONLY",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        medDao.insertMedicine(medA)
        medDao.insertMedicine(medB)
        medDao.insertMedicine(medGuest)

        // 1. Account A queries
        val listForUserA = medDao.getAllMedicinesList(userA)
        assertEquals(1, listForUserA.size)
        assertEquals("med_a_1", listForUserA[0].id)
        assertEquals("Paracetamol (User A)", listForUserA[0].name)

        // 2. Account B queries
        val listForUserB = medDao.getAllMedicinesList(userB)
        assertEquals(1, listForUserB.size)
        assertEquals("med_b_1", listForUserB[0].id)
        assertEquals("Metformin (User B)", listForUserB[0].name)

        // 3. User C (unrelated) queries
        val listForUserC = medDao.getAllMedicinesList("33333333-3333-3333-3333-333333333333")
        assertTrue(listForUserC.isEmpty())

        // 4. Verify Guest record is NOT visible to User A or User B
        assertTrue(listForUserA.none { it.userId == guestUser })
        assertTrue(listForUserB.none { it.userId == guestUser })
    }

    @Test
    fun testDoseHistoryAccountIsolation() = runBlocking {
        val medDao = db.medicineDao()
        val schedDao = db.scheduleDao()
        val doseDao = db.doseHistoryDao()

        // Setup medicines
        medDao.insertMedicine(
            MedicineEntity("med_a", userA, "Med A", "10mg", "1", "pill", "Daily", 1000L, null, "", null, true, "Active", "SYNCED", 1000L, 1000L, null)
        )
        medDao.insertMedicine(
            MedicineEntity("med_b", userB, "Med B", "20mg", "1", "pill", "Daily", 1000L, null, "", null, true, "Active", "SYNCED", 1000L, 1000L, null)
        )

        // Setup schedules
        schedDao.insert(ScheduleEntity("sched_a", userA, "med_a", "08:00 AM", "SYNCED", 1000L, 1000L, null))
        schedDao.insert(ScheduleEntity("sched_b", userB, "med_b", "09:00 AM", "SYNCED", 1000L, 1000L, null))

        // Insert dose records
        val doseA = DoseHistoryEntity("dose_a", userA, "med_a", "sched_a", 5000L, 5100L, "Taken", "SYNCED", 1000L, 1000L)
        val doseB = DoseHistoryEntity("dose_b", userB, "med_b", "sched_b", 5000L, null, "Missed", "SYNCED", 1000L, 1000L)

        doseDao.insert(doseA)
        doseDao.insert(doseB)

        // Verify User A only sees dose A
        val userADoses = doseDao.getAllHistory(userA).first()
        assertEquals(1, userADoses.size)
        assertEquals("dose_a", userADoses[0].id)
        assertEquals(userA, userADoses[0].userId)

        // Verify User B only sees dose B
        val userBDoses = doseDao.getAllHistory(userB).first()
        assertEquals(1, userBDoses.size)
        assertEquals("dose_b", userBDoses[0].id)
        assertEquals(userB, userBDoses[0].userId)
    }

    @Test
    fun testMessageAccountIsolation() = runBlocking {
        val msgDao = db.messageDao()

        msgDao.insertMessage(MessageEntity(1, userA, "Hello User A", true, 1000L))
        msgDao.insertMessage(MessageEntity(2, userB, "Hello User B", true, 2000L))
        msgDao.insertMessage(MessageEntity(3, guestUser, "Guest message", true, 3000L))

        val userAMessages = msgDao.getAllMessages(userA).first()
        assertEquals(1, userAMessages.size)
        assertEquals("Hello User A", userAMessages[0].content)

        val userBMessages = msgDao.getAllMessages(userB).first()
        assertEquals(1, userBMessages.size)
        assertEquals("Hello User B", userBMessages[0].content)

        val guestMessages = msgDao.getAllMessages(guestUser).first()
        assertEquals(1, guestMessages.size)
        assertEquals("Guest message", guestMessages[0].content)
    }

    @Test
    fun testGuestClaimWorkflow() = runBlocking {
        val medDao = db.medicineDao()
        val schedDao = db.scheduleDao()

        // Insert guest records
        medDao.insertMedicine(
            MedicineEntity("guest_med_1", guestUser, "Guest Vitamin", "500mg", "1", "tablet", "Daily", 1000L, null, "", null, true, "Active", "LOCAL_ONLY", 1000L, 1000L, null)
        )
        schedDao.insert(ScheduleEntity("guest_sched_1", guestUser, "guest_med_1", "08:00 AM", "LOCAL_ONLY", 1000L, 1000L, null))

        // Before claim: User A sees 0 medicines
        assertEquals(0, medDao.getAllMedicinesList(userA).size)

        // Perform explicit claim to User A
        val claimedMeds = medDao.claimGuestMedicines(guestUser, userA)
        val claimedScheds = schedDao.claimGuestSchedules(guestUser, userA)

        assertEquals(1, claimedMeds)
        assertEquals(1, claimedScheds)

        // After claim: User A sees the medicine with syncStatus PENDING_INSERT
        val userAMeds = medDao.getAllMedicinesList(userA)
        assertEquals(1, userAMeds.size)
        assertEquals("guest_med_1", userAMeds[0].id)
        assertEquals(userA, userAMeds[0].userId)
        assertEquals("PENDING_INSERT", userAMeds[0].syncStatus)

        // User B still sees 0 medicines
        assertEquals(0, medDao.getAllMedicinesList(userB).size)

        // Guest list is now empty
        assertEquals(0, medDao.getAllMedicinesList(guestUser).size)
    }

    @Test
    fun testDuplicateDosePrevention() = runBlocking {
        val medDao = db.medicineDao()
        val schedDao = db.scheduleDao()
        val doseDao = db.doseHistoryDao()

        medDao.insertMedicine(MedicineEntity("med_dup", userA, "Aspirin", "100mg", "1", "pill", "Daily", 1000L, null, "", null, true, "Active", "SYNCED", 1000L, 1000L, null))
        schedDao.insert(ScheduleEntity("sched_dup", userA, "med_dup", "08:00 AM", "SYNCED", 1000L, 1000L, null))

        val timeMs = 1710057600000L

        // Verify dose doesn't exist yet
        val initialLookup = doseDao.findExactDose(userA, "med_dup", "sched_dup", timeMs)
        assertNull(initialLookup)

        // Insert first dose
        doseDao.insert(DoseHistoryEntity("dose_dup_1", userA, "med_dup", "sched_dup", timeMs, null, "Pending", "PENDING_INSERT", 1000L, 1000L))

        // Second lookup detects existing dose
        val secondLookup = doseDao.findExactDose(userA, "med_dup", "sched_dup", timeMs)
        assertNotNull(secondLookup)
        assertEquals("dose_dup_1", secondLookup?.id)
    }

    @Test
    fun testDocumentAccountIsolation() = runBlocking {
        val docDao = db.documentDao()

        val docA = DocumentEntity(
            id = "doc_a",
            userId = userA,
            medicineId = null,
            fileName = "prescription_a.pdf",
            mimeType = "application/pdf",
            objectPath = "prescriptions/a.pdf",
            syncStatus = "SYNCED",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        val docB = DocumentEntity(
            id = "doc_b",
            userId = userB,
            medicineId = null,
            fileName = "prescription_b.pdf",
            mimeType = "application/pdf",
            objectPath = "prescriptions/b.pdf",
            syncStatus = "SYNCED",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        docDao.insertDocument(docA)
        docDao.insertDocument(docB)

        // Verify User A only sees doc A
        val userADocs = docDao.getAllDocuments(userA).first()
        assertEquals(1, userADocs.size)
        assertEquals("doc_a", userADocs[0].id)
        assertEquals(userA, userADocs[0].userId)

        // Verify User B only sees doc B
        val userBDocs = docDao.getAllDocuments(userB).first()
        assertEquals(1, userBDocs.size)
        assertEquals("doc_b", userBDocs[0].id)
        assertEquals(userB, userBDocs[0].userId)
    }

    @Test
    fun testUserAccountIsolation() = runBlocking {
        val userDao = db.userDao()

        val userEntityA = UserEntity(
            id = userA,
            fullName = "User Alpha",
            email = "alpha@example.com",
            phone = "+1234567890",
            gender = "Male",
            bloodGroup = "O+",
            dob = "Jan 01, 1990",
            profilePhotoPath = "",
            passwordHash = "",
            createdAt = 1000L,
            updatedAt = 1000L,
            preferredLanguage = "en",
            syncStatus = "SYNCED"
        )

        val userEntityB = UserEntity(
            id = userB,
            fullName = "User Beta",
            email = "beta@example.com",
            phone = "+9876543210",
            gender = "Female",
            bloodGroup = "A+",
            dob = "Feb 02, 1992",
            profilePhotoPath = "",
            passwordHash = "",
            createdAt = 1000L,
            updatedAt = 1000L,
            preferredLanguage = "en",
            syncStatus = "PENDING_UPDATE"
        )

        userDao.insertUser(userEntityA)
        userDao.insertUser(userEntityB)

        // Verify user lookups are isolated
        val fetchedA = userDao.getUserById(userA)
        assertEquals("User Alpha", fetchedA?.fullName)
        assertEquals("alpha@example.com", fetchedA?.email)

        val fetchedB = userDao.getUserById(userB)
        assertEquals("User Beta", fetchedB?.fullName)
        assertEquals("beta@example.com", fetchedB?.email)

        // Verify unsynced list is isolated to the specific account
        val unsyncedA = userDao.getUnsyncedUsers(userA)
        assertEquals(0, unsyncedA.size)

        val unsyncedB = userDao.getUnsyncedUsers(userB)
        assertEquals(1, unsyncedB.size)
        assertEquals(userB, unsyncedB[0].id)
    }
}
