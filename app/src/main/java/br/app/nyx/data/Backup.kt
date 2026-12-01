package br.app.nyx.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import br.app.nyx.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDateTime
import javax.inject.Inject
import org.json.*

private fun JSONObject.optional(k: String) = if (isNull(k)) null else getString(k)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun Event.json() =
    JSONObject().apply {
        put("id", id)
        put("title", title)
        put("description", description)
        put("categoryId", categoryId)
        put("startDateTime", startDateTime.toString())
        put("endDateTime", endDateTime?.toString())
        put("advanceMinutes", advanceMinutes)
        put("leaveLocation", leaveLocation)
        put("whenCharging", whenCharging)
        put("monthlyDay", monthlyDay)
        put("nextMonthlyId", nextMonthlyId)
        put("isCompleted", isCompleted)
        put("completedAt", completedAt?.toString())
        put("priority", priority.name)
        put("isFlexible", isFlexible)
        put("recurrenceType", recurrenceType.name)
        put("recurrenceIntervalDays", recurrenceIntervalDays)
        put("costAmount", costAmount?.toPlainString())
        put("isPaid", isPaid)
        put("isPrivate", isPrivate)
        put("geofenceLat", geofenceLat)
        put("geofenceLng", geofenceLng)
        put("geofenceRadius", geofenceRadius?.toDouble())
        put("geofenceLocationName", geofenceLocationName)
        put("wifiSsidTrigger", wifiSsidTrigger)
    }

private fun JSONObject.event() =
    Event(
        getString("id"),
        getString("title"),
        getString("description"),
        getString("categoryId"),
        LocalDateTime.parse(getString("startDateTime")),
        optional("endDateTime")?.let(LocalDateTime::parse),
        getBoolean("isCompleted"),
        optional("completedAt")?.let(LocalDateTime::parse),
        Priority.valueOf(getString("priority")),
        getBoolean("isFlexible"),
        Recurrence.valueOf(getString("recurrenceType")),
        getInt("recurrenceIntervalDays"),
        optional("costAmount")?.toBigDecimal(),
        getBoolean("isPaid"),
        getBoolean("isPrivate"),
        optional("geofenceLat")?.toDouble(),
        optional("geofenceLng")?.toDouble(),
        optional("geofenceRadius")?.toFloat(),
        optional("geofenceLocationName"),
        optional("wifiSsidTrigger"),
        optBoolean("leaveLocation", false),
        optional("advanceMinutes")?.toInt(),
        optBoolean("whenCharging", false),
        optional("monthlyDay")?.toInt(),
        optional("nextMonthlyId"),
    )

private fun JsonReader.readMetadata(): Any =
    when (peek()) {
        JsonToken.BEGIN_OBJECT ->
            JSONObject().also { obj ->
                beginObject()
                while (hasNext()) obj.put(nextName(), readMetadata())
                endObject()
            }
        JsonToken.BEGIN_ARRAY ->
            JSONArray().also { array ->
                beginArray()
                while (hasNext()) array.put(readMetadata())
                endArray()
            }
        JsonToken.BOOLEAN -> nextBoolean()
        JsonToken.NULL -> {
            nextNull()
            JSONObject.NULL
        }
        JsonToken.STRING,
        JsonToken.NUMBER -> nextString()
        else -> error("JSON inválido.")
    }

class Backup
@Inject
constructor(@ApplicationContext private val c: Context, private val db: NyxDatabase) :
    AgendaArchive {
    override suspend fun exportTo(document: String) = export(Uri.parse(document))

    override suspend fun restoreFrom(document: String) = restore(Uri.parse(document))

    private val dir
        get() = c.filesDir.resolve("documents").apply { mkdirs() }

    suspend fun export(uri: Uri) {
        val files = linkedSetOf<String>()
        val root =
            db.withTransaction {
                val cats =
                    db.dao()
                        .categoryList()
                        .map { it.value }
                        .map {
                            JSONObject()
                                .put("id", it.id)
                                .put("name", it.name)
                                .put("colorHex", it.colorHex)
                                .put("iconName", it.iconName)
                        }
                val events =
                    db.dao().snapshot().map { row ->
                        row.event.value.json().apply {
                            put(
                                "logs",
                                JSONArray(
                                    row.logs
                                        .map { it.value }
                                        .map {
                                            JSONObject()
                                                .put("id", it.id)
                                                .put("date", it.completedDate.toString())
                                                .put("notes", it.notes)
                                        }
                                ),
                            )
                            put(
                                "attachments",
                                JSONArray(
                                    row.attachments
                                        .map { it.value }
                                        .map {
                                            val name = it.localFileUri
                                            if (name != null) files.add(name)
                                            JSONObject()
                                                .put("id", it.id)
                                                .put("type", it.type.name)
                                                .put("content", it.extractedContent)
                                                .put("file", name)
                                        }
                                ),
                            )
                        }
                    }
                JSONObject()
                    .put("format", "Cereon Agenda")
                    .put("version", 3)
                    .put("categories", JSONArray(cats))
                    .put("events", JSONArray(events))
            }
        requireNotNull(c.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { out ->
            out.write(root.toString().dropLast(1))
            out.write(",\"files\":")
            val json = JsonWriter(out)
            json.beginObject()
            val buffer = ByteArray(48 * 1024)
            for (name in files) {
                json.name(name).beginArray()
                dir.resolve(name).inputStream().use { input ->
                    while (true) {
                        val length = input.read(buffer)
                        if (length < 0) break
                        json.value(Base64.encodeToString(buffer, 0, length, Base64.NO_WRAP))
                    }
                }
                json.endArray()
            }
            json.endObject()
            json.flush()
            out.write("}")
        }
    }

    suspend fun restore(uri: Uri) {
        val created = mutableMapOf<String, String>()
        val root = JSONObject()
        try {
            JsonReader(requireNotNull(c.contentResolver.openInputStream(uri)).bufferedReader())
                .use { reader ->
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val field = reader.nextName()
                        if (field != "files") {
                            root.put(field, reader.readMetadata())
                            continue
                        }
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val key = reader.nextName()
                            require(key !in created)
                            val name = newId() + ".jpg"
                            created[key] = name
                            reader.beginArray()
                            dir.resolve(name).outputStream().use { out ->
                                while (reader.hasNext()) out.write(
                                    Base64.decode(reader.nextString(), Base64.DEFAULT)
                                )
                            }
                            reader.endArray()
                        }
                        reader.endObject()
                    }
                    reader.endObject()
                    require(reader.peek() == JsonToken.END_DOCUMENT)
                }
            require(
                root.getString("format") in setOf("NyxAgenda", "Cereon Agenda") &&
                    root.getInt("version") in 1..3
            ) {
                "Formato incompatível."
            }
            db.withTransaction {
                val dao = db.dao()
                val cats = root.getJSONArray("categories").objects()
                require(cats.isNotEmpty()) { "Arquivo sem categorias." }
                dao.clearEvents()
                dao.clearCategories()
                cats.forEach {
                    dao.category(
                        CategoryEntity(
                            Category(
                                it.getString("id"),
                                it.getString("name"),
                                it.getString("colorHex"),
                                it.getString("iconName"),
                            )
                        )
                    )
                }
                val ids = mutableSetOf<String>()
                for (row in root.getJSONArray("events").objects()) {
                    val e = row.event()
                    e.validate()
                    require(ids.add(e.id))
                    dao.save(EventEntity(e))
                    for (a in row.getJSONArray("attachments").objects()) dao.attach(
                        AttachmentEntity(
                            Attachment(
                                a.getString("id"),
                                e.id,
                                Kind.valueOf(a.getString("type")),
                                a.getString("content"),
                                a.optional("file")?.let { created.getValue(it) },
                            )
                        )
                    )
                    for (l in row.getJSONArray("logs").objects()) dao.log(
                        CompletionLogEntity(
                            Completion(
                                l.getString("id"),
                                e.id,
                                LocalDateTime.parse(l.getString("date")),
                                l.getString("notes"),
                            )
                        )
                    )
                }
                dao.mark(Marker("seed-v1"))
            }
        } catch (e: Exception) {
            created.values.forEach { dir.resolve(it).delete() }
            throw e
        }
    }
}
