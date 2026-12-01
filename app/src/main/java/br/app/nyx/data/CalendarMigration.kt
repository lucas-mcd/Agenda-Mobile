package br.app.nyx.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// Dropping the old parent table cascades. Snapshot its children in the migration transaction.
object CalendarMigration : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TEMP TABLE old_events AS SELECT * FROM events")
        db.execSQL("CREATE TEMP TABLE old_attachments AS SELECT * FROM attachments")
        db.execSQL("CREATE TEMP TABLE old_completions AS SELECT * FROM completions")
        db.execSQL("DROP TABLE events")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `events` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `startDateTime` TEXT NOT NULL, `endDateTime` TEXT, `isCompleted` INTEGER NOT NULL, `completedAt` TEXT, `priority` TEXT NOT NULL, `isFlexible` INTEGER NOT NULL, `recurrenceType` TEXT NOT NULL, `recurrenceIntervalDays` INTEGER NOT NULL, `costAmount` TEXT, `isPaid` INTEGER NOT NULL, `isPrivate` INTEGER NOT NULL, `geofenceLat` REAL, `geofenceLng` REAL, `geofenceRadius` REAL, `geofenceLocationName` TEXT, `wifiSsidTrigger` TEXT, `leaveLocation` INTEGER NOT NULL, `advanceMinutes` INTEGER, `whenCharging` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )"
        )
        db.execSQL(
            "INSERT INTO events (id, title, description, categoryId, startDateTime, endDateTime, isCompleted, completedAt, priority, isFlexible, recurrenceType, recurrenceIntervalDays, costAmount, isPaid, isPrivate, geofenceLat, geofenceLng, geofenceRadius, geofenceLocationName, wifiSsidTrigger, leaveLocation, advanceMinutes, whenCharging) SELECT id, title, description, categoryId, startDateTime, endDateTime, isCompleted, completedAt, priority, isFlexible, recurrenceType, recurrenceIntervalDays, costAmount, isPaid, isPrivate, geofenceLat, geofenceLng, geofenceRadius, geofenceLocationName, wifiSsidTrigger, 0, NULL, 0 FROM old_events"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_events_categoryId` ON `events` (`categoryId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_events_startDateTime` ON `events` (`startDateTime`)"
        )
        db.execSQL("INSERT OR REPLACE INTO attachments SELECT * FROM old_attachments")
        db.execSQL("INSERT OR REPLACE INTO completions SELECT * FROM old_completions")
        db.execSQL("DROP TABLE old_events")
        db.execSQL("DROP TABLE old_attachments")
        db.execSQL("DROP TABLE old_completions")
    }
}

val MonthlyMigration =
    object : androidx.room.migration.Migration(2, 3) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE events ADD COLUMN monthlyDay INTEGER")
            db.execSQL("ALTER TABLE events ADD COLUMN nextMonthlyId TEXT")
        }
    }
