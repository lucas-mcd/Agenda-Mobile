package br.app.nyx.domain

import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class AgendaTest {
    private val start = LocalDateTime.of(2026, 1, 30, 23, 45)
    private val base =
        Event(
            title = "Sessão",
            categoryId = "home",
            startDateTime = start,
            endDateTime = start.plusHours(2),
        )

    @Test
    fun financeTotalsRespectMonthPaymentAndPrivacy() {
        val paid = base.copy(costAmount = "12.34".toBigDecimal(), isPaid = true)
        val open = base.copy(costAmount = "25.16".toBigDecimal())
        val hidden = open.copy(isPrivate = true)
        val month = java.time.YearMonth.from(start)
        val items = listOf(paid, open, hidden, open.moved(start.plusMonths(1)), base)
        val public = monthlyFinances(items, month, false)
        assertEquals("37.50".toBigDecimal(), public.total)
        assertEquals("12.34".toBigDecimal(), public.paid)
        assertEquals("25.16".toBigDecimal(), public.total - public.paid)
        assertEquals("62.66".toBigDecimal(), monthlyFinances(items, month, true).total)
    }

    @Test
    fun recurrenceAndDelayPreserveAbsenceOfEnd() {
        val point = base.copy(endDateTime = null, recurrenceType = Recurrence.FIXED_DAYS)
        point.validate()
        assertNull(point.moved(start.plusHours(2)).endDateTime)
        assertNull(point.successor(start)?.endDateTime)
        assertTrue(point.touches(start.toLocalDate()))
        assertFalse(point.touches(start.toLocalDate().plusDays(1)))
        assertTrue(point.overlaps(start, null))
        assertFalse(point.overlaps(start.minusHours(1), start))
        assertTrue(runCatching { base.copy(endDateTime = start).validate() }.isFailure)
    }

    @Test
    fun recurrenceStartsAtCompletionAndResetsPayment() {
        val completed = start.plusDays(4).plusHours(5)
        val e =
            base.copy(
                recurrenceType = Recurrence.AFTER_COMPLETION_DAYS,
                recurrenceIntervalDays = 3,
                isPaid = true,
                costAmount = BigDecimal("42.70"),
            )
        val next = requireNotNull(e.successor(completed))
        assertEquals(completed.plusDays(3), next.startDateTime)
        assertEquals(Duration.ofHours(2), Duration.between(next.startDateTime, next.endDateTime))
        assertNotEquals(e.id, next.id)
        assertFalse(next.isPaid)
        assertFalse(next.isCompleted)
        assertEquals(e.costAmount, next.costAmount)
    }

    @Test
    fun fixedDaysUseScheduledStart() {
        val e = base.copy(recurrenceType = Recurrence.FIXED_DAYS, recurrenceIntervalDays = 7)
        assertEquals(start.plusDays(7), e.successor(start.plusDays(3))?.startDateTime)
    }

    @Test
    fun singleEventHasNoSuccessor() {
        assertNull(base.successor(start))
    }

    @Test
    fun delayPreservesDurationAcrossMidnight() {
        val shifted = base.moved(start.plusMinutes(30))
        assertEquals(start.toLocalDate().plusDays(1), shifted.startDateTime.toLocalDate())
        assertEquals(base.endDateTime!!.plusMinutes(30), shifted.endDateTime)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidRadiusIsRejected() {
        base.copy(geofenceLat = 0.0, geofenceLng = 0.0, geofenceRadius = -1f).validate()
    }

    @Test
    fun bankBarcodeBecomesPaymentLine() {
        assertEquals(
            "00190500954014481606906809350314337370000000100",
            Boleto.line("00193373700000001000500940144816060680935031"),
        )
    }

    @Test
    fun unrecognizedCodesArePreserved() {
        for (raw in listOf("DOC-A42", "12345", "0".repeat(44))) assertEquals(raw, Boleto.line(raw))
    }

    @Test
    fun collectionSlipAddsCheckDigitsToEachBlock() {
        val data = "816" + "0".repeat(40)
        fun check(s: String): Int {
            val sum =
                s.reversed()
                    .mapIndexed { i, c ->
                        val n = c.digitToInt() * (2 - i % 2)
                        if (n > 9) n - 9 else n
                    }
                    .sum()
            return (10 - sum % 10) % 10
        }
        val raw = data.take(3) + check(data) + data.drop(3)
        assertEquals(raw.chunked(11).joinToString("") { it + check(it) }, Boleto.line(raw))
    }
}
