package br.app.nyx.presentation

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import br.app.nyx.domain.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EditorUiTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun monthlyPickerMovesFirstBillAndPersistsAnchor() {
        val day = LocalDate.of(2026, 2, 6)
        val existing =
            Event(title = "Cartão", categoryId = "money", startDateTime = day.atTime(9, 0))
        var saved: Event? = null
        ui.setContent {
            NyxTheme {
                CalendarProvider {
                    Editor(
                        listOf(Category("money", "Finanças", "#00E676", "wallet")),
                        emptyList(),
                        day,
                        existing,
                        {},
                    ) { e, _ ->
                        saved = e
                    }
                }
            }
        }
        ui.onNodeWithText("Detalhes").performClick()
        ui.onNodeWithText("Mensal").performScrollTo().performClick()
        ui.onNodeWithText("Todo dia 6 do mês").performScrollTo().performClick()
        ui.onNodeWithText("18").performClick()
        ui.onNodeWithText("Salvar").performClick()
        ui.runOnIdle {
            assertEquals(18, saved?.monthlyDay)
            assertEquals(day.withDayOfMonth(18).atTime(9, 0), saved?.startDateTime)
        }
    }

    @Test
    fun detailsExposeHeaderTimeAndPaymentAction() {
        val e =
            Event(
                title = "Conta de luz",
                categoryId = "money",
                startDateTime = LocalDate.of(2026, 4, 18).atTime(10, 30),
                description = "Fatura de abril",
                costAmount = "48.21".toBigDecimal(),
            )
        var action: Action? = null
        ui.setContent {
            NyxTheme {
                Details(Entry(e, emptyList(), emptyList()), "Finanças", {}, {}, { action = it })
            }
        }
        ui.onNodeWithText("Conta de luz").assertIsDisplayed()
        for (label in listOf("Conta de luz", "Fatura de abril", "Pagamento")) {
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            ui.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
            ) { get ->
                get(layouts)
            }
            assertEquals("Cor do texto: $label", Ink, layouts.single().layoutInput.style.color)
        }
        ui.onNodeWithText("10:30").assertIsDisplayed()
        ui.onNodeWithText("Fatura de abril").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Marcar como pago").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(Action.Pay(e.id), action) }
    }

    @Test
    fun confirmingFirstEndSuggestsOneHourAcrossMidnight() {
        val day = LocalDate.of(2026, 11, 29)
        val e = Event(title = "Plantão", categoryId = "work", startDateTime = day.atTime(23, 30))
        var saved: Event? = null
        ui.setContent {
            NyxTheme {
                CalendarProvider {
                    Editor(
                        listOf(Category("work", "Trabalho", "#888888", "work")),
                        emptyList(),
                        day,
                        e,
                        { error("Cancelamento inesperado") },
                    ) { event, _ ->
                        saved = event
                    }
                }
            }
        }
        ui.onNodeWithText("Fim").performClick()
        ui.onNodeWithText("Confirmar").performClick()
        ui.onNodeWithText("Fim · 00:30").assertExists()
        ui.onNodeWithText("Salvar").performClick()
        ui.runOnIdle { assertEquals(day.plusDays(1).atTime(0, 30), saved?.endDateTime) }
    }

    @Test
    fun occupiedHolidayCanBeSelectedAcrossMonths() {
        val holiday = LocalDate.of(2026, 12, 25)
        val event =
            Event(
                title = "Almoço",
                categoryId = "home",
                startDateTime = holiday.atTime(12, 0),
                endDateTime = holiday.atTime(13, 0),
            )
        val index = HolidayIndex(sequenceOf("BR\t2026-12-25\tNatal"))
        ui.setContent {
            var day by remember { mutableStateOf(LocalDate.of(2026, 11, 29)) }
            NyxTheme {
                CompositionLocalProvider(
                    LocalAlmanac provides Almanac(index, Region(), { error("Região inesperada") })
                ) {
                    MonthCalendar(day, listOf(event)) { day = it }
                }
            }
        }
        ui.onNodeWithContentDescription("Próximo mês").performClick()
        ui.onNodeWithContentDescription("25 de dezembro, 1 compromisso, Natal")
            .performClick()
            .assertIsSelected()
        ui.onNodeWithText("Natal · Nacional").assertExists()
    }

    @Test
    fun triggerControlsAreImmediatelyVisibleAndSaveWithEvent() {
        val day = LocalDate.of(2026, 11, 29)
        var saved: Event? = null
        val cat = Category("work", "Trabalho", "#889AFF", "work")
        ui.setContent {
            NyxTheme {
                CalendarProvider {
                    Editor(
                        listOf(cat),
                        emptyList(),
                        day,
                        null,
                        { error("Cancelamento inesperado") },
                    ) { event, _ ->
                        saved = event
                    }
                }
            }
        }
        ui.onNodeWithText("Nome do compromisso").performTextInput("Entrega")
        ui.onNodeWithText("Fim").assertIsNotEnabled()
        ui.onNodeWithText("30 min").assertDoesNotExist()
        ui.onNodeWithText("Início").performClick()
        ui.onNodeWithText("Confirmar").performClick()
        ui.onNodeWithText("Fim").assertIsEnabled().performClick()
        ui.onNodeWithTag("fechar-horario").performClick()
        ui.onNodeWithText("Fim").assertIsEnabled()
        ui.onNodeWithText("3 h").assertExists()
        ui.onNodeWithText("Gatilhos").performClick()
        ui.onNodeWithText("Alerta de localização").assertIsDisplayed()
        ui.onNodeWithText("Ao conectar ao Wi-Fi").performScrollTo().performClick()
        ui.onNodeWithText("Nome exato da rede (SSID)")
            .performScrollTo()
            .performTextInput("Escritorio")
        ui.onNodeWithText("Salvar").performClick()
        ui.runOnIdle {
            assertEquals("Escritorio", saved?.wifiSsidTrigger)
            assertEquals("Entrega", saved?.title)
            assertNull(saved?.endDateTime)
            assertEquals(day, saved?.startDateTime?.toLocalDate())
        }
    }
}
