package br.app.nyx.data

import androidx.room.withTransaction
import br.app.nyx.domain.*
import java.time.*
import javax.inject.Inject
import kotlinx.coroutines.flow.map

class LocalAgenda @Inject constructor(private val db: NyxDatabase) : AgendaStore {
    private val dao
        get() = db.dao()

    override val entries = dao.entries().map { rows -> rows.map { it.domain() } }
    override val categories = dao.categories().map { rows -> rows.map { it.value } }

    override suspend fun event(id: String) = dao.event(id)?.value

    override suspend fun snooze(id: String, until: LocalDateTime) =
        db.withTransaction {
            val pending = event(id)?.takeUnless { it.isCompleted } ?: return@withTransaction
            dao.save(EventEntity(pending.moved(until)))
        }

    override suspend fun save(event: Event, attachment: Attachment?, photos: List<Attachment>) {
        event.validate()
        db.withTransaction {
            dao.save(
                EventEntity(event.copy(nextMonthlyId = dao.event(event.id)?.value?.nextMonthlyId))
            )
            (photos + listOfNotNull(attachment)).forEach {
                require(it.eventId == event.id)
                dao.attach(AttachmentEntity(it))
            }
        }
    }

    override suspend fun complete(id: String, now: LocalDateTime, notes: String) =
        db.withTransaction {
            val event = dao.event(id)?.value ?: return@withTransaction
            if (event.isCompleted) return@withTransaction
            dao.save(EventEntity(event.copy(isCompleted = true, completedAt = now)))
            dao.log(
                CompletionLogEntity(Completion(eventId = id, completedDate = now, notes = notes))
            )
            if (event.recurrenceType == Recurrence.MONTHLY) {
                if (event.nextMonthlyId == null)
                    generateMonth(event.copy(isCompleted = true, completedAt = now))
            } else event.successor(now)?.let { dao.save(EventEntity(it)) }
            Unit
        }

    private suspend fun generateMonth(event: Event): Event {
        val next = requireNotNull(event.successor(event.startDateTime))
        dao.save(EventEntity(next))
        dao.save(EventEntity(event.copy(nextMonthlyId = next.id)))
        return next
    }

    suspend fun refreshMonthly(through: LocalDateTime) =
        db.withTransaction {
            for (row in dao.monthlyDue(through)) {
                var current = row.value
                while (current.startDateTime <= through) current = generateMonth(current)
            }
        }

    override suspend fun shift(from: LocalDateTime, until: LocalDateTime, minutes: Long) =
        db.withTransaction {
            dao.flexible(from, until).map { row ->
                val e = row.value
                val next = e.moved(e.startDateTime.plusMinutes(minutes))
                dao.save(EventEntity(next))
                Shift(e.id, e.title, e.isPrivate, e.startDateTime, next.startDateTime)
            }
        }

    override suspend fun attach(attachment: Attachment) = dao.attach(AttachmentEntity(attachment))

    override suspend fun pay(id: String) = dao.pay(id)

    override suspend fun remove(id: String) = dao.delete(id)
}

class DatabaseSeeder @Inject constructor(private val db: NyxDatabase) {
    suspend fun run() =
        db.withTransaction {
            val dao = db.dao()
            if (dao.mark(Marker("seed-v1")) == -1L) return@withTransaction
            listOf(
                    Category("work", "Trabalho", "#889AFF", "work"),
                    Category("home", "Pessoal", "#FFB300", "home"),
                    Category("money", "Finanças", "#00E676", "wallet"),
                    Category("health", "Saúde", "#FF3D57", "heart"),
                )
                .forEach { dao.category(CategoryEntity(it)) }
            val day = LocalDate.now()
            fun sample(title: String, category: String, hour: Int) =
                Event(
                    title = title,
                    categoryId = category,
                    startDateTime = day.atTime(hour, 0),
                    endDateTime = day.atTime(hour, 45),
                )
            listOf(
                    sample("Revisar o portfólio", "work", 9)
                        .copy(
                            isFlexible = true,
                            description = "Selecionar três projetos para a apresentação.",
                        ),
                    sample("Pagar a energia", "money", 12)
                        .copy(costAmount = "148.90".toBigDecimal(), priority = Priority.HIGH),
                    sample("Consulta de rotina", "health", 15).copy(isPrivate = true),
                    sample("Caminhada no parque", "home", 17)
                        .copy(isFlexible = true, recurrenceType = Recurrence.AFTER_COMPLETION_DAYS),
                    sample("Retirar a encomenda", "home", 19).copy(priority = Priority.CRITICAL),
                )
                .forEach { dao.save(EventEntity(it)) }
        }
}
