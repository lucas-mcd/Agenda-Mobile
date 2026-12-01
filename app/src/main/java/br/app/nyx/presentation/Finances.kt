package br.app.nyx.presentation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.*
import br.app.nyx.domain.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable
fun Finances(state: ScreenState, revealed: Boolean, dispatch: (Action) -> Unit) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var filter by remember { mutableIntStateOf(0) }
    val summary = monthlyFinances(state.entries.map { it.event }, month, revealed)
    val events = summary.events
    val total = summary.total
    val paid = summary.paid
    val visible = events.filter { filter == 0 || it.isPaid == (filter == 1) }
    LazyColumn(
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Heading("Cereon Agenda", "Finanças")
            Text(
                "Acompanhe os valores dos compromissos pelo mês agendado. Marcar como pago registra o pagamento na agenda.",
                color = Muted,
            )
        }
        item {
            Row {
                TextButton({ month = month.minusMonths(1) }) { Text("‹") }
                Text(
                    month.format(DateTimeFormatter.ofPattern("MMMM uuuu", pt)),
                    Modifier.weight(1f).padding(12.dp),
                )
                TextButton({ month = month.plusMonths(1) }) { Text("›") }
            }
        }
        item {
            Panel {
                Text("Previsto no mês", color = Muted)
                Text(money(total), fontSize = 32.sp, color = Ink)
                Text("Pago  " + money(paid), color = Green)
                Text("Pendente  " + money(total - paid), color = Amber)
                if (!revealed)
                    Text(
                        "Para incluir compromissos privados nos totais, ative Revelar na Agenda.",
                        color = Muted,
                        fontSize = 12.sp,
                    )
            }
        }
        item {
            Panel {
                Text("Por categoria", style = MaterialTheme.typography.titleMedium)
                if (events.isEmpty()) Text("Nenhum valor neste mês.", color = Muted)
                for ((id, group) in events.groupBy { it.categoryId }) {
                    val cat = state.categories.find { it.id == id }
                    val n = group.sumOf { it.costAmount!! }
                    val color = cat?.let { categoryTint(it.colorHex) } ?: Green
                    val ratio =
                        if (total.signum() == 0) 0f
                        else n.divide(total, 6, java.math.RoundingMode.HALF_UP).toFloat()
                    Text((cat?.name ?: "Categoria") + " · " + money(n))
                    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                        drawRect(Elevated)
                        drawRect(color, size = Size(size.width * ratio, size.height))
                    }
                }
            }
        }
        item { Choices(listOf("Todos", "Pagos", "Pendentes"), filter) { filter = it } }
        if (visible.isEmpty())
            item {
                Text(
                    if (events.isEmpty())
                        "Adicione um valor nos detalhes de um compromisso para vê-lo aqui."
                    else "Nenhum compromisso neste filtro.",
                    color = Muted,
                )
            }
        items(visible, key = { it.id }) { e ->
            Panel {
                Text(e.title)
                Text(e.startDateTime.format(stamp), color = Muted)
                Text(money(e.costAmount!!), color = if (e.isPaid) Green else Amber)
                if (!e.isPaid)
                    TextButton({ dispatch(Action.Pay(e.id)) }) { Text("Marcar como pago") }
                else Text("Pago", color = Green)
            }
        }
    }
}
