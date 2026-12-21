package pt.jq.meu308.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pt.jq.meu308.data.Store
import pt.jq.meu308.data.liters

@Composable
fun FuelScreen() {
    val prices by Store.prices.collectAsState()
    val refuels by Store.refuels.collectAsState()
    val trips by Store.trips.collectAsState()
    val current = prices.lastOrNull()
    var input by remember(current) { mutableStateOf(current?.eurPerLiter?.let { fmtNum(it, 3) } ?: "") }
    var tank by remember { mutableStateOf(Store.tankLiters.toString()) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SectionTitle("Combustível")

        // Preço
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.Painel).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Preço do gasóleo", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6) },
                    suffix = { Text("€/L") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                val parsed = input.replace(',', '.').toDoubleOrNull()
                Button({ parsed?.let { Store.setPrice(it) } }, enabled = parsed != null && parsed > 0.3 && parsed < 5) {
                    Text("Guardar preço")
                }
            }
            Text(
                if (current == null) "Indique o preço que pagou no último abastecimento para ver quanto custa cada viagem."
                else "Em vigor desde ${fmtDateShort(current.since)}. Quando a app detetar um abastecimento, avisa-o para atualizar.",
                style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa,
            )
        }

        // Resumo
        val withKm = trips.filter { it.distanceKm > 0 }
        val km = withKm.sumOf { it.distanceKm }
        val liters = trips.sumOf { it.liters }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat(if (km > 1) fmtNum(liters / km * 100, 1) else "—", "consumo médio", unit = "L/100")
            Stat(fmtNum(liters, 1), "gastos no total", unit = "L")
            val cost = trips.mapNotNull { Store.costOf(it) }.takeIf { it.isNotEmpty() }?.sum()
            Stat(cost?.let { fmtNum(it, 2) } ?: "—", "custo total", unit = "€", accent = true)
        }

        // Abastecimentos
        SectionTitle("Abastecimentos")
        if (refuels.isEmpty()) {
            Text("Ainda nenhum. São detetados quando o nível do depósito sobe entre duas viagens.",
                color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
        }
        refuels.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(fmtDateShort(r.date), style = MaterialTheme.typography.bodyLarge)
                    Text("${r.fromPct}% para ${r.toPct}%", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("≈ ${fmtNum(r.liters)} L", style = Readout)
                    Store.priceAt(r.date)?.let {
                        Text("≈ ${fmtEur(it * r.liters)}", style = MaterialTheme.typography.labelMedium, color = Palette.Ambar)
                    }
                }
                IconButton({ Store.deleteRefuel(r) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Apagar abastecimento", tint = Palette.Nevoa)
                }
            }
        }

        // Depósito
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Capacidade do depósito", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = tank, onValueChange = { v -> tank = v.filter { it.isDigit() }.take(3); tank.toIntOrNull()?.let { if (it in 20..150) Store.tankLiters = it } },
                    suffix = { Text("L") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(140.dp),
                )
            }
            Text("Usada para estimar os litros de cada abastecimento. O 308 SW de 2015 tem 53 L.",
                style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
        }
        Spacer(Modifier.height(12.dp))
    }
}
