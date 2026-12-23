package pt.jq.meu308

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import pt.jq.meu308.data.Store
import pt.jq.meu308.ui.CarModeScreen
import pt.jq.meu308.ui.Meu308Theme
import pt.jq.meu308.ui.Palette

/** Ecrã simples para usar no carro: botões grandes, ecrã sempre ligado. */
class CarModeActivity : ComponentActivity() {
    /** Conversa pedida pela notificação (chave, ação). */
    private val request = androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null)

    private fun handle(i: android.content.Intent?) {
        val k = i?.getStringExtra(EXTRA_CONV) ?: return
        request.value = k to (i.getStringExtra(EXTRA_ACTION) ?: "open")
        try { getSystemService(android.app.NotificationManager::class.java).cancel(5) } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); handle(intent) }

    companion object {
        const val EXTRA_CONV = "conv"
        const val EXTRA_ACTION = "acao"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Palette.Asfalto.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Palette.Asfalto.toArgb()),
        )
        super.onCreate(savedInstanceState)
        Store.init(this)
        val created = System.currentTimeMillis()
        lifecycleScope.launch {
            Store.closeEvent.collect { t -> if (t > created) finishAndRemoveTask() }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handle(intent)
        // "Voltar" regressa à app anterior (ex.: Waze) sem fechar o Modo carro.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })
        setContent {
            Meu308Theme {
                // Texto claro por defeito em todo o Modo carro.
                androidx.compose.material3.Surface(color = Palette.Asfalto, contentColor = Palette.Giz) {
                    CarModeScreen(onClose = { finish() }, request = request.value, onRequestHandled = { request.value = null },
                        onBackToApp = { moveTaskToBack(true) })
                }
            }
        }
    }

    override fun onResume() { super.onResume(); pt.jq.meu308.bt.CarLinkService.bubbleHidden(true) }
    override fun onPause() {
        super.onPause()
        // Ao sair do Modo carro (voltar, X ou outra app) o botão flutuante volta a aparecer enquanto estiver ligado ao carro.
        pt.jq.meu308.bt.CarLinkService.bubbleHidden(false)
    }
}
