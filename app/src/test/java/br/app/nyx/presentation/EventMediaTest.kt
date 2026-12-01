package br.app.nyx.presentation

import android.app.AlarmManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import br.app.nyx.core.Alerts
import br.app.nyx.domain.*
import java.io.File
import java.time.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class EventMediaTest {
    private val context
        get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun criticalUsesAlarmClockWhenAllowedAndFallsBackWhenRevoked() {
        val manager = context.getSystemService(AlarmManager::class.java)
        val alerts = Alerts(context, manager)
        val start = LocalDateTime.now().plusDays(2).withNano(0)
        val time = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val event =
            Event(
                title = "Medicamento",
                categoryId = "home",
                startDateTime = start,
                priority = Priority.CRITICAL,
            )
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        alerts.sync(listOf(event))
        assertEquals(time, requireNotNull(manager.nextAlarmClock).triggerTime)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        alerts.sync(listOf(event))
        assertNull(manager.nextAlarmClock)
        assertTrue(shadowOf(manager).scheduledAlarms.any { it.triggerAtTime == time })
        alerts.sync(emptyList())
        assertFalse(shadowOf(manager).scheduledAlarms.any { it.triggerAtTime == time })
    }

    @Test
    fun wifiAndGeofencesRespectTransitionAndCurrentEventState() =
        kotlinx.coroutines.runBlocking {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            val db =
                androidx.room.Room.inMemoryDatabaseBuilder(
                        app,
                        br.app.nyx.data.NyxDatabase::class.java,
                    )
                    .build()
            try {
                val alerts = Alerts(app, app.getSystemService(AlarmManager::class.java))
                alerts.channels()
                val triggers =
                    br.app.nyx.core.ContextTriggers(
                        app,
                        db,
                        com.google.android.gms.location.LocationServices.getGeofencingClient(app),
                        alerts,
                    )
                val manager = app.getSystemService(android.app.NotificationManager::class.java)
                val event =
                    Event(
                        title = "Chegada",
                        categoryId = "home",
                        startDateTime = LocalDateTime.now(),
                        geofenceLat = -23.5,
                        geofenceLng = -46.6,
                        geofenceRadius = 200f,
                        wifiSsidTrigger = "Casa",
                    )
                val dao = db.dao()
                dao.category(
                    br.app.nyx.data.CategoryEntity(Category("home", "Pessoal", "#FFFFFF", "home"))
                )
                val repo = br.app.nyx.data.LocalAgenda(db)
                repo.save(event)
                fun notified() = manager.activeNotifications.any { it.tag == event.id }
                val enter = com.google.android.gms.location.Geofence.GEOFENCE_TRANSITION_ENTER
                val exit = com.google.android.gms.location.Geofence.GEOFENCE_TRANSITION_EXIT
                triggers.deliverFence(event.id, exit)
                assertFalse(notified())
                triggers.deliverFence(event.id, enter)
                assertTrue(notified())
                manager.cancel(event.id, 1)
                repo.save(event.copy(leaveLocation = true))
                triggers.deliverFence(event.id, enter)
                assertFalse(notified())
                triggers.deliverFence(event.id, exit)
                assertTrue(notified())
                manager.cancel(event.id, 1)
                triggers.notifyWifi(listOf(event), "Casa")
                assertTrue(notified())
                manager.cancel(event.id, 1)
                triggers.notifyWifi(listOf(event), "Casa")
                assertFalse(notified())
                triggers.notifyWifi(listOf(event), "Trabalho")
                triggers.notifyWifi(listOf(event), "Casa")
                assertTrue(notified())
                manager.cancel(event.id, 1)
                repo.complete(event.id, LocalDateTime.now(), "")
                triggers.deliverFence(event.id, exit)
                assertFalse(notified())
            } finally {
                db.close()
            }
        }

    @Test
    fun chargingNoticeIsLimitedToOnePerDayAndPendingEvent() =
        kotlinx.coroutines.runBlocking {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            val battery = app.getSystemService(android.os.BatteryManager::class.java)
            shadowOf(battery).setIsCharging(true)
            val db =
                androidx.room.Room.inMemoryDatabaseBuilder(
                        app,
                        br.app.nyx.data.NyxDatabase::class.java,
                    )
                    .build()
            try {
                val alerts = Alerts(app, app.getSystemService(AlarmManager::class.java))
                alerts.channels()
                val triggers =
                    br.app.nyx.core.ContextTriggers(
                        app,
                        db,
                        com.google.android.gms.location.LocationServices.getGeofencingClient(app),
                        alerts,
                    )
                val start = LocalDate.now().atTime(LocalTime.MAX)
                val e =
                    Event(
                        title = "Recarga",
                        categoryId = "home",
                        startDateTime = start,
                        whenCharging = true,
                    )
                val manager = app.getSystemService(android.app.NotificationManager::class.java)
                val tomorrow = e.copy(id = newId(), startDateTime = start.plusDays(1))
                triggers.checkCharging(listOf(e, tomorrow))
                assertTrue(manager.activeNotifications.any { it.tag == e.id })
                assertFalse(manager.activeNotifications.any { it.tag == tomorrow.id })
                manager.cancel(e.id, 1)
                triggers.checkCharging(listOf(e))
                assertFalse(manager.activeNotifications.any { it.tag == e.id })
            } finally {
                db.close()
            }
        }

    @Test
    fun galleryImageSurvivesRemovalOfOriginal() {
        val source = File.createTempFile("original", ".png", context.cacheDir)
        val bytes =
            android.util.Base64.decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGMIODABAAMEAaGinvTPAAAAAElFTkSuQmCC",
                android.util.Base64.DEFAULT,
            )
        try {
            source.writeBytes(bytes)
            val name = importPhoto(context, Uri.fromFile(source))
            source.delete()
            val saved = context.filesDir.resolve("documents").resolve(name)
            try {
                assertArrayEquals(bytes, saved.readBytes())
            } finally {
                saved.delete()
            }
        } finally {
            source.delete()
        }
    }

    @Test
    fun rescheduleAndCompleteCancelPreviousAdvanceAlarm() {
        val manager = context.getSystemService(AlarmManager::class.java)
        val alarms = Alerts(context, manager)
        val event =
            Event(
                title = "Conta",
                categoryId = "money",
                startDateTime = LocalDateTime.now().plusDays(3).withNano(0),
                advanceMinutes = 15,
            )
        fun times() = shadowOf(manager).scheduledAlarms.map { it.triggerAtTime }.toSet()
        fun epoch(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.sync(listOf(event))
        assertTrue(
            times()
                .containsAll(
                    listOf(epoch(event.startDateTime), epoch(event.startDateTime.minusMinutes(15)))
                )
        )
        val later = event.moved(event.startDateTime.plusHours(2)).copy(advanceMinutes = 60)
        alarms.sync(listOf(later))
        assertFalse(times().contains(epoch(event.startDateTime.minusMinutes(15))))
        assertTrue(times().contains(epoch(later.startDateTime.minusHours(1))))
        alarms.sync(listOf(later.copy(isCompleted = true)))
        assertFalse(times().contains(epoch(later.startDateTime)))
        assertFalse(times().contains(epoch(later.startDateTime.minusHours(1))))
    }
}
