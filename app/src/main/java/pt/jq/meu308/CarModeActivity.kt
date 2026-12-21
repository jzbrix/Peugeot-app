package pt.jq.meu308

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
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Palette.Asfalto.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Palette.Asfalto.toArgb()),
        )
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            Meu308Theme {
                // Texto claro por defeito em todo o Modo carro.
                androidx.compose.material3.Surface(color = Palette.Asfalto, contentColor = Palette.Giz) {
                    CarModeScreen(onClose = { finish() })
                }
            }
        }
    }

    override fun onResume() { super.onResume(); pt.jq.meu308.bt.CarLinkService.bubbleHidden(true) }
    override fun onPause() {
        super.onPause()
        // Saiu do Modo carro (X ou voltar): o botão desaparece. Foi para o Waze ou outra app: o botão aparece.
        if (isFinishing) pt.jq.meu308.bt.CarLinkService.dismissBubble()
        else pt.jq.meu308.bt.CarLinkService.bubbleHidden(false)
    }
}
