package br.app.nyx.presentation

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.app.nyx.core.NyxApp
import br.app.nyx.domain.*
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.text.TextRecognizer
import dagger.hilt.android.AndroidEntryPoint
import java.time.*
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : SecureActivity() {
    private val model: AgendaModel by viewModels()
    @Inject lateinit var barcode: BarcodeScanner
    @Inject lateinit var ocr: TextRecognizer
    private var revealed by mutableStateOf(false)

    override fun onStop() {
        revealed = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        (application as NyxApp).refresh()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            NyxTheme {
                CalendarProvider {
                    val wide =
                        calculateWindowSizeClass(this).widthSizeClass !=
                            WindowWidthSizeClass.Compact
                    val state by model.state.collectAsStateWithLifecycle()
                    var tab by rememberSaveable { mutableIntStateOf(0) }
                    var dayValue by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
                    val day = LocalDate.parse(dayValue)
                    var adding by rememberSaveable { mutableStateOf(false) }
                    var selected by rememberSaveable { mutableStateOf<String?>(null) }
                    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
                    val editingEntry = state.entries.find { it.event.id == editingId }
                    val editing = editingEntry?.event
                    var delay by remember { mutableStateOf(false) }
                    val calendarEvents = remember(state.entries) { state.entries.map { it.event } }
                    val dialogState = rememberSaveableStateHolder()
                    val chosen = state.entries.find { it.event.id == selected }
                    val snacks = remember { SnackbarHostState() }
                    LaunchedEffect(Unit) { model.effects.collect { snacks.showSnackbar(it) } }
                    val labels = listOf("Agenda", "Finanças", "Scanner", "Ajustes")
                    val icons =
                        listOf(
                            Icons.Rounded.CalendarMonth,
                            Icons.Rounded.AccountBalanceWallet,
                            Icons.Rounded.DocumentScanner,
                            Icons.Rounded.Settings,
                        )
                    fun open(entry: Entry) {
                        if (entry.event.isPrivate && !revealed)
                            authenticate {
                                revealed = true
                                selected = entry.event.id
                            }
                        else selected = entry.event.id
                    }
                    Scaffold(
                        containerColor = CanvasNight,
                        snackbarHost = { SnackbarHost(snacks) },
                        bottomBar = {
                            if (!wide)
                                NavigationBar(containerColor = SurfaceCard) {
                                    labels.forEachIndexed { i, label ->
                                        NavigationBarItem(
                                            tab == i,
                                            { tab = i },
                                            { Icon(icons[i], null) },
                                            label = { Text(label) },
                                        )
                                    }
                                }
                        },
                        floatingActionButton = {
                            if (tab == 0 && state.categories.isNotEmpty())
                                ExtendedFloatingActionButton(
                                    onClick = { adding = true },
                                    icon = { Icon(Icons.Rounded.Add, null) },
                                    text = { Text("Novo compromisso") },
                                    containerColor = Accent,
                                    contentColor = CanvasNight,
                                )
                        },
                    ) { pad ->
                        Row(Modifier.fillMaxSize().padding(pad)) {
                            if (wide)
                                NavigationRail(containerColor = SurfaceCard) {
                                    labels.forEachIndexed { i, label ->
                                        NavigationRailItem(
                                            tab == i,
                                            { tab = i },
                                            { Icon(icons[i], null) },
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            Box(
                                Modifier.weight(1f).fillMaxHeight(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
                                    when (tab) {
                                        0 ->
                                            Timeline(
                                                state,
                                                calendarEvents,
                                                day,
                                                { dayValue = it.toString() },
                                                revealed,
                                                {
                                                    if (revealed) revealed = false
                                                    else authenticate { revealed = true }
                                                },
                                                { delay = true },
                                                ::open,
                                            )
                                        1 -> Finances(state, revealed, model::dispatch)
                                        2 ->
                                            ScannerPage(
                                                state,
                                                revealed,
                                                barcode,
                                                ocr,
                                                model::dispatch,
                                            )
                                        3 -> SettingsPage(this@MainActivity, state, model::dispatch)
                                    }
                                }
                            }
                        }
                    }
                    if (delay)
                        DelayDialog({ delay = false }) {
                            delay = false
                            model.dispatch(Action.Delay(day, it))
                        }
                    if (state.shifts.isNotEmpty())
                        AlertDialog(
                            onDismissRequest = { model.dispatch(Action.ClearSummary) },
                            title = { Text("Horários ajustados") },
                            text = {
                                Column(Modifier.verticalScroll(rememberScrollState())) {
                                    state.shifts.forEach {
                                        Text(
                                            (if (it.private && !revealed) "Compromisso Privado ••••"
                                            else it.title) +
                                                "\n" +
                                                it.before.format(stamp) +
                                                " → " +
                                                it.after.format(stamp),
                                            Modifier.padding(vertical = 6.dp),
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton({ model.dispatch(Action.ClearSummary) }) {
                                    Text("Fechar")
                                }
                            },
                        )
                    val detailsKey = "details:" + selected
                    val editorKey = "editor:" + (editingId ?: "new")
                    if (chosen != null && (revealed || !chosen.event.isPrivate)) {
                        dialogState.SaveableStateProvider(detailsKey) {
                            Details(
                                chosen,
                                state.categories.find { it.id == chosen.event.categoryId }?.name,
                                {
                                    dialogState.removeState(detailsKey)
                                    selected = null
                                },
                                {
                                    dialogState.removeState(detailsKey)
                                    editingId = chosen.event.id
                                    selected = null
                                },
                                model::dispatch,
                            )
                        }
                    }
                    if (adding || (editing != null && (editing.isPrivate != true || revealed))) {
                        dialogState.SaveableStateProvider(editorKey) {
                            Editor(
                                state.categories,
                                calendarEvents,
                                day,
                                editing,
                                {
                                    dialogState.removeState(editorKey)
                                    adding = false
                                    editingId = null
                                },
                                linkedImages =
                                    editingEntry?.attachments.orEmpty().mapNotNull {
                                        it.localFileUri
                                    },
                            ) { event, photos ->
                                dayValue = event.startDateTime.toLocalDate().toString()
                                model.dispatch(Action.Save(event, photos = photos))
                                dialogState.removeState(editorKey)
                                adding = false
                                editingId = null
                            }
                        }
                    }
                    if (
                        !revealed &&
                            (chosen?.event?.isPrivate == true || editing?.isPrivate == true)
                    ) {
                        fun leave() {
                            dialogState.removeState(editorKey)
                            dialogState.removeState(detailsKey)
                            editingId = null
                            selected = null
                        }
                        AlertDialog(
                            onDismissRequest = ::leave,
                            title = { Text("Compromisso privado") },
                            text = { Text("Confirme sua identidade para retomar os detalhes.") },
                            confirmButton = {
                                Button({ authenticate { revealed = true } }) { Text("Desbloquear") }
                            },
                            dismissButton = { TextButton(::leave) { Text("Fechar") } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun Timeline(
    state: ScreenState,
    events: List<Event>,
    day: LocalDate,
    changeDay: (LocalDate) -> Unit,
    revealed: Boolean,
    toggle: () -> Unit,
    delay: () -> Unit,
    open: (Entry) -> Unit,
) {
    val rows = remember(state.entries, day) { state.entries.filter { it.event.touches(day) } }
    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Heading("Cereon Agenda", "Minha agenda") }
        item { MonthCalendar(day, events, changeDay) }
        item {
            Text(
                day.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", pt)).replaceFirstChar {
                    it.titlecase(pt)
                },
                style = MaterialTheme.typography.titleLarge,
                color = Ink,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(toggle) {
                    Text(if (revealed) "Bloquear cofre" else "Revelar privados")
                }
                TextButton(delay) { Text("Atrasou?", color = Amber) }
            }
        }
        if (rows.isEmpty())
            item {
                Panel {
                    Text("Dia livre", fontWeight = FontWeight.Bold)
                    Text("Toque em Novo compromisso para reservar um horário.", color = Muted)
                }
            }
        items(rows, key = { it.event.id }) { entry ->
            val e = entry.event
            val hidden = e.isPrivate && !revealed
            Panel(Modifier.clickable { open(entry) }) {
                val displayTime =
                    if (
                        e.endDateTime == null ||
                            e.startDateTime.toLocalDate() == e.endDateTime.toLocalDate()
                    )
                        hm
                    else DateTimeFormatter.ofPattern("dd/MM HH:mm", pt)
                Text(
                    e.startDateTime.format(displayTime) +
                        (e.endDateTime?.let { " — " + it.format(displayTime) } ?: ""),
                    color = if (e.priority == Priority.CRITICAL) Crimson else Green,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (hidden) "Compromisso Privado ••••" else e.title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!hidden) {
                    state.categories
                        .find { it.id == e.categoryId }
                        ?.let { Text(it.name, color = categoryTint(it.colorHex), fontSize = 13.sp) }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Label(
                            listOf("Baixa", "Média", "Alta", "Inadiável")[e.priority.ordinal],
                            when (e.priority) {
                                Priority.CRITICAL -> Crimson
                                Priority.HIGH -> Amber
                                else -> Ink
                            },
                        )
                        if (e.isFlexible) Label("Flexível", Amber)
                        e.costAmount?.let { Label(money(it), if (e.isPaid) Green else Amber) }
                        if (e.isCompleted) Label("Concluído", Green)
                    }
                }
            }
        }
    }
}

@Composable
private fun DelayDialog(close: () -> Unit, apply: (Long) -> Unit) {
    var value by remember { mutableStateOf("15") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Efeito dominó") },
        text = {
            Column {
                Text("Deslocar os compromissos flexíveis restantes deste dia.")
                Choices(listOf("+15m", "+30m", "+1h"), listOf("15", "30", "60").indexOf(value)) {
                    value = listOf("15", "30", "60")[it]
                }
                Field("Minutos personalizados", value) { value = it }
            }
        },
        confirmButton = {
            Button(
                { value.toLongOrNull()?.let(apply) },
                enabled = (value.toLongOrNull() ?: 0L) in 1L..1440L,
            ) {
                Text("Ajustar")
            }
        },
        dismissButton = { TextButton(close) { Text("Cancelar") } },
    )
}
