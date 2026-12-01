package br.app.nyx.core

import android.app.*
import android.content.*
import androidx.room.Room
import androidx.work.*
import br.app.nyx.data.*
import br.app.nyx.domain.*
import com.google.android.gms.location.*
import com.google.mlkit.vision.barcode.*
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.text.*
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.*
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@dagger.Module
@InstallIn(SingletonComponent::class)
object Providers {
    @Provides
    @Singleton
    fun database(@ApplicationContext c: Context) =
        Room.databaseBuilder(c, NyxDatabase::class.java, "nyx.db")
            .addMigrations(CalendarMigration, MonthlyMigration)
            .build()

    @Provides fun archive(impl: Backup): AgendaArchive = impl

    @Provides fun store(impl: LocalAgenda): AgendaStore = impl

    @Provides fun clock(): Clock = Clock.systemDefaultZone()

    @Provides
    fun alarms(@ApplicationContext c: Context): AlarmManager =
        c.getSystemService(AlarmManager::class.java)

    @Provides
    fun fences(@ApplicationContext c: Context): GeofencingClient =
        LocationServices.getGeofencingClient(c)

    @Provides
    @Singleton
    fun barcode(): BarcodeScanner =
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ITF, Barcode.FORMAT_CODE_128)
                .build()
        )

    @Provides
    @Singleton
    fun ocr(): TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
}

@HiltAndroidApp
class NyxApp : Application() {
    @Inject lateinit var seeder: DatabaseSeeder
    @Inject lateinit var local: LocalAgenda
    @Inject lateinit var db: NyxDatabase
    @Inject lateinit var alerts: Alerts
    @Inject lateinit var contexts: ContextTriggers
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        alerts.channels()
        scope.launch {
            seeder.run()
            db.dao().watchPending().distinctUntilChanged().collect { reconcile() }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    scope.launch {
                        contexts.checkCharging(db.dao().chargingEvents().map { it.value })
                    }
                }
            },
            IntentFilter(Intent.ACTION_POWER_CONNECTED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val connectivity = getSystemService(android.net.ConnectivityManager::class.java)
        connectivity.registerNetworkCallback(
            android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                .build(),
            object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    checkWifi()
                }

                override fun onCapabilitiesChanged(
                    network: android.net.Network,
                    capabilities: android.net.NetworkCapabilities,
                ) {
                    checkWifi()
                }

                override fun onLost(network: android.net.Network) {
                    checkWifi()
                }
            },
        )
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork(
                "manutencao",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<Maintenance>(15, TimeUnit.MINUTES).build(),
            )
    }

    private fun checkWifi() {
        scope.launch { contexts.checkWifi(db.dao().wifiEvents().map { it.value }) }
    }

    private val reconcileLock = Mutex()

    suspend fun reconcile(force: Boolean = false): Boolean =
        reconcileLock.withLock {
            local.refreshMonthly(java.time.LocalDateTime.now())
            val events = db.dao().pending().map { it.value }
            alerts.sync(events, force)
            contexts.update(events, force)
        }

    fun refresh(force: Boolean = false) {
        WorkManager.getInstance(this)
            .enqueueUniqueWork(
                "reconciliar",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<Maintenance>()
                    .setInputData(workDataOf("force" to force))
                    .build(),
            )
    }
}

class Maintenance(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result =
        try {
            val app = applicationContext as NyxApp
            app.seeder.run()
            val registered = app.reconcile(inputData.getBoolean("force", false))
            val used = app.db.dao().attachedFiles().toSet()
            app.filesDir
                .resolve("documents")
                .listFiles()
                ?.filter {
                    it.name !in used && it.lastModified() < System.currentTimeMillis() - 86400000
                }
                ?.forEach { it.delete() }
            if (registered) Result.success() else Result.retry()
        } catch (e: Exception) {
            Result.retry()
        }
}

class RestoreReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        (c.applicationContext as NyxApp).refresh(force = true)
    }
}
