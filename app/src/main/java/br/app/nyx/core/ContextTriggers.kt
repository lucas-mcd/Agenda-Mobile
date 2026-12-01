package br.app.nyx.core

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.*
import android.net.wifi.WifiManager
import android.os.Build
import br.app.nyx.data.NyxDatabase
import br.app.nyx.domain.*
import com.google.android.gms.location.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.*
import kotlinx.coroutines.sync.*
import kotlinx.coroutines.tasks.await

@Singleton
class ContextTriggers
@Inject
constructor(
    @ApplicationContext private val c: Context,
    private val db: NyxDatabase,
    private val client: GeofencingClient,
    private val alerts: Alerts,
) {
    private val lock = Mutex()

    private data class FenceSpec(
        val id: String,
        val lat: Double,
        val lng: Double,
        val radius: Float,
        val exit: Boolean,
    )

    private var signature: Map<String, FenceSpec>? = null
    private val prefs = c.getSharedPreferences("contexts", 0)
    private val target by lazy {
        PendingIntent.getBroadcast(
            c,
            17,
            Intent(c, AlertReceiver::class.java).setAction("br.app.nyx.FENCE"),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
        )
    }

    @SuppressLint("MissingPermission")
    suspend fun update(events: List<Event>, force: Boolean = false): Boolean =
        lock.withLock {
            val pending = events.filterNot { it.isCompleted }
            charging(pending)
            wifi(pending)
            val permitted =
                c.allowed(ACCESS_FINE_LOCATION) &&
                    (Build.VERSION.SDK_INT < 29 || c.allowed(ACCESS_BACKGROUND_LOCATION))
            if (!permitted) {
                signature = null
                return@withLock true
            }
            val eligible =
                pending
                    .filter { it.geofenceLat != null }
                    .let { fences ->
                        val now = java.time.LocalDateTime.now()
                        fences
                            .sortedWith(
                                compareBy<Event> { it.startDateTime < now }
                                    .thenBy { it.startDateTime }
                            )
                            .take(100)
                    }
            val specs =
                eligible.associate {
                    it.id to
                        FenceSpec(
                            it.id,
                            requireNotNull(it.geofenceLat),
                            requireNotNull(it.geofenceLng),
                            requireNotNull(it.geofenceRadius),
                            it.leaveLocation,
                        )
                }
            if (!force && signature == specs) return@withLock true
            try {
                val desired = eligible.map { it.id }.toSet()
                val old = prefs.getStringSet("registered", emptySet()).orEmpty()
                if ((old - desired).isNotEmpty())
                    client.removeGeofences((old - desired).toList()).await()
                val fences =
                    eligible
                        .filter { force || signature?.get(it.id) != specs[it.id] }
                        .map { e ->
                            Geofence.Builder()
                                .setRequestId(e.id)
                                .setCircularRegion(
                                    requireNotNull(e.geofenceLat),
                                    requireNotNull(e.geofenceLng),
                                    requireNotNull(e.geofenceRadius),
                                )
                                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                                .setTransitionTypes(
                                    if (e.leaveLocation) Geofence.GEOFENCE_TRANSITION_EXIT
                                    else Geofence.GEOFENCE_TRANSITION_ENTER
                                )
                                .build()
                        }
                if (fences.isNotEmpty())
                    client
                        .addGeofences(
                            GeofencingRequest.Builder()
                                .setInitialTrigger(0)
                                .addGeofences(fences)
                                .build(),
                            target,
                        )
                        .await()
                prefs.edit().putStringSet("registered", desired).apply()
                signature = specs
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                signature = null
                android.util.Log.w(
                    "CereonAgenda",
                    "Falha ao registrar os lembretes de localização",
                    e,
                )
                false
            }
        }

    suspend fun checkCharging(events: List<Event>) = lock.withLock { charging(events) }

    private fun charging(events: List<Event>) {
        val now = java.time.LocalDateTime.now()
        val day = now.toLocalDate()
        val sent =
            if (prefs.getString("charge-date", null) == day.toString())
                prefs.getStringSet("charge-events", emptySet()).orEmpty().toMutableSet()
            else mutableSetOf()
        if (
            !c.notifyAllowed() ||
                !c.getSystemService(android.os.BatteryManager::class.java).isCharging
        )
            return
        val eligible =
            events.filter {
                it.whenCharging &&
                    !it.isCompleted &&
                    it.startDateTime.toLocalDate() == day &&
                    it.startDateTime > now
            }
        for (e in eligible) if (sent.add(e.id))
            alerts.notify(e, "O aparelho está carregando · compromisso hoje")
        prefs
            .edit()
            .putString("charge-date", day.toString())
            .putStringSet("charge-events", sent)
            .apply()
    }

    suspend fun checkWifi(events: List<Event>) =
        lock.withLock { wifi(events.filterNot { it.isCompleted }) }

    @Suppress("DEPRECATION")
    private fun wifi(events: List<Event>) {
        if (!c.allowed(ACCESS_FINE_LOCATION) || !c.notifyAllowed()) return
        val wifi = c.getSystemService(WifiManager::class.java) ?: return
        val ssid =
            try {
                wifi.connectionInfo?.ssid?.trim('"')
            } catch (_: SecurityException) {
                return
            }
        if (ssid.isNullOrBlank() || ssid == "<unknown ssid>") {
            val connectivity = c.getSystemService(android.net.ConnectivityManager::class.java)
            if (
                connectivity.allNetworks.none {
                    connectivity
                        .getNetworkCapabilities(it)
                        ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
                }
            )
                prefs.edit().remove("wifi").apply()
            return
        }
        notifyWifi(events, ssid)
    }

    internal fun notifyWifi(events: List<Event>, ssid: String) {
        val matches = events.filter { !it.isCompleted && it.wifiSsidTrigger == ssid }
        val seen = prefs.getStringSet("wifi", emptySet()).orEmpty()
        matches.filter { it.id !in seen }.forEach { alerts.notify(it, "Conectado a " + ssid) }
        prefs.edit().putStringSet("wifi", matches.map { it.id }.toSet()).apply()
    }

    suspend fun transition(intent: Intent) {
        val info = GeofencingEvent.fromIntent(intent) ?: return
        if (info.hasError()) {
            if (info.errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE) {
                lock.withLock { signature = null }
                (c.applicationContext as? NyxApp)?.refresh()
            }
            return
        }
        if (
            info.geofenceTransition !in
                setOf(Geofence.GEOFENCE_TRANSITION_ENTER, Geofence.GEOFENCE_TRANSITION_EXIT)
        )
            return
        info.triggeringGeofences.orEmpty().forEach {
            deliverFence(it.requestId, info.geofenceTransition)
        }
    }

    internal suspend fun deliverFence(id: String, transition: Int) {
        if (
            transition != Geofence.GEOFENCE_TRANSITION_ENTER &&
                transition != Geofence.GEOFENCE_TRANSITION_EXIT
        )
            return
        val event = db.dao().event(id)?.value ?: return
        if (
            event.isCompleted ||
                event.geofenceLat == null ||
                event.leaveLocation != (transition == Geofence.GEOFENCE_TRANSITION_EXIT)
        )
            return
        alerts.notify(
            event,
            (if (event.leaveLocation) "Saída de " else "Chegada a ") +
                (event.geofenceLocationName ?: "local salvo"),
        )
    }
}
