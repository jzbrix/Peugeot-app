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

@Composable
fun TripsScreen(openTrip: (Trip) -> Unit) {
    val trips by Store.trips.collectAsState()
    Store.prices.collectAsState().value // recompõe quando o preço muda
    if (trips.isEmpty()) {
        Column(Modifier.padding(20.dp)) {
            SectionTitle("Viagens")
            Spacer(Modifier.height(12.dp))
            Text("As viagens aparecem aqui quando o carro as enviar.", color = Palette.Nevoa)
        }
        return
    }
    val sorted = trips.sortedByDescending { it.startDate }
    val byMonth = sorted.groupBy { monthKey(it.startDate) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        byMonth.forEach { (_, monthTrips) ->
            item(key = "m${monthTrips.first().startDate}") { MonthHeader(monthTrips) }
            monthTrips.groupBy { dayKey(it.startDate) }.forEach { (day, dayTrips) ->
                item(key = "d$day") {
                    Text(dayLabel(dayTrips.first().startDate), style = MaterialTheme.typography.labelLarge, color = Palette.Nevoa,
                        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp))
                }
                items(dayTrips, key = { "${it.number}-${it.startDate}" }) { TripRow(it) { openTrip(it) } }
            }
        }
    }
}

@Composable
private fun MonthHeader(trips: List<Trip>) {
    val km = trips.sumOf { it.distanceKm.coerceAtLeast(0.0) }
    val cost = trips.mapNotNull { Store.costOf(it) }.takeIf { it.isNotEmpty() }?.sum()
    val l = trips.sumOf { it.liters }
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(24.dp)).background(Palette.Painel).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(fmtMonth(trips.first().startDate), style = MaterialTheme.typography.titleLarge)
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
            if (end != null) TripMap(end, Modifier.fillMaxWidth().height(340.dp).clipToBounds(), start = start, interactive = true)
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
                prettyAddress(t.endAddress)?.let { Text("Até $it", style = MaterialTheme.typography.bodyLarge) }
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
            if (end != null) TextButton({ navigate(ctx, end) }) { Text("Abrir no Google Maps") }
            TextButton({ showRaw = !showRaw }) { Text(if (showRaw) "Esconder dados técnicos" else "Ver dados técnicos") }
            if (showRaw) Text("Viagem #${t.number}\n${t.rawHex}", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Palette.Nevoa)
            TextButton({ confirmDelete = true }) { Text("Apagar esta viagem", color = Palette.Travao) }
        }
    }
    }
}
