package br.app.nyx.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.app.nyx.domain.*
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalAgendaTest {
    private lateinit var db: NyxDatabase
    private lateinit var repo: LocalAgenda
    private val c: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val now = LocalDateTime.of(2026, 1, 31, 19, 0)

    private fun event(title: String = "Evento", start: LocalDateTime = now) =
        Event(
            title = title,
            categoryId = "cat",
            startDateTime = start,
            endDateTime = start.plusMinutes(45),
        )

    @Before
    fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(c, NyxDatabase::class.java).build()
        repo = LocalAgenda(db)
        db.dao().category(CategoryEntity(Category("cat", "Pessoal", "#00E676", "home")))
    }

    @After fun close() = db.close()

    @Test
    fun monthlyBillsCatchUpOnceWithoutMarkingOlderBillsPaid() = runBlocking {
        val bill =
            event()
                .copy(
                    recurrenceType = Recurrence.MONTHLY,
                    monthlyDay = 31,
                    costAmount = "39.90".toBigDecimal(),
                )
        repo.save(bill)
        val feb = now.plusMonths(1)
        repeat(2) { repo.refreshMonthly(feb) }
        repo.pay(bill.id)
        repo.complete(bill.id, now, "")
        val rows = db.dao().snapshot().map { it.event.value }
        assertEquals(listOf(31, 28, 31), rows.map { it.startDateTime.dayOfMonth })
        assertEquals(listOf(true, false, false), rows.map { it.isPaid })
        assertEquals(listOf(true, false, false), rows.map { it.isCompleted })
        assertEquals(1, rows.filter { it.startDateTime.monthValue == 3 }.size)
        val backup = File.createTempFile("monthly", ".json", c.cacheDir)
        try {
            val archive = Backup(c, db)
            val target = Uri.fromFile(backup).toString()
            archive.exportTo(target)
            archive.restoreFrom(target)
            repo.refreshMonthly(feb)
            assertEquals(rows, db.dao().snapshot().map { it.event.value })
        } finally {
            backup.delete()
        }
        Unit
    }

    @Test
    fun migratesOldEventsWithPhotosAndHistory() = runBlocking {
        val name = "legacy-" + newId()
        val stamp = "2026-11-29T09:00:00.000000000"
        c.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            old.execSQL(
                "CREATE TABLE IF NOT EXISTS `events` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `startDateTime` TEXT NOT NULL, `endDateTime` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` TEXT, `priority` TEXT NOT NULL, `isFlexible` INTEGER NOT NULL, `recurrenceType` TEXT NOT NULL, `recurrenceIntervalDays` INTEGER NOT NULL, `costAmount` TEXT, `isPaid` INTEGER NOT NULL, `isPrivate` INTEGER NOT NULL, `geofenceLat` REAL, `geofenceLng` REAL, `geofenceRadius` REAL, `geofenceLocationName` TEXT, `wifiSsidTrigger` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )"
            )
            old.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_events_categoryId` ON `events` (`categoryId`)"
            )
            old.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_events_startDateTime` ON `events` (`startDateTime`)"
            )
            old.execSQL(
                "CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `colorHex` TEXT NOT NULL, `iconName` TEXT NOT NULL, PRIMARY KEY(`id`))"
            )
            old.execSQL(
                "CREATE TABLE IF NOT EXISTS `attachments` (`id` TEXT NOT NULL, `eventId` TEXT NOT NULL, `type` TEXT NOT NULL, `extractedContent` TEXT NOT NULL, `localFileUri` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`eventId`) REFERENCES `events`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            old.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_attachments_eventId` ON `attachments` (`eventId`)"
            )
            old.execSQL(
                "CREATE TABLE IF NOT EXISTS `completions` (`id` TEXT NOT NULL, `eventId` TEXT NOT NULL, `completedDate` TEXT NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`eventId`) REFERENCES `events`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            old.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_completions_eventId` ON `completions` (`eventId`)"
            )
            old.execSQL(
                "CREATE TABLE IF NOT EXISTS `metadata` (`name` TEXT NOT NULL, PRIMARY KEY(`name`))"
            )
            old.execSQL(
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)"
            )
            old.execSQL("INSERT INTO categories VALUES ('cat','Pessoal','#eeeeee','home')")
            old.execSQL(
                "INSERT INTO events VALUES('e','Legado','','cat',?, ?,0,NULL,'LOW',0,'NONE',1,NULL,0,0,NULL,NULL,NULL,NULL,NULL)",
                arrayOf(stamp, stamp.replace("09:00", "11:00")),
            )
            old.execSQL("INSERT INTO attachments VALUES ('doc','e','IMAGE_PATH','','old.jpg')")
            old.execSQL(
                "INSERT INTO completions VALUES ('log','e',?,'Nota antiga')",
                arrayOf(stamp),
            )
            old.version = 1
        }
        val migrated =
            Room.databaseBuilder(c, NyxDatabase::class.java, name)
                .addMigrations(CalendarMigration, MonthlyMigration)
                .build()
        try {
            val row = migrated.dao().snapshot().single()
            assertEquals(11, row.event.value.endDateTime!!.hour)
            assertNull(row.event.value.advanceMinutes)
            assertEquals("old.jpg", row.attachments.single().value.localFileUri)
            assertEquals("Nota antiga", row.logs.single().value.notes)
            LocalAgenda(migrated).save(row.event.value.copy(endDateTime = null))
            assertNull(migrated.dao().event("e")!!.value.endDateTime)
        } finally {
            migrated.close()
            c.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun completionIsAtomicAndIdempotent() = runBlocking {
        val e =
            event()
                .copy(recurrenceType = Recurrence.AFTER_COMPLETION_DAYS, recurrenceIntervalDays = 2)
        repo.save(e)
        coroutineScope { repeat(4) { launch { repo.complete(e.id, now.plusHours(3), "Feito") } } }
        val rows = db.dao().snapshot()
        assertEquals(2, rows.size)
        assertEquals("Feito", rows.single { it.event.value.id == e.id }.logs.single().value.notes)
        assertEquals(
            now.plusHours(3).plusDays(2),
            rows.single { it.event.value.id != e.id }.event.value.startDateTime,
        )
    }

    @Test
    fun dominoHonorsDayAndFlexibility() = runBlocking {
        val candidates =
            listOf(
                event("Passado", now.minusMinutes(1)).copy(isFlexible = true),
                event("Fixo"),
                event("Flexível", now.plusHours(1)).copy(isFlexible = true),
                event("Feito").copy(isCompleted = true, isFlexible = true),
                event("Amanhã", now.toLocalDate().plusDays(1).atStartOfDay())
                    .copy(isFlexible = true),
            )
        candidates.forEach { repo.save(it) }
        val changes = repo.shift(now, now.toLocalDate().plusDays(1).atStartOfDay(), 30)
        assertEquals(listOf("Flexível"), changes.map { it.title })
        assertEquals(now.plusHours(1).plusMinutes(30), changes.single().after)
    }

    @Test
    fun backupRoundTripRestoresPhotosHistoryAndValues() = runBlocking {
        val file = File.createTempFile("backup", ".json", c.cacheDir)
        val image = c.filesDir.resolve("documents").apply { mkdirs() }.resolve(newId() + ".jpg")
        var restoredFile: File? = null
        try {
            image.writeBytes(ByteArray(145_123) { (it % 251).toByte() })
            val e =
                event()
                    .copy(
                        isPrivate = true,
                        costAmount = "10.01".toBigDecimal(),
                        endDateTime = null,
                        advanceMinutes = 15,
                        whenCharging = true,
                        leaveLocation = true,
                        geofenceLat = -23.5,
                        geofenceLng = -46.6,
                        geofenceRadius = 150f,
                    )
            repo.save(
                e,
                Attachment(
                    eventId = e.id,
                    type = Kind.IMAGE_PATH,
                    extractedContent = "",
                    localFileUri = image.name,
                ),
            )
            repo.complete(e.id, now, "Registro")
            val b = Backup(c, db)
            b.export(Uri.fromFile(file))
            repo.remove(e.id)
            b.restore(Uri.fromFile(file))
            val row = db.dao().snapshot().single()
            assertEquals("10.01", row.event.value.costAmount?.toPlainString())
            assertNull(row.event.value.endDateTime)
            assertEquals(15, row.event.value.advanceMinutes)
            assertTrue(row.event.value.leaveLocation)
            assertTrue(row.event.value.whenCharging)
            assertEquals("Registro", row.logs.single().value.notes)
            val copy =
                c.filesDir
                    .resolve("documents")
                    .resolve(row.attachments.single().value.localFileUri!!)
            restoredFile = copy
            assertArrayEquals(image.readBytes(), copy.readBytes())
            file.writeText("{}")
            assertTrue(runCatching { b.restore(Uri.fromFile(file)) }.isFailure)
            assertEquals(e.id, db.dao().snapshot().single().event.value.id)
        } finally {
            file.delete()
            image.delete()
            restoredFile?.delete()
        }
        Unit
    }

    @Test
    fun seederRunsOnceAfterDeletion() = runBlocking {
        val seeder = DatabaseSeeder(db)
        seeder.run()
        assertEquals(5, db.dao().snapshot().size)
        db.dao().clearEvents()
        seeder.run()
        assertTrue(db.dao().snapshot().isEmpty())
    }
}
