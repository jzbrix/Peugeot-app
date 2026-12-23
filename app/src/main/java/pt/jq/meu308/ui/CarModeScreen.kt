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
import android.content.Intent
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import pt.jq.meu308.R
import pt.jq.meu308.msg.Conversation
import pt.jq.meu308.msg.Messages
import pt.jq.meu308.msg.Speaker
import pt.jq.meu308.data.Store
import kotlin.math.roundToInt

@Composable
fun CarModeScreen(onClose: () -> Unit, request: Pair<String, String>? = null, onRequestHandled: () -> Unit = {}) {
    val ctx = LocalContext.current
    val status by Store.status.collectAsState()
    val trips by Store.trips.collectAsState()
    val sorted = trips.sortedByDescending { it.endDate }
    val last = sorted.firstOrNull()
    var openKey by remember { mutableStateOf<String?>(null) }
    var showContacts by remember { mutableStateOf(false) }
    var openAction by remember { mutableStateOf("open") }
    LaunchedEffect(request) {
        if (request != null) { showContacts = false; openKey = request.first; openAction = request.second; onRequestHandled() }
    }
    val phonePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pt.jq.meu308.bt.CarLinkService.refreshCalls()
    }
    LaunchedEffect(Unit) {
        if (Store.returnToNav && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_PHONE_STATE)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) phonePerm.launch(android.Manifest.permission.READ_PHONE_STATE)
    }
    if (showContacts) { ContactsScreen(onClose = { showContacts = false }); return }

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
            BigTile("Telefonar", rememberVectorPainter(Icons.Filled.Call), Palette.PainelAlto, Palette.Giz) { showContacts = true }
        }

        Column(
            Modifier.weight(1.3f).padding(top = 14.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MessagesSection(onOpen = { openKey = it.key })
            if (recent.isNotEmpty()) {
                Text("Destinos recentes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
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

    val convs by Messages.conversations.collectAsState()
    convs.firstOrNull { it.key == openKey }?.let { c -> ConversationDialog(c, openAction) { openKey = null; openAction = "open" } }
}

@Composable
private fun MessagesSection(onOpen: (Conversation) -> Unit) {
    val ctx = LocalContext.current
    val convs by Messages.conversations.collectAsState()
    var access by remember { mutableStateOf(Messages.hasAccess(ctx)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) access = Messages.hasAccess(ctx) }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val now = System.currentTimeMillis()
    val recent = convs.filter { now - it.updated < 3 * 3600_000L }.take(3)

    Text("Mensagens", style = MaterialTheme.typography.titleMedium)
    when {
        !access -> Text(
            "Toque para ativar a leitura de SMS e WhatsApp.",
            color = Palette.Asfalto, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Ambar)
                .clickable { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.padding(16.dp),
        )
        recent.isEmpty() -> Text("Sem mensagens novas.", color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
        else -> recent.forEach { c ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Painel)
                    .clickable { onOpen(c) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (c.unread) Palette.Ambar else Color.Transparent))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                        Text("${c.app}, ${fmtTime(c.updated / 1000)}", color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(c.messages.lastOrNull()?.let { if (it.mine) "Eu: ${it.text}" else it.text } ?: "",
                        color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val QUICK_REPLIES = listOf(
    "Estou a conduzir, respondo daqui a pouco.",
    "Já estou a caminho.",
    "Ok 👍",
)

/** Ver, ouvir e responder a uma conversa, com botões grandes. */
@Composable
private fun ConversationDialog(c: Conversation, action: String = "open", onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<String?>(null) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) {
            pending = text
            Speaker.say(ctx, "Vou enviar: $text. Toque em enviar para confirmar.")
        }
    }
    fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Resposta para ${c.title}")
        try { voice.launch(i) } catch (_: Exception) {
            Toast.makeText(ctx, "O reconhecimento de voz não está disponível neste telemóvel.", Toast.LENGTH_LONG).show()
        }
    }
    fun send(text: String) {
        val ok = Messages.reply(ctx, c, text)
        Speaker.say(ctx, if (ok) "Mensagem enviada." else "Não consegui enviar a mensagem.")
        Toast.makeText(ctx, if (ok) "Enviada para ${c.title}" else "Não foi possível enviar", Toast.LENGTH_SHORT).show()
        if (ok) onDismiss()
    }
    fun readAloud() {
        val unread = c.messages.filter { !it.mine }.takeLast(3)
        Speaker.say(ctx, "Mensagem de ${c.title}. " + unread.joinToString(". ") { if (c.isGroup) "${it.sender} diz: ${it.text}" else it.text })
    }
    LaunchedEffect(c.key, action) {
        when {
            action == "reply" && c.reply != null -> { Messages.markRead(c); listen() }
            action == "read" -> { Messages.markRead(c); readAloud() }
            c.unread -> { Messages.markRead(c); if (!c.spoken) readAloud() }
        }
    }

    Dialog(onDismissRequest = { Speaker.stop(); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(24.dp)).background(Palette.Painel)
                .padding(20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(c.title, style = MaterialTheme.typography.headlineSmall, color = Palette.Giz)
            Text(c.app, color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
            c.messages.takeLast(4).forEach { m ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (m.mine) Palette.PainelAlto else Palette.Asfalto).padding(12.dp)) {
                    if (m.mine || c.isGroup) Text(m.sender, color = Palette.Ambar, style = MaterialTheme.typography.labelLarge)
                    Text(m.text, color = Palette.Giz, style = MaterialTheme.typography.bodyLarge)
                }
            }

            val p = pending
            if (p != null) {
                Text("Enviar a ${c.title}:", color = Palette.Nevoa)
                Text("\u201C$p\u201D", style = MaterialTheme.typography.titleLarge, color = Palette.Giz)
                BigButton("Enviar", primary = true) { send(p) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { BigButton("Repetir") { pending = null; listen() } }
                    Box(Modifier.weight(1f)) { BigButton("Cancelar") { pending = null } }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { BigButton("Ouvir") { readAloud() } }
                    if (c.reply != null) Box(Modifier.weight(1.4f)) { BigButton("Responder por voz", primary = true) { Speaker.stop(); listen() } }
                }
                if (c.reply != null) {
                    QUICK_REPLIES.forEach { q -> BigButton(q) { send(q) } }
                } else {
                    Text("Esta app não permite responder a partir da notificação.", color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
                }
                BigButton("Fechar") { Speaker.stop(); onDismiss() }
            }
        }
    }
}

@Composable
private fun BigButton(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (primary) Palette.Ambar else Palette.PainelAlto)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Palette.Asfalto else Palette.Giz, style = MaterialTheme.typography.titleMedium)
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
