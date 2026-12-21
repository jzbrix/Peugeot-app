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
import androidx.compose.foundation.layout.fillMaxWidth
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

    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("308 SW", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            StatusPill(status.connected, status.serviceRunning)
        }

        CarHero(Modifier.padding(top = 8.dp))

        if (Store.vin.length != 17) {
            Text(
                "Falta o VIN do carro. Toque aqui para o configurar.",
                color = Palette.Asfalto, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Palette.Ambar).clickable { goMore() }.padding(16.dp),
            )
        }

        if (last == null) {
            Text(
                "Ainda não há viagens. Ligue o Bluetooth e conduza: a viagem aparece aqui quando desligar o carro.",
                style = MaterialTheme.typography.bodyLarge, color = Palette.Nevoa,
                modifier = Modifier.padding(20.dp),
            )
            return@Column
        }

        // Conta-quilómetros
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmtNum(last.endKm), style = MaterialTheme.typography.displayLarge)
                Text(" km", style = MaterialTheme.typography.titleLarge, color = Palette.Nevoa, modifier = Modifier.padding(bottom = 10.dp))
            }
            val updated = status.lastContact ?: (last.endDate * 1000)
            Text("Atualizado ${timeAgo(updated)}", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
        }

        // Mostradores
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FuelGauge(last.fuelLevel)
            VDivider(56.dp)
            Stat(fmtNum(last.fuelAutonomy.toDouble()), "de autonomia", unit = "km", align = Alignment.CenterHorizontally)
            VDivider(56.dp)
            val service = if (last.maintenanceKm >= 0) fmtNum(last.maintenanceKm.toDouble()) else "—"
            Stat(service, if (last.maintenancePassed) "revisão em atraso" else "até à revisão", unit = "km",
                accent = last.maintenancePassed, align = Alignment.CenterHorizontally)
        }

        // Onde ficou
        val end = last.endPoint
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Onde ficou")
            if (end != null) {
                prettyAddress(last.endAddress)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(20.dp))) {
                    TripMap(end, Modifier.fillMaxWidth().height(220.dp))
                    Text("© OpenStreetMap © CARTO", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({ navigate(ctx, end) }) { Text("Ir até ao carro") }
                    TextButton({ openTrip(last) }) { Text("Ver a última viagem") }
                }
            } else {
                Text("O carro não enviou a posição na última viagem.", color = Palette.Nevoa)
            }
        }

        // Este mês
        val now = System.currentTimeMillis() / 1000
        val month = trips.filter { monthKey(it.startDate) == monthKey(now) }
        if (month.isNotEmpty()) {
            val km = month.sumOf { it.distanceKm.coerceAtLeast(0.0) }
            val liters = month.sumOf { it.liters }
            val cost = if (prices.isEmpty()) null else month.sumOf { Store.costOf(it) ?: 0.0 }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SectionTitle(fmtMonth(now))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat(fmtNum(km, 1), "${month.size} viagens", unit = "km")
                    Stat(if (km > 1) fmtNum(liters / km * 100, 1) else "—", "consumo médio", unit = "L/100")
                    Stat(cost?.let { fmtNum(it, 2) } ?: "—", if (cost == null) "indique o preço" else "em combustível",
                        unit = "€", accent = true)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

fun navigate(ctx: Context, p: Geo) {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(O%20meu%20carro)"))
    try { ctx.startActivity(i) } catch (_: Exception) {}
}
