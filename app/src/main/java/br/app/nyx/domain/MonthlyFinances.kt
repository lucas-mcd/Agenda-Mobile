package br.app.nyx.domain

import java.math.BigDecimal
import java.time.YearMonth

data class MonthlyFinances(val events: List<Event>, val total: BigDecimal, val paid: BigDecimal)

fun monthlyFinances(items: List<Event>, month: YearMonth, revealed: Boolean): MonthlyFinances {
    val events =
        items.filter {
            it.costAmount != null &&
                YearMonth.from(it.startDateTime) == month &&
                (revealed || !it.isPrivate)
        }
    return MonthlyFinances(
        events,
        events.sumOf { requireNotNull(it.costAmount) },
        events.filter { it.isPaid }.sumOf { requireNotNull(it.costAmount) },
    )
}
