package pt.jq.meu308.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pt.jq.meu308.R
import pt.jq.meu308.data.Store
import kotlin.math.roundToInt

@Composable
fun CarModeScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val status by Store.status.collectAsState()
    val trips by Store.trips.collectAsState()
    val sorted = trips.sortedByDescending { it.endDate }
    val last = sorted.firstOrNull()

    // Destinos recentes: fins de viagem diferentes (≈100 m), sem contar onde o carro está agora.
    val here = last?.endPoint
    val recent = sorted.mapNotNull { t -> t.endPoint?.let { it to t } }
        .filter { (g, _) -> here == null || dist(g, here) > 0.3 }
        .distinctBy { (g, _) -> (g.lat * 1000).roundToInt() to (g.lon * 1000).roundToInt() }
        .take(4)

    Column(Modifier.fillMaxSize().background(Palette.Asfalto).safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Modo carro", style = MaterialTheme.typography.headlineMedium)
                val sim = status.headUnit == "Simulação"
                Text(
                    when { status.connected && sim -> "Ligado ao 308 (simulação)"; status.connected -> "Ligado ao 308"; else -> "Carro não ligado" },
                    color = if (status.connected) Palette.Verde else Palette.Nevoa, style = MaterialTheme.typography.bodyMedium,
                )
            }
            IconButton(onClose, Modifier.size(56.dp)) { Icon(Icons.Filled.Close, "Fechar", tint = Palette.Giz, modifier = Modifier.size(32.dp)) }
        }

        if (last != null) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                FuelGauge(last.fuelLevel, size = 64.dp)
                Stat(fmtNum(last.fuelAutonomy.toDouble()), "de autonomia", unit = "km", align = Alignment.CenterHorizontally)
                Stat(fmtNum(last.endKm), "km no total", align = Alignment.CenterHorizontally)
            }
        } else Spacer(Modifier.height(14.dp))

        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigTile("Casa", rememberVectorPainter(Icons.Filled.Home), Palette.Ambar, Palette.Asfalto) { Nav.navigateHome(ctx) }
            BigTile(Nav.appName, painterResource(R.drawable.ic_route), Palette.PainelAlto, Palette.Giz) { Nav.openNavApp(ctx) }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigTile("Música", rememberVectorPainter(Icons.Filled.PlayArrow), Palette.PainelAlto, Palette.Giz) { Nav.openMusic(ctx) }
            BigTile("Telefonar", rememberVectorPainter(Icons.Filled.Call), Palette.PainelAlto, Palette.Giz) { Nav.openDialer(ctx) }
        }

        if (recent.isNotEmpty()) {
            Text("Destinos recentes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recent.forEach { (g, t) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Painel)
                            .clickable { Nav.navigateTo(ctx, g) }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.LocationOn, null, tint = Palette.Ambar)
                        Spacer(Modifier.width(12.dp))
                        Text(prettyAddress(t.endAddress) ?: "%.4f, %.4f".format(g.lat, g.lon),
                            style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.BigTile(label: String, icon: Painter, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp)).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(8.dp))
            Text(label, color = fg, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** Distância aproximada em km. */
private fun dist(a: Geo, b: Geo): Double {
    val dLat = (a.lat - b.lat) * 111.0
    val dLon = (a.lon - b.lon) * 111.0 * Math.cos(Math.toRadians(a.lat))
    return Math.sqrt(dLat * dLat + dLon * dLon)
}
