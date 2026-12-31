package pt.jq.meu308

import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pt.jq.meu308.data.Store
import pt.jq.meu308.msg.Messages
import pt.jq.meu308.ui.ConversationPanel
import pt.jq.meu308.ui.Meu308Theme
import pt.jq.meu308.ui.Palette

/**
 * Painel pequeno no fundo do ecrã para ouvir e responder a uma mensagem, com o Waze visível por cima.
 * É uma janela da app (e não só um desenho por cima) porque o Android só deixa usar o microfone a quem está à frente.
 */
class VoiceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        // Toques fora do painel vão para o Waze.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val created = System.currentTimeMillis()
        lifecycleScope.launch { Store.closeEvent.collect { t -> if (t > created) finish() } }

        // Recriada pelo Android (ex.: depois de a app ser fechada): não recomeça a conversa sozinha.
        if (savedInstanceState != null || !Store.status.value.connected) { finish(); return }
        val key = intent.getStringExtra(CarModeActivity.EXTRA_CONV)
        val action = intent.getStringExtra(CarModeActivity.EXTRA_ACTION) ?: "voice"
        setContent {
            Meu308Theme {
                Surface(color = Color.Transparent, contentColor = Palette.Giz, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    val convs by Messages.conversations.collectAsState()
                    // Várias mensagens: no fim de cada uma (ouvida, respondida ou "não") passa à seguinte.
                    var cur by remember { mutableStateOf(key) }
                    var curAction by remember { mutableStateOf(action) }
                    var intro by remember { mutableStateOf<String?>(null) }
                    val done = remember { mutableStateListOf<String>() }
                    val c = convs.firstOrNull { it.key == cur }
                    if (c == null) { if (cur != null) finish() }
                    else androidx.compose.runtime.key(c.key) {
                        ConversationPanel(c, curAction, compact = true, intro = intro, keepAudio = true,
                            onStopAll = { finish() },
                            onDismiss = {
                                done.add(c.key)
                                // Ouvida ou não, sai do contador de mensagens novas.
                                Messages.markRead(c)
                                val now = System.currentTimeMillis()
                                val next = Messages.conversations.value
                                    .filter { it.unread && it.key !in done && it.updated >= Store.connectedAt && now - it.updated < 3 * 3600_000L }
                                    .maxByOrNull { it.updated }
                                if (next == null) {
                                    cur = null
                                    pt.jq.meu308.msg.Speaker.say(this@VoiceActivity, if (done.size > 1) "Não há mais mensagens." else "Está bem.", onDone = { finish() })
                                } else { intro = "Mensagem seguinte."; curAction = "voice"; cur = next.key }
                            })
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); pt.jq.meu308.bt.CarLinkService.bubbleHidden(true) }
    override fun onPause() { super.onPause(); pt.jq.meu308.bt.CarLinkService.bubbleHidden(false) }
    override fun onDestroy() { super.onDestroy(); pt.jq.meu308.msg.Speaker.hold(this, false) }
}
