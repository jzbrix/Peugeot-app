package pt.jq.meu308.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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

data class PhoneNumber(val number: String, val label: String)
data class Contact(val id: Long, val name: String, val starred: Boolean, val numbers: List<PhoneNumber>) {
    val norm = normalize(name)
}

private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").lowercase().trim()

private fun loadContacts(ctx: Context): List<Contact> {
    val res = mutableMapOf<Long, Contact>()
    val proj = arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED)
    ctx.contentResolver.query(Phone.CONTENT_URI, proj, null, null, Phone.DISPLAY_NAME_PRIMARY + " ASC")?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1) ?: continue
            val num = c.getString(2) ?: continue
            val label = Phone.getTypeLabel(ctx.resources, c.getInt(3), c.getString(4)).toString()
            val old = res[id] ?: Contact(id, name, c.getInt(5) == 1, emptyList())
            val digits = num.filter { it.isDigit() }.takeLast(9)
            if (old.numbers.none { it.number.filter { ch -> ch.isDigit() }.takeLast(9) == digits }) {
                res[id] = old.copy(numbers = old.numbers + PhoneNumber(num, label))
            }
        }
    }
    return res.values.sortedBy { it.norm }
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
    val canCall = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val i = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
    try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
        Toast.makeText(ctx, "Não foi possível ligar", Toast.LENGTH_SHORT).show()
    }
}

/** Ecrã de contactos para o carro: pesquisa por voz, favoritos e botões grandes. */
@Composable
fun ContactsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onClose() }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED)
    }
    var all by remember { mutableStateOf<List<Contact>?>(null) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Contact?>(null) }
    var autoCall by remember { mutableStateOf<Pair<Contact, PhoneNumber>?>(null) }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        granted = r[Manifest.permission.READ_CONTACTS] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(Unit) {
        val need = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
            .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) perms.launch(need.toTypedArray())
    }
    LaunchedEffect(granted) {
        if (granted) all = withContext(Dispatchers.IO) { try { loadContacts(ctx) } catch (_: Exception) { emptyList() } }
    }

    fun choose(c: Contact, fromVoice: Boolean) {
        if (c.numbers.size == 1) {
            if (fromVoice) { autoCall = c to c.numbers[0]; Speaker.say(ctx, "A ligar a ${c.name}") }
            else call(ctx, c.numbers[0].number)
        } else {
            selected = c
            if (fromVoice) Speaker.say(ctx, "${c.name}. Escolha o número.")
        }
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val heard = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return@rememberLauncherForActivityResult
        val list = all ?: return@rememberLauncherForActivityResult
        // Usa a primeira hipótese de reconhecimento que encontre contactos.
        val hit = heard.firstOrNull { search(list, it).isNotEmpty() } ?: heard.first()
        query = hit
        val found = search(list, hit)
        when {
            found.isEmpty() -> Speaker.say(ctx, "Não encontrei $hit")
            found.size == 1 -> choose(found[0], fromVoice = true)
            else -> Speaker.say(ctx, "Encontrei ${found.size} contactos. Escolha no ecrã.")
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if (selected != null) selected = null else onClose() }, Modifier.size(56.dp)) {
                Icon(Icons.Filled.ArrowBack, "Voltar", tint = Palette.Giz, modifier = Modifier.size(30.dp))
            }
            Text("Telefonar", style = MaterialTheme.typography.headlineMedium)
        }
        Spacer(Modifier.height(12.dp))

        // Ligação automática depois de uma pesquisa por voz, com 3 segundos para cancelar.
        autoCall?.let { (c, n) ->
            var left by remember(c.id) { mutableIntStateOf(3) }
            LaunchedEffect(c.id) {
                while (left > 0) { delay(1000); left-- }
                autoCall = null
                call(ctx, n.number)
            }
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                Text("A ligar a", color = Palette.Nevoa, style = MaterialTheme.typography.titleMedium)
                Text(c.name, style = MaterialTheme.typography.displaySmall, color = Palette.Giz)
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

        if (!granted) {
            Text("Para pesquisar contactos, a app precisa de acesso aos contactos.", color = Palette.Nevoa,
                style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            CallButton("Dar acesso aos contactos", primary = true) {
                perms.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE))
            }
            Spacer(Modifier.height(12.dp))
            CallButton("Abrir o marcador", primary = false) { Nav.openDialer(ctx) }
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
                            .clickable { call(ctx, n.number) }.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Call, null, tint = Palette.Verde, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(n.label, style = MaterialTheme.typography.titleLarge)
                            Text(n.number, color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            return@Column
        }

        // Botão grande de voz
        Row(
            Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(22.dp)).background(Palette.Ambar).clickable { listen() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Text("🎤", fontSize = 34.sp)
            Spacer(Modifier.width(12.dp))
            Text("Dizer o nome", color = Palette.Asfalto, style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Ou escreva o nome") },
            singleLine = true, textStyle = MaterialTheme.typography.titleLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        val list = all
        if (list == null) {
            Text("A carregar contactos…", color = Palette.Nevoa)
        } else {
            val shown = if (query.isBlank()) list.filter { it.starred }.ifEmpty { list } else search(list, query)
            if (query.isBlank() && list.any { it.starred }) {
                Text("Favoritos", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (shown.isEmpty()) Text("Nenhum contacto com esse nome.", color = Palette.Nevoa, style = MaterialTheme.typography.bodyLarge)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown.take(60), key = { it.id }) { c ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.Painel)
                            .clickable { choose(c, fromVoice = false) }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(52.dp).clip(CircleShape).background(Palette.PainelAlto), contentAlignment = Alignment.Center) {
                            Text(c.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Palette.Ambar)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (c.numbers.size == 1) c.numbers[0].label else "${c.numbers.size} números",
                                color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (c.starred) Icon(Icons.Filled.Star, null, tint = Palette.Ambar)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Filled.Call, "Ligar", tint = Palette.Verde, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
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
