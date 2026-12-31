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
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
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
import pt.jq.meu308.data.Refuel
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
    var editing by remember { mutableStateOf<Refuel?>(null) }
    editing?.let { r -> RefuelPriceDialog(r) { editing = null } }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SectionTitle("Combustível")

        // Abastecimento recente ainda sem preço: pergunta logo.
        val now = System.currentTimeMillis() / 1000
        refuels.firstOrNull { it.price == null && now - it.date < 14 * 86400 }?.let { r ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.Ambar).clickable { editing = r }.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Abasteceu a ${fmtDateShort(r.date)}", style = MaterialTheme.typography.titleMedium, color = Palette.Asfalto)
                Text("Cerca de ${fmtNum(r.liters)} L (${r.fromPct}% → ${r.toPct}%). Toque para confirmar os litros e o preço.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Asfalto)
            }
        }

        // Preço
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.Painel).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Preço atual do gasóleo", style = MaterialTheme.typography.titleMedium)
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
                else "Em vigor desde ${fmtDateShort(current.since)}. Em cada abastecimento pode indicar o preço que pagou (toque nele, em baixo).",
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
            Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable { editing = r }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(fmtDateShort(r.date), style = MaterialTheme.typography.bodyLarge)
                    Text("${r.fromPct}% para ${r.toPct}%", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
                    val paid = Store.paidAt(r)
                    Text(
                        when {
                            r.price != null -> "Pagou ${fmtNum(r.price, 3)} €/L · alterar"
                            paid != null -> "${fmtNum(paid, 3)} €/L (por confirmar) · indicar preço"
                            else -> "Indicar o preço pago"
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (r.price != null) Palette.Nevoa else Palette.Ambar,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text((if (r.price != null) "" else "≈ ") + "${fmtNum(r.liters, 1)} L", style = Readout)
                    Store.paidAt(r)?.let {
                        Text((if (r.price != null) "" else "≈ ") + fmtEur(it * r.liters), style = MaterialTheme.typography.labelMedium, color = Palette.Ambar)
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
        Text("O custo de cada viagem usa o preço do gasóleo que está no depósito: em cada abastecimento, a app mistura o que lá havia com o que entrou, ao preço que pagou.",
            style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
        Spacer(Modifier.height(12.dp))
    }
}

/**
 * Litros, preço por litro e total de um abastecimento. Os litros vêm do nível do depósito e podem ser corrigidos.
 * Mudar litros ou total recalcula sempre o €/L; mudar o €/L recalcula o total.
 */
@Composable
private fun RefuelPriceDialog(r: Refuel, onClose: () -> Unit) {
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    fun clean(s: String) = s.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(7)
    val p0 = Store.paidAt(r)
    var liters by remember { mutableStateOf(fmtNum(r.liters, 2)) }
    var price by remember { mutableStateOf(p0?.let { fmtNum(it, 3) } ?: "") }
    var total by remember { mutableStateOf(p0?.let { fmtNum(it * r.liters, 2) } ?: "") }
    val l = num(liters); val p = num(price)
    val ok = l != null && l > 0.5 && l < 150 && p != null && p > 0.3 && p < 5
    val est = Store.estimatedLiters(r)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Abastecimento de ${fmtDateShort(r.date)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = liters, label = { Text("Litros") }, suffix = { Text("L") }, singleLine = true,
                    onValueChange = { v -> liters = clean(v); val nl = num(liters); val nt = num(total); val np = num(price)
                        // O preço por litro é sempre o que se calcula (é o total do talão que manda).
                        if (nl != null && nl > 0 && nt != null) price = fmtNum(nt / nl, 3)
                        else if (nl != null && np != null) total = fmtNum(nl * np, 2) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = { Text("Pelo nível do depósito (${r.fromPct}% → ${r.toPct}%): ≈ ${fmtNum(est, 1)} L") },
                )
                OutlinedTextField(
                    value = price, label = { Text("Preço por litro") }, suffix = { Text("€/L") }, singleLine = true,
                    onValueChange = { v -> price = clean(v); val nl = num(liters); val np = num(price)
                        if (nl != null && np != null) total = fmtNum(nl * np, 2) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = total, label = { Text("Total pago") }, suffix = { Text("€") }, singleLine = true,
                    onValueChange = { v -> total = clean(v); val nl = num(liters); val nt = num(total)
                        if (nl != null && nl > 0 && nt != null) price = fmtNum(nt / nl, 3) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text("As viagens a partir deste abastecimento contam com este preço, misturado com o gasóleo que já estava no depósito.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
            }
        },
        confirmButton = { TextButton({ Store.setRefuel(r, l!!, p!!); onClose() }, enabled = ok) { Text("Guardar") } },
        dismissButton = { TextButton(onClose) { Text("Cancelar") } },
    )
}
