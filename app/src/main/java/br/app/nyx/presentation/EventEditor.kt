package br.app.nyx.presentation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.app.nyx.domain.*
import java.time.*

@Composable
fun Toggle(text: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f))
        Switch(checked, null)
    }
}

@Composable
fun Editor(
    cats: List<Category>,
    events: List<Event>,
    day: LocalDate,
    original: Event?,
    close: () -> Unit,
    newDraft: Boolean = false,
    linkedImages: List<String> = emptyList(),
    save: (Event, List<Attachment>) -> Unit,
) {
    if (cats.isEmpty()) return
    val initial = remember {
        original
            ?: Event(title = "", categoryId = cats.first().id, startDateTime = day.atStartOfDay())
    }
    val existing = original != null && !newDraft
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var desc by rememberSaveable { mutableStateOf(initial.description) }
    var startDay by rememberSaveable {
        mutableStateOf((if (existing) initial.startDateTime.toLocalDate() else day).toString())
    }
    var startClock by rememberSaveable {
        mutableStateOf(if (existing) initial.startDateTime.toLocalTime().toString() else "")
    }
    var end by rememberSaveable {
        mutableStateOf(if (existing) initial.endDateTime?.toString().orEmpty() else "")
    }
    var endDay by rememberSaveable { mutableStateOf("") }
    var editingEnd by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf("") }
    val date = LocalDate.parse(startDay)
    val from = startClock.takeIf { it.isNotEmpty() }?.let { date.atTime(LocalTime.parse(it)) }
    val until = end.takeIf { it.isNotEmpty() }?.let(LocalDateTime::parse)
    fun moveStart(d: LocalDate, time: LocalTime?) {
        val next = time?.let { d.atTime(it) }
        if (next != null && from != null && until != null) {
            val shifted = next.plus(Duration.between(from, until))
            end = shifted.toString()
            endDay = shifted.toLocalDate().toString()
        } else endDay = ""
        startDay = d.toString()
        startClock = time?.toString().orEmpty()
    }
    var photoFiles by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var importing by remember { mutableStateOf(false) }
    var charge by rememberSaveable { mutableStateOf(initial.whenCharging) }
    var onExit by rememberSaveable { mutableStateOf(initial.leaveLocation) }
    var advance by rememberSaveable { mutableStateOf(initial.advanceMinutes?.toString().orEmpty()) }
    var cat by rememberSaveable { mutableStateOf(initial.categoryId) }
    var priority by rememberSaveable { mutableStateOf(initial.priority) }
    var recurrence by rememberSaveable { mutableStateOf(initial.recurrenceType) }
    var monthlyOverride by rememberSaveable { mutableStateOf<Int?>(null) }
    var monthlySelectedDate by rememberSaveable { mutableStateOf("") }
    val monthlyAnchor =
        monthlyOverride?.takeIf { monthlySelectedDate == startDay }
            ?: if (
                existing &&
                    initial.recurrenceType == Recurrence.MONTHLY &&
                    date == initial.startDateTime.toLocalDate()
            )
                initial.monthlyDay ?: date.dayOfMonth
            else date.dayOfMonth
    var chooseMonthlyDay by remember { mutableStateOf(false) }
    var interval by rememberSaveable { mutableStateOf(initial.recurrenceIntervalDays.toString()) }
    var cost by rememberSaveable { mutableStateOf(initial.costAmount?.toPlainString().orEmpty()) }
    var paid by rememberSaveable { mutableStateOf(initial.isPaid) }
    var privateEvent by rememberSaveable { mutableStateOf(initial.isPrivate) }
    var flex by rememberSaveable { mutableStateOf(initial.isFlexible) }
    var lat by rememberSaveable { mutableStateOf(initial.geofenceLat?.toString().orEmpty()) }
    var lng by rememberSaveable { mutableStateOf(initial.geofenceLng?.toString().orEmpty()) }
    var radius by rememberSaveable { mutableStateOf(initial.geofenceRadius?.toString().orEmpty()) }
    var place by rememberSaveable { mutableStateOf(initial.geofenceLocationName.orEmpty()) }
    var wifi by rememberSaveable { mutableStateOf(initial.wifiSsidTrigger.orEmpty()) }
    var geoOn by rememberSaveable { mutableStateOf(initial.geofenceLat != null) }
    var wifiOn by rememberSaveable { mutableStateOf(!initial.wifiSsidTrigger.isNullOrEmpty()) }
    var section by rememberSaveable { mutableIntStateOf(0) }
    var error by rememberSaveable { mutableStateOf("") }
    val scroll = key(section) { rememberScrollState() }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().systemBarsPadding().imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(Modifier.widthIn(max = 680.dp).fillMaxSize(), color = CanvasNight) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (original == null || newDraft) "Novo compromisso"
                        else "Editar compromisso",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Ink,
                    )
                    Choices(listOf("Agenda", "Detalhes", "Gatilhos"), section) {
                        if (!importing) section = it
                        error = ""
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (section) {
                            0 -> {
                                Field("Nome do compromisso", title) { title = it }
                                Panel {
                                    Text("Horário", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "O término é opcional.",
                                        color = Muted,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton({ picking = "start" }, Modifier.weight(1f)) {
                                            Text(
                                                "Início" +
                                                    (from?.let { " · " + it.format(hm) } ?: "")
                                            )
                                        }
                                        OutlinedButton(
                                            { picking = "end" },
                                            Modifier.weight(1f),
                                            enabled = from != null,
                                        ) {
                                            Text(
                                                "Fim" + (until?.let { " · " + it.format(hm) } ?: "")
                                            )
                                        }
                                    }
                                    if (from != null) {
                                        val minutes = listOf(30L, 60L, 120L, 180L)
                                        Choices(
                                            listOf("30 min", "1 h", "2 h", "3 h"),
                                            minutes.indexOf(
                                                until?.let {
                                                    Duration.between(from, it).toMinutes()
                                                } ?: -1L
                                            ),
                                        ) {
                                            val t = from.plusMinutes(minutes[it])
                                            end = t.toString()
                                            endDay = t.toLocalDate().toString()
                                        }
                                        if (until != null)
                                            TextButton({
                                                end = ""
                                                endDay = ""
                                                editingEnd = false
                                            }) {
                                                Text("Remover horário de fim")
                                            }
                                        val conflicts =
                                            remember(events, from, until, original?.id) {
                                                events.count {
                                                    it.id != original?.id &&
                                                        !it.isCompleted &&
                                                        it.overlaps(from, until)
                                                }
                                            }
                                        if (conflicts > 0)
                                            Text(
                                                "Já existe compromisso nesse horário.",
                                                color = Amber,
                                            )
                                    }
                                }
                                val short =
                                    java.time.format.DateTimeFormatter.ofPattern("dd/MM", pt)
                                if (from != null)
                                    Choices(
                                        listOf(
                                            "Dia inicial · " + date.format(short),
                                            "Dia final" +
                                                (endDay
                                                    .takeIf { it.isNotEmpty() }
                                                    ?.let {
                                                        " · " + LocalDate.parse(it).format(short)
                                                    } ?: ""),
                                        ),
                                        if (editingEnd) 1 else 0,
                                    ) {
                                        editingEnd = it == 1
                                    }
                                val currentEndDay =
                                    endDay.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
                                        ?: until?.toLocalDate()
                                        ?: date
                                MonthCalendar(if (editingEnd) currentEndDay else date, events) { d
                                    ->
                                    if (editingEnd) {
                                        if (
                                            d < date ||
                                                (until != null &&
                                                    d.atTime(until.toLocalTime()) <= from!!)
                                        )
                                            error = "Escolha um fim posterior ao início."
                                        else {
                                            endDay = d.toString()
                                            if (until != null)
                                                end = d.atTime(until.toLocalTime()).toString()
                                            error = ""
                                        }
                                    } else moveStart(d, from?.toLocalTime())
                                }
                            }
                            1 -> {
                                Panel {
                                    Text("Imagens", style = MaterialTheme.typography.titleMedium)
                                    ImagePicker({ importing = it }) { file ->
                                        photoFiles = ArrayList(photoFiles + file)
                                    }
                                    linkedImages.forEach { file -> key(file) { Photo(file) } }
                                    photoFiles.forEach { file ->
                                        Photo(file)
                                        TextButton({ photoFiles = ArrayList(photoFiles - file) }) {
                                            Text("Retirar imagem")
                                        }
                                    }
                                }
                                Field("Descrição", desc) { desc = it }
                                Panel {
                                    Text("Categoria")
                                    Choices(
                                        cats.map { it.name },
                                        cats.indexOfFirst { it.id == cat },
                                    ) {
                                        cat = cats[it].id
                                    }
                                    Text("Prioridade")
                                    Choices(
                                        listOf("Baixa", "Média", "Alta", "Crítica"),
                                        priority.ordinal,
                                    ) {
                                        priority = Priority.entries[it]
                                    }
                                    Toggle("Flexível para atrasos", flex) { flex = it }
                                    Toggle("Privado", privateEvent) { privateEvent = it }
                                }
                                Panel {
                                    Text("Repetir")
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val modes =
                                            listOf(
                                                Recurrence.NONE to "Nunca",
                                                Recurrence.MONTHLY to "Mensal",
                                                Recurrence.FIXED_DAYS to "A cada N dias",
                                                Recurrence.AFTER_COMPLETION_DAYS to "Após concluir",
                                            )
                                        modes.forEach { (mode, label) ->
                                            FilterChip(
                                                selected = recurrence == mode,
                                                onClick = { recurrence = mode },
                                                label = { Text(label) },
                                            )
                                        }
                                    }
                                    if (recurrence == Recurrence.MONTHLY) {
                                        OutlinedButton({ chooseMonthlyDay = true }) {
                                            Text("Todo dia $monthlyAnchor do mês")
                                        }
                                        Text(
                                            "Em meses mais curtos, usamos o último dia.",
                                            color = Muted,
                                        )
                                        if (chooseMonthlyDay)
                                            AlertDialog(
                                                onDismissRequest = { chooseMonthlyDay = false },
                                                title = { Text("Dia do mês") },
                                                text = {
                                                    Column(
                                                        Modifier.verticalScroll(
                                                            rememberScrollState()
                                                        )
                                                    ) {
                                                        (1..31).chunked(5).forEach { week ->
                                                            Row(Modifier.fillMaxWidth()) {
                                                                week.forEach { number ->
                                                                    TextButton(
                                                                        {
                                                                            val month =
                                                                                YearMonth.from(date)
                                                                            moveStart(
                                                                                month.atDay(
                                                                                    minOf(
                                                                                        number,
                                                                                        month
                                                                                            .lengthOfMonth(),
                                                                                    )
                                                                                ),
                                                                                from?.toLocalTime(),
                                                                            )
                                                                            monthlyOverride = number
                                                                            monthlySelectedDate =
                                                                                startDay
                                                                            chooseMonthlyDay = false
                                                                        },
                                                                        modifier =
                                                                            Modifier.weight(1f),
                                                                        contentPadding =
                                                                            PaddingValues(0.dp),
                                                                    ) {
                                                                        Text(number.toString())
                                                                    }
                                                                }
                                                                repeat(5 - week.size) {
                                                                    Spacer(Modifier.weight(1f))
                                                                }
                                                            }
                                                        }
                                                    }
                                                },
                                                confirmButton = {
                                                    TextButton({ chooseMonthlyDay = false }) {
                                                        Text("Fechar")
                                                    }
                                                },
                                            )
                                    } else if (recurrence != Recurrence.NONE)
                                        Field("Intervalo em dias", interval) { interval = it }
                                }
                                Field("Valor opcional (R$)", cost) { cost = it }
                                if (cost.isNotBlank()) Toggle("Já está pago", paid) { paid = it }
                            }
                            2 -> {
                                Text(
                                    "Quando você quer receber um lembrete?",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Panel {
                                    Toggle("Alerta de localização", geoOn) {
                                        geoOn = it
                                        if (it && radius.isBlank()) radius = "200"
                                    }
                                    Text(
                                        "Escolha o ponto e quando deseja receber o aviso.",
                                        color = Muted,
                                    )
                                    if (geoOn) {
                                        Choices(
                                            listOf("Ao chegar", "Ao sair"),
                                            if (onExit) 1 else 0,
                                        ) {
                                            onExit = it == 1
                                        }
                                        UseCurrentPoint { fix ->
                                            lat = fix.latitude.toString()
                                            lng = fix.longitude.toString()
                                        }
                                        Field("Nome do local", place) { place = it }
                                        Field("Latitude", lat) { lat = it }
                                        Field("Longitude", lng) { lng = it }
                                        Field("Raio em metros", radius) { radius = it }
                                        Text(
                                            "Ative a localização precisa e em segundo plano em Ajustes.",
                                            color = Accent,
                                        )
                                    }
                                }
                                Panel {
                                    Toggle("Lembrete antecipado", advance.isNotEmpty()) {
                                        advance = if (it) "15" else ""
                                    }
                                    if (advance.isNotEmpty()) {
                                        val options = listOf(5, 15, 30, 60, 1440)
                                        Choices(
                                            listOf("5 min", "15 min", "30 min", "1 h", "1 dia"),
                                            options.indexOf(advance.toIntOrNull()),
                                        ) {
                                            advance = options[it].toString()
                                        }
                                        Text(
                                            "Avise antes do início, além do lembrete no horário.",
                                            color = Muted,
                                        )
                                    }
                                }
                                Panel {
                                    Toggle("Durante a recarga", charge) { charge = it }
                                    Text(
                                        "Avise uma vez no dia do compromisso, antes do início, se o aparelho estiver carregando.",
                                        color = Muted,
                                    )
                                }
                                Panel {
                                    Toggle("Ao conectar ao Wi-Fi", wifiOn) { wifiOn = it }
                                    Text(
                                        "Avise quando o aparelho se conectar à rede escolhida.",
                                        color = Muted,
                                    )
                                    if (wifiOn) {
                                        UseCurrentWifi { wifi = it }
                                        Field("Nome exato da rede (SSID)", wifi) { wifi = it }
                                        Text(
                                            "O Android usa a permissão de localização para identificar a rede.",
                                            color = Accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (error.isNotBlank()) Text(error, color = Crimson)
                    Row {
                        TextButton(close) { Text("Cancelar") }
                        Button(
                            {
                                runCatching {
                                        require(!wifiOn || wifi.isNotBlank()) {
                                            "Informe o nome da rede em Gatilhos."
                                        }
                                        val e =
                                            initial.copy(
                                                title = title.trim(),
                                                description = desc,
                                                categoryId = cat,
                                                startDateTime =
                                                    requireNotNull(from) {
                                                        "Escolha o horário de início em Agenda."
                                                    },
                                                leaveLocation = geoOn && onExit,
                                                advanceMinutes = advance.toIntOrNull(),
                                                whenCharging = charge,
                                                endDateTime = until,
                                                priority = priority,
                                                isFlexible = flex,
                                                isPrivate = privateEvent,
                                                recurrenceType = recurrence,
                                                monthlyDay =
                                                    if (recurrence != Recurrence.MONTHLY) null
                                                    else monthlyAnchor,
                                                recurrenceIntervalDays =
                                                    if (
                                                        recurrence in
                                                            listOf(
                                                                Recurrence.NONE,
                                                                Recurrence.MONTHLY,
                                                            )
                                                    )
                                                        1
                                                    else interval.toInt(),
                                                costAmount =
                                                    cost
                                                        .takeIf { it.isNotBlank() }
                                                        ?.replace(',', '.')
                                                        ?.toBigDecimal()
                                                        ?.setScale(
                                                            2,
                                                            java.math.RoundingMode.UNNECESSARY,
                                                        ),
                                                isPaid = cost.isNotBlank() && paid,
                                                geofenceLat =
                                                    if (geoOn)
                                                        lat.trim().replace(',', '.').toDouble()
                                                    else null,
                                                geofenceLng =
                                                    if (geoOn)
                                                        lng.trim().replace(',', '.').toDouble()
                                                    else null,
                                                geofenceRadius =
                                                    if (geoOn)
                                                        radius.trim().replace(',', '.').toFloat()
                                                    else null,
                                                geofenceLocationName =
                                                    place.trim().takeIf {
                                                        geoOn && it.isNotEmpty()
                                                    },
                                                wifiSsidTrigger =
                                                    wifi.trim().takeIf { wifiOn && it.isNotEmpty() },
                                            )
                                        e.validate()
                                        save(
                                            e,
                                            photoFiles.map {
                                                Attachment(
                                                    eventId = e.id,
                                                    type = Kind.IMAGE_PATH,
                                                    extractedContent = "",
                                                    localFileUri = it,
                                                )
                                            },
                                        )
                                    }
                                    .onFailure {
                                        error =
                                            when (it) {
                                                is java.time.format.DateTimeParseException ->
                                                    "Use dd/mm/aaaa hh:mm nas duas datas."
                                                is NumberFormatException ->
                                                    "Revise os números em Detalhes e as coordenadas em Gatilhos."
                                                else -> it.message ?: "Dados inválidos."
                                            }
                                    }
                            },
                            enabled = !importing,
                        ) {
                            Text("Salvar")
                        }
                    }
                }
            }
        }
    }
    if (picking.isNotEmpty()) {
        val suggestingEnd = picking == "end"
        val suggestion =
            if (suggestingEnd) until ?: requireNotNull(from).plusHours(1)
            else from ?: date.atTime(LocalTime.now())
        val pickerDay =
            if (suggestingEnd)
                endDay.takeIf { it.isNotEmpty() }?.let(LocalDate::parse) ?: suggestion.toLocalDate()
            else date
        ClockDialog(
            if (suggestingEnd) "Horário de fim" else "Horário de início",
            suggestion.toLocalTime(),
            pickerDay,
            suggestingEnd && until == null && pickerDay == suggestion.toLocalDate(),
            { picking = "" },
        ) { time ->
            val chosen = pickerDay.atTime(time)
            if (suggestingEnd && chosen <= from!!) false
            else {
                if (suggestingEnd) {
                    end = chosen.toString()
                    endDay = pickerDay.toString()
                } else moveStart(date, time)
                error = ""
                picking = ""
                true
            }
        }
    }
}

@Composable
fun Details(
    entry: Entry,
    category: String?,
    close: () -> Unit,
    edit: () -> Unit,
    dispatch: (Action) -> Unit,
) {
    val e = entry.event
    val clip = LocalClipboardManager.current
    var notes by rememberSaveable(e.id) { mutableStateOf("") }
    var deleting by rememberSaveable(e.id) { mutableStateOf(false) }
    var completing by rememberSaveable(e.id) { mutableStateOf(false) }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Box(
                Modifier.fillMaxSize().systemBarsPadding().imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(close) { Text("Voltar") }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(edit) { Text("Editar") }
                    }
                    HorizontalDivider(color = Line)
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            category ?: "Compromisso",
                            style = MaterialTheme.typography.labelLarge,
                            color = Accent,
                        )
                        Text(e.title, style = MaterialTheme.typography.headlineMedium)
                        Text(
                            if (e.isCompleted) "Concluído" else "Agendado",
                            color = if (e.isCompleted) Green else Muted,
                        )
                        Panel {
                            Text(
                                e.startDateTime.format(
                                    java.time.format.DateTimeFormatter.ofPattern(
                                        "EEEE, d 'de' MMMM 'de' uuuu",
                                        pt,
                                    )
                                ),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            val end = e.endDateTime
                            val hours =
                                e.startDateTime.format(hm) +
                                    when {
                                        end == null -> ""
                                        end.toLocalDate() == e.startDateTime.toLocalDate() ->
                                            " – " + end.format(hm)
                                        else -> " até " + end.format(stamp)
                                    }
                            Text(
                                hours,
                                style = MaterialTheme.typography.headlineSmall,
                                color = Accent,
                            )
                            if (e.recurrenceType != Recurrence.NONE)
                                Text(
                                    when (e.recurrenceType) {
                                        Recurrence.MONTHLY -> "Todo mês, dia ${e.monthlyDay}"
                                        Recurrence.AFTER_COMPLETION_DAYS ->
                                            "A cada ${e.recurrenceIntervalDays} dia(s) após concluir"
                                        else -> "A cada ${e.recurrenceIntervalDays} dia(s)"
                                    }
                                )
                        }
                        if (e.description.isNotBlank()) {
                            Text("Descrição", style = MaterialTheme.typography.titleMedium)
                            Text(e.description, style = MaterialTheme.typography.bodyLarge)
                        }
                        e.costAmount?.let { value ->
                            Panel {
                                Text("Pagamento", style = MaterialTheme.typography.titleMedium)
                                Text(money(value), style = MaterialTheme.typography.headlineSmall)
                                if (e.isPaid) Text("Pago", color = Green)
                                else {
                                    Text("Pendente", color = Amber)
                                    OutlinedButton({ dispatch(Action.Pay(e.id)) }) {
                                        Text("Marcar como pago")
                                    }
                                }
                            }
                        }
                        Panel {
                            Text("Anexos", style = MaterialTheme.typography.titleMedium)
                            entry.attachments.forEach { a ->
                                a.localFileUri?.let { Photo(it) }
                                if (a.extractedContent.isNotBlank()) {
                                    Text(a.extractedContent)
                                    TextButton({
                                        clip.setText(AnnotatedString(a.extractedContent))
                                    }) {
                                        Text("Copiar conteúdo")
                                    }
                                }
                            }
                            ImagePicker { file ->
                                dispatch(
                                    Action.Attach(
                                        Attachment(
                                            eventId = e.id,
                                            type = Kind.IMAGE_PATH,
                                            extractedContent = "",
                                            localFileUri = file,
                                        )
                                    )
                                )
                            }
                        }
                        val reminders = buildList {
                            e.advanceMinutes?.let { add("Avisar $it min antes") }
                            if (e.geofenceLat != null) {
                                val place =
                                    e.geofenceLocationName?.takeIf { it.isNotBlank() }
                                        ?: "${e.geofenceLat}, ${e.geofenceLng}"
                                add(
                                    (if (e.leaveLocation) "Ao sair de " else "Ao chegar a ") +
                                        place +
                                        " · ${e.geofenceRadius?.toInt()} m"
                                )
                            }
                            e.wifiSsidTrigger?.let { add("Ao conectar ao Wi-Fi $it") }
                            if (e.whenCharging) add("Ao carregar o aparelho no dia do compromisso")
                        }
                        if (reminders.isNotEmpty())
                            Panel {
                                Text(
                                    "Gatilhos de lembrete",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                reminders.forEach { Text(it) }
                            }
                        Panel {
                            Text("Organização", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Prioridade " +
                                    listOf("baixa", "média", "alta", "crítica")[e.priority.ordinal]
                            )
                            if (e.isFlexible) Text("Horário flexível")
                            if (e.isPrivate) Text("Compromisso privado")
                        }
                        if (entry.logs.isNotEmpty())
                            Panel {
                                Text("Histórico", style = MaterialTheme.typography.titleMedium)
                                entry.logs
                                    .sortedByDescending { it.completedDate }
                                    .forEach {
                                        Text(
                                            "Concluído em " + it.completedDate.format(stamp),
                                            color = Green,
                                        )
                                        if (it.notes.isNotBlank()) Text(it.notes)
                                    }
                            }
                        TextButton({ deleting = true }) {
                            Text("Excluir compromisso", color = Crimson)
                        }
                    }
                    if (!e.isCompleted)
                        Button(
                            { completing = true },
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text("Concluir compromisso")
                        }
                }
            }
        }
    }
    if (completing)
        AlertDialog(
            onDismissRequest = { completing = false },
            title = { Text("Concluir compromisso?") },
            text = { Field("Nota de conclusão (opcional)", notes) { notes = it } },
            confirmButton = {
                Button({
                    dispatch(Action.Complete(e.id, notes))
                    close()
                }) {
                    Text("Concluir")
                }
            },
            dismissButton = { TextButton({ completing = false }) { Text("Cancelar") } },
        )
    if (deleting)
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Excluir compromisso?") },
            text = { Text("Os anexos e o histórico desta ocorrência serão removidos.") },
            confirmButton = {
                TextButton({
                    dispatch(Action.Delete(e.id))
                    close()
                }) {
                    Text("Excluir", color = Crimson)
                }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancelar") } },
        )
}
