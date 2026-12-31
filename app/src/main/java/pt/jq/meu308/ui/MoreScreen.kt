package pt.jq.meu308.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.jq.meu308.BuildConfig
import pt.jq.meu308.bt.CarLinkService
import pt.jq.meu308.data.Store
import java.io.ByteArrayOutputStream

private fun readPhoto(ctx: Context, uri: Uri): ByteArray? = try {
    val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: null
    bmp?.let {
        val scale = 1600f / maxOf(it.width, it.height)
        val b = if (scale < 1f) Bitmap.createScaledBitmap(it, (it.width * scale).toInt(), (it.height * scale).toInt(), true) else it
        ByteArrayOutputStream().also { o -> b.compress(Bitmap.CompressFormat.JPEG, 88, o) }.toByteArray()
    }
} catch (e: Exception) { null }

@SuppressLint("BatteryLife")
@Composable
fun MoreScreen() {
    val ctx = LocalContext.current
    var vin by remember { mutableStateOf(Store.vin) }
    var saved by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val photoVersion by Store.carPhotoVersion.collectAsState()
    val hasPhoto = remember(photoVersion) { Store.carPhotoFile().exists() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { readPhoto(ctx, it)?.let { bytes -> Store.setCarPhoto(bytes) } }
    }
    val log by Store.log.collectAsState()

    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionTitle("Definições")

        Text("Imagem do carro", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(if (hasPhoto) "Trocar foto" else "Usar uma foto minha")
            }
            if (hasPhoto) OutlinedButton({ Store.setCarPhoto(null) }) { Text("Voltar à silhueta") }
        }

        HorizontalDivider(color = Palette.PainelAlto)
        Text("VIN do carro", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = vin,
            onValueChange = { vin = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(17); saved = false },
            supportingText = { Text("${vin.length}/17 caracteres. Está no Documento Único (campo E) e na base do para-brisas.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.fillMaxWidth(),
        )
        Button({ Store.vin = vin; saved = true; CarLinkService.stop(ctx); CarLinkService.start(ctx) }, enabled = vin.length == 17) {
            Text(if (saved) "VIN guardado" else "Guardar VIN")
        }

        HorizontalDivider(color = Palette.PainelAlto)
        CarModeSettings()

        HorizontalDivider(color = Palette.PainelAlto)
        Text("Funcionamento em segundo plano", style = MaterialTheme.typography.titleMedium)
        Text("Para receber as viagens com a app fechada, desative a otimização de bateria para esta app.",
            color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
        val ignoring = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        Button({
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }, enabled = !ignoring) { Text(if (ignoring) "Otimização de bateria desativada" else "Desativar otimização de bateria") }

        var alwaysOn by remember { mutableStateOf(Store.alwaysOn) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Manter sempre à escuta", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (alwaysOn) "A notificação \"À espera do carro\" fica sempre visível."
                    else "A app só acorda quando o telemóvel se liga ao carro. A notificação desaparece quando o carro se desliga.",
                    color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(alwaysOn, {
                alwaysOn = it
                Store.alwaysOn = it
                if (it) CarLinkService.start(ctx)
                else if (!Store.status.value.connected) CarLinkService.stop(ctx)
            })
        }

        HorizontalDivider(color = Palette.PainelAlto)
        BackupSection()

        HorizontalDivider(color = Palette.PainelAlto)
        Text("Viagens guardadas", style = MaterialTheme.typography.titleMedium)
        Text("Se o relógio do carro estava errado, pode mover as datas de todas as viagens:",
            color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ Store.shiftAllTrips(-1) }) { Text("Menos 1 dia") }
            OutlinedButton({ Store.shiftAllTrips(1) }) { Text("Mais 1 dia") }
        }
        OutlinedButton({ confirmDelete = true }) { Text("Apagar viagens do telemóvel") }
        Text("A app nunca pede ao carro para apagar as viagens dele.", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)

        HorizontalDivider(color = Palette.PainelAlto)
        Text("Registo da ligação", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, log.joinToString("\n"))
                ctx.startActivity(Intent.createChooser(i, "Partilhar registo"))
            }) { Text("Partilhar registo") }
            OutlinedButton({ Store.clearLog() }) { Text("Limpar") }
        }
        Text(
            log.takeLast(60).joinToString("\n").ifEmpty { "Sem entradas." },
            fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 14.sp, color = Palette.Nevoa,
        )
        Text("Versão ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
        Spacer(Modifier.height(12.dp))
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        confirmButton = { TextButton({ Store.deleteAllTrips(); confirmDelete = false }) { Text("Apagar viagens") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } },
        title = { Text("Apagar as viagens do telemóvel?") },
        text = { Text("As viagens guardadas nesta app são apagadas. O carro não é afetado.") },
    )
}


@Composable
private fun CarModeSettings() {
    val ctx = LocalContext.current
    var nav by remember { mutableStateOf(Store.navApp) }
    var auto by remember { mutableStateOf(Store.carModeAuto) }
    var navAuto by remember { mutableStateOf(Store.navAuto) }
    var home by remember { mutableStateOf(Store.home) }
    val status by Store.status.collectAsState()
    val trips by Store.trips.collectAsState()
    // Atualiza o estado da permissão ao voltar das definições do Android.
    var overlayCheck by remember { mutableStateOf(0) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) overlayCheck++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val canOverlay = remember(overlayCheck) { Settings.canDrawOverlays(ctx) }

    Text("Modo carro", style = MaterialTheme.typography.titleMedium)
    Text("App de navegação", style = MaterialTheme.typography.bodyLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("waze" to "Waze", "google" to "Google Maps").forEach { (k, label) ->
            androidx.compose.material3.FilterChip(nav == k, { nav = k; Store.navApp = k }, label = { Text(label) })
        }
    }

    SwitchRow("Abrir o Modo carro ao ligar ao 308", "Quando o telemóvel se liga ao carro por Bluetooth.", auto) { auto = it; Store.carModeAuto = it }
    SwitchRow("Abrir também o ${if (nav == "waze") "Waze" else "Google Maps"}", "Abre a navegação logo a seguir ao Modo carro.", navAuto) { navAuto = it; Store.navAuto = it }
    var onlyUnlocked by remember { mutableStateOf(Store.onlyWhenUnlocked) }
    SwitchRow("Só abrir se o telemóvel estiver desbloqueado",
        "Com o telemóvel no bolso (bloqueado), não abre nada sozinho: fica só o botão flutuante.", onlyUnlocked) {
        onlyUnlocked = it; Store.onlyWhenUnlocked = it
    }

    if (!canOverlay) {
        Text("Para o Android deixar a app abrir sozinha, dê a permissão \"Mostrar sobre outras apps\". Sem ela, aparece só uma notificação para tocar.",
            color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
        OutlinedButton({
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        }) { Text("Permitir abrir sozinha") }
    } else {
        Text("A app pode abrir sozinha quando liga ao carro.", color = Palette.Verde, style = MaterialTheme.typography.bodySmall)
    }

    Text("Casa", style = MaterialTheme.typography.bodyLarge)
    Text(
        if (home.isNotEmpty()) "Definida (" + home.split(",").joinToString(", ") { it.take(7) } + ")"
        else if (nav == "waze") "Não definida — o botão Casa usa a Casa guardada no Waze."
        else "Não definida.",
        color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall,
    )
    val carHere = trips.maxByOrNull { it.endDate }?.endPoint
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ carHere?.let { val v = "${it.lat},${it.lon}"; Store.home = v; home = v } }, enabled = carHere != null) {
            Text("Casa = onde o carro está")
        }
        if (home.isNotEmpty()) TextButton({ Store.home = ""; home = "" }) { Text("Apagar") }
    }

    var returnNav by remember { mutableStateOf(Store.returnToNav) }
    SwitchRow("Voltar ao ${if (nav == "waze") "Waze" else "Google Maps"} depois de uma chamada",
        "Se estava a navegar, a navegação volta a abrir quando a chamada termina. Precisa da permissão \"Telefone\".", returnNav) {
        returnNav = it; Store.returnToNav = it
    }

    var vol by remember { mutableStateOf(Store.speakerVolume) }
    SwitchRow("Subir o volume da coluna do telemóvel ao ligar ao carro",
        "Para o Waze a falar pela coluna do telemóvel. Só sobe, nunca baixa.", vol > 0) {
        vol = if (it) 80 else 0; Store.speakerVolume = vol
    }
    if (vol > 0) {
        Text("Volume: $vol%", style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.Slider(
            value = vol.toFloat(), onValueChange = { vol = (it / 5).toInt() * 5 },
            onValueChangeFinished = { Store.speakerVolume = vol.coerceAtLeast(5) },
            valueRange = 5f..100f,
        )
    }

    var volOff by remember { mutableStateOf(Store.speakerVolumeOff) }
    SwitchRow("Baixar o volume da coluna do telemóvel ao sair do carro",
        "Quando o telemóvel se desliga do carro. Só baixa, nunca sobe.", volOff > 0) {
        volOff = if (it) 20 else 0; Store.speakerVolumeOff = volOff
    }
    if (volOff > 0) {
        Text("Volume ao sair: $volOff%", style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.Slider(
            value = volOff.toFloat(), onValueChange = { volOff = (it / 5).toInt() * 5 },
            onValueChangeFinished = { Store.speakerVolumeOff = volOff.coerceAtLeast(5) },
            valueRange = 5f..100f,
        )
    }

    var card by remember { mutableStateOf(Store.messageCard) }
    SwitchRow("Aviso grande quando chega uma mensagem",
        "Desligado: aparece só o número de mensagens novas no botão flutuante.", card) { card = it; Store.messageCard = it }

    var bubble by remember { mutableStateOf(Store.bubble) }
    SwitchRow("Botão flutuante do Modo carro", "Por cima do Waze enquanto está ligado ao carro: em cima o carro (atalhos), em baixo as mensagens novas. Pode arrastá-lo.", bubble) {
        bubble = it; Store.bubble = it; CarLinkService.refreshBubble()
    }

    Text("Mensagens (SMS e WhatsApp)", style = MaterialTheme.typography.bodyLarge)
    val msgAccess = remember(overlayCheck) { pt.jq.meu308.msg.Messages.hasAccess(ctx) }
    if (msgAccess) {
        Text("Acesso às mensagens ativo. As mensagens ficam só em memória e não são guardadas.", color = Palette.Verde, style = MaterialTheme.typography.bodySmall)
    } else {
        Text("Para ler e responder no Modo carro, dê à app o \"Acesso a notificações\". Se a opção aparecer bloqueada (\"Definição restrita\"), vá a Definições do Android → Apps → Meu 308 → menu ⋮ → \"Permitir definições restritas\" e tente de novo.",
            color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Dar acesso") }
            TextButton({
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }) { Text("Info da app") }
        }
    }
    Text("Voz das mensagens", style = MaterialTheme.typography.bodyLarge)
    var voice by remember { mutableStateOf(Store.voiceOutput) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("call" to "Carro (chamada)", "phone" to "Telemóvel", "media" to "Bluetooth").forEach { (k, l) ->
            androidx.compose.material3.FilterChip(voice == k, { voice = k; Store.voiceOutput = k }, label = { Text(l) })
        }
    }
    Text(when (voice) {
        "call" -> "Ouve-se nas colunas do carro como uma chamada, com qualquer fonte do rádio. A música é cortada enquanto fala."
        "phone" -> "Ouve-se pela coluna do telemóvel, como o Waze."
        else -> "Pelo Bluetooth de música: só se ouve com a fonte \"Bluetooth\" no rádio."
    }, color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ pt.jq.meu308.msg.Speaker.say(ctx, "Olá. Esta é a voz das mensagens do Meu 308.", test = true) }) { Text("Testar a voz") }

    var readAloud by remember { mutableStateOf(Store.readAloud) }
    SwitchRow("Ler logo em voz alta, sem esperar", "Desligado: aparece um aviso por cima do Waze e escolhe Ouvir ou Responder. Só com o carro ligado.", readAloud) {
        readAloud = it; Store.readAloud = it
    }

    var tripNotif by remember { mutableStateOf(Store.tripNotifications) }
    SwitchRow("Avisar quando termina uma viagem", "Notificação com os km de cada viagem.", tripNotif) {
        tripNotif = it; Store.tripNotifications = it
    }
    var closeOff by remember { mutableStateOf(Store.closeOnDisconnect) }
    SwitchRow("Fechar a app ao desligar o carro", "Fecha o Modo carro e a app 15 segundos depois de o carro se desligar.", closeOff) {
        closeOff = it; Store.closeOnDisconnect = it
    }

    val simulating = status.connected && status.headUnit == "Simulação"
    Button({ if (simulating) CarLinkService.endSimulation(ctx) else CarLinkService.simulate(ctx) }) {
        Text(if (simulating) "Terminar simulação" else "Simular ligação ao carro")
    }
    Text("O carro \"liga-se\" 5 segundos depois de tocar. Vá para o ecrã inicial do telemóvel para ver o Modo carro a abrir sozinho. A simulação termina ao fim de 3 minutos.",
        color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChange)
    }
}

/** Exportar / importar todos os dados e cópia automática para um ficheiro no Google Drive. */
@Composable
private fun BackupSection() {
    val ctx = LocalContext.current
    val last by Store.lastBackup.collectAsState()
    var uri by remember { mutableStateOf(Store.backupUri) }
    var msg by remember { mutableStateOf<String?>(null) }
    val stamp = { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) msg = try {
            ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(Store.exportAll().toByteArray()) }; "Dados exportados."
        } catch (e: Exception) { "Não foi possível exportar: ${e.message}" }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) msg = try {
            Store.importAll(ctx.contentResolver.openInputStream(u)!!.use { it.readBytes().decodeToString() })
        } catch (e: Exception) { "Ficheiro inválido: ${e.message}" }
    }
    val chooseAuto = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: Exception) {}
            Store.backupUri = u.toString(); uri = u.toString()
            Thread { val ok = Store.backupNow(); msg = if (ok) "Cópia automática ligada." else "Não consegui escrever no ficheiro: ${Store.lastBackupError}" }.start()
        }
    }

    Text("Cópia de segurança", style = MaterialTheme.typography.titleMedium)
    Text("Viagens, abastecimentos, preços e definições.", color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ exportTo.launch("meu308-${stamp()}.json") }) { Text("Exportar tudo") }
        OutlinedButton({ importFrom.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Importar") }
    }

    Text("Cópia automática no Google Drive", style = MaterialTheme.typography.titleSmall)
    if (uri.isEmpty()) {
        Text("Escolha \"Drive\" no ecrã que vai abrir (menu ☰ do canto) e uma pasta. A app atualiza esse ficheiro sempre que chegam viagens ou muda um abastecimento.",
            color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
        Button({ chooseAuto.launch("meu308-copia.json") }) { Text("Ligar cópia automática") }
    } else {
        Text(
            if (last > 0) "Última cópia: ${fmtDateShort(last)}" + (Store.lastBackupError?.let { "\nÚltima tentativa falhou: $it" } ?: "")
            else "Ainda sem cópia.",
            color = if (Store.lastBackupError != null) Palette.Ambar else Palette.Nevoa, style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ Thread { msg = if (Store.backupNow()) "Cópia feita." else "Falhou: ${Store.lastBackupError}" }.start() }) { Text("Copiar agora") }
            TextButton({ Store.backupUri = ""; uri = "" }) { Text("Desligar") }
        }
    }
    msg?.let { Text(it, color = Palette.Ambar, style = MaterialTheme.typography.bodyMedium) }
}
