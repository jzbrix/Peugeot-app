package pt.jq.meu308.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.jq.meu308.data.Store
import pt.jq.meu308.data.liters
import pt.jq.meu308.protocol.Trip

@Composable
fun HomeScreen(openTrip: (Trip) -> Unit, goMore: () -> Unit) {
    val ctx = LocalContext.current
    val status by Store.status.collectAsState()
    val trips by Store.trips.collectAsState()
    val prices by Store.prices.collectAsState()
    val last = trips.maxByOrNull { it.endDate }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("308 SW", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton({ ctx.startActivity(Intent(ctx, pt.jq.meu308.CarModeActivity::class.java)) }) { Text("Modo carro") }
            StatusPill(status.connected, status.serviceRunning)
        }

        if (Store.vin.length != 17) {
            Text(
                "Falta o VIN do carro. Toque aqui para o configurar.",
                color = Palette.Asfalto, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Palette.Ambar).clickable { goMore() }.padding(16.dp),
            )
        }

        if (last == null) {
            CarHero(Modifier.padding(20.dp))
            Text(
                "Ainda não há viagens. Ligue o Bluetooth e conduza: a viagem aparece aqui quando desligar o carro.",
                style = MaterialTheme.typography.bodyLarge, color = Palette.Nevoa,
                modifier = Modifier.padding(20.dp),
            )
            return@Column
        }

        // Foto pequena ao lado do conta-quilómetros
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarHero(Modifier.width(150.dp), compact = true)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(fmtNum(last.endKm), style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp, lineHeight = 48.sp))
                Text("km no total", style = MaterialTheme.typography.bodyMedium, color = Palette.Nevoa)
                val updated = status.lastContact ?: (last.endDate * 1000)
                Text("Atualizado ${timeAgo(updated)}", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
            }
        }

        // Mostradores
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FuelGauge(last.fuelLevel, size = 72.dp)
            VDivider(44.dp)
            Stat(fmtNum(last.fuelAutonomy.toDouble()), "de autonomia", unit = "km", align = Alignment.CenterHorizontally)
            VDivider(44.dp)
            val service = if (last.maintenanceKm >= 0) fmtNum(last.maintenanceKm.toDouble()) else "—"
            Stat(service, if (last.maintenancePassed) "revisão em atraso" else "até à revisão", unit = "km",
                accent = last.maintenancePassed, align = Alignment.CenterHorizontally)
        }

        // Onde ficou: o mapa ocupa o espaço que sobra
        val end = last.endPoint
        Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("Onde ficou")
                    prettyAddress(last.endAddress)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Nevoa, maxLines = 1)
                    }
                }
                if (end != null) TextButton({ navigate(ctx, end) }) { Text("Ir até lá") }
            }
            Spacer(Modifier.height(8.dp))
            if (end != null) {
                Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp).clip(RoundedCornerShape(20.dp)).clickable { openInMaps(ctx, end) }) {
                    TripMap(end, Modifier.fillMaxSize())
                    // Camada transparente: tocar em qualquer ponto do mapa abre o Google Maps.
                    Box(Modifier.matchParentSize().clickable { openInMaps(ctx, end) })
                    if (!hasGoogleMaps) Text("© OpenStreetMap", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp))
                }
            } else {
                Text("O carro não enviou a posição na última viagem.", color = Palette.Nevoa)
            }
        }

        // Este mês
        val now = System.currentTimeMillis() / 1000
        val month = trips.filter { monthKey(it.startDate) == monthKey(now) }
        val km = month.sumOf { it.distanceKm.coerceAtLeast(0.0) }
        val liters = month.sumOf { it.liters }
        val cost = if (prices.isEmpty()) null else month.sumOf { Store.costOf(it) ?: 0.0 }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Stat(fmtNum(km, 1), "km em ${fmtMonthShort(now)}", unit = "km")
            Stat(if (km > 1) fmtNum(liters / km * 100, 1) else "—", "consumo médio", unit = "L/100")
            Stat(cost?.let { fmtNum(it, 2) } ?: "—", if (cost == null) "indique o preço" else "em combustível",
                unit = "€", accent = true)
        }
    }
}

fun navigate(ctx: Context, p: Geo) = Nav.navigateTo(ctx, p, "O meu carro")
