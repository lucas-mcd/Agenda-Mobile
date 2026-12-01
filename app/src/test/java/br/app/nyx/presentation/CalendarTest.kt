package br.app.nyx.presentation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import br.app.nyx.domain.*
import java.time.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CalendarTest {
    private val context
        get() = ApplicationProvider.getApplicationContext<Context>()

    private fun index() =
        context.assets.open("feriados.tsv").bufferedReader().use { HolidayIndex(it.lineSequence()) }

    @Test
    fun holidayScopeAndMovingDates() {
        val i = index()
        assertTrue(i.on(LocalDate.of(2026, 4, 3), Region()).any { it.scope == "BR" })
        assertTrue(i.on(LocalDate.of(2026, 2, 17), Region()).isEmpty())
        assertTrue(i.on(LocalDate.of(2026, 2, 17), Region("RJ")).any { it.title == "Carnaval" })
        assertTrue(i.on(LocalDate.of(2026, 6, 4), Region("RJ")).any { it.scope == "RJ" })
        assertTrue(i.on(LocalDate.of(2026, 7, 9), Region("SP")).any { it.scope == "SP" })
        assertTrue(i.on(LocalDate.of(2026, 1, 25), Region("SP")).isEmpty())
        assertTrue(
            i.on(LocalDate.of(2026, 1, 25), Region("SP", "3550308")).any { it.scope == "3550308" }
        )
    }

    @Test
    fun boundariesAreResolvedOnDevice() {
        val shapes =
            context.assets.open("limites.json").bufferedReader().use { JSONObject(it.readText()) }
        assertEquals(Region("SP", "3550308"), detectRegion(shapes, -23.5505, -46.6333))
        assertEquals(Region("SP"), detectRegion(shapes, -22.9056, -47.0608))
        assertEquals(Region("MG", "3106200"), detectRegion(shapes, -19.92, -43.94))
        assertEquals(Region("PR", "4106902"), detectRegion(shapes, -25.43, -49.27))
        assertEquals(Region("RJ", "3304557"), detectRegion(shapes, -22.9068, -43.1729))
        assertNull(detectRegion(shapes, 0.0, 0.0))
    }

    @Test
    fun midnightIsAnExclusiveEndAndCrossMonthIsVisible() {
        val first = LocalDate.of(2026, 11, 30)
        val e =
            Event(
                title = "Turno",
                categoryId = "work",
                startDateTime = first.atTime(23, 0),
                endDateTime = first.plusDays(1).atStartOfDay(),
            )
        val dec = YearMonth.of(2026, 12)
        assertTrue(monthCounts(listOf(e), dec).isEmpty())
        assertFalse(e.touches(first.plusDays(1)))
        val overnight = e.copy(endDateTime = e.endDateTime!!.plusMinutes(1))
        assertTrue(overnight.touches(first.plusDays(1)))
        assertEquals(mapOf(first.plusDays(1) to 1), monthCounts(listOf(overnight), dec))
    }
}
