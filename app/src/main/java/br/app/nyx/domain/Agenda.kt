package br.app.nyx.domain

import java.math.BigDecimal
import java.time.*
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

enum class Priority {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
}

enum class Recurrence {
    NONE,
    FIXED_DAYS,
    AFTER_COMPLETION_DAYS,
    MONTHLY,
}

enum class Kind {
    BARCODE,
    OCR_TEXT,
    IMAGE_PATH,
}

fun newId(): String = UUID.randomUUID().toString()

data class Event(
    val id: String = newId(),
    val title: String,
    val description: String = "",
    val categoryId: String,
    val startDateTime: LocalDateTime,
    val endDateTime: LocalDateTime? = null,
    val isCompleted: Boolean = false,
    val completedAt: LocalDateTime? = null,
    val priority: Priority = Priority.MEDIUM,
    val isFlexible: Boolean = false,
    val recurrenceType: Recurrence = Recurrence.NONE,
    val recurrenceIntervalDays: Int = 1,
    val costAmount: BigDecimal? = null,
    val isPaid: Boolean = false,
    val isPrivate: Boolean = false,
    val geofenceLat: Double? = null,
    val geofenceLng: Double? = null,
    val geofenceRadius: Float? = null,
    val geofenceLocationName: String? = null,
    val wifiSsidTrigger: String? = null,
    val leaveLocation: Boolean = false,
    val advanceMinutes: Int? = null,
    val whenCharging: Boolean = false,
    val monthlyDay: Int? = null,
    val nextMonthlyId: String? = null,
) {
    fun validate() {
        require(advanceMinutes == null || advanceMinutes in 1..10080) {
            "Escolha uma antecedência entre 1 minuto e 7 dias."
        }
        require(recurrenceType != Recurrence.MONTHLY || monthlyDay in 1..31) {
            "Escolha um dia do mês entre 1 e 31."
        }
        require(title.isNotBlank()) { "Informe o nome do compromisso." }
        require(endDateTime == null || endDateTime > startDateTime) {
            "O fim deve ser posterior ao início."
        }
        require(
            recurrenceIntervalDays in 1..36500 && (costAmount == null || costAmount.signum() >= 0)
        ) {
            "Revise o valor e o intervalo."
        }
        require(
            listOf(geofenceLat, geofenceLng, geofenceRadius).all { it == null } ||
                (geofenceLat != null &&
                    geofenceLat in -90.0..90.0 &&
                    geofenceLng != null &&
                    geofenceLng in -180.0..180.0 &&
                    geofenceRadius != null &&
                    geofenceRadius in 1f..100000f)
        ) {
            "Informe latitude, longitude e raio válidos."
        }
    }

    fun moved(start: LocalDateTime) =
        copy(
            startDateTime = start,
            endDateTime = endDateTime?.let { start.plus(Duration.between(startDateTime, it)) },
        )

    fun successor(now: LocalDateTime): Event? {
        val next =
            when (recurrenceType) {
                Recurrence.NONE -> return null
                Recurrence.FIXED_DAYS -> startDateTime.plusDays(recurrenceIntervalDays.toLong())
                Recurrence.AFTER_COMPLETION_DAYS -> now.plusDays(recurrenceIntervalDays.toLong())
                Recurrence.MONTHLY -> {
                    val month = YearMonth.from(startDateTime).plusMonths(1)
                    month
                        .atDay(minOf(requireNotNull(monthlyDay), month.lengthOfMonth()))
                        .atTime(startDateTime.toLocalTime())
                }
            }
        return moved(next)
            .copy(
                id = newId(),
                nextMonthlyId = null,
                isCompleted = false,
                completedAt = null,
                isPaid = false,
            )
    }
}

data class Category(val id: String, val name: String, val colorHex: String, val iconName: String)

data class Attachment(
    val id: String = newId(),
    val eventId: String,
    val type: Kind,
    val extractedContent: String,
    val localFileUri: String?,
)

data class Completion(
    val id: String = newId(),
    val eventId: String,
    val completedDate: LocalDateTime,
    val notes: String,
)

data class Entry(val event: Event, val attachments: List<Attachment>, val logs: List<Completion>)

data class Shift(
    val id: String,
    val title: String,
    val private: Boolean,
    val before: LocalDateTime,
    val after: LocalDateTime,
)

interface AgendaArchive {
    suspend fun exportTo(document: String)

    suspend fun restoreFrom(document: String)
}

interface AgendaStore {
    suspend fun event(id: String): Event?

    suspend fun snooze(id: String, until: LocalDateTime)

    val entries: Flow<List<Entry>>
    val categories: Flow<List<Category>>

    suspend fun save(
        event: Event,
        attachment: Attachment? = null,
        photos: List<Attachment> = emptyList(),
    )

    suspend fun complete(id: String, now: LocalDateTime, notes: String)

    suspend fun shift(from: LocalDateTime, until: LocalDateTime, minutes: Long): List<Shift>

    suspend fun attach(attachment: Attachment)

    suspend fun pay(id: String)

    suspend fun remove(id: String)
}

class CompleteEventUseCase
@Inject
constructor(private val store: AgendaStore, private val clock: Clock) {
    suspend operator fun invoke(id: String, notes: String = "") =
        store.complete(id, LocalDateTime.now(clock), notes)
}

class DominoRescheduleUseCase
@Inject
constructor(private val store: AgendaStore, private val clock: Clock) {
    suspend operator fun invoke(day: LocalDate, minutes: Long): List<Shift> {
        require(minutes in 1..1440) { "Escolha entre 1 e 1440 minutos." }
        return store.shift(
            maxOf(day.atStartOfDay(), LocalDateTime.now(clock)),
            day.plusDays(1).atStartOfDay(),
            minutes,
        )
    }
}
