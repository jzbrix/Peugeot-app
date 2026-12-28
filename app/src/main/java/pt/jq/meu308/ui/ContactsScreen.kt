package pt.jq.meu308.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pt.jq.meu308.msg.Speaker
import java.text.Normalizer

data class PhoneNumber(val number: String, val label: String, val primary: Boolean = false)
data class Contact(val id: Long, val name: String, val starred: Boolean, val numbers: List<PhoneNumber>) {
    val norm = normalize(name)
}

private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").lowercase().trim()

private fun loadContacts(ctx: Context): List<Contact> {
    val res = mutableMapOf<Long, Contact>()
    val proj = arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED, Phone.IS_SUPER_PRIMARY)
    ctx.contentResolver.query(Phone.CONTENT_URI, proj, null, null, Phone.DISPLAY_NAME_PRIMARY + " ASC")?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1) ?: continue
            val num = c.getString(2) ?: continue
            val label = Phone.getTypeLabel(ctx.resources, c.getInt(3), c.getString(4)).toString()
            val old = res[id] ?: Contact(id, name, c.getInt(5) == 1, emptyList())
            val digits = num.filter { it.isDigit() }.takeLast(9)
            val primary = c.getInt(6) == 1
            val same = old.numbers.indexOfFirst { it.number.filter { ch -> ch.isDigit() }.takeLast(9) == digits }
            if (same < 0) res[id] = old.copy(numbers = old.numbers + PhoneNumber(num, label, primary))
            else if (primary) res[id] = old.copy(numbers = old.numbers.mapIndexed { i, n -> if (i == same) n.copy(primary = true) else n })
        }
    }
    // O número predefinido (escolhido nos Contactos do Android) fica sempre em primeiro.
    return res.values.map { it.copy(numbers = it.numbers.sortedByDescending { n -> n.primary }) }.sortedBy { it.norm }
}

/** Procura por nome: todas as palavras ditas têm de começar uma palavra do nome. */
private fun search(all: List<Contact>, query: String): List<Contact> {
    val q = normalize(query)
        .replace(Regex("^(ligar|liga|telefonar|telefona|chamar|chama)( para| a| ao| à| para o| para a)?\\s+"), "")
        .replace(Regex("^(o|a)\\s+"), "")
    if (q.isBlank()) return all
    val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
    return all.filter { c ->
        val nw = c.norm.split(Regex("[\\s.-]+"))
        words.all { w -> nw.any { it.startsWith(w) } }
    }.sortedWith(compareByDescending<Contact> { it.norm.startsWith(q) }.thenByDescending { it.starred }.thenBy { it.norm })
}

private fun call(ctx: Context, number: String) {
    // Fecha a voz da app antes de ligar, para não ficar uma chamada a mais no rádio.
    Speaker.stop()
    val canCall = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val i = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
    try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
        Toast.makeText(ctx, "Não foi possível ligar", Toast.LENGTH_SHORT).show()
    }
}

/** Chamada recente. */
data class RecentCall(val number: String, val name: String?, val type: Int, val date: Long)

private fun loadRecents(ctx: Context, contacts: List<Contact>): List<RecentCall> {
    val byDigits = contacts.flatMap { c -> c.numbers.map { it.number.filter(Char::isDigit).takeLast(9) to c.name } }.toMap()
    val out = mutableListOf<RecentCall>()
    val seen = mutableSetOf<String>()
    val proj = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE)
    ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, proj, null, null, CallLog.Calls.DATE + " DESC")?.use { c ->
        while (c.moveToNext() && out.size < 25) {
            val num = c.getString(0)?.takeIf { it.isNotBlank() } ?: continue
            val key = num.filter(Char::isDigit).takeLast(9)
            if (!seen.add(key)) continue
            val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: byDigits[key]
            out += RecentCall(num, name, c.getInt(2), c.getLong(3))
        }
    }
    return out
}

private fun has(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

/** Ecrã de telefone para o carro: recentes, favoritos, teclado numérico e teclado de letras grandes. */
@Composable
fun ContactsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var permTick by remember { mutableIntStateOf(0) }
    val granted = remember(permTick) { has(ctx, Manifest.permission.READ_CONTACTS) }
    val logGranted = remember(permTick) { has(ctx, Manifest.permission.READ_CALL_LOG) }
    var all by remember { mutableStateOf<List<Contact>?>(null) }
    var recents by remember { mutableStateOf<List<RecentCall>?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var letters by remember { mutableStateOf("") }
    var digits by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Contact?>(null) }
    var autoCall by remember { mutableStateOf<Pair<String, PhoneNumber>?>(null) }

    BackHandler { when { selected != null -> selected = null; autoCall != null -> autoCall = null; else -> onClose() } }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }
    LaunchedEffect(Unit) {
        val need = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG)
            .filter { !has(ctx, it) }
        if (need.isNotEmpty()) perms.launch(need.toTypedArray())
    }
    LaunchedEffect(granted, logGranted) {
        val c = if (granted) withContext(Dispatchers.IO) { try { loadContacts(ctx) } catch (_: Exception) { emptyList() } } else emptyList()
        all = c
        recents = if (logGranted) withContext(Dispatchers.IO) { try { loadRecents(ctx, c) } catch (_: Exception) { emptyList() } } else null
    }

    fun choose(c: Contact, fromVoice: Boolean) {
        val def = c.numbers.firstOrNull { it.primary }
        if (c.numbers.size == 1 || (fromVoice && def != null)) {
            // Por voz com número predefinido: liga logo para esse (pode cancelar nos 3 segundos).
            val n = def ?: c.numbers[0]
            if (fromVoice) { autoCall = c.name to n; Speaker.say(ctx, "A ligar a ${c.name}" + if (c.numbers.size > 1) ", ${n.label}" else "", noCall = true) }
            else call(ctx, n.number)
        } else {
            selected = c
            if (fromVoice) Speaker.say(ctx, "${c.name}. Escolha o número.", noCall = true)
        }
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val heard = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return@rememberLauncherForActivityResult
        val list = all ?: return@rememberLauncherForActivityResult
        val hit = heard.firstOrNull { search(list, it).isNotEmpty() } ?: heard.first()
        val found = search(list, hit)
        when {
            found.isEmpty() -> Speaker.say(ctx, "Não encontrei $hit", noCall = true)
            found.size == 1 -> choose(found[0], fromVoice = true)
            else -> { letters = normalize(hit).uppercase(); tab = 3; Speaker.say(ctx, "Encontrei ${found.size} contactos. Escolha no ecrã.", noCall = true) }
        }
    }
    fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "A quem quer ligar?")
        try { voice.launch(i) } catch (_: Exception) {
            Toast.makeText(ctx, "O reconhecimento de voz não está disponível.", Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.Asfalto).safeDrawingPadding().padding(16.dp)) {
        // Topo: voltar, título e microfone
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if (selected != null) selected = null else onClose() }, Modifier.size(56.dp)) {
                Icon(Icons.Filled.ArrowBack, "Voltar", tint = Palette.Giz, modifier = Modifier.size(30.dp))
            }
            Text("Telefonar", style = MaterialTheme.typography.headlineMedium, color = Palette.Giz, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(28.dp)).background(Palette.Ambar).clickable { listen() }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🎤", fontSize = 24.sp)
                Spacer(Modifier.width(8.dp))
                Text("Dizer nome", color = Palette.Asfalto, style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(12.dp))

        // Ligação automática depois de uma pesquisa por voz, com 3 segundos para cancelar.
        autoCall?.let { (name, n) ->
            var left by remember(n.number) { mutableIntStateOf(3) }
            LaunchedEffect(n.number) {
                while (left > 0) { delay(1000); left-- }
                autoCall = null
                call(ctx, n.number)
            }
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                Text("A ligar a", color = Palette.Nevoa, style = MaterialTheme.typography.titleMedium)
                Text(name, style = MaterialTheme.typography.displaySmall, color = Palette.Giz)
                Text("${n.label}  ${n.number}", color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
                Text("$left", style = MaterialTheme.typography.displayLarge, color = Palette.Ambar)
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { CallButton("Cancelar", primary = false) { autoCall = null; Speaker.stop() } }
                    Box(Modifier.weight(1f)) { CallButton("Ligar já", primary = true) { autoCall = null; call(ctx, n.number) } }
                }
            }
            return@Column
        }

        val sel = selected
        if (sel != null) {
            Text(sel.name, style = MaterialTheme.typography.displaySmall, color = Palette.Giz)
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                sel.numbers.forEach { n ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.PainelAlto)
                            .then(if (n.primary) Modifier.border(2.dp, Palette.Ambar, RoundedCornerShape(18.dp)) else Modifier)
                            .clickable { call(ctx, n.number) }.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Call, null, tint = Palette.Verde, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(n.label, style = MaterialTheme.typography.titleLarge, color = Palette.Giz)
                            Text(n.number, color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
                        }
                        if (n.primary) Text("Predefinido", color = Palette.Asfalto, style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Palette.Ambar).padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }
            return@Column
        }

        // Separadores grandes
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.Painel).padding(4.dp)) {
            listOf("Recentes", "Favoritos", "Teclado", "ABC").forEachIndexed { i, label ->
                Box(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (tab == i) Palette.Ambar else Color.Transparent).clickable { tab = i },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (tab == i) Palette.Asfalto else Palette.Giz, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (!granted && tab != 2) {
            Text("Para ver contactos e chamadas recentes, a app precisa de acesso.", color = Palette.Nevoa,
                style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            CallButton("Dar acesso", primary = true) {
                perms.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG))
            }
            return@Column
        }

        val list = all
        when (tab) {
            0 -> {
                val r = recents
                when {
                    !logGranted -> {
                        Text("Para mostrar as chamadas recentes, dê acesso ao registo de chamadas.", color = Palette.Nevoa,
                            style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(12.dp))
                        CallButton("Dar acesso", primary = true) { perms.launch(arrayOf(Manifest.permission.READ_CALL_LOG)) }
                    }
                    r == null -> Text("A carregar…", color = Palette.Nevoa)
                    r.isEmpty() -> Text("Sem chamadas recentes.", color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(r, key = { it.number + it.date }) { rc -> RecentRow(rc) { call(ctx, rc.number) } }
                    }
                }
            }
            1 -> {
                val favs = list.orEmpty().filter { it.starred }
                if (list == null) Text("A carregar contactos…", color = Palette.Nevoa)
                else if (favs.isEmpty()) Text("Ainda não tem favoritos. Marque contactos com estrela na app Contactos.",
                    color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
                else ContactList(favs) { choose(it, false) }
            }
            2 -> Dialpad(digits, onChange = { digits = it }, onCall = { if (digits.isNotBlank()) call(ctx, digits) })
            else -> {
                val found = if (letters.isBlank()) emptyList() else search(list.orEmpty(), letters)
                Box(
                    Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Painel)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(letters.ifEmpty { "Toque nas letras do nome" },
                        color = if (letters.isEmpty()) Palette.Nevoa else Palette.Giz,
                        style = if (letters.isEmpty()) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineSmall)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (letters.isNotBlank() && found.isEmpty())
                        Text("Nenhum contacto com esse nome.", color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
                    else ContactList(found.take(30)) { choose(it, false) }
                }
                Spacer(Modifier.height(10.dp))
                LetterPad(onKey = { letters += it }, onDelete = { letters = letters.dropLast(1) }, onClear = { letters = "" })
            }
        }
    }
}

@Composable
private fun ContactList(list: List<Contact>, onClick: (Contact) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { c ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.Painel)
                    .clickable { onClick(c) }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(c.name)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.titleLarge, color = Palette.Giz, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (c.numbers.size == 1) c.numbers[0].label
                        else "${c.numbers.size} números" + (c.numbers.firstOrNull { it.primary }?.let { " · predefinido: ${it.label}" } ?: ""),
                        color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
                }
                Icon(Icons.Filled.Call, "Ligar", tint = Palette.Verde, modifier = Modifier.size(30.dp))
            }
        }
    }
}

@Composable
private fun Avatar(name: String) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(Palette.PainelAlto), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Palette.Ambar)
    }
}

@Composable
private fun RecentRow(rc: RecentCall, onClick: () -> Unit) {
    val missed = rc.type == CallLog.Calls.MISSED_TYPE || rc.type == CallLog.Calls.REJECTED_TYPE
    val kind = when (rc.type) {
        CallLog.Calls.OUTGOING_TYPE -> "Efetuada"
        CallLog.Calls.INCOMING_TYPE -> "Recebida"
        else -> if (missed) "Não atendida" else "Chamada"
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.Painel)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(rc.name ?: "#")
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(rc.name ?: rc.number, style = MaterialTheme.typography.titleLarge,
                color = if (missed) Palette.Travao else Palette.Giz, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$kind, ${dayLabel(rc.date / 1000)} ${fmtTime(rc.date / 1000)}", color = Palette.Nevoa,
                style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        Icon(Icons.Filled.Call, "Ligar", tint = Palette.Verde, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun Dialpad(digits: String, onChange: (String) -> Unit, onCall: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Painel).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(digits.ifEmpty { "Número" }, color = if (digits.isEmpty()) Palette.Nevoa else Palette.Giz,
                fontSize = 34.sp, modifier = Modifier.weight(1f), maxLines = 1)
            if (digits.isNotEmpty()) Box(
                Modifier.size(56.dp).clip(CircleShape).clickable { onChange(digits.dropLast(1)) },
                contentAlignment = Alignment.Center,
            ) { Text("⌫", fontSize = 30.sp, color = Palette.Giz) }
        }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("*", "0", "+")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { k -> Key(k, 34.sp, Modifier.weight(1f).height(72.dp)) { onChange(digits + k) } }
            }
        }
        CallButton("Ligar", primary = true) { onCall() }
    }
}

@Composable
private fun LetterPad(onKey: (String) -> Unit, onDelete: () -> Unit, onClear: () -> Unit) {
    val rows = listOf("ABCDEF", "GHIJKL", "MNOPQR", "STUVWX", "YZ")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                r.forEach { ch -> Key(ch.toString(), 26.sp, Modifier.weight(1f).height(58.dp)) { onKey(ch.toString()) } }
                if (r.length < 6) {
                    Key("espaço", 18.sp, Modifier.weight(2f).height(58.dp)) { onKey(" ") }
                    Key("⌫", 26.sp, Modifier.weight(1f).height(58.dp)) { onDelete() }
                    Key("Limpar", 16.sp, Modifier.weight(1f).height(58.dp)) { onClear() }
                }
            }
        }
    }
}

@Composable
private fun Key(label: String, size: androidx.compose.ui.unit.TextUnit, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Palette.PainelAlto).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = size, color = Palette.Giz, maxLines = 1)
    }
}

@Composable
private fun CallButton(label: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(20.dp))
            .background(if (primary) Palette.Verde else Palette.PainelAlto).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Palette.Asfalto else Palette.Giz, style = MaterialTheme.typography.titleLarge)
    }
}
