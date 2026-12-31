package pt.jq.meu308.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.Calendar
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.jq.meu308.data.Store
import pt.jq.meu308.data.liters
import pt.jq.meu308.protocol.Trip

/** Filtros de período da lista de viagens. */
private enum class Period(val label: String) {
    TODAY("Hoje"), WEEK("Esta semana"), MONTH("Este mês"), LAST_MONTH("Mês passado"),
    YEAR("Este ano"), ALL("Tudo"), CUSTOM("Escolher datas…")
}

/** Início do dia local (segundos) para a data dada. */
private fun localDayStart(c: Calendar): Long {
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis / 1000
}

/** Intervalo [início, fim) em segundos. */
private fun rangeOf(p: Period, custom: Pair<Long, Long>?): Pair<Long, Long>? {
    val c = Calendar.getInstance(PT).apply { firstDayOfWeek = Calendar.MONDAY }
    val today = localDayStart(c)
    return when (p) {
        Period.ALL -> null
        Period.TODAY -> today to today + 86400
        Period.WEEK -> {
            val d = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 // segunda = 0
            (today - d * 86400L) to today + 86400
        }
        Period.MONTH -> { c.set(Calendar.DAY_OF_MONTH, 1); localDayStart(c) to today + 86400 }
        Period.LAST_MONTH -> {
            c.set(Calendar.DAY_OF_MONTH, 1); val endM = localDayStart(c)
            c.add(Calendar.MONTH, -1); localDayStart(c) to endM
        }
        Period.YEAR -> { c.set(Calendar.DAY_OF_YEAR, 1); localDayStart(c) to today + 86400 }
        Period.CUSTOM -> custom
    }
}

/** O calendário devolve meia-noite UTC; converte para meia-noite local. */
private fun utcMidnightToLocal(ms: Long): Long {
    val u = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }
    val l = Calendar.getInstance()
    l.clear(); l.set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
    return l.timeInMillis / 1000
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(openTrip: (Trip) -> Unit) {
    val trips by Store.trips.collectAsState()
    Store.prices.collectAsState().value // recompõe quando o preço muda
    Store.refuels.collectAsState().value
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    var custom by rememberSaveable { mutableStateOf<Pair<Long, Long>?>(null) }
    var picking by remember { mutableStateOf(false) }

    if (picking) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({
                    val a = state.selectedStartDateMillis
                    val b = state.selectedEndDateMillis ?: a
                    if (a != null && b != null) {
                        custom = utcMidnightToLocal(a) to utcMidnightToLocal(b) + 86400
                        period = Period.CUSTOM
                    }
                    picking = false
                }, enabled = state.selectedStartDateMillis != null) { Text("Mostrar viagens") }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancelar") } },
        ) {
            DateRangePicker(state, Modifier.weight(1f), title = { Text("Escolha o período", Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
    }

    if (trips.isEmpty()) {
        Column(Modifier.padding(20.dp)) {
            SectionTitle("Viagens")
            Spacer(Modifier.height(12.dp))
            Text("As viagens aparecem aqui quando o carro as enviar.", color = Palette.Nevoa)
        }
        return
    }
    val range = rangeOf(period, custom)
    val shown = trips.filter { range == null || it.startDate in range.first until range.second }
        .sortedByDescending { it.startDate }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "filtros") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                items(Period.entries) { p ->
                    val label = if (p == Period.CUSTOM && period == Period.CUSTOM && custom != null)
                        "${fmtDay(custom!!.first)} a ${fmtDay(custom!!.second - 86400)}" else p.label
                    FilterChip(
                        selected = period == p,
                        onClick = { if (p == Period.CUSTOM) picking = true else period = p },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Palette.Ambar, selectedLabelColor = Palette.Asfalto,
                            labelColor = Palette.Giz, containerColor = Palette.Painel,
                        ),
                        border = null,
                    )
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "vazio") {
                Text("Não há viagens neste período.", color = Palette.Nevoa, modifier = Modifier.padding(20.dp))
            }
        } else if (period == Period.ALL) {
            shown.groupBy { monthKey(it.startDate) }.forEach { (_, monthTrips) ->
                item(key = "m${monthTrips.first().startDate}") { MonthHeader(fmtMonth(monthTrips.first().startDate), monthTrips) }
                dayGroups(monthTrips, openTrip)
            }
        } else {
            item(key = "resumo") {
                val title = when (period) {
                    Period.MONTH, Period.LAST_MONTH -> fmtMonth(shown.first().startDate)
                    Period.CUSTOM -> custom?.let { "${fmtDay(it.first)} a ${fmtDay(it.second - 86400)}" } ?: ""
                    else -> period.label
                }
                MonthHeader(title, shown)
            }
            dayGroups(shown, openTrip)
        }
    }
}

private fun LazyListScope.dayGroups(list: List<Trip>, openTrip: (Trip) -> Unit) {
    list.groupBy { dayKey(it.startDate) }.forEach { (day, dayTrips) ->
        item(key = "d$day") {
            val km = dayTrips.sumOf { it.distanceKm.coerceAtLeast(0.0) }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)) {
                Text(dayLabel(dayTrips.first().startDate), style = MaterialTheme.typography.labelLarge, color = Palette.Nevoa,
                    modifier = Modifier.weight(1f))
                Text(fmtKm(km), style = MaterialTheme.typography.labelLarge, color = Palette.Nevoa)
            }
        }
        items(dayTrips, key = { "${it.number}-${it.startDate}" }) { TripRow(it) { openTrip(it) } }
    }
}

@Composable
private fun MonthHeader(title: String, trips: List<Trip>) {
    val km = trips.sumOf { it.distanceKm.coerceAtLeast(0.0) }
    val cost = trips.mapNotNull { Store.costOf(it) }.takeIf { it.isNotEmpty() }?.sum()
    val l = trips.sumOf { it.liters }
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(24.dp)).background(Palette.Painel).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat(fmtNum(km, 1), "${trips.size} viagens", unit = "km")
            Stat(fmtDur(trips.sumOf { it.durationSec.coerceAtLeast(0) }), "ao volante")
            Stat(if (km > 1) fmtNum(l / km * 100, 1) else "—", "consumo", unit = "L/100")
            Stat(cost?.let { fmtNum(it, 2) } ?: "—", "gasto", unit = "€", accent = true)
        }
    }
}

@Composable
private fun TripRow(t: Trip, onClick: () -> Unit) {
    val cost = Store.costOf(t)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // horas de partida e chegada, ligadas por uma linha (o percurso)
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(48.dp)) {
            Text(fmtTime(t.startDate), style = MaterialTheme.typography.labelMedium)
            Box(Modifier.padding(vertical = 3.dp).width(2.dp).height(14.dp).background(Palette.PainelAlto))
            Text(fmtTime(t.endDate), style = MaterialTheme.typography.labelMedium, color = Palette.Nevoa)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(prettyAddress(t.endAddress) ?: "Destino desconhecido", style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val cons = if (t.distanceKm > 0.5) ", ${fmtNum(t.liters / t.distanceKm * 100, 1)} L/100 km" else ""
            Text(fmtDur(t.durationSec) + cons, style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmtNum(t.distanceKm, 1), style = Readout.copy(fontSize = 24.sp))
                Text(" km", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa, modifier = Modifier.padding(bottom = 3.dp))
            }
            if (cost != null) Text(fmtEur(cost), style = MaterialTheme.typography.labelMedium, color = Palette.Ambar)
        }
    }
}

/** Detalhe de uma viagem, em ecrã inteiro. */
@Composable
fun TripDetail(t: Trip, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val all by Store.trips.collectAsState()
    val start = t.startPoint(all)
    val end = t.endPoint
    var showRaw by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        confirmButton = { TextButton({ Store.deleteTrip(t); confirmDelete = false; onBack() }) { Text("Apagar viagem") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } },
        title = { Text("Apagar esta viagem?") },
        text = { Text("Sai da lista e das estatísticas. O carro não é afetado.") },
    )
    Surface(Modifier.fillMaxSize(), color = Palette.Asfalto, contentColor = Palette.Giz) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box {
            if (end != null) TripMap(end, Modifier.fillMaxWidth().height(340.dp).clipToBounds(), start = start, interactive = true,
                onClick = { openRouteInMaps(ctx, start, end) })
            else Box(Modifier.fillMaxWidth().height(120.dp).background(Palette.Painel))
            IconButton(onBack, Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Palette.Asfalto)) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Voltar", tint = Palette.Giz)
            }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column {
                Text(dayLabel(t.startDate) + ", " + fmtTime(t.startDate) + " às " + fmtTime(t.endDate),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Nevoa)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(fmtNum(t.distanceKm, 1), style = MaterialTheme.typography.displayLarge)
                    Text(" km", style = MaterialTheme.typography.titleLarge, color = Palette.Nevoa, modifier = Modifier.padding(bottom = 10.dp))
                }
                val known = remember(t, all) { t.startAddress(all) }
                val from by androidx.compose.runtime.produceState(known, t.number, start) {
                    if (value == null && start != null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { reverseGeocode(ctx, start) }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.Giz))
                    Spacer(Modifier.width(10.dp))
                    Text("De " + (from ?: "local desconhecido"), style = MaterialTheme.typography.bodyLarge,
                        color = if (from == null) Palette.Nevoa else Palette.Giz)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.Ambar))
                    Spacer(Modifier.width(10.dp))
                    Text("Até " + (prettyAddress(t.endAddress) ?: "local desconhecido"), style = MaterialTheme.typography.bodyLarge,
                        color = if (t.endAddress == null) Palette.Nevoa else Palette.Giz)
                }
            }
            val cost = Store.costOf(t)
            val hours = t.durationSec / 3600.0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(fmtDur(t.durationSec), "duração", Modifier.weight(1f))
                Stat(if (hours > 0) fmtNum(t.distanceKm / hours) else "—", "velocidade média", Modifier.weight(1f), unit = "km/h")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(fmtNum(t.liters, 2), "gastos", Modifier.weight(1f), unit = "L")
                Stat(if (t.distanceKm > 0.5) fmtNum(t.liters / t.distanceKm * 100, 1) else "—", "consumo", Modifier.weight(1f), unit = "L/100")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(cost?.let { fmtNum(it, 2) } ?: "—", if (cost == null) "indique o preço" else "custo", Modifier.weight(1f), unit = "€", accent = true)
                Stat("${t.fuelLevel}", "combustível no fim", Modifier.weight(1f), unit = "%")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(fmtNum(t.startKm), "km à partida", Modifier.weight(1f))
                Stat(fmtNum(t.endKm), "km à chegada", Modifier.weight(1f))
            }
            if (end != null) TextButton({ openRouteInMaps(ctx, start, end) }) { Text("Abrir no Google Maps") }
            TextButton({ showRaw = !showRaw }) { Text(if (showRaw) "Esconder dados técnicos" else "Ver dados técnicos") }
            if (showRaw) Text("Viagem #${t.number}\n${t.rawHex}", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Palette.Nevoa)
            TextButton({ confirmDelete = true }) { Text("Apagar esta viagem", color = Palette.Travao) }
        }
    }
    }
}
