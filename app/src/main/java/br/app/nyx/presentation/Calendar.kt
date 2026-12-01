package br.app.nyx.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import br.app.nyx.domain.*
import com.google.android.gms.location.*
import com.google.android.gms.tasks.CancellationTokenSource
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

data class Almanac(val index: HolidayIndex?, val region: Region, val select: (Region) -> Unit)

val LocalAlmanac = staticCompositionLocalOf<Almanac> { error("Calendário indisponível") }

@Composable
fun CalendarProvider(content: @Composable () -> Unit) {
    val c = LocalContext.current.applicationContext
    val prefs = remember { c.getSharedPreferences("calendar_region", 0) }
    var region by remember {
        mutableStateOf(
            Region(prefs.getString("uf", "").orEmpty(), prefs.getString("city", "").orEmpty())
        )
    }
    val index by
        produceState<HolidayIndex?>(null, c) {
            value =
                withContext(Dispatchers.IO) {
                    c.assets.open("feriados.tsv").bufferedReader().use {
                        HolidayIndex(it.lineSequence())
                    }
                }
        }
    CompositionLocalProvider(
        LocalAlmanac provides
            Almanac(
                index,
                region,
                {
                    prefs.edit().putString("uf", it.uf).putString("city", it.city).apply()
                    region = it
                },
            ),
        content = content,
    )
}

internal fun detectRegion(areas: JSONObject, lat: Double, lng: Double): Region? {
    fun inside(ring: JSONArray): Boolean {
        var hit = false
        var previous = ring.getJSONArray(ring.length() - 1)
        for (i in 0 until ring.length()) {
            val point = ring.getJSONArray(i)
            val y = point.getDouble(1)
            val py = previous.getDouble(1)
            if (
                (y > lat) != (py > lat) &&
                    lng <
                        (previous.getDouble(0) - point.getDouble(0)) * (lat - y) / (py - y) +
                            point.getDouble(0)
            )
                hit = !hit
            previous = point
        }
        return hit
    }
    fun contains(key: String): Boolean {
        val polygons = areas.getJSONArray(key)
        return (0 until polygons.length()).any {
            val rings = polygons.getJSONArray(it)
            inside(rings.getJSONArray(0)) &&
                (1 until rings.length()).none { h -> inside(rings.getJSONArray(h)) }
        }
    }
    val city = Region.cities.keys.firstOrNull(::contains)
    if (city != null) return Region(Region.cities.getValue(city).first, city)
    return Region.states.keys.firstOrNull(::contains)?.let { Region(it) }
}

@android.annotation.SuppressLint("MissingPermission")
internal suspend fun currentFix(c: Context): android.location.Location? {
    val token = CancellationTokenSource()
    return try {
        withTimeout(16000) {
            LocationServices.getFusedLocationProviderClient(c)
                .getCurrentLocation(
                    CurrentLocationRequest.Builder()
                        .setDurationMillis(14000)
                        .setMaxUpdateAgeMillis(60000)
                        .setPriority(
                            com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY
                        )
                        .build(),
                    token.token,
                )
                .await()
        }
    } finally {
        token.cancel()
    }
}

private suspend fun locate(c: Context): Region? {
    val fix = currentFix(c) ?: return null
    return withContext(Dispatchers.Default) {
        val areas = c.assets.open("limites.json").bufferedReader().use { JSONObject(it.readText()) }
        detectRegion(areas, fix.latitude, fix.longitude)
    }
}

@Composable
private fun RegionDialog(close: () -> Unit) {
    val data = LocalAlmanac.current
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var uf by rememberSaveable { mutableStateOf(data.region.uf) }
    var city by rememberSaveable { mutableStateOf(data.region.city) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    fun detect() {
        busy = true
        scope.launch {
            try {
                val r = locate(c)
                if (r == null) message = "Região não identificada. Escolha o estado abaixo."
                else {
                    uf = r.uf
                    city = r.city
                    message = "Localidade sugerida. Confira antes de aplicar."
                }
            } catch (e: TimeoutCancellationException) {
                message = "Localização demorou. Escolha manualmente."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Localização indisponível. Escolha manualmente."
            } finally {
                busy = false
            }
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) detect() else message = "Você pode escolher a região manualmente."
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Região dos feriados") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("O calendário combina os feriados brasileiros com os da região escolhida.")
                OutlinedButton(
                    {
                        if (
                            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                                PackageManager.PERMISSION_GRANTED
                        )
                            detect()
                        else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    },
                    enabled = !busy,
                ) {
                    Text(if (busy) "Localizando…" else "Usar minha localização")
                }
                if (message.isNotEmpty()) Text(message, color = Accent)
                val states = listOf("") + Region.states.keys
                RegionMenu(
                    "Estado",
                    states,
                    uf,
                    { Region.states[it]?.let { name -> "$name · $it" } ?: "Somente nacionais" },
                ) {
                    uf = it
                    city = ""
                    message = ""
                }
                val cities = Region.cities.filterValues { it.first == uf }
                if (cities.isNotEmpty())
                    RegionMenu(
                        "Município",
                        listOf("") + cities.keys,
                        city,
                        { cities[it]?.second ?: "Somente o estado" },
                    ) {
                        city = it
                    }
                Text(
                    "Cobertura municipal atual: São Paulo, Rio de Janeiro, Belo Horizonte e Curitiba. Nas demais cidades, consulte os feriados nacionais e estaduais.",
                    color = Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(
                {
                    data.select(Region(uf, city))
                    close()
                },
                enabled = !busy,
            ) {
                Text("Aplicar")
            }
        },
        dismissButton = { TextButton(close) { Text("Cancelar") } },
    )
}

@Composable
private fun RegionMenu(
    title: String,
    options: List<String>,
    selected: String,
    name: (String) -> String,
    choose: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }) { Text("$title · " + name(selected)) }
        DropdownMenu(expanded, { expanded = false }, Modifier.heightIn(max = 300.dp)) {
            options.forEach { option ->
                DropdownMenuItem(
                    { Text(name(option)) },
                    {
                        expanded = false
                        choose(option)
                    },
                )
            }
        }
    }
}

@Composable
fun MonthCalendar(day: LocalDate, events: List<Event>, onDay: (LocalDate) -> Unit) {
    val data = LocalAlmanac.current
    var monthText by
        rememberSaveable(day.year, day.monthValue) {
            mutableStateOf(YearMonth.from(day).toString())
        }
    val month = YearMonth.parse(monthText)
    val counts = remember(events, month) { monthCounts(events, month) }
    val today = LocalDate.now()
    val holidays =
        remember(data.index, data.region, month) {
            (1..month.lengthOfMonth()).associate {
                val d = month.atDay(it)
                d to data.index?.on(d, data.region).orEmpty()
            }
        }
    var regionMenu by remember { mutableStateOf(false) }
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value % 7
    Column(
        Modifier.fillMaxWidth()
            .background(
                Brush.linearGradient(listOf(Graphite, SurfaceCard)),
                RoundedCornerShape(20.dp),
            )
            .border(1.dp, Line, RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ monthText = month.minusMonths(1).toString() }) {
                Icon(Icons.Rounded.ChevronLeft, "Mês anterior", tint = Accent)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    month
                        .format(DateTimeFormatter.ofPattern("MMMM 'de' uuuu", pt))
                        .replaceFirstChar { it.titlecase(pt) },
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                )
            }
            IconButton({ monthText = month.plusMonths(1).toString() }) {
                Icon(Icons.Rounded.ChevronRight, "Próximo mês", tint = Accent)
            }
        }
        Row {
            listOf("Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb").forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(it, color = Muted, fontSize = 11.sp)
                }
            }
        }
        repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
            Row {
                repeat(7) { dow ->
                    val number = week * 7 + dow - offset + 1
                    if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                    else {
                        val d = month.atDay(number)
                        val count = counts[d] ?: 0
                        val names = holidays[d].orEmpty()
                        val selected = d == day
                        val color = if (selected) Color(0xFF102421) else Ink
                        Column(
                            Modifier.weight(1f)
                                .heightIn(min = 44.dp)
                                .padding(1.dp)
                                .background(
                                    if (selected) Accent else Color.Transparent,
                                    RoundedCornerShape(10.dp),
                                )
                                .then(
                                    if (d == today && !selected)
                                        Modifier.border(1.dp, Accent, RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .clickable { onDay(d) }
                                .semantics {
                                    contentDescription =
                                        d.format(DateTimeFormatter.ofPattern("d 'de' MMMM", pt)) +
                                            ", " +
                                            count +
                                            (if (count == 1) " compromisso" else " compromissos") +
                                            names.joinToString("") { ", " + it.title }
                                    this.selected = selected
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                number.toString(),
                                color = color,
                                fontWeight =
                                    if (selected || count > 0) FontWeight.Bold
                                    else FontWeight.Normal,
                            )
                            Row(
                                Modifier.height(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                if (count > 0) Dot(if (selected) Graphite else Accent)
                                if (names.isNotEmpty())
                                    Dot(if (selected) Color(0xFF773911) else Amber, diamond = true)
                            }
                        }
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Dot(Accent)
            Text("Compromisso", fontSize = 11.sp, color = Muted)
            Dot(Amber, diamond = true)
            Text("Feriado", fontSize = 11.sp, color = Muted)
            Spacer(Modifier.weight(1f))
            TextButton({
                onDay(today)
                monthText = YearMonth.from(today).toString()
            }) {
                Text("Hoje")
            }
        }
        HorizontalDivider(color = Line)
        TextButton({ regionMenu = true }) {
            Icon(Icons.Rounded.Place, null, Modifier.size(16.dp))
            Text("  Feriados · " + data.region.label)
        }
        if (month.year !in 2024..2040)
            Text("Feriados disponíveis de 2024 a 2040.", color = Muted, fontSize = 12.sp)
        if (YearMonth.from(day) == month)
            holidays[day].orEmpty().forEach { h ->
                Text(
                    h.title +
                        " · " +
                        when (h.scope) {
                            "BR" -> "Nacional"
                            data.region.city -> "Municipal"
                            else -> "Estadual"
                        },
                    color = Amber,
                    fontSize = 13.sp,
                )
            }
    }
    if (regionMenu) RegionDialog { regionMenu = false }
}

@Composable
private fun Dot(color: Color, diamond: Boolean = false) {
    Box(
        Modifier.size(5.dp)
            .rotate(if (diamond) 45f else 0f)
            .background(color, if (diamond) RectangleShape else CircleShape)
    )
}
