package pt.jq.meu308

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import pt.jq.meu308.bt.CarLinkService
import pt.jq.meu308.data.Store
import pt.jq.meu308.protocol.Trip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startServiceIfAllowed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        setContent { App() }
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) startServiceIfAllowed() else permLauncher.launch(needed.toTypedArray())
    }

    private fun startServiceIfAllowed() {
        val ok = Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (ok) CarLinkService.start(this) else Store.log("Permissão Bluetooth recusada")
    }
}

private val dateFmt = SimpleDateFormat("EEE dd/MM/yyyy HH:mm", Locale("pt", "PT"))
private val timeFmt = SimpleDateFormat("HH:mm", Locale("pt", "PT"))
private fun fmtDate(sec: Long) = if (sec <= 0) "—" else dateFmt.format(Date(sec * 1000))
private fun fmtTime(sec: Long) = if (sec <= 0) "—" else timeFmt.format(Date(sec * 1000))
private fun fmtDur(sec: Long): String {
    if (sec <= 0) return "—"
    val h = sec / 3600; val m = (sec % 3600) / 60
    return if (h > 0) "${h}h${"%02d".format(m)}" else "$m min"
}
private fun km(v: Double) = String.format(Locale("pt", "PT"), "%.1f km", v)

@Composable
fun App() {
    val scheme = if (isSystemInDarkTheme())
        darkColorScheme(primary = Color(0xFF6FA8FF))
    else lightColorScheme(primary = Color(0xFF0B2A5B))
    MaterialTheme(colorScheme = scheme) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        Scaffold(
            topBar = { TopBar() },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.Home, null) }, label = { Text("Início") })
                    NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.List, null) }, label = { Text("Viagens") })
                    NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Info, null) }, label = { Text("Registo") })
                    NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Definições") })
                }
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    0 -> HomeScreen { tab = 3 }
                    1 -> TripsScreen()
                    2 -> LogScreen()
                    else -> SettingsScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar() = TopAppBar(title = { Text("Meu 308 SW", fontWeight = FontWeight.Light) })

@Composable
private fun HomeScreen(goSettings: () -> Unit) {
    val ctx = LocalContext.current
    val status by Store.status.collectAsState()
    val trips by Store.trips.collectAsState()
    val last = trips.firstOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (Store.vin.length != 17) {
            Card(Modifier.fillMaxWidth().clickable { goSettings() }) {
                Text("⚠️ Configure o VIN do carro nas Definições.", Modifier.padding(16.dp))
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Ligação", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                val estado = when {
                    !status.serviceRunning -> "Serviço parado"
                    status.connected -> "🟢 Ligado ao carro" + (status.headUnit?.let { " ($it)" } ?: "")
                    else -> "⚪ À espera do carro"
                }
                Text(estado)
                status.lastContact?.let { Text("Último contacto: ${dateFmt.format(Date(it))}", style = MaterialTheme.typography.bodySmall) }
                status.lastError?.let { Text("Último erro: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (status.serviceRunning) OutlinedButton({ CarLinkService.stop(ctx) }) { Text("Parar") }
                    else Button({ CarLinkService.start(ctx) }) { Text("Iniciar") }
                }
            }
        }
        if (last != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Estado do carro", style = MaterialTheme.typography.titleMedium)
                    Text("Quilometragem: ${"%,.0f".format(Locale("pt", "PT"), last.endKm)} km", fontSize = 22.sp)
                    Text("Combustível: ${last.fuelLevel}%   •   Autonomia: ${last.fuelAutonomy} km")
                    Text("Revisão: daqui a ${last.maintenanceKm} km ou ${last.maintenanceDays} dias" + if (last.maintenancePassed) " ⚠️ ultrapassada" else "")
                    Text("Atualizado: ${fmtDate(last.endDate)}", style = MaterialTheme.typography.bodySmall)
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Onde estacionei", style = MaterialTheme.typography.titleMedium)
                    if (last.endLat != null && last.endLon != null) {
                        last.endAddress?.let { Text(it) }
                        Text("%.5f, %.5f".format(Locale.US, last.endLat, last.endLon), style = MaterialTheme.typography.bodySmall)
                        Button({ openMap(ctx, last.endLat, last.endLon, "Carro") }) { Text("Abrir no mapa") }
                    } else Text("O carro não enviou a posição na última viagem.")
                }
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Text("Ainda não há viagens. Faça uma viagem com o Bluetooth do telemóvel ligado; " +
                    "as viagens chegam quando o telemóvel se volta a ligar ao carro.", Modifier.padding(16.dp))
            }
        }
    }
}

private fun openMap(ctx: android.content.Context, lat: Double, lon: Double, label: String) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Exception) {}
}

@Composable
private fun TripsScreen() {
    val trips by Store.trips.collectAsState()
    var selected by remember { mutableStateOf<Trip?>(null) }
    if (trips.isEmpty()) {
        Text("Sem viagens.", Modifier.padding(16.dp)); return
    }
    val totalKm = trips.sumOf { it.distanceKm.coerceAtLeast(0.0) }
    val totalSec = trips.sumOf { it.durationSec.coerceAtLeast(0) }
    val nowSec = System.currentTimeMillis() / 1000
    val month = trips.filter { nowSec - it.startDate < 30L * 86400 }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Estatísticas", style = MaterialTheme.typography.titleMedium)
                    Text("Total: ${trips.size} viagens • ${km(totalKm)} • ${fmtDur(totalSec)}")
                    Text("Últimos 30 dias: ${month.size} viagens • ${km(month.sumOf { it.distanceKm.coerceAtLeast(0.0) })}")
                    if (trips.isNotEmpty()) Text("Média por viagem: ${km(totalKm / trips.size)}")
                    val avgSpeed = if (totalSec > 0) totalKm / (totalSec / 3600.0) else 0.0
                    if (avgSpeed > 0) Text("Velocidade média: ${"%.0f".format(avgSpeed)} km/h")
                }
            }
        }
        items(trips, key = { "${it.number}-${it.startDate}" }) { t ->
            Card(Modifier.fillMaxWidth().clickable { selected = t }) {
                Column(Modifier.padding(12.dp)) {
                    Text(fmtDate(t.startDate), fontWeight = FontWeight.SemiBold)
                    Text("${km(t.distanceKm)} • ${fmtDur(t.durationSec)} • ${fmtTime(t.startDate)}–${fmtTime(t.endDate)}")
                    t.endAddress?.let { Text("→ $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
    selected?.let { t -> TripDialog(t) { selected = null } }
}

@Composable
private fun TripDialog(t: Trip, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Fechar") } },
        title = { Text("Viagem #${t.number}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Início: ${fmtDate(t.startDate)} — ${"%.1f".format(t.startKm)} km")
                Text("Fim: ${fmtDate(t.endDate)} — ${"%.1f".format(t.endKm)} km")
                Text("Distância: ${km(t.distanceKm)}   Duração: ${fmtDur(t.durationSec)}")
                Text("Consumo (valor do carro): ${t.consumption}")
                Text("Combustível no fim: ${t.fuelLevel}%   Autonomia: ${t.fuelAutonomy} km")
                Text("Revisão: ${t.maintenanceKm} km / ${t.maintenanceDays} dias")
                t.endAddress?.let { Text("Morada final: $it") }
                t.destAddress?.let { Text("Destino: $it") }
                if (t.startLat != null && t.startLon != null)
                    OutlinedButton({ openMap(ctx, t.startLat, t.startLon, "Início") }) { Text("Ver início no mapa") }
                if (t.endLat != null && t.endLon != null)
                    OutlinedButton({ openMap(ctx, t.endLat, t.endLon, "Fim") }) { Text("Ver fim no mapa") }
                HorizontalDivider()
                Text("Dados em bruto:", style = MaterialTheme.typography.bodySmall)
                Text(t.rawHex, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }
    )
}

@Composable
private fun LogScreen() {
    val ctx = LocalContext.current
    val log by Store.log.collectAsState()
    val state = rememberLazyListState()
    LaunchedEffect(log.size) { if (log.isNotEmpty()) state.scrollToItem(log.size - 1) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ Store.clearLog() }) { Text("Limpar") }
            Button({
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, log.joinToString("\n"))
                ctx.startActivity(Intent.createChooser(i, "Partilhar registo"))
            }) { Text("Partilhar") }
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), state = state) {
            items(log) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        }
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun SettingsScreen() {
    val ctx = LocalContext.current
    var vin by remember { mutableStateOf(Store.vin) }
    var saved by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("VIN do carro", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = vin,
            onValueChange = { vin = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(17); saved = false },
            label = { Text("17 caracteres") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.fillMaxWidth(),
        )
        Button({ Store.vin = vin; saved = true; CarLinkService.stop(ctx); CarLinkService.start(ctx) }, enabled = vin.length == 17) {
            Text(if (saved) "Guardado ✓" else "Guardar")
        }
        HorizontalDivider()
        Text("Funcionamento em segundo plano", style = MaterialTheme.typography.titleMedium)
        Text("Para o carro conseguir ligar-se mesmo com a app fechada, desative a otimização de bateria para esta app.")
        val pm = ctx.getSystemService(PowerManager::class.java)
        val ignoring = pm.isIgnoringBatteryOptimizations(ctx.packageName)
        Button({
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }, enabled = !ignoring) { Text(if (ignoring) "Já está desativada ✓" else "Desativar otimização de bateria") }
        HorizontalDivider()
        Text("Dados", style = MaterialTheme.typography.titleMedium)
        Button({
            val i = Intent(Intent.ACTION_SEND).setType("application/json")
                .putExtra(Intent.EXTRA_TEXT, Store.exportJson())
            ctx.startActivity(Intent.createChooser(i, "Exportar viagens"))
        }) { Text("Exportar viagens (JSON)") }
        Text("Corrigir datas das viagens guardadas (se o relógio do carro estava errado):")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ Store.shiftAllTrips(-1) }) { Text("−1 dia") }
            OutlinedButton({ Store.shiftAllTrips(1) }) { Text("+1 dia") }
        }
        OutlinedButton({ confirmDelete = true }) { Text("Apagar viagens guardadas no telemóvel") }
        Text("Nota: esta app nunca pede ao carro para apagar as viagens dele.", style = MaterialTheme.typography.bodySmall)
        Text("Versão ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        confirmButton = { TextButton({ Store.deleteAllTrips(); confirmDelete = false }) { Text("Apagar") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } },
        title = { Text("Apagar viagens?") },
        text = { Text("Apaga todas as viagens guardadas nesta app.") },
    )
}
