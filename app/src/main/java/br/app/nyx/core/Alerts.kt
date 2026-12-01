package br.app.nyx.core

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.net.Uri
import android.os.*
import androidx.core.app.NotificationCompat
import br.app.nyx.R
import br.app.nyx.domain.*
import br.app.nyx.presentation.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.*
import javax.inject.*
import kotlinx.coroutines.*

const val TEST = "alarm-test"

fun Context.allowed(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

fun Context.notifyAllowed() =
    (Build.VERSION.SDK_INT < 33 || allowed(Manifest.permission.POST_NOTIFICATIONS)) &&
        getSystemService(NotificationManager::class.java).areNotificationsEnabled()

fun alarmIntent(c: Context, id: String) =
    Intent(c, FullScreenAlarmActivity::class.java)
        .putExtra("id", id)
        .setData(Uri.fromParts("nyx-alarm", id, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

@Singleton
class Alerts
@Inject
constructor(@ApplicationContext private val c: Context, private val manager: AlarmManager) {
    private val nm = c.getSystemService(NotificationManager::class.java)
    private val prefs = c.getSharedPreferences("planned", 0)
    private val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun channels() {
        nm.createNotificationChannel(
            NotificationChannel(
                "agenda",
                "Lembretes e contexto",
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        nm.createNotificationChannel(
            NotificationChannel("ring", "Alarmes inadiáveis", NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
        )
    }

    fun exact() = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    private fun trigger(id: String) =
        PendingIntent.getBroadcast(
            c,
            0,
            Intent(c, AlertReceiver::class.java)
                .setAction("br.app.nyx.ALARM")
                .setData(Uri.fromParts("nyx", id, null)),
            flags,
        )

    fun open(id: String) = PendingIntent.getActivity(c, 0, alarmIntent(c, id), flags)

    private fun plan(id: String, time: Long, critical: Boolean) {
        val pi = trigger(id)
        try {
            if (exact()) {
                if (critical)
                    manager.setAlarmClock(
                        AlarmManager.AlarmClockInfo(
                            time,
                            PendingIntent.getActivity(
                                c,
                                0,
                                Intent(c, MainActivity::class.java),
                                flags,
                            ),
                        ),
                        pi,
                    )
                else manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
            } else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
        } catch (e: SecurityException) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
        }
    }

    private data class Schedule(val time: Long, val critical: Boolean, val exact: Boolean)

    private val installed = mutableMapOf<String, Schedule>()

    @Synchronized
    fun sync(events: List<Event>, force: Boolean = false) {
        val now = LocalDateTime.now()
        val zone = ZoneId.systemDefault()
        val exact = exact()
        val future = events.filter { !it.isCompleted && it.startDateTime > now }
        val editor = prefs.edit()
        val schedules = mutableMapOf<String, Schedule>()
        future.forEach { event ->
            val start = event.startDateTime.atZone(zone).toInstant().toEpochMilli()
            schedules[event.id] = Schedule(start, event.priority == Priority.CRITICAL, exact)
            event.advanceMinutes?.let { minutes ->
                val before = start - minutes * 60000L
                if (before > System.currentTimeMillis())
                    schedules["advance:" + event.id] = Schedule(before, false, exact)
            }
        }
        val byId = events.associateBy { it.id }
        val previous = prefs.all
        (previous.keys - schedules.keys).forEach { id ->
            // An inexact alarm can still be waiting for delivery after its scheduled time.
            val advance = id.startsWith("advance:")
            val event = byId[if (advance) id.removePrefix("advance:") else id]
            val expected =
                event
                    ?.takeUnless { it.isCompleted }
                    ?.let { e ->
                        val start = e.startDateTime.atZone(zone).toInstant().toEpochMilli()
                        if (!advance) start
                        else
                            e.advanceMinutes
                                ?.takeIf { e.startDateTime > now }
                                ?.let { start - it * 60000L }
                    }
            if (expected != null && previous[id] == expected) return@forEach
            manager.cancel(trigger(id))
            installed.remove(id)
            editor.remove(id)
        }
        schedules.forEach { (id, schedule) ->
            if (force || installed[id] != schedule) {
                plan(id, schedule.time, schedule.critical)
                installed[id] = schedule
                editor.putLong(id, schedule.time)
            }
        }
        editor.apply()
    }

    fun test() = plan(TEST, System.currentTimeMillis() + 6000, true)

    fun snoozeTest() = plan(TEST, System.currentTimeMillis() + 600000, true)

    fun notify(e: Event, reason: String) {
        if (!c.notifyAllowed()) return
        val launch = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), flags)
        nm.notify(
            e.id,
            1,
            NotificationCompat.Builder(c, "agenda")
                .setSmallIcon(R.drawable.nyx)
                .setContentTitle(if (e.isPrivate) "Compromisso Privado ••••" else e.title)
                .setContentText(if (e.isPrivate) "Abra a agenda para visualizar." else reason)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(launch)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun ringing(id: String): Notification =
        NotificationCompat.Builder(c, "ring")
            .setSmallIcon(R.drawable.nyx)
            .setContentTitle("Cereon Agenda • Alarme inadiável")
            .setContentText("Abra para concluir ou adiar por 10 minutos.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(open(id), true)
            .setContentIntent(open(id))
            .setOngoing(true)
            .build()
}

class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext as NyxApp
        val pending = goAsync()
        app.scope.launch {
            try {
                if (i.action == "br.app.nyx.FENCE") {
                    app.contexts.transition(i)
                    return@launch
                }
                val id = i.data?.schemeSpecificPart ?: return@launch
                if (id.startsWith("advance:")) {
                    val e = app.db.dao().event(id.removePrefix("advance:"))?.value ?: return@launch
                    val lead = e.advanceMinutes ?: return@launch
                    val now = LocalDateTime.now()
                    if (
                        !e.isCompleted &&
                            now < e.startDateTime &&
                            now.plusSeconds(2) >= e.startDateTime.minusMinutes(lead.toLong())
                    )
                        app.alerts.notify(
                            e,
                            "Lembrete antecipado · início às " +
                                e.startDateTime.format(
                                    java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                                ),
                        )
                    return@launch
                }
                val event = app.db.dao().event(id)?.value
                if (
                    id != TEST &&
                        (event == null ||
                            event.isCompleted ||
                            event.startDateTime > LocalDateTime.now().plusSeconds(2))
                )
                    return@launch
                if (id == TEST || event?.priority == Priority.CRITICAL) {
                    if (c.notifyAllowed()) {
                        try {
                            c.startForegroundService(
                                Intent(c, RingingService::class.java).putExtra("id", id)
                            )
                        } catch (e: IllegalStateException) {
                            c.getSystemService(NotificationManager::class.java)
                                .notify(id, 2, app.alerts.ringing(id))
                        }
                    }
                } else if (event != null) app.alerts.notify(event, "Horário do compromisso")
            } finally {
                pending.finish()
            }
        }
    }
}

class RingingService : Service() {
    private val ids = linkedSetOf<String>()
    private var player: MediaPlayer? = null

    override fun onBind(i: Intent): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val id = i?.getStringExtra("id") ?: return START_NOT_STICKY
        if (i.action == "DISMISS") ids.remove(id) else ids.add(id)
        val active = ids.firstOrNull()
        if (active == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(73, (application as NyxApp).alerts.ringing(active))
        if (player == null) {
            val uri =
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            player =
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                    )
                    runCatching {
                        setDataSource(this@RingingService, uri)
                        isLooping = true
                        prepare()
                        start()
                    }
                }
        }
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
