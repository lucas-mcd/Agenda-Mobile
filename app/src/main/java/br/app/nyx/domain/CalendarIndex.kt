package br.app.nyx.domain

import java.time.LocalDate
import java.time.YearMonth

data class Holiday(val scope: String, val title: String)

data class Region(val uf: String = "", val city: String = "") {
    val label
        get() =
            cities[city]?.let { it.second + " · " + uf }
                ?: states[uf]?.let { it + " (UF)" }
                ?: "Brasil"

    val scopes
        get() = listOf("BR", uf, city).filter { it.isNotEmpty() }

    companion object {
        val states =
            mapOf(
                "AC" to "Acre",
                "AL" to "Alagoas",
                "AP" to "Amapá",
                "AM" to "Amazonas",
                "BA" to "Bahia",
                "CE" to "Ceará",
                "DF" to "Distrito Federal",
                "ES" to "Espírito Santo",
                "GO" to "Goiás",
                "MA" to "Maranhão",
                "MT" to "Mato Grosso",
                "MS" to "Mato Grosso do Sul",
                "MG" to "Minas Gerais",
                "PA" to "Pará",
                "PB" to "Paraíba",
                "PR" to "Paraná",
                "PE" to "Pernambuco",
                "PI" to "Piauí",
                "RJ" to "Rio de Janeiro",
                "RN" to "Rio Grande do Norte",
                "RS" to "Rio Grande do Sul",
                "RO" to "Rondônia",
                "RR" to "Roraima",
                "SC" to "Santa Catarina",
                "SP" to "São Paulo",
                "SE" to "Sergipe",
                "TO" to "Tocantins",
            )
        val cities =
            mapOf(
                "3550308" to ("SP" to "São Paulo"),
                "3304557" to ("RJ" to "Rio de Janeiro"),
                "3106200" to ("MG" to "Belo Horizonte"),
                "4106902" to ("PR" to "Curitiba"),
            )
    }
}

class HolidayIndex(lines: Sequence<String>) {
    private val entries =
        lines
            .map { line ->
                val (scope, date, title) = line.split('\t', limit = 3)
                LocalDate.parse(date) to Holiday(scope, title)
            }
            .toList()
            .groupBy({ it.first }, { it.second })

    fun on(day: LocalDate, region: Region) =
        entries[day].orEmpty().filter { it.scope in region.scopes }
}

fun Event.touches(day: LocalDate) =
    startDateTime < day.plusDays(1).atStartOfDay() &&
        (endDateTime?.let { it > day.atStartOfDay() } ?: (startDateTime.toLocalDate() == day))

fun monthCounts(events: List<Event>, month: YearMonth): Map<LocalDate, Int> {
    val counts = mutableMapOf<LocalDate, Int>()
    val first = month.atDay(1)
    val end = month.atEndOfMonth()
    for (e in events) {
        var date = maxOf(first, e.startDateTime.toLocalDate())
        val last = minOf(end, (e.endDateTime?.minusNanos(1) ?: e.startDateTime).toLocalDate())
        while (date <= last) {
            counts[date] = (counts[date] ?: 0) + 1
            date = date.plusDays(1)
        }
    }
    return counts
}

fun Event.overlaps(start: java.time.LocalDateTime, end: java.time.LocalDateTime?): Boolean =
    when {
        endDateTime == null && end == null -> startDateTime == start
        endDateTime == null -> startDateTime >= start && startDateTime < requireNotNull(end)
        end == null -> start >= startDateTime && start < endDateTime
        else -> startDateTime < end && endDateTime > start
    }
