package pt.jq.meu308.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.TextButton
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
fun CarModeScreen(onClose: () -> Unit, request: Pair<String, String>? = null, onRequestHandled: () -> Unit = {}, onBackToApp: () -> Unit = {}) {
    val ctx = LocalContext.current
    val status by Store.status.collectAsState()
    val trips by Store.trips.collectAsState()
    val sorted = trips.sortedByDescending { it.endDate }
    val last = sorted.firstOrNull()
    var openKey by remember { mutableStateOf<String?>(null) }
    var showContacts by remember { mutableStateOf(false) }
    var openAction by remember { mutableStateOf("open") }
    var fromAlert by remember { mutableStateOf(false) }
    LaunchedEffect(request) {
        if (request != null) {
            if (request.second == "contacts") { showContacts = true; openKey = null }
            else { showContacts = false; openKey = request.first; openAction = request.second; fromAlert = true }
            onRequestHandled()
        }
    }
    val phonePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pt.jq.meu308.bt.CarLinkService.refreshCalls()
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) micPerm.launch(android.Manifest.permission.RECORD_AUDIO)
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
            MessagesSection(onOpen = { openKey = it.key; openAction = "read"; fromAlert = false })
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
                        Text(prettyAddress(t.endAddress) ?: "Sem morada (%.4f, %.4f)".format(g.lat, g.lon),
                            style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    val convs by Messages.conversations.collectAsState()
    convs.firstOrNull { it.key == openKey }?.let { c -> ConversationDialog(c, openAction, onFinished = { if (fromAlert) { fromAlert = false; onBackToApp() } }) { openKey = null; openAction = "open" } }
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

/** Passos da conversa por voz. */
private enum class Step { ASK_LISTEN, READING, ASK_REPLY, DICTATE, CONFIRM, IDLE }

/**
 * Ver, ouvir e responder a uma conversa, tudo por voz (como o Android Auto) e com botões grandes:
 * "Tem uma mensagem de X. Quer ouvir?" → lê → "Quer responder?" → ouve e transcreve →
 * "Disse: … Quer enviar, corrigir ou cancelar?".
 */
@Composable
private fun ConversationDialog(c: Conversation, action: String = "open", onFinished: (sent: Boolean) -> Unit = {}, onDismiss: () -> Unit) =
    ConversationPanel(c, action, compact = false, onFinished = onFinished, onDismiss = onDismiss)

/** Conversa por voz; [compact] = painel pequeno no fundo do ecrã, com o Waze visível por cima. */
@Composable
fun ConversationPanel(
    c: Conversation, action: String = "open", compact: Boolean, onFinished: (sent: Boolean) -> Unit = {},
    /** Parar tudo (várias mensagens seguidas); sem isto, "parar" fecha só esta. */
    onStopAll: (() -> Unit)? = null,
    /** Dito antes de "Tem uma mensagem de…" (ex.: "Mensagem seguinte."). */
    intro: String? = null,
    /** Não fechar o canal de áudio no fim (quem chama trata disso: há mais mensagens a seguir). */
    keepAudio: Boolean = false,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val listener = remember { VoiceListener(ctx) }
    var step by remember { mutableStateOf(Step.IDLE) }
    var pending by remember { mutableStateOf<String?>(null) }
    var heard by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf("") }
    val canReply = c.reply != null
    // O carro desligou-se: a conversa acaba logo e não se fala mais (nada pela coluna do telemóvel).
    val carStatus by Store.status.collectAsState()
    LaunchedEffect(carStatus.connected) {
        if (!carStatus.connected) { listener.cancel(); listening = false; Speaker.stop(); (onStopAll ?: onDismiss)() }
    }

    fun end(sent: Boolean) {
        listener.cancel(); listening = false
        if (!keepAudio) Speaker.hold(ctx, false)
        onDismiss(); onFinished(sent)
    }
    fun stopAll() {
        listener.cancel(); listening = false; Speaker.stop()
        if (!keepAudio) Speaker.hold(ctx, false)
        (onStopAll ?: onDismiss)()
    }
    fun ask(text: String, onDone: () -> Unit) { prompt = text; listener.cancel(); listening = false; Speaker.say(ctx, text, onDone) }
    fun hear(onResult: (String?) -> Unit) {
        heard = ""; listening = true
        listener.listen(onPartial = { heard = it }) { r -> listening = false; if (r != null) heard = r; onResult(r) }
    }

    // Janela do Google como alternativa quando não há reconhecimento sem janela (ou sem permissão do microfone).
    val voiceIntent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) { pending = text; step = Step.CONFIRM; ask("Disse: $text. Quer enviar, corrigir ou cancelar?") {} }
    }

    lateinit var goConfirm: () -> Unit
    fun dictate(retry: Boolean = false) {
        step = Step.DICTATE; pending = null
        if (!listener.available) {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Resposta para ${c.title}")
            try { voiceIntent.launch(i) } catch (_: Exception) {
                Toast.makeText(ctx, "O reconhecimento de voz não está disponível neste telemóvel.", Toast.LENGTH_LONG).show()
            }
            return
        }
        ask(if (retry) "Não percebi. Diga outra vez a mensagem." else "Diga a sua mensagem.") {
            hear { r ->
                if (r.isNullOrBlank()) { if (!retry) dictate(retry = true) else ask("Não percebi. Pode usar os botões.") { step = Step.IDLE } }
                else { pending = r; goConfirm() }
            }
        }
    }
    fun send(text: String) {
        val ok = Messages.reply(ctx, c, text)
        Toast.makeText(ctx, if (ok) "Enviada para ${c.title}" else "Não foi possível enviar", Toast.LENGTH_SHORT).show()
        ask(if (ok) "Mensagem enviada." else "Não consegui enviar a mensagem.") { if (ok) end(true) else step = Step.IDLE }
    }
    fun confirmStep(retry: Boolean = false) {
        val p = pending ?: return
        step = Step.CONFIRM
        ask(if (retry) "Diga enviar, corrigir ou cancelar." else "Disse: $p. Quer enviar, corrigir ou cancelar?") {
            hear { r ->
                when (VoiceListener.confirm(r)) {
                    VoiceListener.Companion.Confirm.SEND -> send(p)
                    VoiceListener.Companion.Confirm.FIX -> dictate()
                    VoiceListener.Companion.Confirm.CANCEL -> ask("Mensagem cancelada.") { end(false) }
                    null -> if (!retry) confirmStep(retry = true) else ask("Pode escolher no ecrã.") {}
                }
            }
        }
    }
    goConfirm = { confirmStep() }

    fun askReply(retry: Boolean = false) {
        if (!canReply) { ask("Esta aplicação não deixa responder daqui.") { end(false) }; return }
        step = Step.ASK_REPLY
        ask(if (retry) "Diga sim ou não. Quer responder?" else "Quer responder?") {
            hear { r ->
                if (VoiceListener.stop(r)) { ask("Está bem.") { stopAll() }; return@hear }
                when (VoiceListener.yesNo(r)) {
                    true -> dictate()
                    false -> if (onStopAll != null) end(false) else ask("Está bem.") { end(false) }
                    null -> if (!retry) askReply(retry = true) else ask("Pode escolher no ecrã.") { step = Step.IDLE }
                }
            }
        }
    }
    fun read() {
        step = Step.READING
        Messages.markRead(c)
        ask(Messages.spokenText(c).substringAfter(". ")) { askReply() }
    }
    fun askListen(retry: Boolean = false) {
        step = Step.ASK_LISTEN
        val introText = if (c.isGroup) "Tem uma mensagem no grupo ${c.title}, no ${c.app}." else "Tem uma mensagem de ${c.title}, no ${c.app}."
        ask(if (retry) "Diga sim ou não. Quer ouvir?" else listOfNotNull(intro, "$introText Quer ouvir?").joinToString(" ")) {
            hear { r ->
                if (VoiceListener.stop(r)) { ask("Está bem.") { stopAll() }; return@hear }
                when (VoiceListener.yesNo(r)) {
                    true -> read()
                    false -> if (onStopAll != null) end(false) else ask("Está bem.") { end(false) }
                    null -> if (!retry) askListen(retry = true) else ask("Pode escolher no ecrã.") { step = Step.IDLE }
                }
            }
        }
    }

    // Arranque: abre o canal de chamada (microfone do carro) e começa a conversa.
    LaunchedEffect(c.key, action) {
        Speaker.hold(ctx, true)
        when (action) {
            "reply" -> if (canReply) dictate() else read()
            "read" -> read()
            else -> askListen()
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { listener.cancel(); if (!keepAudio) Speaker.hold(ctx, false) } }

    val body: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(if (compact) 8.dp else 12.dp).clip(RoundedCornerShape(24.dp)).background(Palette.Painel)
                .then(if (compact) Modifier.border(2.dp, Palette.Ambar, RoundedCornerShape(24.dp)) else Modifier)
                .padding(if (compact) 14.dp else 20.dp)
                .then(if (compact) Modifier else Modifier.verticalScroll(rememberScrollState())),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        ) {
            if (compact) {
                Text("${c.title}  ·  ${c.app}", style = MaterialTheme.typography.titleLarge, color = Palette.Giz,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (step != Step.ASK_LISTEN) c.messages.lastOrNull { !it.mine }?.let { m ->
                    Text(if (c.isGroup) "${m.sender}: ${m.text}" else m.text, color = Palette.Giz,
                        style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(c.title, style = MaterialTheme.typography.headlineSmall, color = Palette.Giz)
                Text(c.app, color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
                if (step != Step.ASK_LISTEN) c.messages.takeLast(4).forEach { m ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (m.mine) Palette.PainelAlto else Palette.Asfalto).padding(12.dp)) {
                        if (m.mine || c.isGroup) Text(m.sender, color = Palette.Ambar, style = MaterialTheme.typography.labelLarge)
                        Text(m.text, color = Palette.Giz, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            // O que a app está a dizer / a ouvir
            if (prompt.isNotEmpty() || listening) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.PainelAlto).padding(10.dp)) {
                    if (prompt.isNotEmpty() && !listening) Text("🔊 $prompt", color = Palette.Giz, style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (listening) Text("🎤 A ouvir… ${heard}", color = Palette.Verde, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            fun stopVoice() { listener.cancel(); listening = false; Speaker.stop(); Speaker.hold(ctx, true) }
            @Composable fun Buttons(vararg b: Triple<String, Boolean, () -> Unit>) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    b.forEach { (label, primary, action) -> Box(Modifier.weight(1f)) { BigButton(label, primary, action) } }
                }
            }
            val close = Triple("Fechar", false) { Speaker.stop(); end(false) }
            when (step) {
                Step.ASK_LISTEN -> if (onStopAll != null) Buttons(Triple("Ouvir", true) { stopVoice(); read() },
                    Triple("Seguinte", false) { Speaker.stop(); end(false) }, Triple("Parar", false) { stopAll() })
                else Buttons(Triple("Ouvir", true) { stopVoice(); read() }, Triple("Agora não", false) { Speaker.stop(); end(false) })
                Step.READING -> Buttons(Triple("Parar", false) { Speaker.stop(); end(false) })
                Step.ASK_REPLY -> if (onStopAll != null) Buttons(Triple("Responder", true) { stopVoice(); dictate() },
                    Triple("Seguinte", false) { Speaker.stop(); end(false) }, Triple("Parar", false) { stopAll() })
                else Buttons(Triple("Responder", true) { stopVoice(); dictate() }, Triple("Não", false) { Speaker.stop(); end(false) })
                Step.DICTATE -> Buttons(Triple("Cancelar", false) { Speaker.stop(); end(false) })
                Step.CONFIRM -> pending?.let { p ->
                    Text("\u201C$p\u201D", style = MaterialTheme.typography.titleLarge, color = Palette.Giz,
                        maxLines = if (compact) 3 else 10, overflow = TextOverflow.Ellipsis)
                    Buttons(Triple("Enviar", true) { stopVoice(); send(p) }, Triple("Corrigir", false) { stopVoice(); dictate() },
                        Triple("Cancelar", false) { Speaker.stop(); end(false) })
                }
                else -> {
                    if (canReply) Buttons(Triple("Ouvir", false) { stopVoice(); read() }, Triple("Responder", true) { stopVoice(); dictate() }, close)
                    else Buttons(Triple("Ouvir", false) { stopVoice(); read() }, close)
                    if (canReply) {
                        var quick by remember { mutableStateOf(!compact) }
                        if (quick) QUICK_REPLIES.forEach { q -> BigButton(q) { stopVoice(); send(q) } }
                        else TextButton({ quick = true }) { Text("Respostas rápidas", color = Palette.Ambar) }
                    } else Text("Esta app não permite responder a partir da notificação.", color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (compact) body()
    else Dialog(onDismissRequest = { Speaker.stop(); end(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) { body() }
}

@Composable
internal fun BigButton(label: String, primary: Boolean = false, onClick: () -> Unit) {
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
