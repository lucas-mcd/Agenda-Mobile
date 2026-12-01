package br.app.nyx.data

import androidx.room.*
import br.app.nyx.domain.*
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "categories", primaryKeys = ["id"])
data class CategoryEntity(@Embedded val value: Category)

@Entity(
    tableName = "events",
    primaryKeys = ["id"],
    indices = [Index("categoryId"), Index("startDateTime")],
    foreignKeys =
        [
            ForeignKey(
                entity = CategoryEntity::class,
                parentColumns = ["id"],
                childColumns = ["categoryId"],
            )
        ],
)
data class EventEntity(@Embedded val value: Event)

@Entity(
    tableName = "attachments",
    primaryKeys = ["id"],
    indices = [Index("eventId")],
    foreignKeys =
        [
            ForeignKey(
                entity = EventEntity::class,
                parentColumns = ["id"],
                childColumns = ["eventId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class AttachmentEntity(@Embedded val value: Attachment)

@Entity(
    tableName = "completions",
    primaryKeys = ["id"],
    indices = [Index("eventId")],
    foreignKeys =
        [
            ForeignKey(
                entity = EventEntity::class,
                parentColumns = ["id"],
                childColumns = ["eventId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class CompletionLogEntity(@Embedded val value: Completion)

@Entity(tableName = "metadata") data class Marker(@PrimaryKey val name: String)

data class Related(
    @Embedded val event: EventEntity,
    @Relation(parentColumn = "id", entityColumn = "eventId")
    val attachments: List<AttachmentEntity>,
    @Relation(parentColumn = "id", entityColumn = "eventId") val logs: List<CompletionLogEntity>,
) {
    fun domain() = Entry(event.value, attachments.map { it.value }, logs.map { it.value })
}

class Converters {
    private val format =
        DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSSSSS", java.util.Locale.ROOT)

    @TypeConverter fun encodeDate(value: LocalDateTime?) = value?.format(format)

    @TypeConverter fun decodeDate(value: String?) = value?.let { LocalDateTime.parse(it, format) }

    @TypeConverter fun encodeMoney(value: BigDecimal?) = value?.toPlainString()

    @TypeConverter fun decodeMoney(value: String?) = value?.toBigDecimal()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY name") fun categories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY id") suspend fun categoryList(): List<CategoryEntity>

    @Insert suspend fun category(c: CategoryEntity)

    @Query("DELETE FROM categories") suspend fun clearCategories()

    @Update suspend fun updateCategory(row: CategoryEntity)

    @Delete suspend fun deleteCategory(row: CategoryEntity)
}

@Dao
interface AttachmentDao {
    @Insert suspend fun attach(a: AttachmentEntity)

    @Query("SELECT * FROM attachments WHERE eventId=:eventId")
    fun attachments(eventId: String): Flow<List<AttachmentEntity>>

    @Update suspend fun updateAttachment(row: AttachmentEntity)

    @Delete suspend fun deleteAttachment(row: AttachmentEntity)
}

@Dao
interface CompletionLogDao {
    @Insert suspend fun log(l: CompletionLogEntity)

    @Query("SELECT * FROM completions WHERE eventId=:eventId ORDER BY completedDate DESC")
    fun history(eventId: String): Flow<List<CompletionLogEntity>>

    @Update suspend fun updateCompletion(row: CompletionLogEntity)

    @Delete suspend fun deleteCompletion(row: CompletionLogEntity)
}

@Dao
interface AgendaDao : CategoryDao, AttachmentDao, CompletionLogDao {
    @Query("SELECT * FROM events WHERE isCompleted=0 ORDER BY startDateTime")
    fun watchPending(): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE isCompleted=0 AND whenCharging=1")
    suspend fun chargingEvents(): List<EventEntity>

    @Query("SELECT * FROM events WHERE isCompleted=0 AND wifiSsidTrigger IS NOT NULL")
    suspend fun wifiEvents(): List<EventEntity>

    @Query("SELECT * FROM events WHERE isCompleted=0") suspend fun pending(): List<EventEntity>

    @Query("SELECT localFileUri FROM attachments WHERE localFileUri IS NOT NULL")
    suspend fun attachedFiles(): List<String>

    @Transaction
    @Query("SELECT * FROM events ORDER BY startDateTime")
    fun entries(): Flow<List<Related>>

    @Transaction
    @Query("SELECT * FROM events ORDER BY startDateTime")
    suspend fun snapshot(): List<Related>

    @Query("SELECT * FROM events WHERE id=:id") suspend fun event(id: String): EventEntity?

    @Query(
        "SELECT * FROM events WHERE isCompleted=0 AND isFlexible=1 AND startDateTime>=:from AND startDateTime<:until ORDER BY startDateTime"
    )
    suspend fun flexible(from: LocalDateTime, until: LocalDateTime): List<EventEntity>

    @Query(
        "SELECT * FROM events WHERE recurrenceType='MONTHLY' AND nextMonthlyId IS NULL AND startDateTime<=:through"
    )
    suspend fun monthlyDue(through: LocalDateTime): List<EventEntity>

    @Upsert suspend fun save(e: EventEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mark(m: Marker): Long

    @Query("UPDATE events SET isPaid=1 WHERE id=:id AND costAmount IS NOT NULL")
    suspend fun pay(id: String)

    @Query("DELETE FROM events WHERE id=:id") suspend fun delete(id: String)

    @Query("DELETE FROM events") suspend fun clearEvents()
}

@Database(
    entities =
        [
            EventEntity::class,
            CategoryEntity::class,
            AttachmentEntity::class,
            CompletionLogEntity::class,
            Marker::class,
        ],
    version = 3,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class NyxDatabase : RoomDatabase() {
    abstract fun dao(): AgendaDao
}
